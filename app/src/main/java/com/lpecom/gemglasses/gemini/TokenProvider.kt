package com.lpecom.gemglasses.gemini

import com.lpecom.gemglasses.BuildConfig
import com.lpecom.gemglasses.auth.GoogleAuthManager
import com.lpecom.gemglasses.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TokenProvider @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val settings: SettingsRepository,
    private val auth: GoogleAuthManager,
) {
    @Serializable
    private data class TokenResponse(val token: String, val expiresAt: String? = null)

    /**
     * Resolves authentication credentials in priority order:
     * 1. Signed-in user's Google OAuth token (`ya29...`).
     * 2. User-provided Gemini API key in Settings.
     * 3. Local BuildConfig key (when configured).
     * 4. Ephemeral token endpoint on backend worker.
     */
    suspend fun fetchEphemeralToken(): String = withContext(Dispatchers.IO) {
        // 1. Prefer signed-in user's Google OAuth 2.0 access token
        auth.fetchGeminiAccessToken()?.takeIf { it.isNotBlank() }?.let { oauthToken ->
            return@withContext oauthToken
        }

        // 2. Check if user configured an API key in Settings
        val userKey = settings.snapshot().apiKey.trim()
        if (userKey.isNotEmpty()) {
            return@withContext userKey
        }

        // 3. Check BuildConfig secret
        val directSecret = BuildConfig.APP_SECRET.trim()
        if (directSecret.startsWith("AIza") || directSecret.startsWith("AQ.") || directSecret.length > 25) {
            return@withContext directSecret
        }

        // 4. Fallback: query backend worker if available
        val request = Request.Builder()
            .url("${BuildConfig.BACKEND_URL.trimEnd('/')}/token")
            .header("X-App-Secret", BuildConfig.APP_SECRET)
            .post(ByteArray(0).toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            check(response.isSuccessful) {
                "Token endpoint returned ${response.code}: ${body.take(200)}"
            }
            json.decodeFromString(TokenResponse.serializer(), body).token
        }
    }

    private companion object {
        val JSON_MEDIA = "application/json".toMediaType()
    }
}
