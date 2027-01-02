package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.modifier.onClick
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.TableCell
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.SlidersHorizontal
import kotlin.math.max
import kotlin.math.min

/**
 * 普通 Markdown 表格数值列单元格的数据条与极值投影。
 */
internal data class TableCellDataOverlay(
    val barStartFraction: Float,
    val barEndFraction: Float,
    val zeroFraction: Float,
    val isNegative: Boolean,
    val hasMixedSign: Boolean,
    val isMax: Boolean,
    val isMin: Boolean,
)

/**
 * 普通 Markdown 表格单个数值列的极值与全列单元格投影。
 */
internal data class TableColumnDataStats(
    val columnIndex: Int,
    val min: Double,
    val max: Double,
    val hasDistinctExtrema: Boolean,
    val cells: List<TableCellDataOverlay>,
)

/**
 * 普通 Markdown 表格的手动数据视图统计投影（按表格列索引索引）。
 */
internal data class TableDataViewStats(
    val columnsByIndex: Map<Int, TableColumnDataStats>,
) {
    fun cellAt(rowIndex: Int, columnIndex: Int): TableCellDataOverlay? =
        columnsByIndex[columnIndex]?.cells?.getOrNull(rowIndex)
}

/**
 * 复用 `toTableChart()` 的数值列识别与剧透/单位边界，计算普通表格内嵌数据条与极值高亮投影。
 */
