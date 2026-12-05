package com.lpecom.gemglasses.shelf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.lpecom.gemglasses.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the sleek floating Shelf overlay (`TYPE_APPLICATION_OVERLAY`).
 * Supports mounting multiple fetched files (PDFs, images, docs) in a compact
 * horizontal tray without duplicate Toast notifications:
 * - Single tap a file chip to open it in its native Android viewer.
 * - Long-press a file chip to drag and drop it into WhatsApp, Gmail, or Files.
 * - Tap the close vector icon on a chip to remove it.
 */
@Singleton
class ShelfOverlayManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localFiles: LocalFileIndexer,
    private val driveClient: GoogleDriveClient,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var trayRoot: LinearLayout? = null
    private var chipsRow: LinearLayout? = null
    private var isTrayShowing = false
    private val mountedFiles = mutableListOf<File>()

    /**
     * Resolves a requested filename:
     * 1. Matches real local files on device first (Downloads, Documents, Pictures, etc.).
     * 2. Searches signed-in user's Google Drive when OAuth is connected.
     * 3. Downloads from [downloadUrl] if supplied.
     * 4. Falls back to generating a valid sample PDF in cacheDir.
     */
    suspend fun prepareFile(rawName: String, downloadUrl: String?): File = withContext(Dispatchers.IO) {
        val localMatch = localFiles.findBestMatch(rawName)
        if (localMatch != null && localMatch.exists()) {
            Log.d(TAG, "Matched real device file: ${localMatch.absolutePath}")
            return@withContext localMatch
        }

        val driveMatch = runCatching { driveClient.searchAndDownload(rawName) }.getOrNull()
        if (driveMatch != null && driveMatch.exists()) {
            Log.d(TAG, "Fetched real Google Drive file: ${driveMatch.absolutePath}")
            return@withContext driveMatch
        }

        var cleanName = rawName.trim().replace(Regex("[\\r\\n]+"), " ")
        if (!cleanName.contains(".")) cleanName += ".pdf"
        val destination = File(context.cacheDir, cleanName)

        if (!downloadUrl.isNullOrEmpty()) {
            try {
                val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { input ->
                        FileOutputStream(destination).use { output -> input.copyTo(output) }
                    }
                    return@withContext destination
                }
            } catch (e: Exception) {
                Log.w(TAG, "Download failed (${e.message}), using sample PDF")
            }
        }

        generateSamplePdf(destination)
        destination
    }

    /** Copies files chosen from Android's Google Drive / File Picker (`ACTION_OPEN_DOCUMENT`) onto the Shelf. */
    suspend fun mountContentUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        val resolved = uris.mapNotNull { uri ->
            runCatching {
                val rawName = resolveDisplayName(uri) ?: "Picked_File_${System.currentTimeMillis()}"
                val safeName = rawName.replace(Regex("[/\\\\\\r\\n]+"), "_")
                val dest = File(context.cacheDir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                } ?: return@runCatching null
                dest.takeIf { it.exists() && it.length() > 0L }
            }.getOrNull()
        }
        if (resolved.isNotEmpty()) {
            showFiles(resolved, append = true)
        }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun showPill(file: File) = showFiles(listOf(file), append = true)

    fun showFiles(files: List<File>, append: Boolean = true) {
        if (files.isEmpty()) return
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post

            if (!append) mountedFiles.clear()
            for (f in files) {
                if (mountedFiles.none { it.absolutePath == f.absolutePath }) {
                    mountedFiles.add(0, f)
                }
            }

            if (trayRoot == null) buildTrayView()
            rebuildChips()

            if (!isTrayShowing && trayRoot != null) {
                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(78)
                }

                try {
                    windowManager.addView(trayRoot, params)
                    isTrayShowing = true
                } catch (e: Exception) {
                    Log.e(TAG, "Error adding shelf tray: ${e.message}", e)
                }
            }
        }
    }

    fun hidePill() {
        mainHandler.post {
            mountedFiles.clear()
            dismissOverlayOnly()
        }
    }

    private fun dismissOverlayOnly() {
        if (isTrayShowing && trayRoot != null) {
            runCatching { windowManager.removeView(trayRoot) }
            isTrayShowing = false
        }
    }

    private fun removeFile(file: File) {
        mountedFiles.removeAll { it.absolutePath == file.absolutePath }
        if (mountedFiles.isEmpty()) {
            dismissOverlayOnly()
        } else {
            rebuildChips()
        }
    }

    private fun buildTrayView() {
        chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow)
        }

        trayRoot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60D111A"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#664285F4"))
            }
            setPadding(dp(6), dp(5), dp(6), dp(5))
            val maxW = (context.resources.displayMetrics.widthPixels * 0.92f).toInt()
            addView(
                scroller,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    // Constrain tray width gracefully when multiple files are mounted
                    // HorizontalScrollView handles horizontal overflow cleanly.
                },
            )
            // Keep tray bounded neatly inside screen width
            post {
                if (width > maxW) {
                    layoutParams = layoutParams?.apply { width = maxW }
                }
            }
        }
    }

    private fun rebuildChips() {
        val row = chipsRow ?: return
        row.removeAllViews()
        mountedFiles.forEachIndexed { index, file ->
            row.addView(buildFileChip(file, isFirst = index == 0))
        }
    }

    private fun buildFileChip(file: File, isFirst: Boolean): LinearLayout {
        val ext = file.extension.lowercase()
        val isImage = ext in setOf("png", "jpg", "jpeg", "webp", "gif")
        val shortName = file.name.let { if (it.length > 20) it.take(19) + "…" else it }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF182032"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#338AB4F8"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (!isFirst) marginStart = dp(6)
            }

            // Crisp vector file-type icon
            addView(ImageView(context).apply {
                setImageResource(if (isImage) R.drawable.ic_image else R.drawable.ic_pdf_doc)
                setColorFilter(Color.parseColor(if (isImage) "#81C995" else "#8AB4F8"))
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                    marginEnd = dp(6)
                }
            })

            // Filename
            addView(TextView(context).apply {
                text = shortName
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F1F5F9"))
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })

            // Crisp vector dismiss X
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(Color.parseColor("#94A3B8"))
                val pad = dp(3)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginStart = dp(6)
                }
                setOnClickListener { removeFile(file) }
            })

            // Single tap opens file in default Android viewer
            setOnClickListener { openFileInViewer(file) }

            // Long press triggers native cross-app drag and drop
            setOnLongClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                val uri = ShelfFileProvider.registerAndUri(context, file)
                val clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                val shadow = View.DragShadowBuilder(view)
                val flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
                view.startDragAndDrop(clipData, shadow, null, flags)
                true
            }
        }
    }

    private fun openFileInViewer(file: File) {
        val uri = ShelfFileProvider.registerAndUri(context, file)
        val mime = ShelfFileProvider.mimeForName(file.name)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "No viewer app for ${file.name}: ${it.message}") }
    }

    private fun generateSamplePdf(file: File) {
        try {
            FileOutputStream(file).use { fos ->
                val pdf = "%PDF-1.4\n" +
                    "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n" +
                    "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n" +
                    "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj\n" +
                    "4 0 obj << /Length 55 >> stream\n" +
                    "BT /F1 24 Tf 100 700 Td (Shelf Copilot: ${file.name}) Tj ET\n" +
                    "endstream\nendobj\n" +
                    "5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n" +
                    "xref\n0 6\n0000000000 65535 f \n0000000009 00000 n \n0000000058 00000 n \n0000000115 00000 n \n0000000266 00000 n \n0000000373 00000 n \n" +
                    "trailer << /Size 6 /Root 1 0 R >>\nstartxref\n455\n%%EOF\n"
                fos.write(pdf.toByteArray(Charsets.ISO_8859_1))
                fos.flush()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error generating sample PDF", e)
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "ShelfOverlayManager"
    }
}
