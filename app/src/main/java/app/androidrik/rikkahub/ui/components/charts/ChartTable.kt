package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import java.util.Locale

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.histogramBins
import app.androidrik.rikkahub.data.charts.waterfallSteps
import app.androidrik.rikkahub.data.charts.boxSummary
import app.androidrik.rikkahub.data.charts.sourceRow
import app.androidrik.rikkahub.ui.components.table.DataTable
import app.androidrik.rikkahub.ui.components.ui.AppTextButton

internal class ChartTableColumn(
    val title: String,
    val numeric: Boolean,
    val color: Color? = null,
)

internal class ChartTableData(
    val columns: List<ChartTableColumn>,
    val rows: List<List<String>>,
)

private const val TABLE_PAGE_ROWS = 50

internal val ChartModel.tableRowCount: Int
    get() = when (style) {
        ChartStyle.Scatter, ChartStyle.Bubble -> series.sumOf { it.points.size }
        ChartStyle.Boxplot -> series.size
        ChartStyle.Histogram -> histogramBins().size
        else -> categoryCount
    }

// Offline HTML needs the entire table. Native preview formats only the selected page.
internal fun ChartModel.buildTableData(
    colors: List<Color>,
    seriesNames: List<String>,
    seriesHeader: String,
    offset: Int = 0,
    limit: Int = Int.MAX_VALUE,
    leftAxisTag: String = "L",
    rightAxisTag: String = "R",
): ChartTableData {
    fun pctString(value: Double, total: Double): String =
        if (total > 0.0) String.format(Locale.US, "%.1f%%", value / total * 100.0) else "0.0%"

    return when (style) {
        ChartStyle.Waterfall -> ChartTableData(
            columns = listOf(ChartTableColumn("#", true), ChartTableColumn(xAxis.title ?: seriesHeader, false),
                ChartTableColumn("Role", false), ChartTableColumn(yAxis.title ?: "Value", true),
                ChartTableColumn("Before", true), ChartTableColumn("After", true)),
            rows = requireNotNull(waterfallSteps()).asSequence().withIndex().drop(offset).take(limit).map { (i, step) ->
                listOf(series.single().sourceRow(i).toString(), categoryLabel(i), step.role.wireName,
                    exactChartValue(step.value), exactChartValue(step.before), exactChartValue(step.after))
            }.toList(),
        )
        ChartStyle.Boxplot -> ChartTableData(
            columns = listOf(
                ChartTableColumn(listOfNotNull(seriesHeader, yAxis.title).joinToString(" · "), false),
            ) + listOf("n", "Low", "Q1", "Q2", "Q3", "High").map { ChartTableColumn(it, true) } +
                ChartTableColumn("Outliers (#)", false),
            rows = series.indices.drop(offset).take(limit).map { index ->
                val s = series[index]
                val box = s.boxSummary()
                val outliers = box.outliers.joinToString { "#${s.sourceRow(it.index)}: ${exactChartValue(it.value)}" }
                listOf(seriesNames[index], s.values.size.toString()) + box.fields() + outliers.ifEmpty { "—" }
            },
        )
        ChartStyle.Histogram -> ChartTableData(
            columns = listOf(
                ChartTableColumn(xAxis.title ?: seriesNames.first(), numeric = false),
                ChartTableColumn(yAxis.title ?: "n", numeric = true),
                ChartTableColumn("%", numeric = true),
            ),
            rows = histogramBins().drop(offset).take(limit).map { listOf(it.label, it.count.toString(), it.percent) },
        )
        // Transpose the matrix so even a 2,000-column heatmap stays paginated.
        ChartStyle.Heatmap -> ChartTableData(
            columns = listOf(ChartTableColumn(xAxis.title ?: seriesHeader, false)) + seriesNames.map {
                ChartTableColumn(listOfNotNull(it, yAxis.title).joinToString(" · "), true)
            },
            rows = xAxis.data.indices.drop(offset).take(limit).map { col ->
                listOf(categoryLabel(col)) + series.map { exactChartValue(it.values[col]) }
            },
        )
        ChartStyle.Bubble -> ChartTableData(
            columns = listOf(ChartTableColumn(seriesHeader, false)) +
                listOf("#", xAxis.title ?: "X", yAxis.title ?: "Y", sizeTitle ?: "Size").map { ChartTableColumn(it, true) },
            rows = series.asSequence().flatMapIndexed { index, s ->
                s.points.asSequence().mapIndexed { row, point ->
                    listOf(seriesNames[index], s.sourceRow(row).toString(), exactChartValue(point.x),
                        exactChartValue(point.y), exactChartValue(requireNotNull(point.size)))
                }
            }.drop(offset).take(limit).toList(),
        )
        ChartStyle.Scatter -> ChartTableData(
            columns = listOf(
                ChartTableColumn(seriesHeader, numeric = false),
                ChartTableColumn(xAxis.title ?: "x", numeric = true),
                ChartTableColumn(yAxis.title ?: "y", numeric = true),
            ),
            rows = series.asSequence().flatMapIndexed { index, s ->
                val name = seriesNames[index]
                s.points.asSequence().map { point -> name to point }
            }.drop(offset).take(limit).map { (name, point) ->
                listOf(name, formatChartNumber(point.x, xAxis.format), formatChartNumber(point.y, yAxis.format))
            }.toList(),
        )

        ChartStyle.Pie, ChartStyle.Donut -> {
            val s = series.firstOrNull()
            val total = s?.values?.sum() ?: 0.0
            ChartTableData(
                columns = listOf(
                    ChartTableColumn(xAxis.title.orEmpty(), numeric = false),
                    ChartTableColumn(seriesNames.firstOrNull() ?: seriesHeader, numeric = true, color = colors.firstOrNull()),
                    ChartTableColumn("%", numeric = true),
                ),
                rows = (offset until offset + minOf(limit, (categoryCount - offset).coerceAtLeast(0))).map { index ->
                    val v = s?.values?.getOrNull(index)
                    listOf(
                        categoryLabel(index),
                        v?.let { formatChartNumber(it, yAxis.format) } ?: "-",
                        v?.let { pctString(it, total) } ?: "-",
                    )
                },
            )
        }

        ChartStyle.StackedPercentBar -> ChartTableData(
            columns = buildList {
                add(ChartTableColumn(xAxis.title.orEmpty(), numeric = false))
                series.indices.forEach { index ->
                    add(ChartTableColumn(seriesNames[index], numeric = true, color = colors[index]))
                    add(ChartTableColumn("${seriesNames[index]} (%)", numeric = true))
                }
            },
            rows = (offset until offset + minOf(limit, (categoryCount - offset).coerceAtLeast(0))).map { index ->
                val catSum = series.sumOf { (it.values.getOrNull(index) ?: 0.0).coerceAtLeast(0.0) }
                buildList {
                    add(categoryLabel(index))
                    series.forEach { s ->
                        val v = s.values.getOrNull(index)
                        add(v?.let { formatChartNumber(it, yAxis.format) } ?: "-")
                        add(v?.let { pctString(it.coerceAtLeast(0.0), catSum) } ?: "-")
                    }
                }
            },
        )

        ChartStyle.Combo -> ChartTableData(
            columns = buildList {
                add(ChartTableColumn(xAxis.title.orEmpty(), numeric = false))
                val dual = y2Axis != null
                series.forEachIndexed { index, s ->
                    val title = if (dual) {
                        val right = s.yAxisIndex == 1
                        val tag = if (right) rightAxisTag else leftAxisTag
                        val axisTitle = (if (right) y2Axis?.title else yAxis.title)?.takeIf { it.isNotBlank() }
                        if (axisTitle != null) "${seriesNames[index]} ($tag · $axisTitle)"
                        else "${seriesNames[index]} ($tag)"
                    } else {
                        seriesNames[index]
                    }
                    add(ChartTableColumn(title, numeric = true, color = colors[index]))
                }
            },
            rows = (offset until offset + minOf(limit, (categoryCount - offset).coerceAtLeast(0))).map { index ->
                buildList {
                    add(categoryLabel(index))
                    series.forEach { s ->
                        val fmt = if (s.yAxisIndex == 1) y2Axis?.format else yAxis.format
                        add(s.values.getOrNull(index)?.let { formatChartNumber(it, fmt) } ?: "-")
                    }
                }
            },
        )

        else -> ChartTableData(
            columns = buildList {
                add(ChartTableColumn(xAxis.title.orEmpty(), numeric = false))
                series.indices.forEach { index ->
                    add(ChartTableColumn(seriesNames[index], numeric = true, color = colors[index]))
                }
            },
            rows = (offset until offset + minOf(limit, (categoryCount - offset).coerceAtLeast(0))).map { index ->
                buildList {
                    add(categoryLabel(index))
                    series.forEach { s ->
                        add(s.values.getOrNull(index)?.let { formatChartNumber(it, yAxis.format) } ?: "-")
                    }
                }
            },
        )
    }
}

