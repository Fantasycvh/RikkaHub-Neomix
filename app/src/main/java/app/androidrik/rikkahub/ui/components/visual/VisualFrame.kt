package app.androidrik.rikkahub.ui.components.visual

import android.graphics.Bitmap
import android.graphics.Rect
import android.webkit.WebView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as FloatRect
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.floor

internal data class VisualLabel(val title: String, val bounds: FloatRect, val id: String)
internal data class VisualEdge(val from: String, val to: String, val points: List<Offset>)
internal data class VisualFrame(
    val bitmap: Bitmap,
    val trim: Rect? = null,
    val labels: List<VisualLabel> = emptyList(),
    val edges: List<VisualEdge> = emptyList(),
)

internal fun transparentBounds(image: Bitmap): Rect? {
    if (!image.hasAlpha()) return null
    val w = image.width
    val h = image.height
    val row = IntArray(w)
    val bounds = Rect()
    for (y in 0 until h) {
        image.getPixels(row, 0, w, 0, y, w, 1)
        val first = row.indexOfFirst { it ushr 24 != 0 }
        if (first >= 0) bounds.union(first, y, row.indexOfLast { it ushr 24 != 0 } + 1, y + 1)
    }
    return bounds.takeUnless { it.isEmpty || it == Rect(0, 0, w, h) }
}

private fun JSONArray.normalizedRect(): FloatRect? {
    if (length() != 4) return null
    val v = List(4) { optDouble(it).toFloat() }
    if (v.any { it !in 0f..1f } || v[0] >= v[2] || v[1] >= v[3]) return null
    return FloatRect(v[0], v[1], v[2], v[3])
}

// A read-only projection. Treat every field from page JavaScript as untrusted, including dimensions.
private fun parseFrame(bitmap: Bitmap, raw: String?, trimAllowed: Boolean): VisualFrame {
    val plain = VisualFrame(bitmap)
    if (raw == null || raw.length > 256_000) return plain
    return runCatching {
        val data = JSONObject(raw)
        val box = data.optJSONArray("trim")?.normalizedRect()?.takeIf { trimAllowed }
        val crop = box?.let {
            Rect(floor(it.left * bitmap.width).toInt(), floor(it.top * bitmap.height).toInt(),
                ceil(it.right * bitmap.width).toInt(), ceil(it.bottom * bitmap.height).toInt())
        }
        val nodes = data.getJSONArray("labels")
        val labels = (0 until minOf(nodes.length(), 512)).mapNotNull { index ->
            val node = nodes.optJSONObject(index) ?: return@mapNotNull null
            val rect = node.optJSONArray("box")?.normalizedRect() ?: return@mapNotNull null
            VisualLabel(node.optString("text").take(180), rect, node.optString("id").take(128))
        }
        val paths = data.getJSONArray("edges")
        val edges = (0 until minOf(paths.length(), 1024)).mapNotNull { index ->
            val path = paths.optJSONArray(index) ?: return@mapNotNull null
            val points = path.optJSONArray(2)
            val line = if (points != null && points.length() == 26) List(13) { n ->
                Offset(points.optDouble(n * 2).toFloat(), points.optDouble(n * 2 + 1).toFloat())
            }.takeIf { list -> list.all { it.x in 0f..1f && it.y in 0f..1f } }.orEmpty() else emptyList()
            VisualEdge(path.optString(0).take(128), path.optString(1).take(128), line)
        }
        VisualFrame(bitmap, crop?.takeIf { uniformOutside(bitmap, it) }, labels, edges)
    }.getOrDefault(plain)
}

// DOM geometry can be stale or supplied by the page. Never remove visible detail
// outside the proposed crop, including ink overflowing the SVG text metrics.
private fun uniformOutside(image: Bitmap, area: Rect): Boolean {
    if (area.isEmpty || area == Rect(0, 0, image.width, image.height)) return false
    val row = IntArray(image.width)
    val background = image.getPixel(0, 0)
    for (y in 0 until image.height) {
        image.getPixels(row, 0, image.width, 0, y, image.width, 1)
        val inside = y >= area.top && y < area.bottom
        for (x in 0 until if (inside) area.left else image.width) if (row[x] != background) return false
        if (inside) for (x in area.right until image.width) if (row[x] != background) return false
    }
    return true
}

internal suspend fun captureVisualFrame(view: WebView, vector: Boolean): VisualFrame = withContext(Dispatchers.Main.immediate) {
    val script = withContext(Dispatchers.IO) {
        view.context.assets.open("html/svg-trim.js").bufferedReader().use { it.readText() }
    }
    check(view.isAttachedToWindow)
    val raw = withTimeoutOrNull(1000) {
        suspendCancellableCoroutine<String> { continuation ->
            view.evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value ?: "")
            }
        }
    }
    val bitmap = CardImageExporter.captureFullBitmap(view)
    withContext(Dispatchers.Default) { parseFrame(bitmap, raw, vector) }
}
