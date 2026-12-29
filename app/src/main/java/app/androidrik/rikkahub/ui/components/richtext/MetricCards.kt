package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.ProvideMarkdownTextStyle
import me.rerere.bettertext.markdown.plainText

internal const val MAX_METRICS = 12

/** An incomplete or mixed container keeps all of its children in the normal Markdown renderer. */
internal fun CustomContainer.metricTable(): Table? {
    if (name != "metrics" || !closed) return null
    val table = children.singleOrNull() as? Table ?: return null
    if (table.header.size !in 2..3 || table.rows.size !in 1..MAX_METRICS) return null
    return table.takeIf {
        it.rows.all { row ->
            row.size == table.header.size && row[0].content.plainText().isNotBlank() &&
                row[1].content.plainText().isNotBlank()
        }
    }
}

@Composable
internal fun MetricCards(table: Table, title: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val caption = TextStyle(color = colors.onSurfaceVariant, fontSize = .88.em)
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
                    row.getOrNull(2)?.let { MarkdownInlineContent(it.content, style = caption) }
                }
            }
        }
    }
}
