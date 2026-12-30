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

@Composable
internal fun WaterfallColumns(chart: MarkdownTableChart, config: TableChartConfig, change: (TableChartConfig) -> Unit) {
    Text(stringResource(R.string.markdown_chart_columns), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chart.allNumericColumns.forEach { col ->
            FilterChip(
                selected = col.index in config.yColumnIndices,
                onClick = { change(config.copy(yColumnIndices = setOf(col.index))) },
                modifier = Modifier.testTag("waterfall-value-${col.index}"),
                label = { Text(col.name) },
            )
        }
    }
    val candidates = chart.allAxisColumns.filter { it.index !in config.yColumnIndices }
    if (candidates.size > 1) {
        Text(stringResource(R.string.table_chart_x_axis), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            candidates.forEach { col ->
                FilterChip(
                    selected = col.index == config.xColumnIndex,
                    onClick = { change(config.copy(xColumnIndex = col.index)) },
                    modifier = Modifier.testTag("waterfall-label-${col.index}"),
                    label = { Text(col.name) },
                )
            }
        }
    }
    Text(stringResource(R.string.chart_waterfall_order), style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = config.roleColumnIndex == null,
            onClick = { change(config.copy(roleColumnIndex = null)) },
            label = { Text(stringResource(R.string.chart_delta)) },
        )
        candidates.filter { it.index != config.xColumnIndex }.forEach { col ->
            FilterChip(
                selected = col.index == config.roleColumnIndex,
                onClick = { change(config.copy(roleColumnIndex = col.index)) },
                modifier = Modifier.testTag("waterfall-role-${col.index}"),
                label = { Text(col.name) },
            )
        }
    }
}
