package com.lpecom.gemglasses.gemini

import com.lpecom.gemglasses.BuildConfig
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
) {
    @Serializable
    private data class TokenResponse(val token: String, val expiresAt: String? = null)

    /** Returns a fresh ephemeral token or user API key, or throws on failure. */
    suspend fun fetchEphemeralToken(): String = withContext(Dispatchers.IO) {
        // 1. Check if user configured an API key in Settings
        val userKey = settings.snapshot().apiKey.trim()
        if (userKey.isNotEmpty()) {
            return@withContext userKey
        }

        // 2. Check BuildConfig secret
        val directSecret = BuildConfig.APP_SECRET.trim()
        if (directSecret.startsWith("AIza") || directSecret.length > 25) {
            return@withContext directSecret
        }

        // 3. Fallback: query backend worker if available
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
