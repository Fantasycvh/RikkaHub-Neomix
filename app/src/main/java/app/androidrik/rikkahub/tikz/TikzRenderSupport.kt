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
private const val MAX_ERROR_DETAIL_CHARS = 2000
private const val MAX_ERROR_TOKEN_CHARS = 140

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

/** Pure JVM helper applying [TIKZ_DARK_COLOR_MATRIX_VALUES] to an RGB triple. */
internal fun transformRgbForDarkMode(r: Int, g: Int, b: Int): Triple<Int, Int, Int> {
    val m = TIKZ_DARK_COLOR_MATRIX_VALUES
    val outR = (m[0] * r + m[1] * g + m[2] * b + m[4]).roundToInt().coerceIn(0, 255)
    val outG = (m[5] * r + m[6] * g + m[7] * b + m[9]).roundToInt().coerceIn(0, 255)
    val outB = (m[10] * r + m[11] * g + m[12] * b + m[14]).roundToInt().coerceIn(0, 255)
    return Triple(outR, outG, outB)
}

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

enum class TikzErrorKind {
    UNDEFINED_CONTROL_SEQUENCE,
    MISSING_FILE,
    SYNTAX_OR_PARAMETER,
    TIMEOUT,
    SERVICE_IPC,
    GENERIC,
    UNKNOWN,
}

data class TikzCompileErrorInfo(
    val kind: TikzErrorKind,
    val token: String? = null,
    val rawDetail: String? = null,
)

private val UNDEFINED_MACRO_REGEX = Regex("""\\([A-Za-z@]+|.)""")
private val MISSING_FILE_REGEX = Regex("""File [`']([^'`]+)' not found""", RegexOption.IGNORE_CASE)
private val CANNOT_FIND_FILE_REGEX = Regex("""cannot find file\s+[`']?([^'`\s]+)[`']?""", RegexOption.IGNORE_CASE)
private val SYNTAX_ERROR_REGEX = Regex(
    """Illegal parameter number|Missing \} inserted|Missing \$ inserted|Runaway argument|Extra \}|Package .+ Error""",
    RegexOption.IGNORE_CASE,
)

private val FOREACH_HEADER_REGEX = Regex("""\\foreach\b[^{};]*?\bin\s*\{""")
private val LEAKED_ESCAPE_REGEX = Regex("""(?:^|[,/(\s])(\\[ \t,;:!])""")

