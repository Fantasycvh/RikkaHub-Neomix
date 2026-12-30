package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import java.util.Locale
import kotlin.math.abs
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.plainText

internal const val MAX_PROGRESS_ROWS = 20
internal const val MAX_RANKING_ROWS = 20
internal const val MAX_SPARKLINE_ROWS = 12
internal const val MAX_SPARKLINE_POINTS = 60

private val LEADING_SCORE_REGEX = Regex("""^\s*([+-]?(?:(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?)(?:\s.*|%|％|[a-zA-Z/°℃]+)?\s*$""")

internal data class ProgressRowSpec(
    val labelCell: TableCell,
    val displayValue: String,
    val ratio: Double,
    val note: MetricChangeDisplay?,
)

internal data class ProgressSpec(
    val table: Table,
    val rows: List<ProgressRowSpec>,
)

internal data class RankingRowSpec(
    val labelCell: TableCell,
    val displayValue: String,
    val numericValue: Double,
    val tagCell: TableCell?,
)

internal data class RankingSpec(
    val table: Table,
    val rows: List<RankingRowSpec>,
    val maxValue: Double,
)

internal data class SparklineRowSpec(
    val labelCell: TableCell,
    val currentValue: String,
    val values: List<Double>,
    val change: MetricChangeDisplay?,
)

internal data class SparklineSpec(
    val table: Table,
    val rows: List<SparklineRowSpec>,
)

internal val progressNumberPattern = Regex("""[+]?(?:(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?""")

private fun progressNumber(text: String): Double? {
    val digits = text.trim()
    if (digits.length > 100 || !progressNumberPattern.matches(digits)) return null
    return digits.replace(",", "").toDoubleOrNull()?.takeIf { it in 0.0..ChartModel.MAX_ABS_VALUE }
}

internal fun parseProgressRatio(raw: String): Double? {
    val text = raw.trim().replace('−', '-')
    if (text.endsWith('%') || text.endsWith('％')) {
        return (progressNumber(text.dropLast(1)) ?: return null) / 100.0
    }
    if ('/' in text) {
        val num = progressNumber(text.substringBefore('/')) ?: return null
        val den = progressNumber(text.substringAfter('/')) ?: return null
        if (den == 0.0) return null
        return (num / den).takeIf { it.isFinite() }
    }
    val bare = progressNumber(text) ?: return null
    if (bare > 100.0) return null
    return if (bare <= 1.0) bare else bare / 100.0
}

internal fun parseRankingScore(raw: String): Double? {
    val text = raw.trim().replace('−', '-')
    val match = LEADING_SCORE_REGEX.matchEntire(text) ?: return null
    val v = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
    if (!v.isFinite() || v < 0.0 || abs(v) > ChartModel.MAX_ABS_VALUE) return null
    return v
}

internal fun CustomContainer.progressSpec(): ProgressSpec? {
    if (name != "progress" || !closed) return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.size !in 2..3 || table.rows.size !in 1..MAX_PROGRESS_ROWS) return null
    val parsed = ArrayList<ProgressRowSpec>(table.rows.size)
    for (row in table.rows) {
        if (row.size != table.header.size || row.any { !readableChartContent(it.content) }) return null
        if (row[0].content.plainText().isBlank()) return null
        val rawVal = row[1].content.plainText().trim()
        val ratio = parseProgressRatio(rawVal) ?: return null
        val note = row.getOrNull(2)?.content?.plainText()?.takeIf { it.isNotBlank() }?.let(::parseMetricSemanticChange)
        parsed += ProgressRowSpec(row[0], rawVal, ratio, note)
    }
    return ProgressSpec(table, parsed)
}

internal fun CustomContainer.rankingSpec(): RankingSpec? {
    if (name != "ranking" || !closed) return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.size !in 2..3 || table.rows.size !in 1..MAX_RANKING_ROWS) return null
    val parsed = ArrayList<RankingRowSpec>(table.rows.size)
    var maxVal = 0.0
    for (row in table.rows) {
        if (row.size != table.header.size || row.any { !readableChartContent(it.content) }) return null
        if (row[0].content.plainText().isBlank()) return null
        val rawVal = row[1].content.plainText().trim()
        val score = parseRankingScore(rawVal) ?: return null
        if (score > maxVal) maxVal = score
        val tagCell = row.getOrNull(2)?.takeIf { it.content.plainText().isNotBlank() }
        parsed += RankingRowSpec(row[0], rawVal, score, tagCell)
    }
    if (maxVal <= 0.0) return null
    return RankingSpec(table, parsed, maxVal)
}

internal fun CustomContainer.sparklineSpec(): SparklineSpec? {
    if (name != "sparkline" || !closed) return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.size !in 2..4 || table.rows.size !in 1..MAX_SPARKLINE_ROWS) return null
    val parsed = ArrayList<SparklineRowSpec>(table.rows.size)
    for (row in table.rows) {
        if (row.size != table.header.size || row.any { !readableChartContent(it.content) }) return null
        if (row[0].content.plainText().isBlank()) return null
        if (table.header.size == 2) {
            val series = parseSparklineValues(row[1].content.plainText(), minCount = 3, maxCount = MAX_SPARKLINE_POINTS)
                ?: return null
            val current = series.last().let { v ->
                if (v == v.toLong().toDouble()) v.toLong().toString()
                else String.format(Locale.US, "%.2f", v)
            }
            parsed += SparklineRowSpec(row[0], current, series, null)
        } else {
            val current = row[1].content.plainText().trim()
            if (current.isBlank()) return null
            val series = parseSparklineValues(row[2].content.plainText(), minCount = 3, maxCount = MAX_SPARKLINE_POINTS)
                ?: return null
            val change = row.getOrNull(3)?.content?.plainText()?.takeIf { it.isNotBlank() }?.let(::parseMetricSemanticChange)
            parsed += SparklineRowSpec(row[0], current, series, change)
        }
    }
    return SparklineSpec(table, parsed)
}

