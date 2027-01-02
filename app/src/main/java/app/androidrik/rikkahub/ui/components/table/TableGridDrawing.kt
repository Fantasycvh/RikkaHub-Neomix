package app.androidrik.rikkahub.ui.components.table

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.unpackInt1
import androidx.compose.ui.util.unpackInt2

// Bound the number of RenderNodes on very large tables. Grouped subcomposition is useful
// even beyond that limit; layers are only for medium and long Markdown tables.
internal const val TABLE_BATCH_ROWS = 12
internal const val LONG_TABLE_ROWS = 32
internal const val MAX_CELL_LAYERS = 1024
internal const val MAX_WARM_TABLE_BATCHES = 20
internal const val TABLE_SLOT_REUSE_POOL = 8

// Record a strip at a time rather than invalidating the grid display list on every scroll pixel.
internal const val GRID_STRIP_PX = 512
internal const val WINDOW_OVERSCAN_PX = GRID_STRIP_PX * 2
internal const val UNSET_VIEWPORT_STRIPS = -1L

// Only the visible strip needs an opaque backing. The whole scroll extent may not
// fit the packed Compose Constraints representation, even for a one-row table.
internal fun stickyBackgroundConstraints(width: Int, viewport: Int, height: Int): Constraints {
    val visible = minOf(width, viewport)
    return Constraints.fitPrioritizingHeight(visible, visible, height, height)
}

// SubcomposeLayout compares the slot content by identity. A fresh padding lambda per measure
// would recompose every settled cell even when the Markdown row retained its callbacks.
internal class PaddedTableCells(private val padding: Dp) {
    private class Cell(val content: (@Composable () -> Unit)?, padding: Dp) {
        val padded: @Composable () -> Unit = {
            Box(Modifier.padding(padding)) { content?.invoke() }
        }
    }

    // The first requested slot may be an offscreen width representative near the end.
    // Leave gaps empty instead of allocating a composable wrapper for each skipped cell.
    private val cells = ArrayList<Cell?>()

    // Keep each group independent of the entire rows list. An append only replaces the tail slot.
    private class Batch(
        val contents: List<@Composable () -> Unit>,
        val pin: BatchPinnableContainer?,
    ) {
        val render: @Composable () -> Unit = if (pin != null) {
            {
                CompositionLocalProvider(LocalPinnableContainer provides pin) {
                    for (cell in contents) cell()
                }
            }
        } else {
            {
                for (cell in contents) cell()
            }
        }
    }

    private val batches = ArrayList<Batch?>()

    fun trimBatches(count: Int) {
        if (count < batches.size) batches.subList(count, batches.size).clear()
    }

    fun batch(
        index: Int,
        first: Int,
        count: Int,
        pin: BatchPinnableContainer? = null,
    ): @Composable () -> Unit {
        val old = batches.getOrNull(index)
        if (old != null && old.pin === pin && old.contents.size == count &&
            old.contents.indices.all { old.contents[it] === cells[first + it]?.padded }
        ) return old.render
        val next = Batch(List(count) { checkNotNull(cells[first + it]).padded }, pin)
        while (batches.size <= index) batches.add(null)
        batches[index] = next
        return next.render
    }

    fun trim(size: Int) {
        if (size < cells.size) cells.subList(size, cells.size).clear()
    }

    fun slot(index: Int, content: (@Composable () -> Unit)?): @Composable () -> Unit {
        while (cells.size <= index) cells.add(null)
        val old = cells[index]
        if (old != null && old.content === content) return old.padded
        val cell = Cell(content, padding)
        cells[index] = cell
        return cell.padded
    }
}

internal fun tableGridRows(offsets: IntArray, top: Int, bottom: Int): IntRange {
    // offsets includes the end of the final row. Include both boundary strokes, including
    // coincident boundaries of zero-height rows.
    fun bound(value: Int, upper: Boolean): Int {
        var lo = 0
        var hi = offsets.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (offsets[mid] < value || (upper && offsets[mid] == value)) lo = mid + 1 else hi = mid
        }
        return lo
    }
    return (bound(top, false) - 1).coerceAtLeast(0) until minOf(offsets.lastIndex, bound(bottom, true))
}

internal class TableGridMetrics {
    var rowOffsets = IntArray(0)
    var colWidths: IntArray = IntArray(0)
    var headerHeight: Int = 0
    var rowHeights: IntArray = IntArray(0)
    var tableWidth: Int = 0
    var tableHeight: Int = 0
    var windowed: Boolean = false
}

