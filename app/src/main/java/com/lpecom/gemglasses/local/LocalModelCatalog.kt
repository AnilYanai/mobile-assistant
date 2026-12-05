package com.lpecom.gemglasses.local

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class LocalModelFile(
    val name: String,
    val path: String,
    val sizeMb: Long,
)

/**
 * Discovers copy-pasted on-device Gemma model files (`.task`, `.bin`, `.litertlm`)
 * across Downloads, Documents, app internal `models/`, and `/data/local/tmp/llm`.
 */
@Singleton
class LocalModelCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val modelExtensions = setOf("task", "bin", "litertlm")

    fun modelsDir(): File = File(context.filesDir, "models").apply { mkdirs() }

    suspend fun scanAvailableModels(): List<LocalModelFile> = withContext(Dispatchers.IO) {
        val extRoot = Environment.getExternalStorageDirectory()
        val searchDirs = listOf(
            modelsDir(),
            File(extRoot, Environment.DIRECTORY_DOWNLOADS),
            File(extRoot, "${Environment.DIRECTORY_DOWNLOADS}/llm"),
            File(extRoot, Environment.DIRECTORY_DOCUMENTS),
            File("/data/local/tmp/llm"),
        )

        val seen = HashSet<String>()
        val found = ArrayList<LocalModelFile>()

        for (dir in searchDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.forEach { f ->
                val ext = f.extension.lowercase()
                if (f.isFile && ext in modelExtensions && f.length() >= MIN_MODEL_BYTES && seen.add(f.absolutePath)) {
                    found.add(
                        LocalModelFile(
                            name = f.name,
                            path = f.absolutePath,
                            sizeMb = f.length() / (1024L * 1024L),
                        ),
                    )
                }
            }
        }
        found.sortedBy { it.name }
    }

    suspend fun importFromUri(uri: Uri): LocalModelFile? = withContext(Dispatchers.IO) {
        val displayName = resolveName(uri) ?: "gemma-model.task"
        val safeName = displayName.replace(Regex("[/\\\\\\r\\n]+"), "_")
        val dest = File(modelsDir(), safeName)
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: return@withContext null
            LocalModelFile(
                name = dest.name,
                path = dest.absolutePath,
                sizeMb = dest.length() / (1024L * 1024L),
            )
        }.getOrNull()
    }

    private fun resolveName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private companion object {
        const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
    }
}
