package app.androidrik.rikkahub.ui.components.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.caverock.androidsvg.SVG
import java.security.MessageDigest
import kotlin.math.sqrt

/** One card that must be pre-rendered before the PNG export captures its first frame. */
internal data class CardSnapshotRequest(
    val key: String,
    val html: String,
    val sourceLanguage: String,
    val allowExternalResources: Boolean,
)

/**
 * Bitmap snapshots produced by the PNG-export preheat pass (T1, design §8.5).
 *
 * `BitmapComposer` captures the composition once, so a live WebView would still be blank at
 * capture time. `exportToImage` therefore renders every html-card offscreen first and parks the
 * bitmap here; [ChatCardBlock]'s export branch reads it and falls back to the summary placeholder
 * when a card timed out.
 */
internal object CardExportSnapshots {
    private val snapshots = mutableStateMapOf<String, ImageBitmap>()

    /** Stable content key shared by the preheat pass and the composition-time lookup. */
    fun key(html: String, sourceLanguage: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${sourceLanguage.lowercase()}\u0000$html".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun request(html: String, sourceLanguage: String, allowExternalResources: Boolean): CardSnapshotRequest =
        CardSnapshotRequest(
            key = key(html, sourceLanguage),
            html = html,
            sourceLanguage = sourceLanguage,
            allowExternalResources = allowExternalResources,
        )

    fun mermaidRequest(code: String): CardSnapshotRequest =
        request(html = code.trim(), sourceLanguage = MERMAID_LANGUAGE, allowExternalResources = false)

    const val MERMAID_LANGUAGE = "mermaid"

    fun get(key: String): ImageBitmap? = snapshots[key]

    fun put(key: String, bitmap: ImageBitmap) {
        snapshots[key] = bitmap
    }

    fun clear() {
        snapshots.clear()
    }

    internal fun snapshot(): Map<String, ImageBitmap> = snapshots.toMap()

    /** Light Material palette for offscreen rendering; keeps text/contrast readable on white paper. */
    fun defaultTheme(): CardThemeColors = CardThemeColors(
        dark = false,
        colors = mapOf(
            "--md-background" to "#FFFFFF",
            "--md-on-background" to "#1B1B1F",
            "--md-surface" to "#FFFFFF",
            "--md-surface-container-lowest" to "#FFFFFF",
            "--md-surface-container-low" to "#F7F7FA",
            "--md-surface-container" to "#F1F1F5",
            "--md-surface-container-high" to "#EBEBEF",
            "--md-surface-container-highest" to "#E5E5EA",
            "--md-on-surface" to "#1B1B1F",
            "--md-on-surface-variant" to "#46464F",
            "--md-primary" to "#4A5C92",
            "--md-on-primary" to "#FFFFFF",
            "--md-primary-container" to "#DBE1FF",
            "--md-on-primary-container" to "#001945",
            "--md-secondary" to "#585E71",
            "--md-on-secondary" to "#FFFFFF",
            "--md-secondary-container" to "#DCE2F9",
            "--md-on-secondary-container" to "#151B2C",
            "--md-tertiary" to "#725572",
            "--md-on-tertiary" to "#FFFFFF",
            "--md-tertiary-container" to "#FDD7FA",
            "--md-on-tertiary-container" to "#2A122B",
            "--md-outline" to "#777680",
            "--md-outline-variant" to "#C7C5D0",
            "--md-error" to "#BA1A1A",
            "--md-on-error" to "#FFFFFF",
            "--md-error-container" to "#FFDAD6",
            "--md-on-error-container" to "#410002",
        ),
    )
}

/**
 * Computes the intrinsic logical `(width, height)` for an SVG card, falling back to `viewBox`
 * when explicit width/height attributes are absent or non-positive.
 */
internal fun resolveSvgDocSize(
    docWidth: Float,
    docHeight: Float,
    viewBoxWidth: Float?,
    viewBoxHeight: Float?,
): Pair<Float, Float>? {
    val hasW = docWidth.isFinite() && docWidth > 0f
    val hasH = docHeight.isFinite() && docHeight > 0f
    val vbW = viewBoxWidth?.takeIf { it.isFinite() && it > 0f }
    val vbH = viewBoxHeight?.takeIf { it.isFinite() && it > 0f }
    val resolved = when {
        hasW && hasH -> docWidth to docHeight
        hasW && !hasH && vbW != null && vbH != null -> docWidth to (docWidth * (vbH / vbW))
        !hasW && hasH && vbW != null && vbH != null -> (docHeight * (vbW / vbH)) to docHeight
        vbW != null && vbH != null -> vbW to vbH
        else -> return null
    }
    val (w, h) = resolved
    if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f || w > 50_000f || h > 50_000f) {
        return null
    }
    return resolved
}

internal fun resolveSvgRenderSize(
    docWidth: Float,
    docHeight: Float,
    viewBoxWidth: Float?,
    viewBoxHeight: Float?,
    targetWidthPx: Int = 1080,
): Pair<Int, Int>? {
    val (docW, docH) = resolveSvgDocSize(docWidth, docHeight, viewBoxWidth, viewBoxHeight) ?: return null
    val scale = minOf(
        targetWidthPx.coerceAtLeast(1).toFloat() / docW,
        8192f / docW,
        8192f / docH,
        sqrt(8_000_000.0 / (docW.toDouble() * docH)).toFloat(),
    )
    if (!scale.isFinite() || scale <= 0f) return null
    val w = (docW * scale).toInt().coerceIn(1, 8192)
    val h = (docH * scale).toInt().coerceIn(1, 8192)
    return w to h
}

/**
 * Synchronously rasterizes an `<svg>` card onto white paper for offscreen `BitmapComposer` capture
 * (design §8.5). Returns null on invalid XML or extreme dimensions so callers fall back safely.
 */
internal fun renderSvgVectorBitmap(svgText: String, targetWidthPx: Int = 1080): ImageBitmap? {
    val svg = runCatching { SVG.getFromString(svgText.trim()) }.getOrNull() ?: return null
    val rawDocW = svg.documentWidth
    val rawDocH = svg.documentHeight
    val viewBox = runCatching { svg.documentViewBox }.getOrNull()
    val (docW, docH) = resolveSvgDocSize(
        docWidth = rawDocW,
        docHeight = rawDocH,
        viewBoxWidth = viewBox?.width(),
        viewBoxHeight = viewBox?.height(),
    ) ?: return null
    val (w, h) = resolveSvgRenderSize(
        docWidth = docW,
        docHeight = docH,
        viewBoxWidth = viewBox?.width(),
        viewBoxHeight = viewBox?.height(),
        targetWidthPx = targetWidthPx,
    ) ?: return null
    val scale = w.toFloat() / docW
    if (!rawDocW.isFinite() || rawDocW <= 0f) svg.setDocumentWidth(docW)
    if (!rawDocH.isFinite() || rawDocH <= 0f) svg.setDocumentHeight(docH)
    return runCatching {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.scale(scale, scale)
        svg.renderToCanvas(canvas)
        canvas.restore()
        bitmap.asImageBitmap()
    }.getOrNull()
}
