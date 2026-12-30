package app.androidrik.rikkahub.ui.components.charts

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.Density
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.visual.CopySource
import app.androidrik.rikkahub.ui.components.visual.VisualAction
import app.androidrik.rikkahub.ui.components.visual.VisualFrame
import app.androidrik.rikkahub.ui.components.visual.VisualMenu
import app.androidrik.rikkahub.ui.components.visual.rememberVisualReader
import app.androidrik.rikkahub.data.charts.asChartArguments
import app.androidrik.rikkahub.data.charts.CHART_DEFAULT_PALETTE_ARGB
import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import java.util.Locale

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.ChartLineData01
import me.rerere.hugeicons.stroke.ChartScatter
import me.rerere.hugeicons.stroke.GridTable
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.isStatistical

enum class ChartDisplayMode { Chart, Table }

/**
 * 图表卡片: 标题、图表/表格切换、图例系列开关、交互取值提示条与绘图区
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartCard(
    spec: ChartModel,
    modifier: Modifier = Modifier,
    initialMode: ChartDisplayMode = ChartDisplayMode.Chart,
    hiddenSeries: Set<Int>? = null,
    onHiddenSeriesChange: ((Set<Int>) -> Unit)? = null,
    interactive: Boolean = true,
) {
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var internalHidden by remember(spec) { mutableStateOf(emptySet<Int>()) }
    val activeHidden = hiddenSeries ?: internalHidden
    val setHidden: (Set<Int>) -> Unit = { next ->
        if (onHiddenSeriesChange != null) onHiddenSeriesChange(next) else internalHidden = next
    }
    val (visibleSpec, keptOriginalIndices) = remember(spec, activeHidden) {
        filterVisibleSeries(spec, activeHidden)
    }
    val allColors = remember(spec) { spec.seriesColors() }
    val allSeriesNames = spec.series.mapIndexed { index, series ->
        series.name ?: stringResource(R.string.chart_series_name, index + 1)
    }
    val visibleColors = remember(keptOriginalIndices, allColors) {
        keptOriginalIndices.map { allColors[it] }
    }
    val visibleSeriesNames = remember(keptOriginalIndices, allSeriesNames) {
        keptOriginalIndices.map { allSeriesNames[it] }
    }
    val isExport = LocalExportContext.current
    val canInteract = interactive && !isExport
    var selection by remember(visibleSpec, mode, canInteract) { mutableStateOf<ChartSelection?>(null) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = appSkinRoundedShape(16f),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val sampleTitle = if (spec.style == ChartStyle.Histogram) spec.xAxis.title ?: spec.series.first().name else null
                    (spec.title ?: sampleTitle)?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (mode == ChartDisplayMode.Chart) {
                        val rightTitle = visibleSpec.y2Axis?.title?.takeIf {
                            visibleSpec.style == ChartStyle.Combo && visibleSpec.series.any { s -> s.yAxisIndex == 1 }
                        }
                        if (visibleSpec.yAxis.title != null || rightTitle != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = visibleSpec.yAxis.title.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (rightTitle != null) {
                                    Text(
                                        text = rightTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!isExport) {
                    ChartModeToggle(
                        style = spec.style,
                        mode = mode,
                        onModeChange = { mode = it },
                    )
                    ChartReaderMenu(spec = visibleSpec, fullSourceSpec = spec)
                }
            }

            when {
                mode == ChartDisplayMode.Chart && spec.style.isStatistical -> StatisticalPlot(visibleSpec, canInteract)
                mode == ChartDisplayMode.Chart -> {
                    if (canInteract) {
                        selection?.let { active ->
                            ChartSelectionReadoutBar(
                                selection = active,
                                onDismiss = { selection = null },
                            )
                        }
                    }
                    ChartPlot(
                        spec = visibleSpec,
                        colors = visibleColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(chartHeightDp(visibleSpec).dp),
                        interactive = canInteract,
                        seriesNames = visibleSeriesNames,
                        selection = selection,
                        onSelectionChange = { selection = it },
                    )
                    spec.xAxis.title?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) {
                        val values = spec.series.firstOrNull()?.values.orEmpty()
                        val total = values.sum().takeIf { it > 0.0 } ?: 1.0
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            values.forEachIndexed { sliceIdx, sliceVal ->
                                val pctText = String.format(Locale.US, "%.1f%%", sliceVal / total * 100.0)
                                val sliceColorArgb = CHART_DEFAULT_PALETTE_ARGB[sliceIdx % CHART_DEFAULT_PALETTE_ARGB.size]
                                val isSelected = (selection as? ChartSelection.PointSelection)?.categoryIndex == sliceIdx
                                LegendItem(
                                    color = Color(sliceColorArgb),
                                    label = "${spec.categoryLabel(sliceIdx)} · $pctText",
                                    hidden = false,
                                    enabled = canInteract,
                                    modifier = Modifier.testTag("chart-legend-$sliceIdx"),
                                    onClick = if (canInteract) {
                                        {
                                            selection = if (isSelected) null else ChartSelection.PointSelection(
                                                seriesIndex = 0,
                                                categoryIndex = sliceIdx,
                                                categoryLabel = spec.categoryLabel(sliceIdx),
                                                seriesName = visibleSeriesNames.firstOrNull() ?: spec.series.first().name ?: "Series 1",
                                                valueText = "${formatChartNumber(sliceVal, spec.yAxis.format)} ($pctText)",
                                                totalText = formatChartNumber(total, spec.yAxis.format),
                                                pointX = 0f,
                                                pointY = 0f,
                                                colorArgb = sliceColorArgb,
                                            )
                                        }
                                    } else null,
                                )
                            }
                        }
                    }
                }
                else -> ChartTable(
                    spec = visibleSpec, colors = visibleColors, seriesNames = visibleSeriesNames,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val showLegend = when (spec.style) {
                ChartStyle.Pie, ChartStyle.Donut -> false
                ChartStyle.Boxplot -> spec.series.size > 1
                ChartStyle.Bubble -> spec.series.size > 1 ||
                    spec.series.single().name?.let { it != spec.yAxis.title } == true
                else -> !spec.style.isStatistical && (spec.series.size > 1 || spec.series.any { it.name != null })
            }
            if (mode == ChartDisplayMode.Chart && showLegend) {
                val canToggleSeries = canInteract && spec.series.size > 1
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    spec.series.indices.forEach { index ->
                        val isHidden = index in activeHidden
                        val visibleCount = spec.series.size - activeHidden.size
                        val canToggleThis = canToggleSeries && (isHidden || visibleCount > 1)
                        LegendItem(
                            color = allColors[index],
                            label = allSeriesNames[index],
                            hidden = isHidden,
                            enabled = canToggleThis,
                            modifier = Modifier.testTag("chart-legend-$index"),
                            onClick = if (canToggleSeries) {
                                {
                                    if (canToggleThis) {
                                        setHidden(if (isHidden) activeHidden - index else activeHidden + index)
                                    }
                                }
                            } else null,
                        )
                    }
                }
            }
        }
    }
}

internal fun chartHeightDp(spec: ChartModel): Int {
    val categories = maxOf(spec.xAxis.data.size, spec.series.maxOfOrNull { maxOf(it.points.size, it.values.size) } ?: 0)
    if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut || spec.style == ChartStyle.Radar) {
        return if (categories > 6) 260 else 240
    }
    if (spec.style == ChartStyle.HorizontalBar) {
        return (180 + categories * (18 + spec.series.size * 8)).coerceIn(180, 380)
    }
    val axisLines = listOf(spec.xAxis, spec.yAxis).sumOf { it.title?.lines()?.size ?: 0 }
    val legendRows = spec.series.sumOf { (it.name?.length ?: 8).coerceAtLeast(8) } / 32
    return (160 + categories.coerceAtMost(24) * 5 + (spec.series.size - 1) * 12 +
        axisLines * 8 + legendRows * 10).coerceIn(160, 380)
}

@Composable
private fun ChartReaderMenu(spec: ChartModel, fullSourceSpec: ChartModel = spec) {
    val activity = LocalActivity.current ?: return
    val scope = rememberCoroutineScope()
    val palette = MaterialTheme.colorScheme
    val source = remember(fullSourceSpec) { fullSourceSpec.asChartArguments().toString() }
    val read = rememberVisualReader(spec, spec.title ?: "Chart", source) {
        val image = BitmapComposer(scope).composableToBitmap(activity, width = if (spec.style.isStatistical) 640.dp else 360.dp, screenDensity = Density(activity)) {
            CompositionLocalProvider(LocalExportContext provides true) {
                MaterialTheme(colorScheme = palette) { ChartCard(spec, interactive = false) }
            }
        }
        VisualFrame(image)
    }
    VisualMenu { close ->
        VisualAction(R.string.card_action_fullscreen, close, read)
        CopySource(source, close)
    }
}

@Composable
private fun ChartSelectionReadoutBar(
    selection: ChartSelection,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chart-readout")
            .clip(appSkinRoundedShape(10f))
            .clickable(onClick = onDismiss),
        shape = appSkinRoundedShape(10f),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (selection) {
                is ChartSelection.PointSelection -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(Color(selection.colorArgb), RoundedCornerShape(2.dp)),
                        )
                        val summary = buildString {
                            if (selection.xValueText != null) {
                                append("${selection.seriesName}: (${selection.xValueText}, ${selection.valueText})")
                            } else {
                                append("${selection.categoryLabel} · ${selection.seriesName}: ${selection.valueText}")
                            }
                            if (selection.totalText != null) {
                                append("  (")
                                append(stringResource(R.string.chart_readout_total, selection.totalText))
                                append(")")
                            }
                        }
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                is ChartSelection.CategoryCrosshair -> {
                    Text(
                        text = selection.categoryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        selection.entries.forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(Color(entry.colorArgb), RoundedCornerShape(2.dp)),
                                )
                                Text(
                                    text = "${entry.name}: ${entry.valueText}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    selection.positiveTotalText?.let { posTotal ->
                        Text(
                            text = stringResource(R.string.chart_readout_total, posTotal),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    selection.negativeTotalText?.let { negTotal ->
                        Text(
                            text = stringResource(R.string.chart_readout_total, negTotal),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    enabled: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val itemModifier = modifier
        .clip(appSkinRoundedShape(6f))
        .let { if (onClick != null) it.clickable(enabled = enabled, onClick = onClick) else it }
        .padding(horizontal = 4.dp, vertical = 2.dp)
        .alpha(if (hidden) 0.42f else 1f)
    Row(
        modifier = itemModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(2.dp))
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            textDecoration = if (hidden) TextDecoration.LineThrough else TextDecoration.None,
        )
    }
}

@Composable
private fun ChartModeToggle(
    style: ChartStyle,
    mode: ChartDisplayMode,
    onModeChange: (ChartDisplayMode) -> Unit,
) {
    Surface(
        shape = appSkinRoundedShape(8f),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ChartModeButton(
                icon = when (style) {
                    ChartStyle.Line, ChartStyle.Step, ChartStyle.Area, ChartStyle.Radar -> HugeIcons.ChartLineData01
                    ChartStyle.Bar, ChartStyle.StackedBar, ChartStyle.HorizontalBar,
                    ChartStyle.StackedPercentBar, ChartStyle.Combo, ChartStyle.Boxplot, ChartStyle.Waterfall, ChartStyle.Histogram -> HugeIcons.ChartColumn
                    ChartStyle.Heatmap -> HugeIcons.GridTable
                    ChartStyle.Scatter, ChartStyle.Bubble, ChartStyle.Pie, ChartStyle.Donut -> HugeIcons.ChartScatter
                },
                contentDescription = stringResource(R.string.chart_mode_chart),
                selected = mode == ChartDisplayMode.Chart,
                onClick = { onModeChange(ChartDisplayMode.Chart) },
            )
            ChartModeButton(
                // fork 的 hugeicons 1.3 无 Table 图标(上游 1.5), 用 GridTable 代替
                icon = HugeIcons.GridTable,
                contentDescription = stringResource(R.string.chart_mode_table),
                selected = mode == ChartDisplayMode.Table,
                onClick = { onModeChange(ChartDisplayMode.Table) },
            )
        }
    }
}

@Composable
private fun ChartModeButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    // 不用 Surface(onClick): 它会强制 48dp 最小触控尺寸, 把紧凑的切换条撑大
    val shape = appSkinRoundedShape(6f)
    Box(
        modifier = Modifier
            .then(if (selected) Modifier.shadow(1.dp, shape) else Modifier)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(14.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ChartCardBarPreview() {
    MaterialTheme {
        ChartCard(
            spec = ChartModel(
                style = ChartStyle.Bar,
                title = "示例：各语言项目的平均构建时间（虚构数据）",
                xAxis = ChartAxis(data = listOf("Go", "Rust", "TypeScript", "Kotlin", "C++")),
                yAxis = ChartAxis(title = "秒"),
                series = listOf(
                    ChartSeries(name = "冷构建", values = listOf(12.0, 85.0, 20.0, 64.0, 110.0)),
                    ChartSeries(name = "增量构建", values = listOf(2.0, 9.0, 4.0, 11.0, 15.0)),
                ),
            ),
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ChartCardLinePreview() {
    MaterialTheme {
        ChartCard(
            spec = ChartModel(
                style = ChartStyle.Line,
                title = "月活跃用户",
                xAxis = ChartAxis(data = listOf("1月", "2月", "3月", "4月", "5月", "6月")),
                yAxis = ChartAxis(title = "万人", format = ".1f"),
                series = listOf(
                    ChartSeries(name = "Android", values = listOf(12.5, 14.1, 15.8, 15.2, 17.9, 19.4)),
                    ChartSeries(name = "iOS", values = listOf(8.2, 8.9, 9.4, 10.8, 11.1, 12.6)),
                ),
            ),
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ChartCardScatterPreview() {
    MaterialTheme {
        ChartCard(
            spec = ChartModel(
                style = ChartStyle.Scatter,
                title = "身高与体重",
                xAxis = ChartAxis(title = "身高 (cm)"),
                yAxis = ChartAxis(title = "体重 (kg)"),
                series = listOf(
                    ChartSeries(
                        name = "样本",
                        points = listOf(
                            ChartPoint(160.0, 52.0), ChartPoint(165.0, 58.0), ChartPoint(170.0, 63.0),
                            ChartPoint(175.0, 70.0), ChartPoint(180.0, 76.0), ChartPoint(172.0, 61.0),
                        ),
                    ),
                ),
            ),
            modifier = Modifier.padding(16.dp),
        )
    }
}
