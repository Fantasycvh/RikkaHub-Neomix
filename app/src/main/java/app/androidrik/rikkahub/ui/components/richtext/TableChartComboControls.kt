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
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle

internal fun MarkdownTableChart.startCombo(config: TableChartConfig): TableChartConfig {
    val candidates = allNumericColumns.filter { it.index != config.xColumnIndex }
    if (candidates.size < 2) return config
    val selected = candidates.filter { it.index in config.yColumnIndices }
    val bars = selected.ifEmpty { listOf(candidates.first()) }.take(minOf(candidates.size - 1, ChartModel.MAX_SERIES - 1))
    val line = candidates.first { it !in bars }
    return config.copy(
        style = ChartStyle.Combo,
        yColumnIndices = bars.map { it.index }.toSet(),
        comboLineColumnIndices = setOf(line.index),
        hiddenSeries = emptySet(),
        unitsConfirmed = false,
        percentConfirmed = false,
    )
}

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

    androidx.compose.material3.TextButton(
        onClick = {
            onConfigChange(config.copy(
                yColumnIndices = config.comboLineColumnIndices,
                comboLineColumnIndices = config.yColumnIndices,
                hiddenSeries = emptySet(), unitsConfirmed = false, percentConfirmed = false,
            ))
        },
        modifier = Modifier.testTag("chart-combo-swap"),
    ) { Text(stringResource(R.string.table_chart_swap)) }
    val canAdd = config.yColumnIndices.size + config.comboLineColumnIndices.size < ChartModel.MAX_SERIES
    val barSelected = candidates.filter { it.index in config.yColumnIndices }
    val barAnchorUnit = barSelected.firstOrNull()?.unit
    Text(stringResource(R.string.table_chart_combo_bar_cols), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { col ->
            val checked = col.index in config.yColumnIndices
            val inLine = col.index in config.comboLineColumnIndices
            val sameBarUnit = barAnchorUnit == null || col.unit == barAnchorUnit
            val canToggle = if (checked) config.yColumnIndices.size > 1 else !inLine && (barSelected.size == 1 || sameBarUnit && canAdd)
            FilterChip(
                selected = checked,
                enabled = canToggle,
                onClick = {
                    val nextBar = when {
                        checked -> config.yColumnIndices - col.index
                        !sameBarUnit || !canAdd -> setOf(col.index)
                        else -> config.yColumnIndices + col.index
                    }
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
    val sharedAxis = barAnchorUnit != null && barAnchorUnit != ColumnUnit.Unknown && barAnchorUnit == lineAnchorUnit
    Text(
        stringResource(if (sharedAxis) R.string.table_chart_combo_shared_line else R.string.table_chart_combo_line_cols),
        style = MaterialTheme.typography.titleSmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { col ->
            val checked = col.index in config.comboLineColumnIndices
            val inBar = col.index in config.yColumnIndices
            val sameLineUnit = lineAnchorUnit == null || col.unit == lineAnchorUnit
            val canToggle = if (checked) config.comboLineColumnIndices.size > 1 else !inBar && (lineSelected.size == 1 || sameLineUnit && canAdd)
            FilterChip(
                selected = checked,
                enabled = canToggle,
                onClick = {
                    val nextLine = when {
                        checked -> config.comboLineColumnIndices - col.index
                        !sameLineUnit || !canAdd -> setOf(col.index)
                        else -> config.comboLineColumnIndices + col.index
                    }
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
