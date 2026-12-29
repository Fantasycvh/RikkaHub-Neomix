package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.stackedBarBounds
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.plainText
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

internal enum class SelectionStatus { Ready, Incompatible, ConfirmUnits, ConfirmPercent, Overflow }

internal fun List<NumericColumn>.invalidComposition(): Boolean = first().values.indices.any { row ->
    any { it.values[row] < 0 } || sumOf { it.values[row] } > 100.0 + 1e-9
}

internal fun evaluateSelection(
    selected: List<NumericColumn>,
    style: ChartStyle,
    confirmUnknownCombine: Boolean = false,
    confirmPercentStack: Boolean = false,
): SelectionStatus {
    if (selected.size !in 1..ChartModel.MAX_SERIES || style == ChartStyle.Scatter ||
        style == ChartStyle.StackedBar && selected.size == 1 ||
        selected.any { it.unit != selected.first().unit } ||
        selected.distinctBy { it.index }.size != selected.size
    ) return SelectionStatus.Incompatible
    if (selected.size > 1 && selected.first().unit == ColumnUnit.Unknown && !confirmUnknownCombine) {
        return SelectionStatus.ConfirmUnits
    }
    if (style == ChartStyle.StackedBar) {
        if (selected.first().unit == ColumnUnit.Percent && !confirmPercentStack) return SelectionStatus.ConfirmPercent
        val bounds = stackedBarBounds(selected.map { ChartSeries(name = it.name, values = it.values) })
        if (bounds.any { abs(it) > ChartModel.MAX_ABS_VALUE }) return SelectionStatus.Overflow
    }
    return SelectionStatus.Ready
}

internal data class MarkdownTableChart(
    val axis: ChartAxis,
    val columns: List<NumericColumn>,
    val skipped: Int,
) {
    fun chart(style: ChartStyle, fields: List<NumericColumn>, unitsConfirmed: Boolean = false,
              percentConfirmed: Boolean = false): ChartModel? {
        if (evaluateSelection(fields, style, unitsConfirmed, percentConfirmed) != SelectionStatus.Ready) return null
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
}

// Never derive a visible label or value from a spoiler, image alt text, formula or footnote.
private fun readable(nodes: List<MarkdownInline>): Boolean = nodes.all {
    when (it) {
        is MarkdownInline.Text, is MarkdownInline.Code -> true
        is MarkdownInline.Link -> readable(it.children)
        is MarkdownInline.Highlight -> readable(it.children)
        is MarkdownInline.Styled -> readable(it.children)
        else -> false
    }
}

private fun TableCell.chartText(): String? {
    if (!readable(content)) return null
    return content.plainText().trim().takeIf { it.length <= MAX_LABEL_LENGTH }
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
    if (header.size !in 2..MAX_TABLE_COLUMNS || rows.size !in 1..ChartModel.MAX_SERIES_POINTS ||
        rows.size * header.size > MAX_CHART_CELLS || rows.any { it.size != header.size }
    ) return null
    val axis = header.first().chartText() ?: return null
    val labels = rows.map { it.first().chartText()?.takeIf(String::isNotEmpty) ?: return null }
    val columns = (1 until header.size).mapNotNull { numericColumn(it) }
    if (columns.isEmpty()) return null
    return MarkdownTableChart(
        ChartAxis(title = axis.ifEmpty { null }, data = labels),
        columns,
        skipped = header.size - columns.size - 1,
    )
}
