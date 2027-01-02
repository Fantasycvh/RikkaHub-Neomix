package app.androidrik.rikkahub.ui.components.table

import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.util.packInts
import kotlin.math.max

/**
 * Oracle of exact heights already measured in the active viewport, allowing unmeasured offscreen
 * rows with repeated cell text or uniform single-line layout to reuse pixel-exact heights.
 */
interface TableMeasuredHeightOracle {
    val measuredSingleLineRowHeightPx: Int
    fun measuredCellHeight(column: Int, columnWidthPx: Int, cellKey: Any): Int
}

/**
 * Optional natural column-width and row-height hint supplied by structured tables (such as
 * Markdown tables) so [DataTable] can resolve full-table column widths on the first frame
 * without subcomposing every offscreen row.
 */
interface TableColumnWidthHint {
    /** True when any cell requires unconditional composition (e.g., footnote BringIntoViewRequester). */
    val requiresFullComposition: Boolean

    /**
     * Offscreen candidate row indices for [column] whose natural width could exceed
     * [currentNaturalWidthPx]. Returns an empty array once [currentNaturalWidthPx] reaches [maxWidthPx].
     */
    fun candidateRowsForColumn(
        column: Int,
        currentNaturalWidthPx: Int,
        maxWidthPx: Int,
        horizontalPaddingPx: Int,
    ): IntArray

    /** Optional deduplication key for cell `(row, column)` used to reuse exact measured heights. */
    fun cellHeightKey(row: Int, column: Int): Any?

    /** True when `(row, column)` is known to fit on a single line at [innerColumnWidthPx]. */
    fun isKnownSingleLineCell(row: Int, column: Int, innerColumnWidthPx: Int): Boolean

    /** Estimates total height (including vertical padding) for an unmeasured offscreen [row]. */
    fun estimateRowHeight(
        row: Int,
        colWidthsPx: IntArray,
        horizontalPaddingPx: Int,
        verticalPaddingPx: Int,
        fallbackSingleLineHeightPx: Int,
        lineHeightPx: Int,
        oracle: TableMeasuredHeightOracle,
    ): Int
}

/**
 * Per-batch [PinnableContainer] so an active text selection inside a windowed table keeps its
 * endpoint batches subcomposed while the user drags across offscreen rows.
 */
internal class BatchPinnableContainer : PinnableContainer {
    private var pinCount = 0
    val isPinned: Boolean get() = pinCount > 0

    override fun pin(): PinnableContainer.PinnedHandle {
        pinCount++
        return object : PinnableContainer.PinnedHandle {
            private var released = false
            override fun release() {
                if (!released) {
                    released = true
                    pinCount = (pinCount - 1).coerceAtLeast(0)
                }
            }
        }
    }
}

private const val MAX_ORACLE_ENTRIES_PER_COLUMN = 256

/**
 * Incremental cell-width and row-height measurement cache for [DataTable].
 * Retains exact measurements across streaming row appends and scroll passes, and computes
 * prefix row offsets incrementally from the first dirty row onward.
 */
internal class TableLayoutCache : TableMeasuredHeightOracle {
    private var columnCount: Int = 0
    private var padHPx: Int = -1
    private var padVPx: Int = -1
    private var viewportMaxWidth: Int = -1
    private var stretchToFillWidth: Boolean = false
    private var styleKey: Any? = null
    private var minWidthsPx: IntArray = IntArray(0)
    private var maxWidthsPx: IntArray = IntArray(0)

    private var trackedRowCount: Int = 0
    private val slotRefs = ArrayList<(@Composable () -> Unit)?>()
    private var rowMeasured = BooleanArray(0)
    private var rowHeightsBuf = IntArray(0)
    private var cellMeasured = BooleanArray(0)
    private var cellWidths = IntArray(0)
    private var cellHeights = IntArray(0)
    private var columnMaxMeasuredWidth = IntArray(0)
    private var columnMaxDirty = BooleanArray(0)

    private var offsetsBuf = IntArray(0)
    private var validOffsetPrefix = 0
    private var cachedHeaderHeight = -1

    private val heightOracle = HashMap<Long, HashMap<Any, Int>>()
    override var measuredSingleLineRowHeightPx: Int = 0
        private set

    fun configure(
        columnCount: Int,
        padHPx: Int,
        padVPx: Int,
        minWidthsPx: IntArray,
        maxWidthsPx: IntArray,
        viewportMaxWidth: Int,
        stretchToFillWidth: Boolean,
        styleKey: Any?,
    ): Boolean {
        val same = this.columnCount == columnCount &&
            this.padHPx == padHPx &&
            this.padVPx == padVPx &&
            this.viewportMaxWidth == viewportMaxWidth &&
            this.stretchToFillWidth == stretchToFillWidth &&
            this.styleKey == styleKey &&
            this.minWidthsPx.contentEquals(minWidthsPx) &&
            this.maxWidthsPx.contentEquals(maxWidthsPx)
        if (same) return false

        this.columnCount = columnCount
        this.padHPx = padHPx
        this.padVPx = padVPx
        this.minWidthsPx = minWidthsPx.copyOf()
        this.maxWidthsPx = maxWidthsPx.copyOf()
        this.viewportMaxWidth = viewportMaxWidth
        this.stretchToFillWidth = stretchToFillWidth
        this.styleKey = styleKey
        clearMeasurements()
        return true
    }

