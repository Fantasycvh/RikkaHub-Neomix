package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R

/** Selecting an occupied column swaps the two roles, even with exactly three columns. */
@Composable
internal fun BubbleColumns(chart: MarkdownTableChart, config: TableChartConfig, change: (TableChartConfig) -> Unit) {
    val roles = listOf(config.xColumnIndex, config.yColumnIndices.single(), requireNotNull(config.sizeColumnIndex))
    listOf("X", "Y", stringResource(R.string.chart_size)).forEachIndexed { role, title ->
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chart.allNumericColumns.forEach { column ->
                FilterChip(
                    selected = roles[role] == column.index,
                    onClick = {
                        val next = roles.toMutableList()
                        val previous = roles.indexOf(column.index)
                        if (previous >= 0) next[previous] = roles[role]
                        next[role] = column.index
                        change(config.copy(xColumnIndex = next[0], yColumnIndices = setOf(next[1]), sizeColumnIndex = next[2]))
                    },
                    modifier = Modifier.testTag("bubble-$role-${column.index}"),
                    label = { Text(column.name) },
                )
            }
        }
    }
}