internal fun MarkdownBlock.Table.computeTableDataViewStats(): TableDataViewStats? {
    val chart = toTableChart() ?: return null
    val numericColumns = chart.allNumericColumns
    if (numericColumns.isEmpty()) return null

    val byIndex = LinkedHashMap<Int, TableColumnDataStats>(numericColumns.size)
    for (col in numericColumns) {
        val values = col.values
        if (values.isEmpty()) continue
        val minVal = values.min()
        val maxVal = values.max()
        val hasDistinctExtrema = values.size >= 2 && maxVal > minVal
        val hasMixedSign = minVal < 0.0 && maxVal > 0.0
        val domainMin = min(0.0, minVal)
        val domainMax = max(0.0, maxVal)
        val span = domainMax - domainMin
        val zeroFraction = if (span > 0.0) {
            ((0.0 - domainMin) / span).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        val overlays = values.map { v ->
            val vFrac = if (span > 0.0) {
                ((v - domainMin) / span).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            val start = if (v < 0.0) vFrac else zeroFraction
            val end = if (v < 0.0) zeroFraction else vFrac
            TableCellDataOverlay(
                barStartFraction = start.coerceAtMost(end),
                barEndFraction = end.coerceAtLeast(start),
                zeroFraction = zeroFraction,
                isNegative = v < 0.0,
                hasMixedSign = hasMixedSign,
                isMax = hasDistinctExtrema && v == maxVal,
                isMin = hasDistinctExtrema && v == minVal,
            )
        }
        byIndex[col.index] = TableColumnDataStats(
            columnIndex = col.index,
            min = minVal,
            max = maxVal,
            hasDistinctExtrema = hasDistinctExtrema,
            cells = overlays,
        )
    }
    return if (byIndex.isEmpty()) null else TableDataViewStats(byIndex)
}

@Composable
internal fun TableDataViewToggleButton(
    active: Boolean,
    iconSize: Dp,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Icon(
        imageVector = HugeIcons.SlidersHorizontal,
        contentDescription = stringResource(R.string.markdown_table_data_view),
        tint = tint,
        modifier = modifier
            .testTag("markdown-table-data-view-toggle")
            .clip(appSkinRoundedShape(4f))
            .then(if (active) Modifier.background(activeBg) else Modifier)
            .onClick(onClick = onToggle)
            .padding(4.dp)
            .size(iconSize),
    )
}

/**
 * 构造在 `DataTable` 单元格绘制阶段统一按列宽画数据条的背景回调，避免撑大列自然测量宽度。
 */
@Composable
internal fun rememberTableDataBarPainter(
    stats: TableDataViewStats?,
    enabled: Boolean,
): (DrawScope.(row: Int, column: Int, topLeft: Offset, size: Size) -> Unit)? {
    val positiveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val negativeColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
    val zeroLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    return remember(stats, enabled, positiveColor, negativeColor, zeroLineColor) {
        if (!enabled || stats == null) {
            null
        } else {
            { row, column, topLeft, cellSize ->
                val cell = stats.cellAt(row, column)
                if (cell != null && cellSize.width > 0f && cellSize.height > 0f) {
                    val inset = 2.dp.toPx()
                    val innerLeft = topLeft.x + inset
                    val innerTop = topLeft.y + inset
                    val innerW = (cellSize.width - inset * 2f).coerceAtLeast(0f)
                    val innerH = (cellSize.height - inset * 2f).coerceAtLeast(1f)
                    if (innerW > 0f) {
                        val startX = innerLeft + innerW * cell.barStartFraction
                        val endX = innerLeft + innerW * cell.barEndFraction
                        val barW = (endX - startX).coerceAtLeast(0f)
                        if (barW > 0.5f) {
                            drawRoundRect(
                                color = if (cell.isNegative) negativeColor else positiveColor,
                                topLeft = Offset(startX, innerTop),
                                size = Size(barW, innerH),
                                cornerRadius = CornerRadius(3.dp.toPx()),
                            )
                        }
                        if (cell.hasMixedSign && cell.zeroFraction in 0.01f..0.99f) {
                            val zx = innerLeft + innerW * cell.zeroFraction
                            drawLine(
                                color = zeroLineColor,
                                start = Offset(zx, topLeft.y),
                                end = Offset(zx, topLeft.y + cellSize.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TableDataExtremaCell(
    cell: TableCellDataOverlay,
    content: @Composable () -> Unit,
) {
    val maxTint = MaterialTheme.colorScheme.primary
    val minTint = MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier.testTag("markdown-table-data-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        content()
        if (cell.isMax) {
            Text(
                text = "▲",
                color = maxTint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.testTag("markdown-table-extrema-max"),
            )
        } else if (cell.isMin) {
            Text(
                text = "▼",
                color = minTint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.testTag("markdown-table-extrema-min"),
            )
        }
    }
}

@Composable
internal fun rememberTableColumnAlignments(
    table: MarkdownBlock.Table,
    columnCount: Int,
): List<Alignment> = remember(table.alignments, columnCount) {
    List(columnCount) { index ->
        when (table.alignments.getOrNull(index)) {
            TextAlign.Center -> Alignment.Center
            TextAlign.End, TextAlign.Right -> Alignment.CenterEnd
            else -> Alignment.CenterStart
        }
    }
}

@Composable
internal fun rememberTableHeaderCells(
    table: MarkdownBlock.Table,
): List<@Composable () -> Unit> {
    val header = table.header
    val alignments = table.alignments
    return remember(header, alignments) {
        header.mapIndexed { index, cell ->
            @Composable {
                TableCellContent(
                    cell = cell,
                    columnAlign = alignments.getOrNull(index),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Compose compares table rows by value. Append-only snapshots (including the streaming parser's
 * retained rows) keep every settled prefix equal, so only new or edited suffix rows need new
 * cell content lambdas. The view-only overlay supplies separate cache parameters.
 */
internal class TableRowCellsCache(
    private val columnCount: Int,
    private val stats: TableDataViewStats?,
    private val showDataView: Boolean,
) {
    private var previousRows: List<List<TableCell>> = emptyList()
    private var previousAlignments: List<TextAlign?>? = null
    private var cells: List<List<@Composable () -> Unit>> = emptyList()

    fun update(table: MarkdownBlock.Table): List<List<@Composable () -> Unit>> {
        val rows = table.rows
        val alignments = table.alignments
        if (alignments != previousAlignments) {
            previousRows = emptyList()
            cells = emptyList()
            previousAlignments = alignments
        }
        if (previousRows === rows) return cells
        val common = tableRowPrefix(previousRows, rows)
        if (common == previousRows.size && rows.size == previousRows.size) {
            return cells
        }
        val next = ArrayList<List<@Composable () -> Unit>>(rows.size)
        for (rowIndex in 0 until common) next.add(cells[rowIndex])
        for (rowIndex in common until rows.size) {
            val row = rows[rowIndex]
            next.add(List(columnCount) { index ->
                @Composable {
                    val cell = row.getOrNull(index)
                    if (cell != null) {
                        val overlay = if (showDataView) stats?.cellAt(rowIndex, index) else null
                        val body = @Composable {
                            TableCellContent(
                                cell = cell,
                                columnAlign = alignments.getOrNull(index),
                                fontWeight = null,
                            )
                        }
                        if (overlay != null) {
                            TableDataExtremaCell(cell = overlay, content = body)
                        } else {
                            body()
                        }
                    }
                }
            })
        }
        previousRows = rows
        cells = next
        return next
    }
}

/** Length of the equal row prefix, stopping at the first changed or inserted row. */
internal fun tableRowPrefix(previous: List<List<TableCell>>, current: List<List<TableCell>>): Int {
    var common = 0
    val limit = minOf(previous.size, current.size)
    while (common < limit && previous[common] == current[common]) common++
    return common
}

@Composable
internal fun rememberTableRowCells(
    table: MarkdownBlock.Table,
    columnCount: Int,
    stats: TableDataViewStats?,
    showDataView: Boolean,
): List<List<@Composable () -> Unit>> {
    val cache = remember(columnCount, stats, showDataView) {
        TableRowCellsCache(columnCount, stats, showDataView)
    }
    return cache.update(table)
}
