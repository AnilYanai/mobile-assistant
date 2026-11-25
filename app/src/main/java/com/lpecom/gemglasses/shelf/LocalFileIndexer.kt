package com.lpecom.gemglasses.shelf

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Indexes real documents and images stored locally on the device (Downloads,
 * Documents, Pictures, DCIM, WhatsApp Media, and MediaStore) so Gemini can
 * discover and mount real user files onto the draggable Shelf.
 */
@Singleton
class LocalFileIndexer @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val supportedExtensions = setOf(
        "pdf", "png", "jpg", "jpeg", "webp", "txt", "csv", "doc", "docx", "xls", "xlsx",
    )

    suspend fun search(query: String, limit: Int = 10): List<File> = withContext(Dispatchers.IO) {
        val allFiles = collectDeviceFiles()
        if (allFiles.isEmpty()) return@withContext emptyList()

        val clean = query.trim().lowercase()
        if (clean.isEmpty() || clean in setOf("*", "all", "recent", "latest")) {
            return@withContext allFiles.sortedByDescending { it.lastModified() }.take(limit)
        }

        val wantsScreenshot = "screenshot" in clean
        val wantsImage = wantsScreenshot || "photo" in clean || "image" in clean || "pic" in clean
        val wantsPdf = "pdf" in clean || "doc" in clean

        val tokens = clean.split(Regex("[\\s._-]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
        val specificTokens = tokens.filter { it !in TYPE_TOKENS }

        val scored = allFiles.mapNotNull { file ->
            val nameLower = file.name.lowercase()
            val pathLower = file.absolutePath.lowercase()
            val ext = file.extension.lowercase()
            var score = 0
            var specificMatched = false

            if (nameLower == clean) {
                score += 100
                specificMatched = true
            }
            if (clean in nameLower) {
                score += 50
                specificMatched = true
            }
            for (tok in specificTokens) {
                if (tok in nameLower) {
                    score += 20
                    specificMatched = true
                } else if (tok in pathLower) {
                    score += 8
                    specificMatched = true
                }
            }
            if (wantsScreenshot && "screenshot" in pathLower) score += 35
            if (wantsImage && ext in IMAGE_EXTS) score += 15
            if (wantsPdf && ext == "pdf") score += 15

            val typeOnlyMatch = specificTokens.isEmpty() && score > 0
            if (specificMatched || typeOnlyMatch) {
                file to score
            } else {
                null
            }
        }

        scored.sortedWith(
            compareByDescending<Pair<File, Int>> { it.second }
                .thenByDescending { it.first.lastModified() },
        ).map { it.first }.take(limit)
    }

    suspend fun findBestMatch(query: String): File? = search(query, limit = 1).firstOrNull()

    private fun collectDeviceFiles(): List<File> {
        val seenPaths = HashSet<String>()
        val results = ArrayList<File>()

        fun addIfValid(file: File) {
            if (!file.isFile || file.length() <= 0L) return
            val ext = file.extension.lowercase()
            if (ext !in supportedExtensions) return
            if (seenPaths.add(file.absolutePath)) {
                results.add(file)
            }
        }

        val root = Environment.getExternalStorageDirectory()
        val candidateDirs = listOf(
            File(root, Environment.DIRECTORY_DOWNLOADS),
            File(root, Environment.DIRECTORY_DOCUMENTS),
            File(root, Environment.DIRECTORY_PICTURES),
            File(root, Environment.DIRECTORY_DCIM),
            File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
            File(root, "WhatsApp/Media/WhatsApp Documents"),
        )
        for (dir in candidateDirs) {
            if (dir.exists() && dir.isDirectory) {
                scanDir(dir, depth = 0, maxDepth = 3, ::addIfValid)
            }
        }

        // Supplement via MediaStore in case scoped storage hides unindexed subdirs
        queryMediaStore(::addIfValid)
        return results
    }

    private fun scanDir(dir: File, depth: Int, maxDepth: Int, onFile: (File) -> Unit) {
        if (depth > maxDepth) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) scanDir(child, depth + 1, maxDepth, onFile)
            else onFile(child)
        }
    }

    private fun queryMediaStore(onFile: (File) -> Unit) {
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                null,
                null,
                sortOrder,
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                if (dataCol < 0) return@use
                var count = 0
                while (cursor.moveToNext() && count < 250) {
                    val path = cursor.getString(dataCol) ?: continue
                    onFile(File(path))
                    count++
                }
            }
        }
    }

    private companion object {
        val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp")
        val TYPE_TOKENS = setOf("pdf", "doc", "docx", "txt", "image", "photo", "pic", "png", "jpg", "jpeg")
        val STOP_WORDS = setOf("my", "the", "a", "an", "file", "document", "open", "fetch", "latest", "recent", "sample")
    }
}
