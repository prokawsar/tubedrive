package com.tubedrive.data.auth

import org.json.JSONObject

/** Parses and validates the OAuth client the user created in their Google Cloud project. */
object ClientConfigParser {

    data class ClientConfig(val clientId: String, val clientSecret: String)

    /** Parses the `client_secret_XXXX.json` file Google Cloud lets you download. */
    fun parseJson(text: String): Result<ClientConfig> = runCatching {
        val root = JSONObject(text)
        if (root.has("web")) {
            throw IllegalArgumentException(
                "This is a \"Web application\" client. Create a \"Desktop app\" client instead."
            )
        }
        val installed = root.optJSONObject("installed")
            ?: throw IllegalArgumentException("Not a Google OAuth client file.")
        validate(installed.optString("client_id"), installed.optString("client_secret")).getOrThrow()
    }

    fun validate(clientId: String, clientSecret: String): Result<ClientConfig> {
        val id = clientId.trim()
        val secret = clientSecret.trim()
        return when {
            id.isEmpty() -> Result.failure(IllegalArgumentException("Client ID is empty."))
            !id.endsWith(".apps.googleusercontent.com") ->
                Result.failure(IllegalArgumentException("Client ID should end with .apps.googleusercontent.com"))
            secret.isEmpty() -> Result.failure(IllegalArgumentException("Client secret is empty."))
            else -> Result.success(ClientConfig(id, secret))
        }
    }
}