@Composable
internal fun CompactSparklineCanvas(
    values: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    showDots: Boolean = false,
) {
    val dotAccent = MaterialTheme.colorScheme.tertiary
    Canvas(modifier = modifier) {
        if (values.size < 2 || size.width <= 0f || size.height <= 0f) return@Canvas
        val minVal = values.min()
        val maxVal = values.max()
        val pad = 3.dp.toPx()
        val w = (size.width - pad * 2f).coerceAtLeast(1f)
        val h = (size.height - pad * 2f).coerceAtLeast(1f)
        val span = maxVal - minVal
        fun xOf(idx: Int): Float = pad + w * idx / (values.size - 1).toFloat()
        fun yOf(v: Double): Float = if (span == 0.0) {
            pad + h / 2f
        } else {
            pad + h * (1.0 - (v - minVal) / span).toFloat()
        }

        val linePath = Path()
        val areaPath = Path()
        values.forEachIndexed { idx, v ->
            val x = xOf(idx)
            val y = yOf(v)
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, size.height - pad)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(xOf(values.lastIndex), size.height - pad)
        areaPath.close()

        drawPath(areaPath, lineColor.copy(alpha = 0.14f))
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (showDots) {
            val minIdx = values.indexOfFirst { it == minVal }
            val maxIdx = values.indexOfFirst { it == maxVal }
            val lastIdx = values.lastIndex
            if (span > 0.0 && minIdx >= 0) drawCircle(dotAccent, 2.5.dp.toPx(), Offset(xOf(minIdx), yOf(values[minIdx])))
            if (span > 0.0 && maxIdx >= 0) drawCircle(dotAccent, 2.5.dp.toPx(), Offset(xOf(maxIdx), yOf(values[maxIdx])))
            drawCircle(lineColor, 3.dp.toPx(), Offset(xOf(lastIdx), yOf(values[lastIdx])))
        }
    }
}

@Composable
internal fun ProgressCards(spec: ProgressSpec, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val caption = metricCaptionStyle()
    val shape = appSkinRoundedShape(14f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown-progress")
            .background(colors.surfaceContainerLow, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) ProvideMarkdownTextStyle(TextStyle(fontWeight = FontWeight.SemiBold), title)
        for (item in spec.rows) {
            val accent = if (item.note != null && item.note.tone != MetricChangeTone.NEUTRAL) {
                metricToneColor(item.note.tone)
            } else {
                colors.primary
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkdownInlineContent(item.labelCell.content, Modifier.weight(1f), style = TextStyle(fontWeight = FontWeight.Medium))
                    Text(
                        text = item.displayValue,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(appSkinRoundedShape(99f))
                        .background(colors.surfaceContainerHighest),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(item.ratio.toFloat().coerceIn(0.02f, 1f))
                            .clip(appSkinRoundedShape(99f))
                            .background(accent),
                    )
                }
                item.note?.takeIf { it.text.isNotEmpty() }?.let { note ->
                    Text(
                        text = note.text,
                        style = caption.copy(color = metricToneColor(note.tone)),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RankingCards(spec: RankingSpec, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val caption = metricCaptionStyle()
    val shape = appSkinRoundedShape(14f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown-ranking")
            .background(colors.surfaceContainerLow, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (title != null) ProvideMarkdownTextStyle(TextStyle(fontWeight = FontWeight.SemiBold), title)
        spec.rows.forEachIndexed { idx, item ->
            val rankText = String.format(Locale.US, "%02d", idx + 1)
            val frac = (item.numericValue / spec.maxValue).toFloat().coerceIn(0.03f, 1f)
            val topHighlight = idx < 3
            val barColor = if (idx == 0) colors.primary else colors.primary.copy(alpha = if (topHighlight) 0.72f else 0.45f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(appSkinRoundedShape(6f))
                            .background(if (topHighlight) colors.primaryContainer else colors.surfaceContainerHighest)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = rankText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (topHighlight) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        )
                    }
                    MarkdownInlineContent(item.labelCell.content, Modifier.weight(1f), style = TextStyle(fontWeight = FontWeight.Medium))
                    item.tagCell?.let { tag ->
                        MarkdownInlineContent(tag.content, style = caption)
                    }
                    Text(
                        text = item.displayValue,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(appSkinRoundedShape(99f))
                        .background(colors.surfaceContainerHighest),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .clip(appSkinRoundedShape(99f))
                            .background(barColor),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SparklineCards(spec: SparklineSpec, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val caption = metricCaptionStyle()
    val shape = appSkinRoundedShape(14f)
    Column(
        modifier = Modifier.fillMaxWidth().testTag("markdown-sparkline"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (title != null) ProvideMarkdownTextStyle(TextStyle(fontWeight = FontWeight.SemiBold), title)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2,
        ) {
            for (item in spec.rows) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 140.dp)
                        .weight(1f)
                        .background(colors.primary.copy(alpha = 0.065f), shape)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MarkdownInlineContent(item.labelCell.content, style = caption)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = item.currentValue,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        item.change?.takeIf { it.text.isNotEmpty() }?.let { ch ->
                            Text(
                                text = ch.text,
                                style = caption.copy(
                                    color = metricToneColor(ch.tone),
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                    CompactSparklineCanvas(
                        values = item.values,
                        lineColor = colors.primary,
                        modifier = Modifier.fillMaxWidth().height(34.dp),
                        showDots = true,
                    )
                }
            }
        }
    }
}
