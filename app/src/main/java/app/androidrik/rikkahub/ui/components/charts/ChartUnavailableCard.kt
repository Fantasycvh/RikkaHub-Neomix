package app.androidrik.rikkahub.ui.components.charts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartRecovery
import app.androidrik.rikkahub.data.charts.RecoveredPointSeries
import app.androidrik.rikkahub.data.charts.RecoveredValueSeries
import app.androidrik.rikkahub.data.charts.ResolvedChartContent
import app.androidrik.rikkahub.data.charts.resolveChartContent
import app.androidrik.rikkahub.ui.components.table.DataTable
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02

/**
 * 工具调用 `chart_display` 的原生展示与失败兜底（聊天消息与 PNG 长图共用）。
 *
 * 合法参数由共享 [app.androidrik.rikkahub.data.charts.ChartModel] 驱动原生图表；
 * 历史坏数据进入可见的错误卡与原始数据核对区，绝不走 `spec?.let` 后静默消失。
 */
@Composable
fun ChartBlockContent(
    rawArguments: String,
    modifier: Modifier = Modifier,
) {
    val resolved = remember(rawArguments) { resolveChartContent(rawArguments) }
    when (resolved) {
        is ResolvedChartContent.Renderable -> ChartCard(spec = resolved.model, modifier = modifier)
        is ResolvedChartContent.Unavailable -> ChartUnavailableCard(resolved, modifier)
    }
}

@Composable
private fun ChartUnavailableCard(
    state: ResolvedChartContent.Unavailable,
    modifier: Modifier = Modifier,
) {
    // 有可核对表格时原文默认折叠；只能看原文的损坏输入则直接展开，确保数据不是“要猜在哪里”。
    var rawExpanded by rememberSaveable(state.rawArguments) {
        mutableStateOf(state.recovery == null)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = appSkinRoundedShape(16f),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Alert02,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    state.recovery?.title?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = stringResource(R.string.chart_unavailable_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.chart_unavailable_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.chart_unavailable_reason, state.message),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.recovery?.let { recovery ->
                RecoveryTable(recovery)
                Text(
                    text = stringResource(R.string.chart_recovery_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (recovery.displayedRowCount < recovery.totalRowCount) {
                    Text(
                        text = stringResource(
                            R.string.chart_recovery_truncated,
                            recovery.displayedRowCount,
                            recovery.totalRowCount,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = { rawExpanded = !rawExpanded },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(
                        if (rawExpanded) R.string.chart_saved_arguments_hide else R.string.chart_saved_arguments_show
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (rawExpanded) {
                val prettyRaw = remember(state.rawArguments) { prettyChartArguments(state.rawArguments) }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = appSkinRoundedShape(8f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = prettyRaw.ifBlank { stringResource(R.string.chart_saved_arguments_empty) },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryTable(recovery: ChartRecovery) {
    when (recovery) {
        is ChartRecovery.Values -> RecoveryValuesTable(recovery)
        is ChartRecovery.Points -> RecoveryPointsTable(recovery)
    }
}

@Composable
private fun RecoveryValuesTable(data: ChartRecovery.Values) {
    val header = data.xAxisTitle.orEmpty()
    val headers = listOf(header) + data.series.mapIndexed { index, series ->
        series.name ?: stringResource(R.string.chart_series_name, index + 1)
    }
    val rows = List(data.displayedRowCount) { row ->
        val label = data.xLabels?.getOrNull(row) ?: (row + 1).toString()
        listOf(label) + data.series.map { it.values.getOrNull(row) ?: "—" }
    }
    RecoveryGrid(headers = headers, rows = rows, numericFromColumn = 1)
}

@Composable
private fun RecoveryPointsTable(data: ChartRecovery.Points) {
    val seriesHeader = stringResource(R.string.chart_series)
    val headers = listOf(seriesHeader, data.xAxisTitle ?: "x", data.yAxisTitle ?: "y")
    val rows = buildList {
        data.series.forEachIndexed { index, series ->
            val name = series.name ?: stringResource(R.string.chart_series_name, index + 1)
            series.points.forEach { point ->
                add(listOf(name, point.x ?: "—", point.y ?: "—"))
            }
        }
    }
    RecoveryGrid(headers = headers, rows = rows, numericFromColumn = 1)
}

@Composable
private fun RecoveryGrid(
    headers: List<String>,
    rows: List<List<String>>,
    numericFromColumn: Int,
) {
    DataTable(
        headers = headers.map { title ->
            @Composable {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        rows = rows.map { row ->
            row.mapIndexed { columnIndex, cell ->
                val numeric = columnIndex >= numericFromColumn
                @Composable {
                    Text(
                        text = cell,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = if (numeric) TextAlign.End else TextAlign.Start,
                    )
                }
            }
        },
        cellPadding = 6.dp,
        columnMinWidths = headers.indices.map { if (it >= numericFromColumn) 64.dp else 56.dp },
        columnMaxWidths = headers.indices.map { if (it >= numericFromColumn) Dp.Infinity else 200.dp },
        columnAlignments = headers.indices.map {
            if (it >= numericFromColumn) Alignment.CenterEnd else Alignment.CenterStart
        },
        enableVerticalScroll = true,
        stickyHeader = true,
        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
    )
}

private val PrettyChartJson = Json { prettyPrint = true }

private fun prettyChartArguments(raw: String): String = try {
    val element = Json.parseToJsonElement(raw)
    PrettyChartJson.encodeToString(JsonElement.serializer(), element)
} catch (_: Exception) {
    raw.trim()
}
