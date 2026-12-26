package app.androidrik.rikkahub.tikz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import com.caverock.androidsvg.SVG
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val TAG = "TikzRenderSupport"

internal const val MAX_SVG_DIMENSION = 20_000f
internal const val TIKZ_DARK_PAPER_ARGB = 0xFF1C1C1C.toInt()
private const val DARK_SCALE = 208f / 255f

/**
 * BT.709 hue-preserving dark-mode matrix: CSS `invert(1) hue-rotate(180deg)` mapped onto
 * `[#1C1C1C, #ECECEC]` (28..236) so pure white becomes soft dark paper and black becomes soft ink.
 */
internal val TIKZ_DARK_COLOR_MATRIX_VALUES: FloatArray = floatArrayOf(
    0.5748f * DARK_SCALE, -1.4304f * DARK_SCALE, -0.1444f * DARK_SCALE, 0f, 236f,
    -0.4252f * DARK_SCALE, -0.4304f * DARK_SCALE, -0.1444f * DARK_SCALE, 0f, 236f,
    -0.4252f * DARK_SCALE, -1.4304f * DARK_SCALE, 0.8556f * DARK_SCALE, 0f, 236f,
    0f, 0f, 0f, 1f, 0f,
)

internal fun createTikzDarkModePaint(): Paint = Paint().apply {
    colorFilter = ColorMatrixColorFilter(ColorMatrix(TIKZ_DARK_COLOR_MATRIX_VALUES))
}

internal fun createTikzDarkColorFilter(): ColorFilter =
    ColorFilter.colorMatrix(ComposeColorMatrix(TIKZ_DARK_COLOR_MATRIX_VALUES))

internal fun isValidSvgDimension(
    width: Float,
    height: Float,
    maxDimension: Float = MAX_SVG_DIMENSION,
): Boolean = width.isFinite() &&
    height.isFinite() &&
    width > 0f &&
    height > 0f &&
    width <= maxDimension &&
    height <= maxDimension

/** Parses SVG XML and rejects missing or extreme dimensions that could crash Compose layout. */
internal fun parseValidTikzSvg(svgText: String?): SVG? {
    if (svgText.isNullOrBlank()) return null
    val parsed = runCatching { SVG.getFromString(svgText) }
    parsed.onFailure { Log.w(TAG, "getFromString FAIL: ${it.message}", it) }
    val obj = parsed.getOrNull() ?: return null
    val w = obj.documentWidth
    val h = obj.documentHeight
    return if (!isValidSvgDimension(w, h)) {
        Log.w(TAG, "svg dimension abnormal, reject: w=$w h=$h")
        null
    } else {
        obj
    }
}

// Bound both the longest edge and total allocation. A dark export also allocates a saveLayer.
private const val MAX_BITMAP_EDGE = 8192
private const val MAX_BITMAP_PIXELS = 8_000_000

internal data class TikzBitmapSize(val width: Int, val height: Int, val scale: Float)

internal fun tikzBitmapSize(width: Float, height: Float, requestedScale: Float): TikzBitmapSize {
    require(width.isFinite() && width > 0 && height.isFinite() && height > 0)
    require(requestedScale.isFinite() && requestedScale > 0)
    val scale = minOf(
        requestedScale,
        MAX_BITMAP_EDGE / maxOf(width, height),
        sqrt(MAX_BITMAP_PIXELS / (width.toDouble() * height)).toFloat(),
    )
    val w = ceil(width * scale).toInt().coerceIn(1, MAX_BITMAP_EDGE)
    val h = ceil(height * scale).toInt().coerceIn(1, minOf(MAX_BITMAP_EDGE, MAX_BITMAP_PIXELS / w))
    return TikzBitmapSize(w, h, minOf(scale, w / width, h / height))
}

/** Renders an SVG into an ARGB_8888 bitmap with optional dark-mode layer adaptation. */
internal fun renderTikzSvgToBitmap(
    svg: SVG,
    scale: Float,
    darkAdapted: Boolean,
): Bitmap {
    val (w, h, renderScale) = tikzBitmapSize(svg.documentWidth, svg.documentHeight, scale)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (darkAdapted) {
        val layerId = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), createTikzDarkModePaint())
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.scale(renderScale, renderScale)
        svg.renderToCanvas(canvas)
        canvas.restore()
        canvas.restoreToCount(layerId)
    } else {
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.scale(renderScale, renderScale)
        svg.renderToCanvas(canvas)
        canvas.restore()
    }
    return bitmap
}

/** Bounds pan offset inside the scaled content extents; resets to origin at or below 1x zoom. */
internal fun clampZoomOffset(
    offsetX: Float,
    offsetY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    fittedContentWidth: Float,
    fittedContentHeight: Float,
    scale: Float,
): Pair<Float, Float> {
    if (
        scale <= 1f ||
        viewportWidth <= 0f ||
        viewportHeight <= 0f ||
        fittedContentWidth <= 0f ||
        fittedContentHeight <= 0f
    ) {
        return 0f to 0f
    }
    val maxX = ((fittedContentWidth * scale - viewportWidth) / 2f).coerceAtLeast(0f)
    val maxY = ((fittedContentHeight * scale - viewportHeight) / 2f).coerceAtLeast(0f)
    val clampedX = if (maxX == 0f) 0f else offsetX.coerceIn(-maxX, maxX)
    val clampedY = if (maxY == 0f) 0f else offsetY.coerceIn(-maxY, maxY)
    return clampedX to clampedY
}

/** Resolved presentation for one historical TikZ block after the native engine was retired. */
internal enum class TikzLegacyMode {
    /** Cache hit: render the stored SVG vector. */
    CACHED_SVG,

    /** No cached SVG: show the highlighted source card with a convert action. */
    SOURCE_CARD,
}

/**
 * Single decision point for historical TikZ blocks (T1, design §8.4).
 *
 * Never returns a KaTeX/`LatexBlock` path: an uncached TikZ environment would render as
 * red error text there, so it always degrades to the source card instead.
 *
 * [isUsableSvg] is injectable because AndroidSVG cannot parse XML in plain JVM unit tests.
 */
internal fun resolveTikzLegacyMode(
    cachedSvg: String?,
    isUsableSvg: (String?) -> Boolean = { parseValidTikzSvg(it) != null },
): TikzLegacyMode = if (isUsableSvg(cachedSvg)) TikzLegacyMode.CACHED_SVG else TikzLegacyMode.SOURCE_CARD
