package com.lpecom.gemglasses.shelf

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

class ShelfFileProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = resolveFile(uri)
        if (file != null && file.exists()) {
            Log.d(TAG, "Serving file: ${file.absolutePath} (${file.length()} bytes)")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        Log.e(TAG, "File not found: $uri")
        throw FileNotFoundException("File not found on Shelf: $uri")
    }

    override fun getType(uri: Uri): String = mimeForName(uri.lastPathSegment.orEmpty())

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val file = resolveFile(uri)
        val name = file?.name ?: uri.lastPathSegment ?: "Document.pdf"
        val size = if (file != null && file.exists()) file.length() else 0L
        val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        cursor.addRow(arrayOf(name, size))
        return cursor
    }

    private fun resolveFile(uri: Uri): File? {
        val key = uri.lastPathSegment ?: return null
        return registry[key]?.takeIf { it.exists() }
            ?: File(context?.cacheDir, key).takeIf { it.exists() }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "ShelfFileProvider"
        const val AUTHORITY_SUFFIX = ".shelfprovider"
        private val registry = ConcurrentHashMap<String, File>()

        fun registerAndUri(context: Context, file: File): Uri {
            val key = "${file.absolutePath.hashCode().toUInt()}_${file.name}"
            registry[key] = file
            return Uri.parse("content://${context.packageName}$AUTHORITY_SUFFIX/$key")
        }

        fun mimeForName(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "pdf" -> "application/pdf"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "txt" -> "text/plain"
                "csv" -> "text/csv"
                "doc" -> "application/msword"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xls" -> "application/vnd.ms-excel"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "zip" -> "application/zip"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
        }
    }
}
