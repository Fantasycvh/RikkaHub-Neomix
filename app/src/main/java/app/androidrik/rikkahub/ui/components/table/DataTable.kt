@file:Suppress("unused")

package app.androidrik.rikkahub.ui.components.table

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlin.math.max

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

    private val cells = ArrayList<Cell>()

    // Keep each group independent of the entire rows list. An append only replaces the tail slot.
    private class Batch(val contents: List<@Composable () -> Unit>) {
        val render: @Composable () -> Unit = {
            for (cell in contents) cell()
        }
    }

    private val batches = ArrayList<Batch>()

    fun trimBatches(count: Int) {
        if (count < batches.size) batches.subList(count, batches.size).clear()
    }

    fun batch(index: Int, first: Int, count: Int): @Composable () -> Unit {
        val old = batches.getOrNull(index)
        if (old != null && old.contents.size == count &&
            old.contents.indices.all { old.contents[it] === cells[first + it].padded }
        ) return old.render
        val next = Batch(List(count) { cells[first + it].padded })
        if (old == null) batches.add(next) else batches[index] = next
        return next.render
    }

    fun trim(size: Int) {
        if (size < cells.size) cells.subList(size, cells.size).clear()
    }

    fun slot(index: Int, content: (@Composable () -> Unit)?): @Composable () -> Unit {
        val old = cells.getOrNull(index)
        if (old != null && old.content === content) return old.padded
        val cell = Cell(content, padding)
        if (old == null) cells.add(cell) else cells[index] = cell
        return cell.padded
    }
}

// Bound the number of RenderNodes on very large tables. Grouped subcomposition is useful
// even beyond that limit; layers are only for medium and long Markdown tables.
private const val TABLE_BATCH_ROWS = 12
private const val LONG_TABLE_ROWS = 32
private const val MAX_CELL_LAYERS = 1024

// Record a strip at a time rather than invalidating the grid display list on every scroll pixel.
private const val GRID_STRIP_PX = 512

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

