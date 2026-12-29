package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TableChartComboControls(
    chart: MarkdownTableChart,
    config: TableChartConfig,
    onConfigChange: (TableChartConfig) -> Unit,
) {
    val candidates = chart.allNumericColumns.filter { it.index != config.xColumnIndex }
    if (candidates.size < 2) return
    val unknownLabel = stringResource(R.string.chart_unknown)

    fun unitLabel(col: NumericColumn): String = when (val u = col.unit) {
        ColumnUnit.Unknown -> unknownLabel
        ColumnUnit.Percent -> "%"
        is ColumnUnit.Known -> u.symbol
    }

    val barSelected = candidates.filter { it.index in config.yColumnIndices }
    val barAnchorUnit = barSelected.firstOrNull()?.unit
    Text(stringResource(R.string.table_chart_combo_bar_cols), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { col ->
            val checked = col.index in config.yColumnIndices
            val inLine = col.index in config.comboLineColumnIndices
            val sameBarUnit = barAnchorUnit == null || col.unit == barAnchorUnit
            val canToggle = if (checked) config.yColumnIndices.size > 1 else !inLine && sameBarUnit
            FilterChip(
                selected = checked,
                enabled = canToggle,
                onClick = {
                    val nextBar = if (checked) config.yColumnIndices - col.index else config.yColumnIndices + col.index
                    onConfigChange(
                        config.copy(
                            yColumnIndices = nextBar,
                            hiddenSeries = emptySet(),
                            unitsConfirmed = false,
                            percentConfirmed = false,
                        ),
                    )
                },
                label = { Text("${col.index + 1} · ${col.name} · ${unitLabel(col)}") },
                modifier = Modifier.testTag("chart-combo-bar-${col.index}"),
            )
        }
    }

    val lineSelected = candidates.filter { it.index in config.comboLineColumnIndices }
    val lineAnchorUnit = lineSelected.firstOrNull()?.unit
    Text(stringResource(R.string.table_chart_combo_line_cols), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { col ->
            val checked = col.index in config.comboLineColumnIndices
            val inBar = col.index in config.yColumnIndices
            val sameLineUnit = lineAnchorUnit == null || col.unit == lineAnchorUnit
            val canToggle = if (checked) config.comboLineColumnIndices.size > 1 else !inBar && sameLineUnit
            FilterChip(
                selected = checked,
                enabled = canToggle,
                onClick = {
                    val nextLine = if (checked) config.comboLineColumnIndices - col.index else config.comboLineColumnIndices + col.index
                    onConfigChange(
                        config.copy(
                            comboLineColumnIndices = nextLine,
                            hiddenSeries = emptySet(),
                            unitsConfirmed = false,
                            percentConfirmed = false,
                        ),
                    )
                },
                label = { Text("${col.index + 1} · ${col.name} · ${unitLabel(col)}") },
                modifier = Modifier.testTag("chart-combo-line-${col.index}"),
            )
        }
    }
}
