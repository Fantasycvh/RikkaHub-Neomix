package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import java.math.MathContext
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.plainText
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal data class RatingRow(val label: String, val score: String, val ratio: Double, val note: String?)

private fun ratingRows(columns: Int, rows: List<List<String>>): List<RatingRow>? {
    if (columns !in 3..4 || rows.size !in 1..20) return null
    return rows.map { cells ->
        if (cells.size != columns || cells[0].isBlank()) return null
        val numbers = cells.subList(1, 3).map { raw ->
            if (raw.length > 100 || !progressNumberPattern.matches(raw)) return null
            val value = raw.replace(",", "").toBigDecimalOrNull() ?: return null
            if (value.scale() !in -400..500 || value.toDouble() > 1e300 ||
                value.signum() != 0 && value.toDouble() == 0.0) return null
            value
        }
        val (score, maximum) = numbers
        if (maximum.signum() <= 0 || score > maximum) return null
        RatingRow(cells[0], "${cells[1]} / ${cells[2]}", score.divide(maximum, MathContext.DECIMAL64).toDouble(),
            cells.getOrNull(3)?.takeIf { it.isNotBlank() })
    }
}

internal fun CustomContainer.ratingSpec(): List<RatingRow>? {
    if (!closed || name != "rating") return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.any { !readableChartContent(it.content) } || table.rows.size > 20) return null
    return ratingRows(table.header.size, table.rows.map { row ->
        row.map { if (readableChartContent(it.content)) it.content.plainText().trim() else return null }
    })
}

@Composable
internal fun RatingCards(rows: List<RatingRow>, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().testTag("markdown-rating")
            .background(colors.surfaceContainerLow, appSkinRoundedShape(14f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) ProvideMarkdownTextStyle(TextStyle(fontWeight = FontWeight.SemiBold), title)
        rows.forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(row.label, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    Text(row.score, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
                val ratio = row.ratio.toFloat()
                Box(Modifier.fillMaxWidth().height(7.dp).progressSemantics(ratio)
                    .clip(appSkinRoundedShape(10f)).background(colors.surfaceContainerHighest)) {
                    if (ratio > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(colors.primary))
                }
                row.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            }
        }
    }
}

internal fun tryConvertRatingHtml(
    doc: Document,
    quote: Element,
    body: List<Element>,
    title: (Element) -> Unit,
): Boolean {
    val table = body.singleOrNull()?.takeIf { it.normalName() == "table" } ?: return false
    if (table.selectFirst(".md-spoiler, img, sup, math, .math, kbd, br") != null) return false
    val rows = table.select("tbody tr")
    if (rows.size > 20) return false
    val data = ratingRows(table.select("thead th").size, rows.map { row -> row.children().map { it.text().trim() } })
        ?: return false
    quote.tagName("div").addClass("md-rating")
    title(quote)
    val list = doc.createElement("div").addClass("md-progress-list")
    for (row in data) {
        val item = list.appendElement("div")
        val head = item.appendElement("div").addClass("md-progress-head")
        head.appendElement("span").addClass("md-progress-label").text(row.label)
        head.appendElement("span").addClass("md-progress-val").text(row.score)
        item.appendChild(buildProgressSvgBar(doc, row.ratio, MetricChangeTone.NEUTRAL, minimum = 0.0))
        row.note?.let { item.appendElement("div").addClass("md-progress-note").text(it) }
    }
    quote.appendChild(list)
    return true
}
