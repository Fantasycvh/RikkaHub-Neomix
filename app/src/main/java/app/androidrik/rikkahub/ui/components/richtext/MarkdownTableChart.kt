package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.isStatistical
import app.androidrik.rikkahub.data.charts.WaterfallRole
import app.androidrik.rikkahub.data.charts.waterfallSteps
import app.androidrik.rikkahub.data.charts.statisticsError
import app.androidrik.rikkahub.data.charts.stackedBarBounds
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.plainText
import java.security.MessageDigest
import kotlin.math.abs

private const val MAX_TABLE_COLUMNS = 64
private const val MAX_CHART_CELLS = 24000
private const val MAX_LABEL_LENGTH = 100
private val number = Regex("""[+-]?(?:(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?""")

internal sealed interface ColumnUnit {
    data object Unknown : ColumnUnit
    data object Percent : ColumnUnit
    data class Known(val symbol: String) : ColumnUnit
}

private val unitSuffix = Regex("""(?:\(([^()\s]+)\)|（([^（）\s]+)）|(?:^|\s+)([^()（）\s]+))$""")

internal fun headerUnit(title: String): ColumnUnit {
    val token = unitSuffix.find(title.trim())?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        ?: return ColumnUnit.Unknown
    val symbol = when (token) {
        "%", "％" -> return ColumnUnit.Percent
        "毫秒" -> "ms"
        "秒" -> "s"
        "℃" -> "°C"
        "tokens/s" -> "token/s"
        "ms", "s", "μs", "ns", "KB", "MB", "GB", "TB", "KiB", "MiB", "GiB",
        "token/s", "°C", "元", "USD", "$", "CNY", "EUR", "kg", "km", "cm", "mm", "Hz" -> token
        else -> return ColumnUnit.Unknown
    }
    return ColumnUnit.Known(symbol)
}

internal data class NumericColumn(val index: Int, val name: String, val unit: ColumnUnit, val values: List<Double>)

internal data class TableAxisColumn(val index: Int, val name: String, val labels: List<String>)

internal enum class TableSortOrder { ORIGINAL, DESCENDING, ASCENDING }

internal enum class SelectionStatus { Ready, Incompatible, ConfirmUnits, ConfirmPercent, Overflow, EmptyFilter }

internal data class TableChartConfig(
    val style: ChartStyle = ChartStyle.Bar,
    val xColumnIndex: Int = 0,
    val yColumnIndices: Set<Int> = emptySet(),
    val comboLineColumnIndices: Set<Int> = emptySet(),
    val sortOrder: TableSortOrder = TableSortOrder.ORIGINAL,
    val sortColumnIndex: Int? = null,
    val topN: Int? = null,
    val rangeStart: Int = 1,
    val rangeEnd: Int? = null,
    val hiddenSeries: Set<Int> = emptySet(),
    val unitsConfirmed: Boolean = false,
    val percentConfirmed: Boolean = false,
    val binEdges: List<Double> = emptyList(),
    val sizeColumnIndex: Int? = null,
    val roleColumnIndex: Int? = null,
)

internal data class ProjectedTableData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val totalRows: Int,
    /** One-based source rows, before sorting or slicing. Histogram indices refer to this list. */
    val sourceRows: List<Int> = emptyList(),
)

internal data class TableChartProjectionResult(
    val status: SelectionStatus,
    val model: ChartModel?,
    val projectedTable: ProjectedTableData?,
    val shownRows: Int,
    val totalRows: Int,
    val activeColumns: List<NumericColumn> = emptyList(),
)

internal fun List<NumericColumn>.invalidComposition(): Boolean =
    isNotEmpty() && first().values.indices.any { row ->
        any { it.values[row] < 0 } || sumOf { it.values[row] } > 100.0 + 1e-9
    }

