package com.tubedrive.data.auth

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's own OAuth client (from their Google Cloud project) plus tokens.
 * Secrets are encrypted with [KeystoreCipher]; nothing here leaves the device.
 */
class CredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)

    private val _version = MutableStateFlow(0L)
    /** Bumps on every change so the UI can re-read. */
    val version: StateFlow<Long> = _version.asStateFlow()

    var clientId: String?
        get() = prefs.getString(K_CLIENT_ID, null)
        set(v) = putPlain(K_CLIENT_ID, v)

    var clientSecret: String?
        get() = readSecret(K_CLIENT_SECRET)
        set(v) = putSecret(K_CLIENT_SECRET, v)

    var refreshToken: String?
        get() = readSecret(K_REFRESH)
        set(v) = putSecret(K_REFRESH, v)

    var accessToken: String?
        get() = readSecret(K_ACCESS)
        set(v) = putSecret(K_ACCESS, v)

    var accessTokenExpiresAt: Long
        get() = prefs.getLong(K_EXPIRY, 0L)
        set(v) {
            prefs.edit().putLong(K_EXPIRY, v).apply(); bump()
        }

    var channelId: String?
        get() = prefs.getString(K_CHANNEL_ID, null)
        set(v) = putPlain(K_CHANNEL_ID, v)

    var channelTitle: String?
        get() = prefs.getString(K_CHANNEL_TITLE, null)
        set(v) = putPlain(K_CHANNEL_TITLE, v)

    val hasClient: Boolean get() = !clientId.isNullOrBlank() && !clientSecret.isNullOrBlank()
    val isSignedIn: Boolean get() = hasClient && !refreshToken.isNullOrBlank()

    fun saveClient(id: String, secret: String) {
        // A new client invalidates any tokens issued to the old one.
        if (id != clientId) clearTokens()
        clientId = id
        clientSecret = secret
    }

    fun clearTokens() {
        prefs.edit()
            .remove(K_REFRESH).remove(K_ACCESS).remove(K_EXPIRY)
            .remove(K_CHANNEL_ID).remove(K_CHANNEL_TITLE)
            .apply()
        bump()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
        bump()
    }

    private fun readSecret(key: String): String? =
        prefs.getString(key, null)?.let(KeystoreCipher::decrypt)

    private fun putSecret(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, KeystoreCipher.encrypt(value))
        }.apply()
        bump()
    }

    private fun putPlain(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
        bump()
    }

    private fun bump() {
        _version.value = _version.value + 1
    }

    private companion object {
        const val K_CLIENT_ID = "client_id"
        const val K_CLIENT_SECRET = "client_secret"
        const val K_REFRESH = "refresh_token"
        const val K_ACCESS = "access_token"
        const val K_EXPIRY = "access_expiry"
        const val K_CHANNEL_ID = "channel_id"
        const val K_CHANNEL_TITLE = "channel_title"
    }
}