    fun clearMeasurements() {
        trackedRowCount = 0
        slotRefs.clear()
        rowMeasured.fill(false)
        rowHeightsBuf.fill(0)
        cellMeasured.fill(false)
        cellWidths.fill(0)
        cellHeights.fill(0)
        columnMaxMeasuredWidth = IntArray(columnCount)
        columnMaxDirty = BooleanArray(columnCount)
        offsetsBuf = IntArray(0)
        validOffsetPrefix = 0
        cachedHeaderHeight = -1
        heightOracle.clear()
        measuredSingleLineRowHeightPx = 0
    }

    /**
     * Synchronizes row/cell slot identities. Settled prefix rows with unchanged lambda references
     * retain both their measured heights and natural widths in O(1) per cell without recomposing.
     */
    fun syncRows(rowCount: Int, rows: List<List<@Composable () -> Unit>>) {
        val cols = columnCount
        if (cols <= 0 || rowCount <= 0) {
            if (trackedRowCount > 0) clearMeasurements()
            return
        }
        ensureCapacity(rowCount, cols)
        val totalCells = rowCount * cols
        if (slotRefs.size > totalCells) {
            slotRefs.subList(totalCells, slotRefs.size).clear()
        }
        while (slotRefs.size < totalCells) slotRefs.add(null)

        if (rowCount < trackedRowCount) {
            for (r in rowCount until trackedRowCount) {
                if (rowMeasured[r]) {
                    rowMeasured[r] = false
                    rowHeightsBuf[r] = 0
                }
                val base = r * cols
                for (c in 0 until cols) {
                    if (cellMeasured[base + c]) {
                        cellMeasured[base + c] = false
                        cellWidths[base + c] = 0
                        cellHeights[base + c] = 0
                        columnMaxDirty[c] = true
                    }
                }
            }
            validOffsetPrefix = minOf(validOffsetPrefix, rowCount)
        }

        for (r in 0 until rowCount) {
            val row = rows[r]
            val base = r * cols
            var changed = r >= trackedRowCount
            for (c in 0 until cols) {
                val content = row.getOrNull(c)
                if (slotRefs[base + c] !== content) {
                    slotRefs[base + c] = content
                    if (cellMeasured[base + c]) {
                        cellMeasured[base + c] = false
                        cellWidths[base + c] = 0
                        cellHeights[base + c] = 0
                        columnMaxDirty[c] = true
                    }
                    changed = true
                }
            }
            if (changed) {
                rowMeasured[r] = false
                rowHeightsBuf[r] = 0
                validOffsetPrefix = minOf(validOffsetPrefix, r)
            }
        }
        trackedRowCount = rowCount
    }

    fun isRowMeasured(row: Int): Boolean = row < rowMeasured.size && rowMeasured[row]

    fun rowHeight(row: Int): Int = if (row < rowHeightsBuf.size) rowHeightsBuf[row] else 0

    fun isCellMeasured(row: Int, column: Int): Boolean {
        val idx = row * columnCount + column
        return idx < cellMeasured.size && cellMeasured[idx]
    }

    fun cachedCellWidth(row: Int, column: Int): Int = cellWidths[row * columnCount + column]

    fun cachedCellHeight(row: Int, column: Int): Int = cellHeights[row * columnCount + column]

    fun maxMeasuredWidthForColumn(column: Int): Int {
        if (column >= columnCount) return 0
        if (columnMaxDirty[column]) {
            var best = 0
            val cols = columnCount
            for (r in 0 until trackedRowCount) {
                val idx = r * cols + column
                if (cellMeasured[idx]) best = max(best, cellWidths[idx])
            }
            columnMaxMeasuredWidth[column] = best
            columnMaxDirty[column] = false
        }
        return columnMaxMeasuredWidth[column]
    }

    fun recordCellMeasurement(row: Int, column: Int, width: Int, height: Int) {
        if (column !in 0 until columnCount || row < 0) return
        ensureCapacity(row + 1, columnCount)
        val idx = row * columnCount + column
        if (cellMeasured[idx] && cellWidths[idx] == columnMaxMeasuredWidth[column] && width < cellWidths[idx]) {
            columnMaxDirty[column] = true
        }
        cellMeasured[idx] = true
        cellWidths[idx] = width
        cellHeights[idx] = height
        if (width > columnMaxMeasuredWidth[column]) {
            columnMaxMeasuredWidth[column] = width
        }
    }

