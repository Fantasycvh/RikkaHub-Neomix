package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.androidrik.rikkahub.data.model.MemoryRelation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Group whole edges, not nodes: a boundary must never silently discard a link. */
internal fun relationPages(
    relations: List<MemoryRelation>,
    available: Set<String>,
    matching: Set<String>,
): List<List<MemoryRelation>> {
    val pages = mutableListOf<List<MemoryRelation>>()
    val ids = mutableSetOf<String>()
    var page = mutableListOf<MemoryRelation>()
    for (edge in relations) {
        val (a, b) = edge.fromId to edge.toId
        if (a == b || a !in available || b !in available || (a !in matching && b !in matching)) continue
        val extra = (if (a in ids) 0 else 1) + (if (b in ids) 0 else 1)
        if (page.size >= 18 || ids.size + extra > 12) {
            pages.add(page)
            page = mutableListOf()
            ids.clear()
        }
        page.add(edge)
        ids.add(a)
        ids.add(b)
    }
    if (page.isNotEmpty()) pages.add(page)
    return pages
}

/** Work in dp so the forces, minimum hit radius and cooling threshold are density independent. */
internal class MemoryRelationLayout(
    private val width: Float,
    private val height: Float,
    val edges: List<MemoryRelation>,
    seed: Int,
) {
    val ids = edges.flatMap { listOf(it.fromId, it.toId) }.distinct()
    val links = edges.map { ids.indexOf(it.fromId) to ids.indexOf(it.toId) }
    val neighbors = ids.indices.map { i ->
        links.mapNotNull { (a, b) -> when (i) {
            a -> b
            b -> a
            else -> null
        } }.toSet()
    }
    private val center = Offset(width, height) * 0.5f
    private val k = sqrt(width * height / ids.size) * 0.95f
    val radius = (min(width, height) * 0.055f).coerceIn(4.6f, 17f)
    private val random = Random(seed)
    private val forces = Array(ids.size) { Offset.Zero }
    val start = List(ids.size) { i ->
        val angle = i * 2 * PI / ids.size + random.nextDouble() * 0.6
        val r = min(width, height) * (0.16f + random.nextFloat() * 0.26f)
        clamp(center + Offset(cos(angle).toFloat() * 1.35f, sin(angle).toFloat()) * r)
    }

    fun clamp(point: Offset): Offset {
        val pad = min(radius + 4f, min(width, height) / 2)
        return Offset(point.x.coerceIn(pad, width - pad), point.y.coerceIn(pad, height - pad))
    }

    fun hit(positions: List<Offset>, point: Offset): Int? = positions.indices
        .minByOrNull { (positions[it] - point).getDistanceSquared() }
        ?.takeIf { (positions[it] - point).getDistance() <= max(radius * 2.4f, 22f) }

    fun heat(relax: Boolean) = max(1.2f, k * if (relax) 0.035f else 0.12f)

    fun step(p: List<Offset>, temperature: Float): List<Offset> {
        forces.fill(Offset.Zero)
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            var delta = p[j] - p[i]
            if (delta.getDistance() < 0.01f) delta = Offset(0.01f, 0f)
            val force = delta * (k * k / delta.getDistanceSquared())
            forces[i] -= force
            forces[j] += force
        }
        for ((a, b) in links) {
            val delta = p[b] - p[a]
            val force = delta * (delta.getDistance() / k * 0.92f)
            forces[a] += force
            forces[b] -= force
        }
        return p.indices.map { i ->
            val move = forces[i] + (center - p[i]) * (0.013f * k / 56f)
            clamp(p[i] + move * min(1f, temperature / max(0.001f, move.getDistance())))
        }
    }

    fun placeLabels(points: List<Offset>, sizes: List<Offset>): Array<Offset?> {
        val boxes = points.map { Rect(it, radius + 2f) }.toMutableList()
        val result = arrayOfNulls<Offset>(ids.size)
        for (i in ids.indices.sortedBy { points[it].y }) {
            val p = points[i]
            val size = sizes[i]
            val gap = radius + 6f
            val candidates = listOf(
                Offset(gap, -size.y / 2),
                Offset(-gap - size.x, -size.y / 2),
                Offset(-size.x / 2, -gap - size.y),
                Offset(-size.x / 2, gap),
            )
            for (delta in candidates) {
                val box = Rect(p + delta, p + delta + size)
                if (box.left < 2 || box.right > width - 2 || box.top < 2 || box.bottom > height - 2) continue
                if (boxes.any { it.overlaps(box) }) continue
                boxes.add(box)
                result[i] = box.topLeft
                break
            }
        }
        return result
    }
}
