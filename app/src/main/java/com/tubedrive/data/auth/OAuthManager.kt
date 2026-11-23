package com.tubedrive.data.auth

import android.net.Uri
import android.util.Base64
import com.tubedrive.data.AccountActionRequiredException
import com.tubedrive.data.AuthFlowException
import com.tubedrive.data.net.await
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * OAuth 2.0 for installed apps using the user's own "Desktop app" client:
 * authorization code + PKCE, redirect to a loopback server inside the app.
 */
class OAuthManager(
    private val creds: CredentialStore,
    private val http: OkHttpClient,
) {
    private val refreshMutex = Mutex()

    class PendingAuth internal constructor(
        val authUrl: Uri,
        internal val server: LoopbackServer,
        internal val verifier: String,
        internal val state: String,
    ) {
        internal val pasted = CompletableDeferred<Map<String, String>>()

        /**
         * Manual fallback for when the browser can't reach the app's 127.0.0.1 server: the user pastes the
         * address the browser was sent to. Returns false if it isn't an OAuth redirect (no `code` or `error`).
         */
        fun submitRedirectUrl(url: String): Boolean {
            val params = LoopbackServer.parseRedirect(url) ?: return false
            pasted.complete(params)
            return true
        }
    }

    /** Starts the loopback server and builds the Google consent URL to open in a Custom Tab. */
    fun begin(): PendingAuth {
        val clientId = creds.clientId ?: throw AuthFlowException("Enter your OAuth client first.")
        val server = LoopbackServer.start()
        val verifier = randomUrlSafe(48)
        val state = randomUrlSafe(16)
        val url = Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", server.redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES.joinToString(" "))
            .appendQueryParameter("code_challenge", sha256UrlSafe(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()
        return PendingAuth(url, server, verifier, state)
    }

    /** Waits for the browser redirect, then exchanges the code for tokens and stores them. */
    suspend fun complete(pending: PendingAuth) {
        try {
            val params = coroutineScope {
                val fromServer = async { pending.server.awaitRedirect(timeoutMs = 10 * 60 * 1000L) }
                select {
                    fromServer.onAwait { it }
                    pending.pasted.onAwait { it }
                }.also { fromServer.cancel() }
            }
            params["error"]?.let { err ->
                throw AuthFlowException(
                    when (err) {
                        "access_denied" -> "Access was denied. If you saw \"Access blocked\", make sure the app is " +
                            "published (In production) in Google Auth Platform → Audience."
                        else -> "Google returned an error: $err"
                    }
                )
            }
            if (params["state"] != pending.state) throw AuthFlowException("Sign-in response didn't match. Try again.")
            val code = params["code"] ?: throw AuthFlowException("No authorization code received.")

            val json = postForm(
                TOKEN_URL,
                mapOf(
                    "code" to code,
                    "client_id" to creds.clientId.orEmpty(),
                    "client_secret" to creds.clientSecret.orEmpty(),
                    "redirect_uri" to pending.server.redirectUri,
                    "grant_type" to "authorization_code",
                    "code_verifier" to pending.verifier,
                ),
            )
            val refresh = json.optString("refresh_token").ifEmpty {
                throw AuthFlowException("Google didn't return a refresh token. Remove TubeDrive's access at myaccount.google.com/permissions and sign in again.")
            }
            val granted = json.optString("scope").split(" ").toSet()
            if (UPLOAD_SCOPE !in granted) {
                throw AuthFlowException("Upload permission wasn't granted. Sign in again and tick every checkbox on Google's consent screen.")
            }
            creds.refreshToken = refresh
            storeAccess(json)
        } finally {
            pending.server.close()
        }
    }

    /** Returns a valid access token, refreshing it if needed. */
    suspend fun accessToken(forceRefresh: Boolean = false): String = refreshMutex.withLock {
        val current = creds.accessToken
        if (!forceRefresh && current != null && creds.accessTokenExpiresAt > System.currentTimeMillis() + 60_000) {
            return current
        }
        val refresh = creds.refreshToken
            ?: throw AccountActionRequiredException("Not signed in. Open TubeDrive and sign in.")
        val json = postForm(
            TOKEN_URL,
            mapOf(
                "client_id" to creds.clientId.orEmpty(),
                "client_secret" to creds.clientSecret.orEmpty(),
                "refresh_token" to refresh,
                "grant_type" to "refresh_token",
            ),
        )
        storeAccess(json)
        creds.accessToken!!
    }

    /** Best-effort revoke at Google, then forget local tokens. */
    suspend fun signOut() {
        val token = creds.refreshToken ?: creds.accessToken
        if (token != null) {
            runCatching {
                http.newCall(
                    Request.Builder().url(REVOKE_URL)
                        .post(FormBody.Builder().add("token", token).build())
                        .build()
                ).await().close()
            }
        }
        creds.clearTokens()
    }

    private fun storeAccess(json: JSONObject) {
        val access = json.optString("access_token").ifEmpty { throw IOException("No access token in response") }
        creds.accessToken = access
        creds.accessTokenExpiresAt = System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000
    }

    private suspend fun postForm(url: String, form: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        http.newCall(Request.Builder().url(url).post(body).build()).await().use { resp ->
            val text = resp.body.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (resp.isSuccessful) return json
            val error = json.optString("error", "http_${resp.code}")
            val desc = json.optString("error_description")
            if (resp.code in 400..499) {
                when (error) {
                    "invalid_grant" -> {
                        creds.clearTokens()
                        throw AccountActionRequiredException(
                            "Your Google sign-in expired or was revoked. Sign in again. " +
                                "(If this happens weekly, publish the app to \"In production\" in Google Auth Platform → Audience.)"
                        )
                    }
                    "invalid_client", "unauthorized_client" -> throw AccountActionRequiredException(
                        "Google rejected the OAuth client ($error). Check the Client ID/secret and that it's a Desktop app client."
                    )
                    else -> throw AuthFlowException("Google sign-in failed: $error ${desc.ifEmpty { "" }}".trim())
                }
            }
            throw IOException("Token endpoint error ${resp.code}: $error")
        }
    }

    companion object {
        const val UPLOAD_SCOPE = "https://www.googleapis.com/auth/youtube.upload"
        const val READONLY_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        val SCOPES = listOf(UPLOAD_SCOPE, READONLY_SCOPE)

        private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val REVOKE_URL = "https://oauth2.googleapis.com/revoke"

        private val random = SecureRandom()
        private const val B64 = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        private fun randomUrlSafe(bytes: Int): String =
            Base64.encodeToString(ByteArray(bytes).also(random::nextBytes), B64)

        private fun sha256UrlSafe(s: String): String =
            Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.US_ASCII)), B64)
    }
}