internal fun evaluateSelection(
    selected: List<NumericColumn>,
    style: ChartStyle,
    confirmUnknownCombine: Boolean = false,
    confirmPercentStack: Boolean = false,
): SelectionStatus {
    if (selected.size !in 1..ChartModel.MAX_SERIES || style == ChartStyle.Scatter || style == ChartStyle.Bubble || style == ChartStyle.Combo ||
        ((style == ChartStyle.StackedBar || style == ChartStyle.StackedPercentBar) && selected.size < 2) ||
        ((style == ChartStyle.Pie || style == ChartStyle.Donut) && selected.size != 1) ||
        ((style == ChartStyle.Histogram || style == ChartStyle.Waterfall) && selected.size != 1) ||
        (style == ChartStyle.Heatmap && selected.first().values.size !in 1..ChartModel.MAX_SERIES) ||
        (style == ChartStyle.Radar && selected.size > ChartModel.MAX_RADAR_SERIES) ||
        selected.any { it.unit != selected.first().unit } ||
        selected.distinctBy { it.index }.size != selected.size
    ) return SelectionStatus.Incompatible

    if (style == ChartStyle.Pie || style == ChartStyle.Donut) {
        val vals = selected.single().values
        if (vals.size !in 1..ChartModel.MAX_PIE_SLICES || vals.any { it < 0.0 } || vals.sum() <= 0.0) {
            return SelectionStatus.Incompatible
        }
        if (vals.sum() > ChartModel.MAX_ABS_VALUE) return SelectionStatus.Overflow
        return SelectionStatus.Ready
    }

    if (style == ChartStyle.Radar) {
        val len = selected.first().values.size
        if (len !in ChartModel.MIN_RADAR_AXES..ChartModel.MAX_RADAR_AXES ||
            selected.any { s -> s.values.any { it < 0.0 } }
        ) {
            return SelectionStatus.Incompatible
        }
    }

    if (selected.size > 1 && selected.first().unit == ColumnUnit.Unknown && !confirmUnknownCombine) {
        return SelectionStatus.ConfirmUnits
    }

    if (style == ChartStyle.StackedPercentBar) {
        if (selected.any { s -> s.values.any { it < 0.0 } }) return SelectionStatus.Incompatible
        val len = selected.first().values.size
        for (rowIdx in 0 until len) {
            val sum = selected.sumOf { it.values[rowIdx] }
            if (sum <= 0.0) return SelectionStatus.Incompatible
            if (sum > ChartModel.MAX_ABS_VALUE) return SelectionStatus.Overflow
        }
        if (selected.first().unit == ColumnUnit.Percent && !confirmPercentStack) {
            return SelectionStatus.ConfirmPercent
        }
        return SelectionStatus.Ready
    }

    if (style == ChartStyle.StackedBar) {
        if (selected.first().unit == ColumnUnit.Percent && !confirmPercentStack) return SelectionStatus.ConfirmPercent
        val bounds = stackedBarBounds(selected.map { ChartSeries(name = it.name, values = it.values) })
        if (bounds.any { abs(it) > ChartModel.MAX_ABS_VALUE }) return SelectionStatus.Overflow
    }
    return SelectionStatus.Ready
}

internal fun evaluateComboSelection(
    barColumns: List<NumericColumn>,
    lineColumns: List<NumericColumn>,
    confirmUnknownCombine: Boolean = false,
): SelectionStatus {
    if (barColumns.isEmpty() || lineColumns.isEmpty() ||
        barColumns.size + lineColumns.size > ChartModel.MAX_SERIES ||
        barColumns.any { it.unit != barColumns.first().unit } ||
        lineColumns.any { it.unit != lineColumns.first().unit } ||
        barColumns.any { b -> lineColumns.any { it.index == b.index } }
    ) return SelectionStatus.Incompatible
    val barNeedsConfirm = barColumns.size > 1 && barColumns.first().unit == ColumnUnit.Unknown && !confirmUnknownCombine
    val lineNeedsConfirm = lineColumns.size > 1 && lineColumns.first().unit == ColumnUnit.Unknown && !confirmUnknownCombine
    if (barNeedsConfirm || lineNeedsConfirm) return SelectionStatus.ConfirmUnits
    return SelectionStatus.Ready
}

internal fun evaluateScatterSelection(
    xColumn: NumericColumn,
    yColumns: List<NumericColumn>,
    confirmUnknownCombine: Boolean = false,
): SelectionStatus {
    if (yColumns.size !in 1..ChartModel.MAX_SERIES ||
        yColumns.any { it.index == xColumn.index } ||
        yColumns.distinctBy { it.index }.size != yColumns.size ||
        yColumns.any { it.unit != yColumns.first().unit }
    ) return SelectionStatus.Incompatible
    if (yColumns.size > 1 && yColumns.first().unit == ColumnUnit.Unknown && !confirmUnknownCombine) {
        return SelectionStatus.ConfirmUnits
    }
    return SelectionStatus.Ready
}