/**
 * 计算表格最终列宽：先夹紧到 `[minWidths, maxWidths]`，内容窄于视口时按比例拉伸铺满。
 */
internal fun distributeColumnWidths(
    naturalWidths: IntArray,
    minWidths: IntArray,
    maxWidths: IntArray,
    viewportMaxWidth: Int,
    stretchToFillWidth: Boolean,
): IntArray {
    val count = naturalWidths.size
    if (count == 0) return IntArray(0)
    val result = IntArray(count) { c ->
        val minW = minWidths.getOrElse(c) { 0 }.coerceAtLeast(0)
        val maxW = maxWidths.getOrElse(c) { Int.MAX_VALUE }.coerceAtLeast(minW)
        naturalWidths[c].coerceIn(minW, maxW)
    }
    val naturalTotal = result.sum()
    if (stretchToFillWidth &&
        viewportMaxWidth != Constraints.Infinity &&
        viewportMaxWidth > naturalTotal &&
        naturalTotal > 0
    ) {
        val extra = viewportMaxWidth - naturalTotal
        var distributed = 0
        for (c in 0 until count) {
            val add = if (c == count - 1) {
                extra - distributed
            } else {
                (extra.toLong() * result[c] / naturalTotal).toInt()
            }
            result[c] += add
            distributed += add
        }
    }
    return result
}

/**
 * Computes the vertical offset that keeps the table header pinned to the top edge of the viewport
 * while scrolling vertically through a tall table.
 */
internal fun computeStickyHeaderOffset(
    scrollOffsetPx: Int,
    tableHeightPx: Int,
    headerHeightPx: Int,
): Int {
    if (headerHeightPx <= 0 || tableHeightPx <= headerHeightPx) return 0
    return scrollOffsetPx.coerceIn(0, tableHeightPx - headerHeightPx)
}

