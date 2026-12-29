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

internal data class NumericColumn(val index: Int, val name: String, val percent: Boolean, val values: List<Double>)

internal data class MarkdownTableChart(
    val axis: ChartAxis,
    val columns: List<NumericColumn>,
    val skipped: Int,
) {
    val canCombine: Boolean get() = columns.size in 2..ChartModel.MAX_SERIES &&
        columns.all { it.percent == columns.first().percent }

    /** No unit conversion, interpolation, rounding or row sampling. Null selects all compatible columns. */
    fun chart(style: ChartStyle, selected: NumericColumn?): ChartModel? {
        if (style == ChartStyle.Scatter || (selected == null && !canCombine)) return null
        val fields = if (selected == null) columns else listOf(selected)
        val series = fields.map { ChartSeries(name = it.name, values = it.values) }
        if (style == ChartStyle.StackedBar && stackedBarBounds(series).any { abs(it) > ChartModel.MAX_ABS_VALUE }) return null
        return ChartModel(
            style = style,
            xAxis = axis,
            yAxis = ChartAxis(title = if (fields.first().percent) "%" else null),
            series = series,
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
    return NumericColumn(index, name, percent == true, values)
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
