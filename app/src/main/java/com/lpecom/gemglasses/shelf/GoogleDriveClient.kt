package com.lpecom.gemglasses.shelf

import android.content.Context
import android.util.Log
import com.lpecom.gemglasses.auth.GoogleAuthManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Searches and downloads files from the currently signed-in user's personal
 * Google Drive using the `drive.readonly` OAuth token from [GoogleAuthManager].
 */
@Singleton
class GoogleDriveClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: GoogleAuthManager,
    private val http: OkHttpClient,
    private val json: Json,
) {
    suspend fun searchAndDownload(query: String): File? = withContext(Dispatchers.IO) {
        val token = auth.fetchDriveAccessToken() ?: return@withContext null
        val clean = query.trim().replace("'", "\\'")
        if (clean.isEmpty()) return@withContext null

        val driveQuery = "name contains '$clean' and trashed = false"
        val url = "https://www.googleapis.com/drive/v3/files" +
            "?q=${URLEncoder.encode(driveQuery, "UTF-8")}" +
            "&pageSize=5&fields=files(id,name,mimeType)"

        val searchReq = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        val firstFile = http.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "Drive search failed (${resp.code})")
                return@withContext null
            }
            val body = resp.body?.string().orEmpty()
            val arr = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray ?: return@withContext null
            arr.firstOrNull()?.jsonObject
        } ?: return@withContext null

        val fileId = firstFile["id"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val fileName = firstFile["name"]?.jsonPrimitive?.contentOrNull ?: "Drive_File.pdf"
        val mimeType = firstFile["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val isGoogleDoc = mimeType.startsWith("application/vnd.google-apps.")
        val downloadUrl = if (isGoogleDoc) {
            "https://www.googleapis.com/drive/v3/files/$fileId/export?mimeType=application/pdf"
        } else {
            "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
        }

        val outName = if (isGoogleDoc && !fileName.endsWith(".pdf", ignoreCase = true)) {
            "$fileName.pdf"
        } else fileName
        val dest = File(context.cacheDir, outName)

        val dlReq = Request.Builder()
            .url(downloadUrl)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        http.newCall(dlReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "Drive download failed (${resp.code})")
                return@withContext null
            }
            val stream = resp.body?.byteStream() ?: return@withContext null
            stream.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            Log.i(TAG, "Downloaded Drive file: ${dest.name} (${dest.length()} bytes)")
            dest
        }
    }

    private companion object {
        const val TAG = "GoogleDriveClient"
    }
}