internal fun DrawScope.drawTableGrid(
    gridMetrics: TableGridMetrics,
    vScroll: ScrollState?,
    scrollStrip: State<Int>,
    viewportStrips: LongState,
    screenFallbackPx: Int,
    headerBackground: Color,
    zebraStriping: Boolean,
    surfaceContainer: Color,
    cellBorder: BorderStroke?,
    drawCellBackground: (DrawScope.(row: Int, column: Int, topLeft: Offset, size: Size) -> Unit)?,
) {
    val colWidths = gridMetrics.colWidths
    val headerHeight = gridMetrics.headerHeight
    val rowHeights = gridMetrics.rowHeights
    val tableWidth = gridMetrics.tableWidth
    val tableHeight = gridMetrics.tableHeight
    if (colWidths.isEmpty() || tableWidth <= 0 || tableHeight <= 0) return

    val offsets = gridMetrics.rowOffsets
    val visible = if (vScroll != null && offsets.isNotEmpty() && vScroll.viewportSize > 0) {
        val top = scrollStrip.value * GRID_STRIP_PX
        val bleed = (cellBorder?.width?.roundToPx() ?: 0).coerceAtLeast(1)
        tableGridRows(offsets, top - bleed, top + GRID_STRIP_PX + vScroll.viewportSize + bleed)
    } else if (gridMetrics.windowed && offsets.isNotEmpty()) {
        // Read viewportStrips inside DrawScope so outer-scroll strip changes invalidate grid
        // redraws even when the SubcomposeLayout's IntSize remains unchanged.
        val packed = viewportStrips.longValue
        val visTop = if (packed == UNSET_VIEWPORT_STRIPS) {
            0
        } else {
            (unpackInt1(packed) * GRID_STRIP_PX - WINDOW_OVERSCAN_PX).coerceAtLeast(0)
        }
        val visBottom = if (packed == UNSET_VIEWPORT_STRIPS) {
            screenFallbackPx + WINDOW_OVERSCAN_PX
        } else {
            unpackInt2(packed) * GRID_STRIP_PX + WINDOW_OVERSCAN_PX
        }
        val bleed = (cellBorder?.width?.roundToPx() ?: 0).coerceAtLeast(1)
        tableGridRows(offsets, visTop - bleed, visBottom + bleed)
    } else {
        rowHeights.indices
    }
    val firstY = if (visible.isEmpty() || offsets.isEmpty()) headerHeight else offsets[visible.first]

    if (headerHeight > 0 && headerBackground != Color.Transparent) {
        drawRect(
            color = headerBackground,
            topLeft = Offset.Zero,
            size = Size(tableWidth.toFloat(), headerHeight.toFloat()),
        )
    }

    if (zebraStriping && surfaceContainer != Color.Transparent) {
        var y = firstY.toFloat()
        for (r in visible) {
            val rh = rowHeights[r].toFloat()
            if (r % 2 == 1 && rh > 0f) {
                drawRect(
                    color = surfaceContainer,
                    topLeft = Offset(0f, y),
                    size = Size(tableWidth.toFloat(), rh),
                )
            }
            y += rh
        }
    }

    if (drawCellBackground != null) {
        var y = firstY.toFloat()
        for (r in visible) {
            val rh = rowHeights[r].toFloat()
            if (rh > 0f) {
                var x = 0f
                for (c in colWidths.indices) {
                    val cw = colWidths[c].toFloat()
                    if (cw > 0f) {
                        val drawX = if (layoutDirection == LayoutDirection.Rtl) {
                            tableWidth.toFloat() - x - cw
                        } else {
                            x
                        }
                        drawCellBackground(r, c, Offset(drawX, y), Size(cw, rh))
                    }
                    x += cw
                }
            }
            y += rh
        }
    }

    if (cellBorder != null) {
        val stroke = cellBorder.width.toPx().coerceAtLeast(1f)
        val half = stroke / 2f
        val maxW = tableWidth.toFloat()
        val maxH = tableHeight.toFloat()

        var x = 0f
        for (c in 0..colWidths.size) {
            val clampedX = when (c) {
                0 -> half
                colWidths.size -> (maxW - half).coerceAtLeast(half)
                else -> x
            }
            drawLine(
                brush = cellBorder.brush,
                start = Offset(clampedX, 0f),
                end = Offset(clampedX, maxH),
                strokeWidth = stroke,
            )
            if (c < colWidths.size) x += colWidths[c]
        }

        drawLine(
            brush = cellBorder.brush,
            start = Offset(0f, half),
            end = Offset(maxW, half),
            strokeWidth = stroke,
        )
        var y = headerHeight.toFloat()
        if (headerHeight > 0) {
            drawLine(
                brush = cellBorder.brush,
                start = Offset(0f, y),
                end = Offset(maxW, y),
                strokeWidth = stroke,
            )
        }
        y = firstY.toFloat()
        for (r in visible) {
            y += rowHeights[r]
            val clampedY = if (r == rowHeights.lastIndex) (maxH - half).coerceAtLeast(half) else y
            drawLine(
                brush = cellBorder.brush,
                start = Offset(0f, clampedY),
                end = Offset(maxW, clampedY),
                strokeWidth = stroke,
            )
        }
    }
}

internal fun DrawScope.drawStickyHeaderBackground(
    headerBackground: Color,
    cellBorder: BorderStroke?,
    colWidths: IntArray,
    hScrollValue: Int,
) {
    if (headerBackground != Color.Transparent) {
        drawRect(
            color = headerBackground,
            topLeft = Offset.Zero,
            size = Size(size.width, size.height),
        )
    }
    if (cellBorder != null) {
        val stroke = cellBorder.width.toPx().coerceAtLeast(1f)
        val half = stroke / 2f
        // Column positions are measured from the logical start of the table.
        var lineX = -hScrollValue.toFloat()
        for (c in 0..colWidths.size) {
            val clampedX = when (c) {
                0 -> lineX + half
                colWidths.size -> lineX - half
                else -> lineX
            }
            if (clampedX > size.width) break
            if (clampedX >= 0f) {
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - clampedX else clampedX
                drawLine(
                    brush = cellBorder.brush,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = stroke,
                )
            }
            if (c < colWidths.size) lineX += colWidths[c]
        }
        drawLine(
            brush = cellBorder.brush,
            start = Offset(0f, half),
            end = Offset(size.width, half),
            strokeWidth = stroke,
        )
        drawLine(
            brush = cellBorder.brush,
            start = Offset(0f, (size.height - half).coerceAtLeast(half)),
            end = Offset(size.width, (size.height - half).coerceAtLeast(half)),
            strokeWidth = stroke,
        )
    }
}
