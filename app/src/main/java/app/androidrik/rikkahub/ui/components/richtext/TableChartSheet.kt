package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.bettertext.markdown.MarkdownBlock.Table

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TableChartSheet(table: Table, onDismiss: () -> Unit) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.markdown_table_chart), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                key(table) {
                    var loading by remember { mutableStateOf(true) }
                    var data by remember { mutableStateOf<MarkdownTableChart?>(null) }
                    LaunchedEffect(table) {
                        data = withContext(Dispatchers.Default) { table.toTableChart() }
                        loading = false
                    }
                    val chart = data
                    when {
                        loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        chart == null -> Text(stringResource(R.string.markdown_table_not_numeric))
                        else -> ChartOptions(chart)
                    }
                }
            }
        }
    }
}

private val styleLabels = listOf(
    ChartStyle.Bar to R.string.markdown_chart_bar,
    ChartStyle.Line to R.string.markdown_chart_line,
    ChartStyle.Area to R.string.markdown_chart_area,
    ChartStyle.Step to R.string.markdown_chart_step,
    ChartStyle.StackedBar to R.string.markdown_chart_stack,
)

@Composable
private fun ChartOptions(chart: MarkdownTableChart) {
    var indices by remember(chart) { mutableStateOf(setOf(chart.columns.first().index)) }
    var style by remember { mutableStateOf(ChartStyle.Bar) }
    val fields = remember(indices) { chart.columns.filter { it.index in indices } }
    var unitsConfirmed by remember(indices) { mutableStateOf(false) }
    var percentConfirmed by remember(indices, style) { mutableStateOf(false) }
    val status = remember(fields, style, unitsConfirmed, percentConfirmed) {
        evaluateSelection(fields, style, unitsConfirmed, percentConfirmed)
    }
    if (status == SelectionStatus.Ready) {
        if (style == ChartStyle.StackedBar && fields.first().unit == ColumnUnit.Percent &&
            remember(fields) { fields.invalidComposition() }
        ) Text(stringResource(R.string.chart_bad_composition), color = MaterialTheme.colorScheme.error)
        val spec = remember(fields, style) { checkNotNull(chart.chart(style, fields, unitsConfirmed, percentConfirmed)) }
        key(style, indices) { ChartCard(spec, Modifier.testTag("table-chart-${style.wireName}")) }
    } else if (status == SelectionStatus.Overflow) {
        Text(stringResource(R.string.markdown_chart_overflow), color = MaterialTheme.colorScheme.error)
    } else {
        val percent = status == SelectionStatus.ConfirmPercent
        Text(stringResource(if (percent) R.string.chart_confirm_percent else R.string.chart_confirm_units))
        if (percent && remember(fields) { fields.invalidComposition() }) {
            Text(stringResource(R.string.chart_bad_composition), color = MaterialTheme.colorScheme.error)
        }
        FlowRow {
            Button(onClick = { if (percent) percentConfirmed = true else unitsConfirmed = true },
                modifier = Modifier.testTag("chart-confirm")) { Text(stringResource(R.string.chart_continue)) }
            TextButton(onClick = {
                indices = setOf(fields.first().index)
                style = ChartStyle.Bar
            }) { Text(stringResource(R.string.chart_single)) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((option, label) in styleLabels) {
            if (option == ChartStyle.StackedBar && fields.size < 2) continue
            FilterChip(style == option, { style = option }, { Text(stringResource(label)) })
        }
    }
    if (chart.columns.size > 1) {
        Text(stringResource(R.string.markdown_chart_columns), style = MaterialTheme.typography.titleSmall)
        if (chart.columns.any { it.unit != fields.first().unit }) {
            Text(stringResource(R.string.chart_conflict), style = MaterialTheme.typography.bodySmall)
        }
        chart.columns.forEach { column ->
            val checked = column.index in indices
            val compatible = fields.first().unit == column.unit
            val label = when (val unit = column.unit) {
                ColumnUnit.Unknown -> stringResource(R.string.chart_unknown)
                ColumnUnit.Percent -> "%"
                is ColumnUnit.Known -> unit.symbol
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = checked,
                    enabled = if (checked) indices.size > 1 else compatible && indices.size < app.androidrik.rikkahub.data.charts.ChartModel.MAX_SERIES,
                    onClick = {
                        indices = if (checked) indices - column.index else indices + column.index
                        if (indices.size == 1 && style == ChartStyle.StackedBar) style = ChartStyle.Bar
                    },
                    label = { Text("${column.index + 1} · ${column.name} · $label") },
                    modifier = Modifier.weight(1f, fill = false).testTag("chart-column-${column.index}"),
                )
                if (!checked || indices.size > 1) {
                    TextButton(onClick = {
                        indices = setOf(column.index)
                        if (style == ChartStyle.StackedBar) style = ChartStyle.Bar
                    }, modifier = Modifier.testTag("chart-only-${column.index}")) {
                        Text(stringResource(R.string.chart_only))
                    }
                }
            }
        }
    }
    if (chart.skipped > 0) {
        Text(stringResource(R.string.markdown_chart_skipped, chart.skipped), style = MaterialTheme.typography.bodySmall)
    }
}