internal object TableChartSessionCache {
    private const val MAX_ENTRIES = 32
    private val map = object : LinkedHashMap<String, TableChartConfig>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TableChartConfig>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: String): TableChartConfig? = map[key]

    @Synchronized
    fun put(key: String, config: TableChartConfig) {
        map[key] = config
    }

    @Synchronized
    fun remove(key: String) {
        map.remove(key)
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    internal fun size(): Int = map.size
}

internal fun Table.chartCacheKey(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun feed(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        digest.update(bytes)
        digest.update(0x1F)
    }
    header.forEach { feed(it.content.plainText().trim()) }
    digest.update(0x1E)
    rows.forEach { row ->
        row.forEach { feed(it.content.plainText().trim()) }
        digest.update(0x1E)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun ColumnUnit.axisUnitTitle(colName: String? = null): String? = when (this) {
    ColumnUnit.Unknown -> colName?.ifBlank { null }
    ColumnUnit.Percent -> if (colName.isNullOrBlank()) "%" else if ("%" in colName || "％" in colName) colName else "$colName (%)"
    is ColumnUnit.Known -> if (colName.isNullOrBlank()) symbol else if (symbol in colName) colName else "$colName ($symbol)"
}

internal data class MarkdownTableChart(
    val axis: ChartAxis,
    val columns: List<NumericColumn>,
    val skipped: Int,
    val defaultAxisIndex: Int = 0,
    val allAxisColumns: List<TableAxisColumn> = emptyList(),
    val allNumericColumns: List<NumericColumn> = columns,
    val rawHeaders: List<String> = emptyList(),
    val rawRows: List<List<String>> = emptyList(),
) {
    val rowCount: Int get() = rawRows.size.takeIf { it > 0 } ?: maxOf(axis.data.size, columns.firstOrNull()?.values?.size ?: 0)
    val supportsScatter: Boolean get() = allNumericColumns.size >= 2
    val supportsCombo: Boolean get() = allNumericColumns.size >= 2

    val samplesOnly: Boolean get() = defaultAxisIndex < 0

    fun defaultConfig(): TableChartConfig = TableChartConfig(
        style = if (samplesOnly) ChartStyle.Histogram else ChartStyle.Bar,
        xColumnIndex = defaultAxisIndex,
        yColumnIndices = columns.firstOrNull()?.let { setOf(it.index) } ?: emptySet(),
    )

    fun sanitizeConfig(saved: TableChartConfig): TableChartConfig {
        if (saved.style == ChartStyle.Waterfall) {
            val sample = allNumericColumns.firstOrNull { it.index in saved.yColumnIndices } ?: columns.first()
            val role = saved.roleColumnIndex?.takeIf { it != sample.index && it != saved.xColumnIndex }
            val axes = allAxisColumns.filter { it.index != sample.index && it.index != role }
            val axis = axes.firstOrNull { it.index == saved.xColumnIndex } ?: axes.firstOrNull()
            val start = saved.rangeStart.coerceIn(1, rowCount)
            return saved.copy(
                xColumnIndex = axis?.index ?: -1, yColumnIndices = setOf(sample.index), roleColumnIndex = role,
                comboLineColumnIndices = emptySet(), hiddenSeries = emptySet(), binEdges = emptyList(),
                sortOrder = TableSortOrder.ORIGINAL, topN = null, sortColumnIndex = null,
                rangeStart = start, rangeEnd = saved.rangeEnd?.coerceIn(start, rowCount),
            )
        }
        if (saved.style == ChartStyle.Bubble && allNumericColumns.size >= 3) {
            val indices = allNumericColumns.map { it.index }
            val x = saved.xColumnIndex.takeIf { it in indices } ?: indices.first()
            val y = indices.firstOrNull { it != x && it in saved.yColumnIndices } ?: indices.first { it != x }
            val sizes = indices.filter { it != x && it != y }
            val start = saved.rangeStart.coerceIn(1, rowCount)
            return saved.copy(
                xColumnIndex = x, yColumnIndices = setOf(y), sizeColumnIndex = saved.sizeColumnIndex?.takeIf { it in sizes } ?: sizes.first(),
                comboLineColumnIndices = emptySet(), hiddenSeries = emptySet(), binEdges = emptyList(),
                sortColumnIndex = y, rangeStart = start, rangeEnd = saved.rangeEnd?.coerceIn(start, rowCount),
            )
        }
        if (saved.style == ChartStyle.Boxplot) {
            val chosen = allNumericColumns.filter { it.index in saved.yColumnIndices }.map { it.index }.toSet()
                .ifEmpty { setOf(columns.first().index) }
            val start = saved.rangeStart.coerceIn(1, rowCount)
            val hidden = saved.hiddenSeries.filter { it in 0 until chosen.size }.toSet()
            return saved.copy(
                xColumnIndex = -1, yColumnIndices = chosen, comboLineColumnIndices = emptySet(),
                binEdges = emptyList(), sortColumnIndex = saved.sortColumnIndex?.takeIf { it in chosen },
                rangeStart = start, rangeEnd = saved.rangeEnd?.coerceIn(start, rowCount),
                hiddenSeries = if (hidden.size == chosen.size) emptySet() else hidden,
            )
        }
        if (samplesOnly || saved.style == ChartStyle.Histogram) {
            val sample = allNumericColumns.firstOrNull { it.index in saved.yColumnIndices } ?: columns.first()
            val axis = allAxisColumns.firstOrNull { it.index == saved.xColumnIndex && it.index != sample.index }
                ?: allAxisColumns.firstOrNull { it.index != sample.index }
            return saved.copy(
                style = ChartStyle.Histogram, xColumnIndex = axis?.index ?: -1,
                yColumnIndices = setOf(sample.index), comboLineColumnIndices = emptySet(),
                hiddenSeries = emptySet(), unitsConfirmed = false, percentConfirmed = false,
                sortColumnIndex = saved.sortColumnIndex?.takeIf { it == sample.index },
                rangeStart = saved.rangeStart.coerceIn(1, rowCount),
                rangeEnd = saved.rangeEnd?.coerceIn(saved.rangeStart.coerceIn(1, rowCount), rowCount),
            )
        }
        val validAxis = if (saved.style == ChartStyle.Scatter) {
            allNumericColumns.firstOrNull { it.index == saved.xColumnIndex }?.index
                ?: allNumericColumns.firstOrNull()?.index
                ?: defaultAxisIndex
        } else {
            allAxisColumns.firstOrNull { it.index == saved.xColumnIndex }?.index ?: defaultAxisIndex
        }
        val availableY = allNumericColumns.filter { it.index != validAxis }
        val chosenY = saved.yColumnIndices.filter { idx -> availableY.any { it.index == idx } }.toSet()
            .ifEmpty { availableY.firstOrNull()?.let { setOf(it.index) } ?: emptySet() }
        val cleanComboLines = saved.comboLineColumnIndices
            .filter { idx -> idx !in chosenY && availableY.any { it.index == idx } }
            .toSet()
            .ifEmpty {
                if (saved.style == ChartStyle.Combo) {
                    availableY.firstOrNull { it.index !in chosenY }?.let { setOf(it.index) } ?: emptySet()
                } else emptySet()
            }
        val style = when {
            saved.style == ChartStyle.Bubble -> ChartStyle.Bar
            saved.style == ChartStyle.Scatter && !supportsScatter -> ChartStyle.Bar
            saved.style == ChartStyle.Combo && cleanComboLines.isEmpty() -> ChartStyle.Bar
            (saved.style == ChartStyle.StackedBar || saved.style == ChartStyle.StackedPercentBar) && chosenY.size < 2 -> ChartStyle.Bar
            else -> saved.style
        }
        val seriesCount = if (style == ChartStyle.Combo) chosenY.size + cleanComboLines.size else chosenY.size
        val validSortCol = saved.sortColumnIndex?.takeIf { it in chosenY || style == ChartStyle.Combo && it in cleanComboLines }
        val sameSelection = validAxis == saved.xColumnIndex && chosenY == saved.yColumnIndices &&
            (style != ChartStyle.Combo || cleanComboLines == saved.comboLineColumnIndices)
        val maxRow = rowCount.coerceAtLeast(1)
        val rangeStart = saved.rangeStart.coerceIn(1, maxRow)
        val rangeEnd = saved.rangeEnd?.coerceIn(rangeStart, maxRow)
        val hidden = saved.hiddenSeries.filter { it in 0 until seriesCount }.toSet()
        return saved.copy(
            style = style,
            binEdges = emptyList(),
            xColumnIndex = validAxis,
            yColumnIndices = chosenY,
            comboLineColumnIndices = if (style == ChartStyle.Combo) cleanComboLines else emptySet(),
            unitsConfirmed = sameSelection && saved.unitsConfirmed,
            percentConfirmed = sameSelection && saved.percentConfirmed,
            sortColumnIndex = validSortCol,
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            hiddenSeries = if (!sameSelection || hidden.size >= seriesCount) emptySet() else hidden,
        )
    }

    fun chart(
        style: ChartStyle,
        fields: List<NumericColumn>,
        unitsConfirmed: Boolean = false,
        percentConfirmed: Boolean = false,
    ): ChartModel? {
        if (evaluateSelection(fields, style, unitsConfirmed, percentConfirmed) != SelectionStatus.Ready) return null
        if (style.isStatistical) return statisticalModel(style, axis.data, fields)
        val label = when (val unit = fields.first().unit) {
            ColumnUnit.Unknown -> null
            ColumnUnit.Percent -> "%"
            is ColumnUnit.Known -> unit.symbol
        }
        return ChartModel(
            style = style,
            xAxis = axis,
            yAxis = ChartAxis(title = label),
            series = fields.map { ChartSeries(name = it.name, values = it.values) },
        )
    }

    fun project(config: TableChartConfig): TableChartProjectionResult {
        if (config.style == ChartStyle.Waterfall && (config.sortOrder != TableSortOrder.ORIGINAL || config.topN != null)) {
            return project(config.copy(sortOrder = TableSortOrder.ORIGINAL, topN = null))
        }
        val total = rowCount
        val chosenY = allNumericColumns.filter { it.index in config.yColumnIndices && it.index != config.xColumnIndex }
        if (chosenY.isEmpty() || total == 0) {
            return TableChartProjectionResult(SelectionStatus.Incompatible, null, null, 0, total)
        }
        val rowIndices = (0 until total).toList()
        val sortCol = allNumericColumns.firstOrNull { col ->
            col.index == config.sortColumnIndex && col.index != config.xColumnIndex &&
                (col.index in config.yColumnIndices || config.style == ChartStyle.Combo && col.index in config.comboLineColumnIndices)
        } ?: chosenY.first()
        val sorted = when (config.sortOrder) {
            TableSortOrder.ORIGINAL -> rowIndices
            TableSortOrder.DESCENDING -> rowIndices.sortedWith { a, b -> sortCol.values[b].compareTo(sortCol.values[a]) }
            TableSortOrder.ASCENDING -> rowIndices.sortedWith { a, b -> sortCol.values[a].compareTo(sortCol.values[b]) }
        }
        val afterTop = config.topN?.let { limit -> sorted.take(limit.coerceAtLeast(0)) } ?: sorted
        val startIdx = (config.rangeStart - 1).coerceAtLeast(0)
        val endIdx = ((config.rangeEnd ?: afterTop.size) - 1).coerceAtMost(afterTop.lastIndex)
        val visibleRows = if (afterTop.isEmpty() || startIdx > endIdx || startIdx >= afterTop.size) {
            emptyList()
        } else {
            afterTop.subList(startIdx, endIdx + 1)
        }
        val projectedTable = if (rawHeaders.isNotEmpty() && rawRows.size == total) {
            ProjectedTableData(
                headers = rawHeaders,
                rows = visibleRows.map { rawRows[it] },
                sourceRows = visibleRows.map { it + 1 },
                totalRows = total,
            )
        } else {
            null
        }
        if (visibleRows.isEmpty()) {
            return TableChartProjectionResult(SelectionStatus.EmptyFilter, null, projectedTable, 0, total)
        }
        val slicedY = chosenY.map { col -> col.copy(values = visibleRows.map { r -> col.values[r] }) }
        if (config.style.isStatistical && config.style != ChartStyle.Bubble) {
            val status = evaluateSelection(slicedY, config.style, config.unitsConfirmed)
            val labels = allAxisColumns.firstOrNull { it.index == config.xColumnIndex }?.labels
            val model = if (status == SelectionStatus.Ready && config.style == ChartStyle.Waterfall) {
                waterfallProjection(config, chosenY.single(), visibleRows)
            } else if (status == SelectionStatus.Ready) {
                statisticalModel(config.style, visibleRows.map { labels?.get(it).orEmpty() }, slicedY, config.binEdges, visibleRows.map { it + 1 })
            } else null
            return TableChartProjectionResult(
                if (model == null && status == SelectionStatus.Ready) SelectionStatus.Incompatible else status,
                model, projectedTable, visibleRows.size, total, slicedY,
            )
        }
        if (config.style == ChartStyle.Scatter || config.style == ChartStyle.Bubble) {
            val bubble = config.style == ChartStyle.Bubble
            val size = if (bubble) allNumericColumns.firstOrNull {
                it.index == config.sizeColumnIndex && it.index != config.xColumnIndex && it.index !in config.yColumnIndices
            } ?: return TableChartProjectionResult(SelectionStatus.Incompatible, null, projectedTable, visibleRows.size, total, slicedY)
            else null
            val xCol = allNumericColumns.firstOrNull { it.index == config.xColumnIndex }
                ?: return TableChartProjectionResult(SelectionStatus.Incompatible, null, projectedTable, visibleRows.size, total, slicedY)
            val slicedX = xCol.copy(values = visibleRows.map { r -> xCol.values[r] })
            val status = evaluateScatterSelection(slicedX, slicedY, config.unitsConfirmed)
            if (status != SelectionStatus.Ready) {
                return TableChartProjectionResult(status, null, projectedTable, visibleRows.size, total, slicedY)
            }
            val yTitle = if (slicedY.size == 1) {
                slicedY.first().unit.axisUnitTitle(slicedY.first().name)
            } else {
                slicedY.first().unit.axisUnitTitle(null)
            }
            val model = ChartModel(
                style = config.style,
                sizeTitle = size?.unit?.axisUnitTitle(size.name),
                xAxis = ChartAxis(title = slicedX.unit.axisUnitTitle(slicedX.name)),
                yAxis = ChartAxis(title = yTitle),
                series = slicedY.map { yCol ->
                    ChartSeries(
                        name = yCol.name,
                        points = visibleRows.indices.map { i ->
                            ChartPoint(slicedX.values[i], yCol.values[i], size?.values?.get(visibleRows[i]))
                        },
                        sourceRows = if (bubble) visibleRows.map { it + 1 } else emptyList(),
                    )
                },
            )
            if (model.statisticsError() != null) {
                return TableChartProjectionResult(SelectionStatus.Incompatible, null, projectedTable, visibleRows.size, total, slicedY)
            }
            return TableChartProjectionResult(SelectionStatus.Ready, model, projectedTable, visibleRows.size, total, slicedY)
        }

        val xAxisCol = allAxisColumns.firstOrNull { it.index == config.xColumnIndex }
            ?: TableAxisColumn(0, axis.title.orEmpty(), axis.data).takeIf { config.xColumnIndex == 0 }
            ?: return TableChartProjectionResult(SelectionStatus.Incompatible, null, projectedTable, visibleRows.size, total, slicedY)

        if (config.style == ChartStyle.Combo) {
            val chosenLine = allNumericColumns.filter {
                it.index in config.comboLineColumnIndices && it.index != config.xColumnIndex && it.index !in config.yColumnIndices
            }
            val slicedBar = slicedY
            val slicedLine = chosenLine.map { col -> col.copy(values = visibleRows.map { r -> col.values[r] }) }
            val comboStatus = evaluateComboSelection(slicedBar, slicedLine, config.unitsConfirmed)
            if (comboStatus != SelectionStatus.Ready) {
                return TableChartProjectionResult(comboStatus, null, projectedTable, visibleRows.size, total, slicedBar + slicedLine)
            }
            val barUnit = slicedBar.first().unit
            val lineUnit = slicedLine.first().unit
            val singleAxis = barUnit == lineUnit && barUnit != ColumnUnit.Unknown
            val yLabel = barUnit.axisUnitTitle(if (!singleAxis && slicedBar.size == 1) slicedBar.first().name else null)
            val y2AxisModel = if (singleAxis) null else {
                ChartAxis(title = lineUnit.axisUnitTitle(if (slicedLine.size == 1) slicedLine.first().name else null))
            }
            val model = ChartModel(
                style = ChartStyle.Combo,
                xAxis = ChartAxis(
                    title = xAxisCol.name.ifEmpty { null },
                    data = visibleRows.map { r -> xAxisCol.labels[r] },
                ),
                yAxis = ChartAxis(title = yLabel),
                y2Axis = y2AxisModel,
                series = slicedBar.map {
                    ChartSeries(name = it.name, values = it.values, kind = ChartSeriesKind.Bar, yAxisIndex = 0)
                } + slicedLine.map {
                    ChartSeries(name = it.name, values = it.values, kind = ChartSeriesKind.Line, yAxisIndex = if (singleAxis) 0 else 1)
                },
            )
            return TableChartProjectionResult(SelectionStatus.Ready, model, projectedTable, visibleRows.size, total, slicedBar + slicedLine)
        }

        val status = evaluateSelection(slicedY, config.style, config.unitsConfirmed, config.percentConfirmed)
        if (status != SelectionStatus.Ready) {
            return TableChartProjectionResult(status, null, projectedTable, visibleRows.size, total, slicedY)
        }
        val yLabel = when (val unit = slicedY.first().unit) {
            ColumnUnit.Unknown -> null
            ColumnUnit.Percent -> "%"
            is ColumnUnit.Known -> unit.symbol
        }
        val model = ChartModel(
            style = config.style,
            xAxis = ChartAxis(
                title = xAxisCol.name.ifEmpty { null },
                data = visibleRows.map { r -> xAxisCol.labels[r] },
            ),
            yAxis = ChartAxis(title = yLabel),
            series = slicedY.map { ChartSeries(name = it.name, values = it.values) },
        )
        return TableChartProjectionResult(SelectionStatus.Ready, model, projectedTable, visibleRows.size, total, slicedY)
    }
}

private fun MarkdownTableChart.waterfallProjection(
    config: TableChartConfig,
    column: NumericColumn,
    rows: List<Int>,
): ChartModel? {
    val labels = allAxisColumns.firstOrNull { it.index == config.xColumnIndex }
    val roles = config.roleColumnIndex?.let { index ->
        val role = allAxisColumns.firstOrNull { it.index == index } ?: return null
        role.labels.map { WaterfallRole.parse(it) ?: return null }
    }.orEmpty()
    val full = ChartModel(
        style = ChartStyle.Waterfall,
        yAxis = ChartAxis(title = column.unit.axisUnitTitle(column.name)),
        series = listOf(ChartSeries(column.name, values = column.values)), roles = roles,
    )
    val steps = full.waterfallSteps() ?: return null
    val sliced = full.copy(
        opening = steps[rows.first()].before,
        xAxis = ChartAxis(labels?.name, rows.map { labels?.labels?.get(it) ?: (it + 1).toString() }),
        series = listOf(ChartSeries(column.name, values = rows.map { column.values[it] }, sourceRows = rows.map { it + 1 })),
        roles = if (roles.isEmpty()) emptyList() else rows.map { roles[it] },
    )
    // Decline a slice if rounding its opening balance would change any subsequent balance.
    val replay = sliced.waterfallSteps() ?: return null
    return sliced.takeIf { rows.indices.all { replay[it].after == steps[rows[it]].after } && it.statisticsError() == null }
}

private fun statisticalModel(
    style: ChartStyle,
    labels: List<String>,
    fields: List<NumericColumn>,
    edges: List<Double> = emptyList(),
    sourceRows: List<Int> = emptyList(),
): ChartModel? {
    val first = fields.first()
    val model = if (style == ChartStyle.Waterfall) {
        ChartModel(style, xAxis = ChartAxis(data = labels), yAxis = ChartAxis(title = first.unit.axisUnitTitle(first.name)),
            series = listOf(ChartSeries(first.name, values = first.values)))
    } else if (style == ChartStyle.Boxplot) {
        ChartModel(
            style, yAxis = ChartAxis(title = first.unit.axisUnitTitle()),
            series = fields.map { ChartSeries(it.name, values = it.values, sourceRows = sourceRows) },
        )
    } else if (style == ChartStyle.Histogram) {
        ChartModel(
            style = style, xAxis = ChartAxis(title = first.unit.axisUnitTitle(first.name)),
            series = listOf(ChartSeries(name = first.name, values = first.values)),
            binEdges = edges,
        )
    } else {
        if (fields.any { it.values.size != labels.size }) return null
        ChartModel(
            style = style, xAxis = ChartAxis(data = fields.map { it.name }),
            yAxis = ChartAxis(title = first.unit.axisUnitTitle()),
            series = labels.mapIndexed { row, name -> ChartSeries(name, values = fields.map { it.values[row] }) },
        )
    }
    return model.takeIf { it.statisticsError() == null }
}

// Never derive a visible label or value from a spoiler, image alt text, formula or footnote.
internal fun readableChartContent(nodes: List<MarkdownInline>): Boolean = nodes.all {
    when (it) {
        is MarkdownInline.Text, is MarkdownInline.Code -> true
        is MarkdownInline.Link -> readableChartContent(it.children)
        is MarkdownInline.Highlight -> readableChartContent(it.children)
        is MarkdownInline.Styled -> readableChartContent(it.children)
        else -> false
    }
}

private fun TableCell.chartText(): String? {
    if (!readableChartContent(content)) return null
    return content.plainText().trim().takeIf { it.length <= MAX_LABEL_LENGTH }
}

private fun Table.axisColumn(index: Int): TableAxisColumn? {
    val name = header[index].chartText() ?: return null
    val labels = rows.map { row -> row[index].chartText()?.takeIf(String::isNotEmpty) ?: return null }
    return TableAxisColumn(index, name, labels)
}

private fun Table.numericColumn(index: Int): NumericColumn? {
    val name = header[index].chartText()?.takeIf { it.isNotEmpty() } ?: return null
    var percent: Boolean? = null
    val values = rows.map { row ->
        val text = row[index].chartText()?.replace('−', '-') ?: return null
        val hasPercent = text.endsWith('%') || text.endsWith('％')
        if (percent != null && hasPercent != percent) return null
        percent = hasPercent
        val digits = if (hasPercent) text.dropLast(1).trimEnd() else text
        if (!number.matches(digits)) return null
        val normalized = digits.replace(",", "")
        val value = normalized.toDoubleOrNull() ?: return null
        if (!value.isFinite() || abs(value) > ChartModel.MAX_ABS_VALUE) return null
        if (value == 0.0 && normalized.substringBefore('e').substringBefore('E').any { it in '1'..'9' }) return null
        value
    }
    val headerUnit = headerUnit(name)
    if (percent == true && headerUnit is ColumnUnit.Known) return null
    return NumericColumn(index, name, if (percent == true) ColumnUnit.Percent else headerUnit, values)
}

internal fun Table.toTableChart(): MarkdownTableChart? {
    if (header.size !in 1..MAX_TABLE_COLUMNS || rows.size !in 1..ChartModel.MAX_SERIES_POINTS ||
        rows.size * header.size > MAX_CHART_CELLS || rows.any { it.size != header.size }
    ) return null
    // Never substitute a protected cell as a chart label or inferred numeric value.
    if (!readableChartContent(header.first().content) || rows.any { !readableChartContent(it.first().content) }) return null
    val axisColumns = header.indices.mapNotNull { axisColumn(it) }
    val numericColumns = header.indices.mapNotNull { numericColumn(it) }
    if (numericColumns.isEmpty()) return null
    val primaryAxis = axisColumns.firstOrNull { axis -> numericColumns.any { it.index != axis.index } }
        ?: TableAxisColumn(-1, "", emptyList())
    val yColumns = numericColumns.filter { it.index != primaryAxis.index }
    if (yColumns.isEmpty()) return null
    val rawHeaders = header.map { it.content.plainText().trim() }
    val rawRows = rows.map { row -> row.map { it.content.plainText().trim() } }
    return MarkdownTableChart(
        axis = ChartAxis(title = primaryAxis.name.ifEmpty { null }, data = primaryAxis.labels),
        columns = yColumns,
        skipped = header.size - yColumns.size - (if (primaryAxis.index < 0) 0 else 1),
        defaultAxisIndex = primaryAxis.index,
        allAxisColumns = axisColumns,
        allNumericColumns = numericColumns,
        rawHeaders = rawHeaders,
        rawRows = rawRows,
    )
}
