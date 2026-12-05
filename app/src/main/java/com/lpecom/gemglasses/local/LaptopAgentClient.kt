package com.lpecom.gemglasses.local

import android.annotation.SuppressLint
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * HTTP/SSE client for escalating complex coding, web, or terminal tasks from
 * on-device Gemma to the user's laptop `qwen_agent` server (`POST /api/chat`).
 */
@Singleton
class LaptopAgentClient @Inject constructor(
    private val baseClient: OkHttpClient,
    private val json: Json,
) {
    suspend fun checkHealth(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return@withContext false
        val client = clientFor(clean)
        val req = Request.Builder().url("$clean/api/health").get().build()
        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun clearMemory(baseUrl: String) = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return@withContext
        val req = Request.Builder()
            .url("$clean/api/clear")
            .post(ByteArray(0).toRequestBody(JSON_MEDIA))
            .build()
        runCatching { clientFor(clean).newCall(req).execute().close() }
    }

    suspend fun askLaptop(baseUrl: String, prompt: String): String = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isEmpty()) {
            return@withContext "Laptop server URL is not configured in Settings."
        }
        val payload = buildJsonObject {
            put("prompt", prompt)
            put("mode", "auto")
        }.toString()

        val req = Request.Builder()
            .url("$clean/api/chat")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        runCatching {
            clientFor(clean).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext "Laptop server returned ${resp.code}."
                }
                val stream = resp.body?.byteStream() ?: return@withContext "Empty laptop response."
                parseSseResponse(BufferedReader(InputStreamReader(stream)))
            }
        }.getOrElse { e ->
            Log.w(TAG, "Laptop escalation failed: ${e.message}")
            "Could not reach laptop server."
        }
    }

    private fun parseSseResponse(reader: BufferedReader): String {
        var currentEvent = ""
        var lastAgentText = ""
        var spokenSummary = ""

        reader.useLines { lines ->
            for (line in lines) {
                when {
                    line.startsWith("event:") -> currentEvent = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> {
                        val raw = line.removePrefix("data:").trim()
                        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
                        when (currentEvent) {
                            "agent_msg" -> obj["text"]?.jsonPrimitive?.contentOrNull?.let { lastAgentText = it }
                            "done" -> obj["spoken_summary"]?.jsonPrimitive?.contentOrNull?.let { spokenSummary = it }
                        }
                    }
                }
            }
        }
        return spokenSummary.ifBlank { lastAgentText }.ifBlank { "Task completed on laptop." }
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun clientFor(baseUrl: String): OkHttpClient {
        val targetHost = runCatching { URI(baseUrl).host.orEmpty() }.getOrDefault("")
        if (!baseUrl.startsWith("https://", ignoreCase = true) || targetHost.isEmpty()) {
            return baseClient
        }
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        return baseClient.newBuilder()
            .sslSocketFactory(ssl.socketFactory, trustManager)
            .hostnameVerifier { host, _ -> host.equals(targetHost, ignoreCase = true) }
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    private companion object {
        const val TAG = "LaptopAgentClient"
        val JSON_MEDIA = "application/json".toMediaType()
    }
}
