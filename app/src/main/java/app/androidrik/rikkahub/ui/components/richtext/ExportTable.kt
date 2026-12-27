package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.rerere.bettertext.markdown.MarkdownBlock

/** A bitmap cannot scroll. Repeat the row key when the table needs more than one panel. */
internal fun exportTableColumns(count: Int): List<List<Int>> = when {
    count <= 0 -> emptyList()
    count <= 4 -> listOf((0 until count).toList())
    else -> (1 until count).chunked(3).map { listOf(0) + it }
}

@Composable
internal fun ExportTable(table: MarkdownBlock.Table, columnCount: Int) {
    val panels = remember(columnCount) { exportTableColumns(columnCount) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (columns in panels) {
            Column(modifier = Modifier.fillMaxWidth()) {
                for (row in -1 until table.rows.size) {
                    val header = row < 0
                    val cells = if (header) table.header else table.rows[row]
                    val background = when {
                        header -> MaterialTheme.colorScheme.surfaceVariant
                        row % 2 == 0 -> MaterialTheme.colorScheme.surfaceContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    Row(Modifier.fillMaxWidth().background(background)) {
                        for (index in columns) {
                            Box(Modifier.weight(1f).padding(4.dp)) {
                                cells.getOrNull(index)?.let { cell ->
                                    TableCellContent(
                                        cell = cell,
                                        columnAlign = table.alignments.getOrNull(index),
                                        fontWeight = if (header) FontWeight.SemiBold else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