/** Lightweight static scan for common illegal TikZ escapes when TeX omits or obscures the offending token. */
internal fun findLikelyInvalidTikzToken(sourceCode: String?): String? {
    val source = sourceCode?.takeIf { it.isNotBlank() } ?: return null
    val active = source.withoutTexComments()

    for (match in FOREACH_HEADER_REGEX.findAll(active)) {
        val openBrace = match.range.last
        var depth = 1
        var i = openBrace + 1
        while (i < active.length && depth > 0) {
            val ch = active[i]
            if (ch == '\\' && i + 1 < active.length) {
                if (depth == 1 && (active[i + 1] == ' ' || active[i + 1] == '\t' || active[i + 1] in charArrayOf(',', ';', ':', '!'))) {
                    val prev = if (i > openBrace + 1) active[i - 1] else '{'
                    if (prev == ',' || prev == '/' || prev == '{' || prev.isWhitespace()) {
                        return if (prev == ',' || prev == '/') "$prev${active.substring(i, i + 2)}" else active.substring(i, i + 2)
                    }
                }
                i += 2
                continue
            }
            when (ch) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
    }

    val coordEscape = LEAKED_ESCAPE_REGEX.findAll(active).firstOrNull { m ->
        val start = m.groups[1]?.range?.first ?: return@firstOrNull false
        val before = active.substring(0, start)
        val openParen = before.lastIndexOf('(')
        val closeParen = before.lastIndexOf(')')
        if (openParen <= closeParen) return@firstOrNull false
        val openBrace = before.lastIndexOf('{')
        val closeBrace = before.lastIndexOf('}')
        openBrace <= closeBrace && active.substring(openParen, start).none { it == ';' || it == '$' }
    }
    if (coordEscape != null) {
        return coordEscape.groups[1]?.value?.take(MAX_ERROR_TOKEN_CHARS)
    }

    var idx = 0
    while (idx < active.length - 1) {
        if (active[idx] == '\\') {
            val next = active[idx + 1]
            if (next == '\\') {
                idx += 2
                continue
            }
            if (next.code > 0x7F) {
                return active.substring(idx, idx + 2)
            }
        }
        idx++
    }
    return null
}

internal fun classifyTikzCompileError(rawError: String?, sourceCode: String? = null): TikzCompileErrorInfo {
    val trimmed = rawError?.trim().orEmpty()
    if (trimmed.isEmpty()) {
        return TikzCompileErrorInfo(kind = TikzErrorKind.UNKNOWN)
    }
    val detail = if (trimmed.length > MAX_ERROR_DETAIL_CHARS) {
        trimmed.take(MAX_ERROR_DETAIL_CHARS) + "…"
    } else {
        trimmed
    }
    val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }

    val undefIdx = lines.indexOfFirst { it.contains("Undefined control sequence", ignoreCase = true) }
    if (undefIdx >= 0) {
        val after = lines[undefIdx].substringAfter("Undefined control sequence", "")
        val parsedMacro = UNDEFINED_MACRO_REGEX.find(after)?.value
            ?: lines.getOrNull(undefIdx + 1)?.let { line ->
                // TeX puts the offending macro at the end of the `l.12 ...\foo` context line.
                UNDEFINED_MACRO_REGEX.findAll(line).lastOrNull()?.value
            }
        val suspectToken = if (parsedMacro == null || '@' in parsedMacro) {
            findLikelyInvalidTikzToken(sourceCode)
        } else {
            null
        }
        return TikzCompileErrorInfo(
            kind = TikzErrorKind.UNDEFINED_CONTROL_SEQUENCE,
            token = (suspectToken ?: parsedMacro)?.take(MAX_ERROR_TOKEN_CHARS),
            rawDetail = detail,
        )
    }

    val missingFile = MISSING_FILE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        ?: CANNOT_FIND_FILE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
    if (missingFile != null) {
        return TikzCompileErrorInfo(
            kind = TikzErrorKind.MISSING_FILE,
            token = missingFile.take(MAX_ERROR_TOKEN_CHARS),
            rawDetail = detail,
        )
    }

    if (trimmed.contains("timed out", ignoreCase = true) || trimmed.contains("timeout", ignoreCase = true)) {
        return TikzCompileErrorInfo(kind = TikzErrorKind.TIMEOUT, rawDetail = detail)
    }

    if (
        trimmed.contains("bindService", ignoreCase = true) ||
        trimmed.contains("service disconnected", ignoreCase = true) ||
        trimmed.contains("RemoteException", ignoreCase = true) ||
        Regex("""\bIPC\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
    ) {
        return TikzCompileErrorInfo(kind = TikzErrorKind.SERVICE_IPC, rawDetail = detail)
    }

    val syntaxLine = lines.firstOrNull { SYNTAX_ERROR_REGEX.containsMatchIn(it) }
    if (syntaxLine != null) {
        return TikzCompileErrorInfo(
            kind = TikzErrorKind.SYNTAX_OR_PARAMETER,
            token = syntaxLine.removePrefix("!").trim().take(MAX_ERROR_TOKEN_CHARS),
            rawDetail = detail,
        )
    }

    val firstErrorLine = lines.firstOrNull { it.startsWith("!") || it.contains("error:", ignoreCase = true) }
        ?: lines.firstOrNull()
    return TikzCompileErrorInfo(
        kind = TikzErrorKind.GENERIC,
        token = firstErrorLine?.removePrefix("!")?.trim()?.take(MAX_ERROR_TOKEN_CHARS),
        rawDetail = detail,
    )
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