    fun recordCellHeightOracle(column: Int, columnWidthPx: Int, cellKey: Any?, heightPx: Int) {
        if (cellKey == null || columnWidthPx <= 0 || heightPx <= 0) return
        val bucketKey = packInts(column, columnWidthPx)
        val bucket = heightOracle.getOrPut(bucketKey) { HashMap() }
        if (bucket.size < MAX_ORACLE_ENTRIES_PER_COLUMN || cellKey in bucket) {
            bucket[cellKey] = heightPx
        }
    }

    override fun measuredCellHeight(column: Int, columnWidthPx: Int, cellKey: Any): Int {
        val bucket = heightOracle[packInts(column, columnWidthPx)] ?: return 0
        return bucket[cellKey] ?: 0
    }

    fun recordMeasuredRowHeight(row: Int, height: Int, singleLineRow: Boolean) {
        if (row < 0) return
        ensureCapacity(row + 1, columnCount)
        rowMeasured[row] = true
        if (rowHeightsBuf[row] != height) {
            rowHeightsBuf[row] = height
            validOffsetPrefix = minOf(validOffsetPrefix, row)
        }
        if (singleLineRow && height > 0 &&
            (measuredSingleLineRowHeightPx == 0 || height < measuredSingleLineRowHeightPx)
        ) {
            measuredSingleLineRowHeightPx = height
        }
    }

    fun setEstimatedRowHeight(row: Int, height: Int) {
        if (row < 0) return
        ensureCapacity(row + 1, columnCount)
        if (rowMeasured[row]) return
        if (rowHeightsBuf[row] != height) {
            rowHeightsBuf[row] = height
            validOffsetPrefix = minOf(validOffsetPrefix, row)
        }
    }

    fun ensureOffsets(rowCount: Int, headerHeight: Int): IntArray {
        val needed = rowCount + 1
        if (offsetsBuf.size != needed) {
            val next = IntArray(needed)
            val copyUpTo = if (cachedHeaderHeight == headerHeight) {
                minOf(validOffsetPrefix, minOf(offsetsBuf.lastIndex, rowCount)).coerceAtLeast(0)
            } else {
                0
            }
            if (copyUpTo > 0) {
                offsetsBuf.copyInto(next, 0, 0, copyUpTo + 1)
            }
            offsetsBuf = next
            validOffsetPrefix = copyUpTo
        }
        if (cachedHeaderHeight != headerHeight) {
            cachedHeaderHeight = headerHeight
            validOffsetPrefix = 0
        }
        if (validOffsetPrefix == 0) {
            offsetsBuf[0] = headerHeight
        }
        for (r in validOffsetPrefix until rowCount) {
            offsetsBuf[r + 1] = offsetsBuf[r] + rowHeightsBuf[r]
        }
        validOffsetPrefix = rowCount
        return offsetsBuf
    }

    fun rowHeightsSnapshot(rowCount: Int): IntArray = rowHeightsBuf.copyOf(rowCount)

    private fun ensureCapacity(rowCount: Int, cols: Int) {
        if (rowMeasured.size < rowCount) {
            val newRows = max(rowCount, rowMeasured.size * 2)
            rowMeasured = rowMeasured.copyOf(newRows)
            rowHeightsBuf = rowHeightsBuf.copyOf(newRows)
        }
        val neededCells = rowCount * cols
        if (cellMeasured.size < neededCells) {
            val newCells = max(neededCells, cellMeasured.size * 2)
            cellMeasured = cellMeasured.copyOf(newCells)
            cellWidths = cellWidths.copyOf(newCells)
            cellHeights = cellHeights.copyOf(newCells)
        }
        if (columnMaxMeasuredWidth.size != cols) {
            columnMaxMeasuredWidth = IntArray(cols)
            columnMaxDirty = BooleanArray(cols)
        }
    }
}

/**
 * Selects the body batches intersecting `[visibleTopPx, visibleBottomPx]` plus any pinned batches.
 */
internal fun selectActiveTableBatches(
    offsets: IntArray,
    rowCount: Int,
    batchRows: Int,
    visibleTopPx: Int,
    visibleBottomPx: Int,
    pins: List<BatchPinnableContainer>,
): BooleanArray {
    val batchCount = (rowCount + batchRows - 1) / batchRows
    val active = BooleanArray(batchCount)
    if (batchCount == 0) return active
    val visible = if (offsets.size == rowCount + 1) {
        tableGridRows(offsets, visibleTopPx, visibleBottomPx)
    } else {
        0 until minOf(rowCount, batchRows)
    }
    if (!visible.isEmpty()) {
        val firstBatch = (visible.first / batchRows).coerceIn(0, batchCount - 1)
        val lastBatch = (visible.last / batchRows).coerceIn(firstBatch, batchCount - 1)
        for (b in firstBatch..lastBatch) active[b] = true
    } else {
        active[0] = true
    }
    for (b in 0 until minOf(batchCount, pins.size)) {
        if (pins[b].isPinned) active[b] = true
    }
    return active
}
