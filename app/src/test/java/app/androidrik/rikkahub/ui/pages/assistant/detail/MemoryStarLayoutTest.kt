package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class MemoryStarLayoutTest {
    private fun memory(id: String, kind: MemoryKind = MemoryKind.TOPIC) = AssistantMemory(id = id, kind = kind)

    @Test fun `new records deletion and display reordering never move surviving stars`() {
        val original = (0 until 50).map { memory("id-$it") }
        val first = reconcileMemoryStars(emptyMap(), original)
        val changed = original.drop(7).reversed() + memory("added-before-the-rest")
        val next = reconcileMemoryStars(first, changed)
        original.drop(7).forEach { assertEquals(first[it.id], next[it.id]) }
        assertEquals(changed.size, next.size)
        assertEquals(next.size, next.values.toSet().size)
    }

    @Test fun `changing one category moves only that record and rejects duplicate restored slots`() {
        val original = listOf(memory("a"), memory("b"), memory("c"))
        val first = reconcileMemoryStars(emptyMap(), original)
        val changed = reconcileMemoryStars(first, original.map { if (it.id == "b") it.copy(kind = MemoryKind.TASK) else it })
        assertEquals(first["a"], changed["a"])
        assertEquals(first["c"], changed["c"])
        assertEquals(MemoryKind.TASK, changed["b"]!!.kind)
        val repaired = reconcileMemoryStars(mapOf("a" to first.getValue("a"), "b" to first.getValue("a")), original)
        assertEquals(3, repaired.values.toSet().size)
    }

    @Test fun `two hundred records have distinct finite points with room around their category hub`() {
        val points = reconcileMemoryStars(emptyMap(), (0 until 200).map { memory("memory-$it") }).values.map(::memoryStarPosition)
        val hub = memoryStarHub(MemoryKind.TOPIC)
        assertEquals(200, points.toSet().size)
        assertTrue(points.all { it.x.isFinite() && it.y.isFinite() && hypot(it.x - hub.x, it.y - hub.y) > 200f })
        points.forEachIndexed { index, point -> points.drop(index + 1).forEach { other ->
            assertTrue(hypot(point.x - other.x, point.y - other.y) >= 95.9f)
        } }
        val camera = fitMemoryStars(points + hub, 360f, 380f)
        points.forEach { point ->
            val screen = camera.project(point, 360f, 380f)
            assertTrue(screen.x in 0f..360f && screen.y in 0f..380f)
        }
    }

    @Test fun `zoom keeps the gesture focus anchored while pan moves it by the drag amount`() {
        val camera = MemoryStarCamera(400f, -200f, 0.3f)
        val focus = MemoryStarPoint(110f, 170f)
        val anchor = camera.unproject(focus, 360f, 480f)
        val zoomed = camera.transform(focus, MemoryStarPoint(0f, 0f), 2f, 360f, 480f)
        val after = zoomed.project(anchor, 360f, 480f)
        assertEquals(focus.x, after.x, 0.001f)
        assertEquals(focus.y, after.y, 0.001f)
        val moved = camera.transform(focus, MemoryStarPoint(25f, -30f), 2f, 360f, 480f).project(anchor, 360f, 480f)
        assertEquals(focus.x + 25f, moved.x, 0.001f)
        assertEquals(focus.y - 30f, moved.y, 0.001f)
        assertEquals(camera, camera.transform(focus, MemoryStarPoint(0f, 0f), Float.NaN, 360f, 480f))
    }

    @Test fun `six hundred mixed memories keep distinct finite slots stable across filter and edits`() {
        val records = (0 until 600).map { index ->
            memory("scale-$index", MemoryKind.entries[index % 3])
        }
        val initial = reconcileMemoryStars(emptyMap(), records)
        assertEquals(600, initial.size)
        assertEquals(600, initial.values.toSet().size)
        val points = initial.values.map(::memoryStarPosition)
        assertEquals(600, points.toSet().size)
        assertTrue(points.all { it.x.isFinite() && it.y.isFinite() })

        // Filtering in UI uses the same full-store slots; deleting 50 and adding 25 preserves all surviving slots
        val mutated = records.filterIndexed { index, _ -> index % 12 != 0 } +
            (0 until 25).map { memory("scale-added-$it", MemoryKind.entries[it % 3]) }
        val after = reconcileMemoryStars(initial, mutated)
        records.filterIndexed { index, _ -> index % 12 != 0 }.forEach { surviving ->
            assertEquals(initial[surviving.id], after[surviving.id])
        }
        assertEquals(mutated.size, after.values.toSet().size)

        val fit = fitMemoryStars(points + MemoryKind.entries.map(::memoryStarHub), 360f, 640f)
        assertTrue(fit.zoom in 0.025f..4f)
        assertTrue(fit.x.isFinite() && fit.y.isFinite())
    }
}
