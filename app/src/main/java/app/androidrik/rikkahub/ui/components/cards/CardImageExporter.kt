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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.WeakHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MAX_IMAGE_DIMENSION = 4096
private const val MAX_PIXELS = 6_000_000L
private const val MAX_OUTPUT_EDGE = 8192
private const val MAX_FULL_CAPTURE_PIXELS = 8_000_000L
private const val IMAGE_RETENTION_MILLIS = 24 * 60 * 60 * 1000L

private const val CLEAN_CAPTURE_STYLE = """
(function(){
  var old = document.head.querySelector('style[data-rikka-capture-clean]');
  if (old) old.remove();
  var s = document.createElement('style');
  s.setAttribute('data-rikka-capture-clean', '1');
  s.textContent = '.re-no-print,input[type="search"],.re-crosshair,[data-rikka-crosshair]{display:none!important}[data-rikka-node]{opacity:1!important}[data-rikka-from]{opacity:1!important}.re-sankey-link{opacity:0.85!important}';
  document.head.appendChild(s);
  void document.documentElement.offsetHeight;
  return '1';
})();
"""

private const val CLEAN_CAPTURE_UNSTYLE = """
(function(){
  var old = document.head.querySelector('style[data-rikka-capture-clean]');
  if (old) old.remove();
  return '1';
})();
"""

private const val EXPORT_SVG_SCRIPT = """
(function(){
  try {
    if (window.RikkaEdu && typeof window.RikkaEdu.exportSvg === 'function') {
      return window.RikkaEdu.exportSvg(document.body);
    }
    return null;
  } catch (e) {
    return null;
  }
})();
"""

/** Limit output memory and scroll work separately. Never crop the source to the bitmap limit. */
internal fun fullCardCaptureScale(width: Int, viewportHeight: Int, contentHeight: Int): Double {
    require(width > 0 && viewportHeight > 0 && contentHeight >= viewportHeight)
    if (contentHeight.toLong() > viewportHeight * 64L) {
        throw IOException("Card is too tall to capture in 64 viewports")
    }
    return minOf(
        1.0,
        MAX_OUTPUT_EDGE.toDouble() / maxOf(width, contentHeight),
        sqrt(MAX_FULL_CAPTURE_PIXELS.toDouble() / (width.toLong() * contentHeight)),
    )
}

/**
 * Captures an inline card WebView into a PNG image for saving to gallery or sharing.
 */
internal object CardImageExporter {
    suspend fun captureBitmap(webView: WebView): Bitmap = withCleanCapture(webView) {
        captureBitmapInner(webView)
    }

