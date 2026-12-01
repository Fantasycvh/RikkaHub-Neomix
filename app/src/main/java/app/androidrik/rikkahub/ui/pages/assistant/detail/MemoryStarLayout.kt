package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import kotlin.math.max
import kotlin.math.min

internal data class MemoryStarPoint(val x: Float, val y: Float)
internal data class MemoryStarSlot(val kind: MemoryKind, val index: Int)

/** Filtering and business edits retain slots. New records fill holes without moving existing stars. */
internal fun reconcileMemoryStars(
    previous: Map<String, MemoryStarSlot>,
    memories: List<AssistantMemory>,
): Map<String, MemoryStarSlot> {
    val byId = memories.associateBy { it.id }
    val occupied = mutableSetOf<MemoryStarSlot>()
    val result = linkedMapOf<String, MemoryStarSlot>()
    previous.forEach { (id, slot) ->
        if (byId[id]?.kind == slot.kind && slot.index in 0..10_000 && occupied.add(slot)) result[id] = slot
    }
    memories.sortedBy { it.id }.forEach { memory ->
        if (memory.id !in result) {
            var index = 0
            while (MemoryStarSlot(memory.kind, index) in occupied) index++
            val slot = MemoryStarSlot(memory.kind, index)
            occupied.add(slot)
            result[memory.id] = slot
        }
    }
    return result
}

internal fun memoryStarHub(kind: MemoryKind): MemoryStarPoint = when (kind) {
    MemoryKind.PROFILE -> MemoryStarPoint(-780f, -460f)
    MemoryKind.TOPIC -> MemoryStarPoint(780f, -460f)
    MemoryKind.TASK -> MemoryStarPoint(0f, 900f)
}

/** Hexagonal rings reserve the three inner rings for the category label. */
internal fun memoryStarPosition(slot: MemoryStarSlot): MemoryStarPoint {
    var remaining = slot.index + 36
    var ring = 1
    while (remaining >= 6 * ring) { remaining -= 6 * ring; ring++ }
    var q = ring
    var r = 0
    val directions = arrayOf(0 to -1, -1 to 0, -1 to 1, 0 to 1, 1 to 0, 1 to -1)
    for ((dq, dr) in directions) {
        val steps = min(remaining, ring)
        q += dq * steps
        r += dr * steps
        remaining -= steps
        if (remaining == 0) break
    }
    val hub = memoryStarHub(slot.kind)
    return MemoryStarPoint(hub.x + (q + r * 0.5f) * 96f, hub.y + r * 0.8660254f * 96f)
}

/** Coordinates are world dp; the viewport is also expressed in dp to survive density changes. */
internal data class MemoryStarCamera(val x: Float, val y: Float, val zoom: Float) {
    fun project(point: MemoryStarPoint, width: Float, height: Float) =
        MemoryStarPoint(width / 2 + (point.x - x) * zoom, height / 2 + (point.y - y) * zoom)

    fun unproject(point: MemoryStarPoint, width: Float, height: Float) =
        MemoryStarPoint(x + (point.x - width / 2) / zoom, y + (point.y - height / 2) / zoom)

    fun transform(focus: MemoryStarPoint, pan: MemoryStarPoint, factor: Float, width: Float, height: Float): MemoryStarCamera {
        if (!factor.isFinite() || factor <= 0 || !pan.x.isFinite() || !pan.y.isFinite()) return this
        val nextZoom = (zoom * factor).coerceIn(0.025f, 4f)
        val anchor = unproject(focus, width, height)
        return MemoryStarCamera(anchor.x - (focus.x - width / 2 + pan.x) / nextZoom,
            anchor.y - (focus.y - height / 2 + pan.y) / nextZoom, nextZoom)
    }
}

internal fun fitMemoryStars(points: List<MemoryStarPoint>, width: Float, height: Float): MemoryStarCamera {
    if (points.isEmpty() || width <= 0 || height <= 0) return MemoryStarCamera(0f, 0f, 0.15f)
    val left = points.minOf { it.x } - 160f
    val right = points.maxOf { it.x } + 160f
    val top = points.minOf { it.y } - 160f
    val bottom = points.maxOf { it.y } + 160f
    val zoom = min(max(width - 48f, 1f) / (right - left), max(height - 48f, 1f) / (bottom - top))
        .coerceIn(0.025f, 4f)
    return MemoryStarCamera((left + right) / 2, (top + bottom) / 2, zoom)
}