/**
 * 图表的表格视图, 基于 [DataTable]; 行数较多时在限定高度内纵向滚动
 */
@Composable
internal fun ChartTable(
    spec: ChartModel,
    colors: List<Color>,
    seriesNames: List<String>,
    modifier: Modifier = Modifier,
) {
    val seriesHeader = stringResource(R.string.chart_series)
    val leftAxisTag = stringResource(R.string.chart_axis_left)
    val rightAxisTag = stringResource(R.string.chart_axis_right)
    var page by remember(spec) { mutableIntStateOf(0) }
    val lastPage = (spec.tableRowCount - 1).coerceAtLeast(0) / TABLE_PAGE_ROWS
    val table = remember(spec, colors, seriesNames, seriesHeader, leftAxisTag, rightAxisTag, page) {
        spec.buildTableData(
            colors = colors,
            seriesNames = seriesNames,
            seriesHeader = seriesHeader,
            offset = page * TABLE_PAGE_ROWS,
            limit = TABLE_PAGE_ROWS,
            leftAxisTag = leftAxisTag,
            rightAxisTag = rightAxisTag,
        )
    }

    Column(modifier) {
        if (lastPage > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppTextButton(onClick = { page = (page - 1).coerceAtLeast(0) }, enabled = page > 0) {
                    Text(stringResource(R.string.chart_table_previous))
                }
                Text("${page + 1} / ${lastPage + 1}")
                AppTextButton(onClick = { page = (page + 1).coerceAtMost(lastPage) }, enabled = page < lastPage) {
                    Text(stringResource(R.string.chart_table_next))
                }
            }
        }
        key(spec, page) { ChartTablePage(table) }
    }
}

@Composable
private fun ChartTablePage(table: ChartTableData) {
    DataTable(
        headers = table.columns.map { column ->
            @Composable {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (column.color != null) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(column.color, RoundedCornerShape(2.dp))
                        )
                    }
                    Text(
                        text = column.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        rows = table.rows.map { row ->
            row.mapIndexed { columnIndex, cell ->
                val numeric = table.columns[columnIndex].numeric
                @Composable {
                    Text(
                        text = cell,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = if (numeric) TextAlign.End else TextAlign.Start,
                    )
                }
            }
        },
        cellPadding = 6.dp,
        columnMinWidths = table.columns.map { if (it.numeric) 64.dp else 48.dp },
        columnMaxWidths = table.columns.map { if (it.numeric) Dp.Infinity else 200.dp },
        columnAlignments = table.columns.map { if (it.numeric) Alignment.CenterEnd else Alignment.CenterStart },
        enableVerticalScroll = true,
        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
    )
}
