package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.statisticsError

private val boundaryNumber = Regex("""[+-]?(?:\d+(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?""")

internal fun parseHistogramEdges(text: String, values: List<Double>): List<Double>? {
    if (text.length > 2048) return null
    val parts = text.replace('，', ',').replace('−', '-').split(',')
    if (parts.size !in 2..ChartModel.MAX_BINS + 1) return null
    val edges = parts.map { part ->
        val raw = part.trim()
        if (!boundaryNumber.matches(raw)) return null
        val v = raw.toDoubleOrNull() ?: return null
        if (v == 0.0 && raw.substringBefore('e').substringBefore('E').any { it in '1'..'9' }) return null
        v
    }
    val model = ChartModel(ChartStyle.Histogram, series = listOf(ChartSeries(values = values)), binEdges = edges)
    return edges.takeIf { model.statisticsError() == null }
}

@Composable
internal fun HistogramControls(sample: NumericColumn, applied: List<Double>, onApply: (List<Double>) -> Unit) {
    var editing by remember(sample.index) { mutableStateOf(false) }
    if (!editing) {
        TextButton(onClick = { editing = true }, modifier = Modifier.testTag("histogram-edit")) {
            Text(stringResource(R.string.chart_bin_edges))
        }
        if (applied.isNotEmpty()) {
            TextButton(onClick = { onApply(emptyList()) }) { Text(stringResource(R.string.chart_bins_auto)) }
        }
        return
    }
    // Editing does not change the plot or cached projection until explicitly applied.
    var draft by remember { mutableStateOf(applied.joinToString(", ", transform = ::exactChartValue)) }
    val edges = remember(draft, sample) { parseHistogramEdges(draft, sample.values) }
    OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= 2048) draft = it },
        singleLine = true,
        label = { Text(stringResource(R.string.chart_bin_edges)) },
        placeholder = { Text("0, 10, 20, 30") },
        isError = draft.isNotBlank() && edges == null,
        supportingText = { Text(stringResource(R.string.chart_bin_edges_error)) },
        modifier = Modifier.fillMaxWidth().testTag("histogram-edges"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            enabled = edges != null,
            onClick = { edges?.let(onApply); editing = false },
            modifier = Modifier.testTag("histogram-apply"),
        ) { Text(stringResource(R.string.common_confirm)) }
        TextButton(onClick = { editing = false }) { Text(stringResource(R.string.common_cancel)) }
    }
}
