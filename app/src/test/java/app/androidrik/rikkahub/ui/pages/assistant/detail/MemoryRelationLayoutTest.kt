package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.ui.geometry.Offset
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRelationLayoutTest {
    private fun link(a: Int, b: Int) = MemoryRelation("$a", "$b", MemoryRelationType.DEPENDS_ON)

    @Test
    fun pagesDoNotLoseEdgesOrExceedPreviewBudget() {
        val edges = (1..36).map { link(it, it + 1) } + (1..6).flatMap { a ->
            (1..6).filter { it != a }.map { b -> link(a, b) }
        }
        val ids = (1..37).map { it.toString() }.toSet()
        val pages = relationPages(edges, ids, ids)
        assertEquals(edges, pages.flatten())
        for (page in pages) {
            assertTrue(page.size in 1..18)
            assertTrue(page.flatMap { listOf(it.fromId, it.toId) }.distinct().size <= 12)
        }
    }

    @Test
    fun filteringRetainsNeighborsButNeverMissingOrSelfEndpoints() {
        val edges = listOf(link(1, 2), link(2, 3), link(2, 4), link(2, 2), link(3, 1))
        val result = relationPages(edges, setOf("1", "2", "3"), setOf("2"))
        assertEquals(listOf(link(1, 2), link(2, 3)), result.single())
    }

    @Test
    fun coincidentNodesSeparateWithoutCrossingTheViewport() {
        val graph = MemoryRelationLayout(320f, 120f, listOf(link(1, 2), link(2, 3)), seed = 0)
        var points = graph.ids.map { Offset(80f, 60f) }
        var heat = graph.heat(relax = true)
        repeat(80) {
            points = graph.step(points, heat)
            heat *= 0.965f
        }
        assertEquals(3, points.distinct().size)
        assertTrue(points.all { it.x in 0f..320f && it.y in 0f..120f })
        assertEquals(setOf(0, 2), graph.neighbors[1])
        assertEquals(1, graph.hit(points, points[1]))
    }
}
