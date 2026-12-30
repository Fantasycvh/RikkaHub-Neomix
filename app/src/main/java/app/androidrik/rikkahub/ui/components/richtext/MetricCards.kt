package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import kotlin.math.abs
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.plainText

internal const val MAX_METRICS = 12

internal enum class MetricChangeTone { NEUTRAL, GOOD, BAD }

internal data class MetricChangeDisplay(
    val text: String,
    val tone: MetricChangeTone,
)

private val CHANGE_TAG_REGEX = Regex("""(?i)\s*\[(good|bad)]\s*""")
private val SERIES_SPLIT_REGEX = Regex("""[\s,;]+""")

internal fun parseMetricSemanticChange(raw: String): MetricChangeDisplay {
    var tone = MetricChangeTone.NEUTRAL
    val cleaned = CHANGE_TAG_REGEX.replace(raw) { match ->
        tone = if (match.groupValues[1].equals("good", ignoreCase = true)) {
            MetricChangeTone.GOOD
        } else {
            MetricChangeTone.BAD
        }
        " "
    }.trim()
    return MetricChangeDisplay(text = cleaned, tone = tone)
}

internal fun parseSparklineValues(
    raw: String,
    minCount: Int = 3,
    maxCount: Int = 30,
): List<Double>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val tokens = trimmed.split(SERIES_SPLIT_REGEX).filter { it.isNotEmpty() }
    if (tokens.size !in minCount..maxCount) return null
    val values = ArrayList<Double>(tokens.size)
    for (token in tokens) {
        val normalized = token.replace('−', '-')
        val v = normalized.toDoubleOrNull() ?: return null
        if (!v.isFinite() || abs(v) > ChartModel.MAX_ABS_VALUE) return null
        values += v
    }
    return values
}

/** An incomplete or mixed container keeps all of its children in the normal Markdown renderer. */
internal fun CustomContainer.metricTable(): Table? {
    if (name != "metrics" || !closed) return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.size !in 2..4 || table.rows.size !in 1..MAX_METRICS) return null
    return table.takeIf {
        it.rows.all { row ->
            row.size == table.header.size && row.all { cell -> readableChartContent(cell.content) } &&
                row[0].content.plainText().isNotBlank() &&
                row[1].content.plainText().isNotBlank()
        }
    }
}

@Composable
internal fun metricToneColor(tone: MetricChangeTone): Color {
    val dark = LocalDarkMode.current
    return when (tone) {
        MetricChangeTone.GOOD -> if (dark) Color(0xFF5CD69C) else Color(0xFF1B8A5A)
        MetricChangeTone.BAD -> MaterialTheme.colorScheme.error
        MetricChangeTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
internal fun metricCaptionStyle(): TextStyle {
    val base = LocalTextStyle.current.fontSize
    val size = if (base.isSp) base * 0.86f else 12.sp
    return TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = size)
}

@Composable
internal fun MetricCards(table: Table, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val caption = metricCaptionStyle()
    val shape = appSkinRoundedShape(14f)
    Column(Modifier.fillMaxWidth().testTag("markdown-metrics"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) ProvideMarkdownTextStyle(TextStyle(fontWeight = FontWeight.SemiBold), title)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            table.header.forEachIndexed { index, cell ->
                if (index != 0) MarkdownInlineContent(listOf(MarkdownInline.Text("·")), style = caption)
                MarkdownInlineContent(cell.content, Modifier.weight(1f, fill = false), caption)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2,
        ) {
            for (row in table.rows) {
                Column(
                    Modifier.widthIn(min = 136.dp).weight(1f)
                        .background(colors.primary.copy(alpha = .075f), shape).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MarkdownInlineContent(row[0].content, style = caption)
                    MarkdownInlineContent(row[1].content, style = TextStyle(
                        fontSize = 1.3.em, fontWeight = FontWeight.Bold, color = colors.primary,
                    ))
                    row.getOrNull(2)?.let { cell ->
                        val change = parseMetricSemanticChange(cell.content.plainText())
                        if (change.tone == MetricChangeTone.NEUTRAL) {
                            MarkdownInlineContent(cell.content, style = caption)
                        } else {
                            Text(
                                text = change.text,
                                style = caption.copy(
                                    color = metricToneColor(change.tone),
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                        }
                    }
                    row.getOrNull(3)?.let { extra ->
                        val spark = parseSparklineValues(extra.content.plainText())
                        if (spark != null) {
                            CompactSparklineCanvas(
                                values = spark,
                                lineColor = colors.primary,
                                modifier = Modifier.fillMaxWidth().height(26.dp).padding(top = 2.dp),
                            )
                        } else {
                            MarkdownInlineContent(extra.content, style = caption)
                        }
                    }
                }
            }
        }
    }
}
