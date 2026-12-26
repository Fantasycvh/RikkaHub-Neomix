package app.androidrik.rikkahub.ui.components.cards

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.webkit.WebView
import androidx.core.content.FileProvider
import app.androidrik.rikkahub.utils.tryExportImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

private const val MAX_IMAGE_DIMENSION = 4096
private const val MAX_PIXELS = 6_000_000L
private const val IMAGE_RETENTION_MILLIS = 24 * 60 * 60 * 1000L

/**
 * Captures an inline card WebView into a PNG image for saving to gallery or sharing.
 */
internal object CardImageExporter {
    suspend fun captureBitmap(webView: WebView): Bitmap = try {
        withContext(Dispatchers.Main.immediate) {
            val width = webView.width
            val height = webView.height
            check(webView.isAttachedToWindow && width > 0 && height > 0) {
                "Card preview is unavailable"
            }
            val scale = minOf(
                1.0,
                MAX_IMAGE_DIMENSION.toDouble() / maxOf(width, height),
                sqrt(MAX_PIXELS.toDouble() / (width.toLong() * height)),
            )
            val bitmap = Bitmap.createBitmap(
                (width * scale).toInt().coerceAtLeast(1),
                (height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(Color.WHITE)
            Canvas(bitmap).apply {
                scale(scale.toFloat(), scale.toFloat())
                translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
                webView.draw(this)
            }
            bitmap
        }
    } catch (error: OutOfMemoryError) {
        throw IOException("Unable to allocate card image", error)
    }

    suspend fun saveToGallery(
        context: Context,
        activity: Activity,
        webView: WebView,
        title: String,
    ): Boolean {
        val bitmap = captureBitmap(webView)
        return try {
            val safeTitle = sanitizeFileTitle(title)
            val fileName = "${safeTitle}_${System.currentTimeMillis()}.png"
            context.tryExportImage(activity, bitmap, fileName)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun captureToShareFile(
        context: Context,
        webView: WebView,
        title: String,
    ): File {
        val bitmap = captureBitmap(webView)
        return try {
            withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, "shared_cards")
                check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
                val cutoff = System.currentTimeMillis() - IMAGE_RETENTION_MILLIS
                directory.listFiles()?.forEach { image ->
                    if (image.isFile && image.extension == "png" && image.lastModified() < cutoff) {
                        image.delete()
                    }
                }
                val safeTitle = sanitizeFileTitle(title)
                val file = File.createTempFile("card_${safeTitle}_", ".png", directory)
                var saved = false
                try {
                    file.outputStream().use { output ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                    }
                    saved = true
                    file
                } finally {
                    if (!saved) file.delete()
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun sharePng(
        context: Context,
        webView: WebView,
        title: String,
    ) {
        val file = captureToShareFile(context, webView, title)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    private fun sanitizeFileTitle(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(32).ifEmpty { "card" }
}