    private suspend fun captureBitmapInner(webView: WebView): Bitmap = try {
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

    /**
     * Captures the full scrollable height of [webView] by stitching viewport-sized bands when
     * content exceeds the visible viewport, avoiding truncation of tall scrollable cards.
     * Tool buttons, search inputs and crosshairs are temporarily hidden during capture only.
     */
    suspend fun captureFullBitmap(webView: WebView): Bitmap = withCleanCapture(webView) {
        captureFullBitmapInner(webView)
    }

    private suspend fun captureFullBitmapInner(webView: WebView): Bitmap = try {
        withContext(Dispatchers.Main.immediate) {
            val width = webView.width
            val viewportHeight = webView.height
            check(webView.isAttachedToWindow && width > 0 && viewportHeight > 0) {
                "Card preview is unavailable"
            }
            val targetHeight = measureContentHeightPx(webView)
                .coerceAtLeast(viewportHeight)
            if (targetHeight <= viewportHeight + 2) {
                return@withContext captureBitmapInner(webView)
            }
            val scale = fullCardCaptureScale(width, viewportHeight, targetHeight)
            val bitmap = Bitmap.createBitmap(
                (width * scale).toInt().coerceAtLeast(1),
                (targetHeight * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(Color.WHITE)
            val canvas = Canvas(bitmap)
            canvas.scale(bitmap.width.toFloat() / width, bitmap.height.toFloat() / targetHeight)
            val origScrollX = webView.scrollX
            val origScrollY = webView.scrollY
            try {
                val maxScroll = (targetHeight - viewportHeight).coerceAtLeast(0)
                var y = 0
                while (y < targetHeight) {
                    val scrollTarget = y.coerceAtMost(maxScroll)
                    webView.scrollTo(0, scrollTarget)
                    delay(48L)
                    if (!webView.isAttachedToWindow || webView.width != width || webView.height != viewportHeight ||
                        kotlin.math.abs(webView.scrollY - scrollTarget) > 2
                    ) {
                        throw IOException("Card viewport changed or could not reach the capture band")
                    }
                    val bandBottom = y + minOf(viewportHeight, targetHeight - y)
                    val saved = canvas.save()
                    canvas.clipRect(0f, y.toFloat(), width.toFloat(), bandBottom.toFloat())
                    canvas.translate(-webView.scrollX.toFloat(), 0f)
                    webView.draw(canvas)
                    canvas.restoreToCount(saved)
                    y = bandBottom
                }
            } catch (error: Throwable) {
                bitmap.recycle()
                throw error
            } finally {
                webView.scrollTo(origScrollX, origScrollY)
            }
            bitmap
        }
    } catch (error: OutOfMemoryError) {
        throw IOException("Unable to allocate full card image", error)
    }

    // WebViews are pooled. Serialize captures of the same document, including style removal.
    private val captureLocks = WeakHashMap<WebView, Mutex>()

    private suspend fun <T> withCleanCapture(webView: WebView, block: suspend () -> T): T =
        withContext(Dispatchers.Main.immediate) {
            captureLocks.getOrPut(webView) { Mutex() }.withLock {
                try {
                    applyCleanStyle(webView, true)
                    webView.invalidate()
                    // Wait for a frame with the capture style applied before drawing.
                    delay(120L)
                    block()
                } finally {
                    withContext(NonCancellable) {
                        applyCleanStyle(webView, false)
                        webView.invalidate()
                    }
                }
            }
        }

    private suspend fun applyCleanStyle(webView: WebView, enabled: Boolean) {
        withTimeoutOrNull(800L) {
            suspendCancellableCoroutine<Unit> { cont ->
                runCatching {
                    webView.evaluateJavascript(if (enabled) CLEAN_CAPTURE_STYLE else CLEAN_CAPTURE_UNSTYLE) {
                        if (cont.isActive) cont.resume(Unit)
                    }
                }.onFailure { if (cont.isActive) cont.resume(Unit) }
            }
        }
    }

    /** Serializes the currently rendered diagram SVG without tool buttons, search boxes or crosshairs. */
    suspend fun exportCleanSvg(webView: WebView): String? {
        val raw = withContext(Dispatchers.Main.immediate) {
            withTimeoutOrNull(2000L) {
                suspendCancellableCoroutine<String?> { cont ->
                    runCatching {
                        webView.evaluateJavascript(EXPORT_SVG_SCRIPT) { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                    }.onFailure { if (cont.isActive) cont.resume(null) }
                }
            }
        } ?: return null
        if (raw == "null") return null
        return withContext(Dispatchers.Default) {
            val decoded = runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrNull()
            decoded?.takeIf(::isStaticDiagramSvg)
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun measureContentHeightPx(webView: WebView): Int {
        val cssHeight = withTimeoutOrNull(500L) {
            suspendCancellableCoroutine<Int?> { cont ->
                webView.evaluateJavascript(
                    "(function(){var d=document.documentElement,b=document.body;return Math.ceil(Math.max(d?d.scrollHeight:0,b?b.scrollHeight:0));})();",
                ) { raw ->
                    val parsed = raw?.trim()?.toDoubleOrNull()?.roundToInt()
                    if (cont.isActive) cont.resume(parsed)
                }
            }
        }
        val scale = if (webView.scale > 0f) webView.scale else webView.resources.displayMetrics.density
        val effectiveCss = maxOf(cssHeight ?: 0, webView.contentHeight)
        return (effectiveCss * scale).roundToInt()
    }

    suspend fun saveToGallery(
        context: Context,
        activity: Activity,
        webView: WebView,
        title: String,
    ): Boolean {
        val bitmap = captureFullBitmap(webView)
        return try {
            val safeTitle = sanitizeFileTitle(title)
            val fileName = "${safeTitle}_${System.currentTimeMillis()}.png"
            withContext(Dispatchers.IO) {
                context.tryExportImage(activity, bitmap, fileName)
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun captureToShareFile(
        context: Context,
        webView: WebView,
        title: String,
    ): File {
        val bitmap = captureFullBitmap(webView)
        return try {
            writeShareFile(context, bitmap, title)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun shareBitmap(context: Context, bitmap: Bitmap, title: String) {
        shareFile(context, writeShareFile(context, bitmap, title), "image/png")
    }

    suspend fun shareTextFile(
        context: Context,
        content: String,
        title: String,
        extension: String,
        mimeType: String,
    ) {
        val file = withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "shared_cards")
            check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
            val cutoff = System.currentTimeMillis() - IMAGE_RETENTION_MILLIS
            directory.listFiles()?.forEach { entry ->
                if (entry.isFile && entry.extension in setOf("png", "svg", "csv", "html") && entry.lastModified() < cutoff) {
                    entry.delete()
                }
            }
            val safeTitle = sanitizeFileTitle(title)
            val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifEmpty { "txt" }
            val out = File.createTempFile("card_${safeTitle}_", ".$safeExt", directory)
            var saved = false
            try {
                out.writeText(content, Charsets.UTF_8)
                saved = true
                out
            } finally {
                if (!saved) out.delete()
            }
        }
        shareFile(context, file, mimeType)
    }

    private suspend fun writeShareFile(context: Context, bitmap: Bitmap, title: String): File =
        withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "shared_cards")
            check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
            val cutoff = System.currentTimeMillis() - IMAGE_RETENTION_MILLIS
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.extension in setOf("png", "svg", "csv") && file.lastModified() < cutoff) {
                    file.delete()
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

    suspend fun sharePng(
        context: Context,
        webView: WebView,
        title: String,
    ) {
        shareFile(context, captureToShareFile(context, webView, title), "image/png")
    }

    private fun shareFile(context: Context, file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    private fun sanitizeFileTitle(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(32).ifEmpty { "card" }
}
