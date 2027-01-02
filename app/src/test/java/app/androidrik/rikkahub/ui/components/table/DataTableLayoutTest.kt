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
    fun sparseViewportBatchesKeepTheirActualIndexAcrossJumpsAndTrimming() {
        val cells = PaddedTableCells(4.dp)
        val cell: @Composable () -> Unit = {}
        cells.slot(1200, cell)
        cells.slot(1201, null)
        val distant = cells.batch(100, 1200, 2)
        cells.slot(0, cell)
        val first = cells.batch(0, 0, 1)
        assertSame(distant, cells.batch(100, 1200, 2))
        cells.trimBatches(100)
        assertSame(first, cells.batch(0, 0, 1))
        assertNotSame(distant, cells.batch(100, 1200, 2))
    }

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

    @Test
    fun `TableLayoutCache retains settled prefix measurements across appends and invalidates edits`() {
        val cache = TableLayoutCache()
        cache.configure(
            columnCount = 2,
            padHPx = 8,
            padVPx = 8,
            minWidthsPx = intArrayOf(80, 80),
            maxWidthsPx = intArrayOf(200, 200),
            viewportMaxWidth = 400,
            stretchToFillWidth = true,
            styleKey = "base",
        )
        val c0: @Composable () -> Unit = {}
        val c1: @Composable () -> Unit = {}
        val c2: @Composable () -> Unit = {}
        val rows1 = listOf(listOf(c0, c1), listOf(c0, c1))
        cache.syncRows(rows1.size, rows1)
        cache.recordCellMeasurement(0, 0, 120, 40)
        cache.recordCellMeasurement(0, 1, 90, 40)
        cache.recordMeasuredRowHeight(0, 40, singleLineRow = true)
        cache.setEstimatedRowHeight(1, 50)
        assertArrayEquals(intArrayOf(30, 70, 120), cache.ensureOffsets(2, headerHeight = 30))

        // Appending a new row preserves settled rows' measurements and updates offsets incrementally.
        val rows2 = rows1 + listOf(listOf(c2, c1))
        cache.syncRows(rows2.size, rows2)
        assertEquals(true, cache.isRowMeasured(0))
        assertEquals(120, cache.maxMeasuredWidthForColumn(0))
        cache.recordCellMeasurement(0, 0, 95, 40)
        assertEquals(95, cache.maxMeasuredWidthForColumn(0))
        assertEquals(false, cache.isRowMeasured(2))
        cache.recordMeasuredRowHeight(2, 60, singleLineRow = false)
        assertArrayEquals(intArrayOf(30, 70, 120, 180), cache.ensureOffsets(3, headerHeight = 30))

        // Replacing cell (0, 0) invalidates row 0 and recalculates column max width.
        val rows3 = listOf(listOf(c2, c1), rows1[1], rows2[2])
        cache.syncRows(rows3.size, rows3)
        assertEquals(false, cache.isRowMeasured(0))
        assertEquals(0, cache.maxMeasuredWidthForColumn(0))

        // Configuration change clears all measurements.
        val changed = cache.configure(
            columnCount = 2,
            padHPx = 16,
            padVPx = 16,
            minWidthsPx = intArrayOf(80, 80),
            maxWidthsPx = intArrayOf(200, 200),
            viewportMaxWidth = 400,
            stretchToFillWidth = true,
            styleKey = "base",
        )
        assertEquals(true, changed)
        assertEquals(false, cache.isRowMeasured(2))
    }

    @Test
    fun `selectActiveTableBatches keeps visible range and pinned selection batches active`() {
        val offsets = IntArray(49) { i -> 40 + i * 50 } // 48 rows -> 4 batches of 12
        val pins = List(4) { BatchPinnableContainer() }
        val pinHandle = pins[3].pin()
        val active = selectActiveTableBatches(
            offsets = offsets,
            rowCount = 48,
            batchRows = 12,
            visibleTopPx = 0,
            visibleBottomPx = 300,
            pins = pins,
        )
        assertArrayEquals(booleanArrayOf(true, false, false, true), active)
        pinHandle.release()
        val afterRelease = selectActiveTableBatches(
            offsets = offsets,
            rowCount = 48,
            batchRows = 12,
            visibleTopPx = 0,
            visibleBottomPx = 300,
            pins = pins,
        )
        assertArrayEquals(booleanArrayOf(true, false, false, false), afterRelease)
    }
}
