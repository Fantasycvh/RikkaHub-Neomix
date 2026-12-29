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
    var selected by remember(chart) { mutableStateOf(if (chart.canCombine) null else chart.columns.first()) }
    var style by remember { mutableStateOf(ChartStyle.Bar) }
    val spec = remember(chart, selected, style) { chart.chart(style, selected) }
    if (spec != null) {
        key(style, selected?.index) {
            ChartCard(spec, Modifier.testTag("table-chart-${style.wireName}"))
        }
    } else {
        Text(stringResource(R.string.markdown_chart_overflow), color = MaterialTheme.colorScheme.error)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((option, label) in styleLabels) {
            if (option == ChartStyle.StackedBar && selected != null) continue
            FilterChip(style == option, { style = option }, { Text(stringResource(label)) })
        }
    }
    if (chart.columns.size > 1) {
        Text(stringResource(R.string.markdown_chart_columns), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (chart.canCombine) {
                FilterChip(selected == null, { selected = null }, { Text(stringResource(R.string.markdown_chart_all)) })
            }
            chart.columns.forEach { column ->
                FilterChip(selected == column, {
                    if (style == ChartStyle.StackedBar) style = ChartStyle.Bar
                    selected = column
                }, { Text("${column.index + 1} · ${column.name}") })
            }
        }
    }
    if (chart.skipped > 0) {
        Text(stringResource(R.string.markdown_chart_skipped, chart.skipped), style = MaterialTheme.typography.bodySmall)
    }
}
