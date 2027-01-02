package app.androidrik.rikkahub.ui.components.table

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class DataTableLayoutTest {
    @Test
    fun visibleGridIncludesPartialRowsAndCoincidentGridLines() {
        val edges = intArrayOf(40, 90, 90, 150, 220, 230)
        for (top in -10..250 step 5) {
            for (height in listOf(1, 25, 70, 500)) {
                val expected = (0 until edges.lastIndex).filter { edges[it] <= top + height && edges[it + 1] >= top }
                assertEquals(expected, tableGridRows(edges, top, top + height).toList())
            }
        }
        assertEquals(emptyList<Int>(), tableGridRows(intArrayOf(40), 0, 500).toList())
    }

    @Test
    fun batchesRetainSettledSlotsAndReleaseReplacedCells() {
        val cells = PaddedTableCells(4.dp)
        val row: @Composable () -> Unit = {}
        val other: @Composable () -> Unit = {}
        repeat(6) { cells.slot(it, row) }
        val first = cells.batch(0, 0, 4)
        val tail = cells.batch(1, 4, 2)
        cells.slot(6, other)
        assertSame(first, cells.batch(0, 0, 4))
        assertNotSame(tail, cells.batch(1, 4, 3))
        cells.slot(2, other)
        assertNotSame(first, cells.batch(0, 0, 4))
        val extended = cells.batch(1, 4, 3)
        cells.trimBatches(1)
        assertNotSame(extended, cells.batch(1, 4, 3))
    }

    @Test
    fun stickyBackgroundUsesOnlyViewportForWideTables() {
        for (width in listOf(262031, 262612, 262248, 1000000)) {
            assertEquals(Constraints.fixed(1080, 84), stickyBackgroundConstraints(width, 1080, 84))
        }
        assertEquals(Constraints.fixed(500, 84), stickyBackgroundConstraints(500, 1080, 84))
        assertEquals(84, stickyBackgroundConstraints(262612, Constraints.Infinity, 84).maxHeight)
    }


    @Test
    fun `distributeColumnWidths clamps min and max widths`() {
        val result = distributeColumnWidths(
            naturalWidths = intArrayOf(30, 500, 120),
            minWidths = intArrayOf(60, 80, 100),
            maxWidths = intArrayOf(150, 200, 200),
            viewportMaxWidth = 300,
            stretchToFillWidth = true,
        )
        assertArrayEquals(intArrayOf(60, 200, 120), result)
    }

    @Test
    fun `distributeColumnWidths stretches narrow table proportionally to viewport`() {
        val result = distributeColumnWidths(
            naturalWidths = intArrayOf(100, 200),
            minWidths = intArrayOf(0, 0),
            maxWidths = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE),
            viewportMaxWidth = 600,
            stretchToFillWidth = true,
        )
        assertArrayEquals(intArrayOf(200, 400), result)
    }

    @Test
    fun `distributeColumnWidths handles unbounded viewport disabled stretch empty and zero natural widths`() {
        assertArrayEquals(
            intArrayOf(100, 200),
            distributeColumnWidths(
                naturalWidths = intArrayOf(100, 200),
                minWidths = intArrayOf(0, 0),
                maxWidths = intArrayOf(500, 500),
                viewportMaxWidth = Constraints.Infinity,
                stretchToFillWidth = true,
            ),
        )
        assertArrayEquals(
            intArrayOf(100, 200),
            distributeColumnWidths(
                naturalWidths = intArrayOf(100, 200),
                minWidths = intArrayOf(0, 0),
                maxWidths = intArrayOf(500, 500),
                viewportMaxWidth = 600,
                stretchToFillWidth = false,
            ),
        )
        assertArrayEquals(
            IntArray(0),
            distributeColumnWidths(
                naturalWidths = IntArray(0),
                minWidths = IntArray(0),
                maxWidths = IntArray(0),
                viewportMaxWidth = 600,
                stretchToFillWidth = true,
            ),
        )
        assertArrayEquals(
            intArrayOf(0, 0),
            distributeColumnWidths(
                naturalWidths = intArrayOf(0, 0),
                minWidths = intArrayOf(0, 0),
                maxWidths = intArrayOf(100, 100),
                viewportMaxWidth = 600,
                stretchToFillWidth = true,
            ),
        )
    }

    @Test
    fun `computeStickyHeaderOffset handles short tables, scrolling, and overscroll`() {
        assertEquals(0, computeStickyHeaderOffset(scrollOffsetPx = 50, tableHeightPx = 100, headerHeightPx = 0))
        assertEquals(0, computeStickyHeaderOffset(scrollOffsetPx = 50, tableHeightPx = 100, headerHeightPx = 100))
        assertEquals(0, computeStickyHeaderOffset(scrollOffsetPx = -20, tableHeightPx = 500, headerHeightPx = 80))
        assertEquals(180, computeStickyHeaderOffset(scrollOffsetPx = 180, tableHeightPx = 500, headerHeightPx = 80))
        assertEquals(420, computeStickyHeaderOffset(scrollOffsetPx = 600, tableHeightPx = 500, headerHeightPx = 80))
    }
}