private class TableGridMetrics {
    var rowOffsets = IntArray(0)
    var colWidths: IntArray = IntArray(0)
    var headerHeight: Int = 0
    var rowHeights: IntArray = IntArray(0)
    var tableWidth: Int = 0
    var tableHeight: Int = 0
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

/**
 * DataTable（单次测量布局 + 横向滚动 + 行内等高，可选纵向滚动与表头吸顶）
 * - 单阶段 SubcomposeLayout 测量，网格背景与边框在 drawBehind 一次绘制，避免双倍组合节点与重复测量
 * - 默认高度自适应内容（不提供纵向滚动）；开启 [enableVerticalScroll] 后支持纵横双向独立滚动
 * - [batchBody] 供行回调稳定的 Markdown 表使用；按固定批次子组合，不改变自然列宽或选择顺序。
 * - 开启 [stickyHeader] 且启用纵向滚动时，在 placement 阶段将表头背景与表头单元格钉在视口顶部
 */
@Composable
fun DataTable(
    headers: List<@Composable () -> Unit>,
    rows: List<List<@Composable () -> Unit>>,
    modifier: Modifier = Modifier,
    cellPadding: Dp = 4.dp,
    cellBorder: BorderStroke? = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    headerBackground: Color = MaterialTheme.colorScheme.surfaceVariant,
    zebraStriping: Boolean = false,
    columnMinWidths: List<Dp> = emptyList(),
    columnMaxWidths: List<Dp> = emptyList(),
    columnAlignments: List<Alignment> = emptyList(),
    cellAlignment: Alignment = Alignment.CenterStart,
    outerBorder: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    shape: Shape = MaterialTheme.shapes.small,
    stretchToFillWidth: Boolean = true,
    enableVerticalScroll: Boolean = false,
    stickyHeader: Boolean = false,
    batchBody: Boolean = false,
    drawCellBackground: (DrawScope.(row: Int, column: Int, topLeft: Offset, size: Size) -> Unit)? = null,
) {
    val hScroll = rememberScrollState()
    val vScroll = if (enableVerticalScroll) rememberScrollState() else null
    val scrollStrip = remember(vScroll) { derivedStateOf { (vScroll?.value ?: 0) / GRID_STRIP_PX } }
    val pinHeader = stickyHeader && vScroll != null
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val gridMetrics = remember { TableGridMetrics() }
    val paddedCells = remember(cellPadding) { PaddedTableCells(cellPadding) }

    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .then(
                if (outerBorder != null) Modifier.border(outerBorder, shape) else Modifier
            )
    ) {
        // 捕获滚动视口的可用宽度，用于在内容较窄时把列宽拉伸铺满
        val viewportMaxWidth = constraints.maxWidth
        val scrollModifier = if (vScroll != null) {
            Modifier.horizontalScroll(hScroll).verticalScroll(vScroll)
        } else {
            Modifier.horizontalScroll(hScroll)
        }

        Box(modifier = scrollModifier) {
            SubcomposeLayout(
                modifier = Modifier.drawBehind {
                    val colWidths = gridMetrics.colWidths
                    val headerHeight = gridMetrics.headerHeight
                    val rowHeights = gridMetrics.rowHeights
                    val tableWidth = gridMetrics.tableWidth
                    val tableHeight = gridMetrics.tableHeight
                    if (colWidths.isEmpty() || tableWidth <= 0 || tableHeight <= 0) return@drawBehind

                    val offsets = gridMetrics.rowOffsets
                    val visible = if (vScroll != null && offsets.isNotEmpty() && vScroll.viewportSize > 0) {
                        val top = scrollStrip.value * GRID_STRIP_PX
                        val bleed = (cellBorder?.width?.roundToPx() ?: 0).coerceAtLeast(1)
                        tableGridRows(offsets, top - bleed, top + GRID_STRIP_PX + vScroll.viewportSize + bleed)
                    } else rowHeights.indices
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
            ) { layoutConstraints ->
                val columnCount = max(headers.size, rows.maxOfOrNull { it.size } ?: 0)
                val rowCount = rows.size
                paddedCells.trim((rowCount + 1) * columnCount)
                if (columnCount == 0) {
                    paddedCells.trimBatches(0)
                    gridMetrics.colWidths = IntArray(0)
                    gridMetrics.headerHeight = 0
                    gridMetrics.rowHeights = IntArray(0)
                    gridMetrics.tableWidth = 0
                    gridMetrics.tableHeight = 0
                    return@SubcomposeLayout layout(0, 0) {}
                }

                val minWidthsPx = IntArray(columnCount) { columnMinWidths.getOrNull(it)?.roundToPx() ?: 0 }
                val maxWidthsPx = IntArray(columnCount) { columnMaxWidths.getOrNull(it)?.roundToPx() ?: Int.MAX_VALUE }
                val cellConstraints = Array(columnCount) { c ->
                    Constraints(maxWidth = maxWidthsPx[c])
                }
                val naturalWidths = IntArray(columnCount)
                val headerPlaceables = Array(columnCount) { c ->
                    val measurables = subcompose("h_$c", paddedCells.slot(c, headers.getOrNull(c)))
                    measurables.first().measure(cellConstraints[c]).also { naturalWidths[c] = it.width }
                }

                // A slot may return multiple roots. Measure all of them under the original column
                // constraints: an offscreen long value must still determine the width and scroll range.
                val batchRows = if (batchBody) TABLE_BATCH_ROWS else 1
                val batchCount = if (batchBody) (rowCount + batchRows - 1) / batchRows else 0
                paddedCells.trimBatches(batchCount)
                val bodyPlaceables = ArrayList<Placeable>(rowCount * columnCount)
                for (r in 0 until rowCount step batchRows) {
                    val end = minOf(r + batchRows, rowCount)
                    val first = (r + 1) * columnCount
                    for (row in r until end) {
                        for (c in 0 until columnCount) {
                            val cell = paddedCells.slot((row + 1) * columnCount + c, rows[row].getOrNull(c))
                            if (!batchBody) {
                                val p = subcompose("b_${row}_$c", cell).single().measure(cellConstraints[c])
                                naturalWidths[c] = max(naturalWidths[c], p.width)
                                bodyPlaceables.add(p)
                            }
                        }
                    }
                    if (batchBody) {
                        val batch = r / batchRows
                        val content = paddedCells.batch(batch, first, (end - r) * columnCount)
                        subcompose(batch, content).forEachIndexed { i, measurable ->
                            val c = i % columnCount
                            val p = measurable.measure(cellConstraints[c])
                            naturalWidths[c] = max(naturalWidths[c], p.width)
                            bodyPlaceables.add(p)
                        }
                    }
                }

                val colWidths = distributeColumnWidths(
                    naturalWidths = naturalWidths,
                    minWidths = minWidthsPx,
                    maxWidths = maxWidthsPx,
                    viewportMaxWidth = viewportMaxWidth,
                    stretchToFillWidth = stretchToFillWidth,
                )
                val headerHeight = headerPlaceables.maxOfOrNull { it.height } ?: 0
                val rowHeights = IntArray(rowCount) { r ->
                    var h = 0
                    for (c in 0 until columnCount) {
                        h = max(h, bodyPlaceables[r * columnCount + c].height)
                    }
                    h
                }

                val tableWidth = colWidths.sum()
                val tableHeight = headerHeight + rowHeights.sum()
                gridMetrics.colWidths = colWidths
                gridMetrics.headerHeight = headerHeight
                gridMetrics.rowHeights = rowHeights
                if (vScroll != null && rowCount >= LONG_TABLE_ROWS) {
                    val offsets = IntArray(rowCount + 1)
                    offsets[0] = headerHeight
                    for (row in rowHeights.indices) offsets[row + 1] = offsets[row] + rowHeights[row]
                    gridMetrics.rowOffsets = offsets
                } else if (gridMetrics.rowOffsets.isNotEmpty()) {
                    gridMetrics.rowOffsets = IntArray(0)
                }
                gridMetrics.tableWidth = tableWidth
                gridMetrics.tableHeight = tableHeight

                val layerCells = batchBody && rowCount >= LONG_TABLE_ROWS && bodyPlaceables.size <= MAX_CELL_LAYERS
                val finalWidth = tableWidth.coerceIn(layoutConstraints.minWidth, layoutConstraints.maxWidth)
                val finalHeight = tableHeight.coerceIn(layoutConstraints.minHeight, layoutConstraints.maxHeight)
                val stickyHeaderBgPlaceable = if (pinHeader && headerHeight > 0) {
                    val strip = stickyBackgroundConstraints(tableWidth, viewportMaxWidth, headerHeight)
                    subcompose("sticky_header_bg") {
                        Box(
                            modifier = Modifier.drawBehind {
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
                                    var lineX = -hScroll.value.toFloat()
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
                        )
                    }.first().measure(strip)
                } else {
                    null
                }

                layout(finalWidth, finalHeight) {
                    val stickyY = if (pinHeader) {
                        computeStickyHeaderOffset(vScroll.value, tableHeight, headerHeight)
                    } else {
                        0
                    }
                    var y = headerHeight
                    for (r in 0 until rowCount) {
                        var x = 0
                        val rowH = rowHeights[r]
                        for (c in 0 until columnCount) {
                            val p = bodyPlaceables[r * columnCount + c]
                            val align = columnAlignments.getOrNull(c) ?: cellAlignment
                            val offset = align.align(
                                size = IntSize(p.width, p.height),
                                space = IntSize(colWidths[c], rowH),
                                layoutDirection = layoutDirection,
                            )
                            if (layerCells) {
                                p.placeRelativeWithLayer(x + offset.x, y + offset.y)
                            } else {
                                p.placeRelative(x + offset.x, y + offset.y)
                            }
                            x += colWidths[c]
                        }
                        y += rowH
                    }
                    stickyHeaderBgPlaceable?.placeRelative(hScroll.value, stickyY, zIndex = 1f)
                    var x = 0
                    for (c in 0 until columnCount) {
                        val p = headerPlaceables[c]
                        val align = columnAlignments.getOrNull(c) ?: cellAlignment
                        val offset = align.align(
                            size = IntSize(p.width, p.height),
                            space = IntSize(colWidths[c], headerHeight),
                            layoutDirection = layoutDirection,
                        )
                        p.placeRelative(x + offset.x, stickyY + offset.y, zIndex = if (pinHeader) 2f else 0f)
                        x += colWidths[c]
                    }
                }
            }
        }
    }
}

// -------------------- 示例 --------------------
@Preview(showBackground = true)
@Composable
private fun DataTablePreview() {
    CompositionLocalProvider(LocalSettings provides Settings()) {
        Surface {
            val headers = listOf<@Composable () -> Unit>(
                { Text("Semester", style = MaterialTheme.typography.labelLarge) },
                { Text("Attendance", style = MaterialTheme.typography.labelLarge) },
                { Text("Notes / Example", style = MaterialTheme.typography.labelLarge) },
            )

            val rows = listOf<List<@Composable () -> Unit>>(
                listOf<@Composable () -> Unit>(
                    { Text("Fall 2024") },
                    { Text("Excellent", style = MaterialTheme.typography.bodyMedium) },
                    { Text("x² + y² = 1") },
                ),
                listOf(
                    { Text("Fall 2024") },
                    { Text("Good", style = MaterialTheme.typography.bodyMedium) },
                    { Text("∑ k = n(n+1)/2", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                ),
                listOf(
                    { Text("Fall 2024") },
                    { Text("Fair", style = MaterialTheme.typography.bodyMedium) },
                    { MarkdownBlock("这行更高会把整行拉齐! 这是一个很长的文本用来测试换行功能!  \n>haha") },
                ),
            )

            DataTable(
                headers = headers,
                rows = rows,
                columnMinWidths = listOf(60.dp, 100.dp, 80.dp),
                columnMaxWidths = listOf(120.dp, 100.dp, 200.dp),
                zebraStriping = false,
            )
        }
    }
}
