package app.androidrik.rikkahub.ui.pages.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.provider.formatCost
import app.androidrik.ai.provider.formatCostMap
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.DeepSeekToolPricing
import app.androidrik.rikkahub.data.db.dao.SourceUsage
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import app.androidrik.rikkahub.utils.formatNumber
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.File01
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.Message01
import me.rerere.hugeicons.stroke.MoneyBag02
import me.rerere.hugeicons.stroke.PercentCircle
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.Upload02
import me.rerere.hugeicons.stroke.Zap
import org.koin.androidx.compose.koinViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters

// 排行里单独列出的条目数，其余并成「其他」
private const val RANKING_LIMIT = 8

@Composable
fun StatsPage(vm: StatsVM = koinViewModel()) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    var showRangePicker by rememberSaveable { mutableStateOf(false) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.stats_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        if (stats.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding + PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    HeatmapCard(
                        countsPerDay = when (stats.heatmapMetric) {
                            HeatmapMetric.REQUESTS -> stats.requestsPerDay.mapValues { it.value.toLong() }
                            HeatmapMetric.TOKENS -> stats.tokensPerDay
                        },
                        metric = stats.heatmapMetric,
                        onMetricChange = vm::setHeatmapMetric,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                item {
                    StatsGrid(
                        stats = stats,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                item {
                    UsageHeader(
                        filter = filter,
                        usage = usage,
                        onRangeChange = { option ->
                            if (option == UsageRange.CUSTOM) showRangePicker = true else vm.setRange(option)
                        },
                        onPickCustomRange = { showRangePicker = true },
                        onProviderChange = vm::setProviderFilter,
                        onModelChange = vm::setModelFilter,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp),
                    )
                }
                usage?.let { current ->
                    if (current.totals.promptTokens + current.totals.completionTokens == 0L) {
                        item {
                            EmptyUsageCard(modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    } else {
                        item {
                            UsageTotalsGrid(
                                usage = current,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                        if (current.points.isNotEmpty()) {
                            item {
                                UsageTrendCard(
                                    usage = current,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }
                        }
                        item {
                            ModelRankingCard(
                                models = current.models,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                        item {
                            SourceRankingCard(
                                sources = current.sources,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRangePicker) {
        CustomRangePickerSheet(
            initialStart = filter.customStart,
            initialEnd = filter.customEnd,
            onDismiss = { showRangePicker = false },
            onConfirm = { start, end ->
                vm.setCustomRange(start, end)
                showRangePicker = false
            },
        )
    }
}

/**
 * 自定义时间区间：M3 DateRangePicker 用整页 Dialog 承载。不能用 ModalBottomSheet——
 * 「查看上个月」的下滑手势会和 sheet 的下滑关闭冲突，月份一滚 sheet 就被关掉。
 * 下滑/返回关闭 = 放弃修改，保持原筛选。
 */
@Composable
private fun CustomRangePickerSheet(
    initialStart: LocalDate?,
    initialEnd: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, LocalDate) -> Unit,
) {
    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialStart?.toPickerUtcMillis(),
        initialSelectedEndDateMillis = initialEnd?.toPickerUtcMillis(),
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(CustomColors.topBarColors.containerColor),
            color = CustomColors.topBarColors.containerColor,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_page_filter_pick_range),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                DateRangePicker(
                    state = pickerState,
                    showModeToggle = false,
                    title = null,
                    headline = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        enabled = pickerState.selectedStartDateMillis != null &&
                            pickerState.selectedEndDateMillis != null,
                        onClick = {
                            val start = pickerState.selectedStartDateMillis?.toPickerLocalDate()
                            val end = pickerState.selectedEndDateMillis?.toPickerLocalDate()
                            if (start != null && end != null) onConfirm(start, end)
                        },
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                }
            }
        }
    }
}

// DateRangePicker 的 millis 以 UTC 当天零点为口径，与本地日期互转保持一致
private fun Long.toPickerLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun LocalDate.toPickerUtcMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

@Composable
private fun HeatmapCard(
    countsPerDay: Map<LocalDate, Long>,
    metric: HeatmapMetric,
    onMetricChange: (HeatmapMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_page_heatmap_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.align(Alignment.End)) {
                    HeatmapMetric.entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = metric == entry,
                            onClick = { onMetricChange(entry) },
                            shape = SegmentedButtonDefaults.itemShape(index, HeatmapMetric.entries.size),
                        ) {
                            Text(
                                text = stringResource(
                                    when (entry) {
                                        HeatmapMetric.REQUESTS -> R.string.stats_page_heatmap_metric_requests
                                        HeatmapMetric.TOKENS -> R.string.stats_page_heatmap_metric_tokens
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }

            ChatHeatmap(countsPerDay = countsPerDay)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.stats_page_heatmap_less),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(2.dp))
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { alpha ->
                    HeatmapCell(alpha = alpha, sizeDp = 10.dp)
                }
                Spacer(Modifier.width(2.dp))
                Text(
                    text = stringResource(R.string.stats_page_heatmap_more),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChatHeatmap(countsPerDay: Map<LocalDate, Long>) {
    val today = LocalDate.now()
    val startSunday = today
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        .minusWeeks(52)

    val numWeeks = 53
    // 四分位分档：只用相对活跃程度着色，不显示绝对数值（格子上放不下）
    val activeCounts = countsPerDay.values.filter { it > 0 }.sorted()
    val q1 = activeCounts.getOrElse((activeCounts.size * 0.25).toInt()) { 1L }
    val q2 = activeCounts.getOrElse((activeCounts.size * 0.50).toInt()) { 2L }
    val q3 = activeCounts.getOrElse((activeCounts.size * 0.75).toInt()) { 3L }
    val cellSpacing = 2.dp
    val density = LocalDensity.current
    val dayFont = MaterialTheme.typography.labelSmall.fontSize * .7f
    val monthFont = MaterialTheme.typography.labelSmall.fontSize * .75f
    val dayStyle = MaterialTheme.typography.labelSmall.copy(fontSize = dayFont, lineHeight = dayFont * 1.4f)
    val monthStyle = MaterialTheme.typography.labelSmall.copy(fontSize = monthFont, lineHeight = monthFont * 1.4f)
    val measurer = rememberTextMeasurer()

    // Day-of-week labels (only Mon/Wed/Fri to save space, Sun=0)
    val dowLabels = listOf(
        "",
        stringResource(R.string.stats_page_dow_mon),
        "",
        stringResource(R.string.stats_page_dow_wed),
        "",
        stringResource(R.string.stats_page_dow_fri),
        ""
    )
    val dayLabels = dowLabels.filter { it.isNotEmpty() }.map { measurer.measure(it, dayStyle) }
    val cellSize = maxOf(11.dp, with(density) { dayLabels.maxOf { it.size.height }.toDp() })
    val dayLabelWidth = maxOf(12.dp, with(density) { dayLabels.maxOf { it.size.width }.toDp() })
    val monthLabelHeight = maxOf(14.dp, with(density) { measurer.measure("M月", monthStyle).size.height.toDp() })

    // Shared scroll state so month labels + grid scroll together
    val scrollState = rememberScrollState(initial = Int.MAX_VALUE)

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        // Fixed left column: spacer for month label row + DOW labels
        Column(
            modifier = Modifier.width(dayLabelWidth),
            verticalArrangement = Arrangement.spacedBy(cellSpacing),
        ) {
            Spacer(Modifier.height(monthLabelHeight + 2.dp))
            dowLabels.forEach { label ->
                Box(
                    modifier = Modifier.width(dayLabelWidth).height(cellSize),
                    contentAlignment = Alignment.Center,
                ) {
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            style = dayStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Scrollable area: month labels + heatmap grid share one scroll state
        Column(
            modifier = Modifier.horizontalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Month labels row
            Row(horizontalArrangement = Arrangement.spacedBy(cellSpacing)) {
                for (weekIdx in 0 until numWeeks) {
                    val weekStart = startSunday.plusDays((weekIdx * 7).toLong())
                    val labelDate = (0..6)
                        .map { weekStart.plusDays(it.toLong()) }
                        .firstOrNull { it.dayOfMonth == 1 }
                    Box(
                        modifier = Modifier
                            .width(cellSize)
                            .height(monthLabelHeight),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        if (labelDate != null) {
                            Text(
                                text = if (labelDate.monthValue == 1) {
                                    labelDate.year.toString()
                                } else {
                                    labelDate.month.getDisplayName(TextStyle.SHORT, LocalLocale.current.platformLocale)
                                },
                                modifier = Modifier.wrapContentWidth(unbounded = true),
                                style = monthStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                softWrap = false,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Heatmap grid
            Row(horizontalArrangement = Arrangement.spacedBy(cellSpacing)) {
                for (weekIdx in 0 until numWeeks) {
                    Column(verticalArrangement = Arrangement.spacedBy(cellSpacing)) {
                        for (dow in 0..6) {
                            val date = startSunday.plusDays((weekIdx * 7 + dow).toLong())
                            val isFuture = date.isAfter(today)
                            val count = if (isFuture) 0L else (countsPerDay[date] ?: 0L)
                            val alpha = when {
                                isFuture -> -1f
                                count == 0L -> 0f
                                count <= q1 -> 0.25f
                                count <= q2 -> 0.5f
                                count <= q3 -> 0.75f
                                else -> 1f
                            }
                            HeatmapCell(alpha = alpha, sizeDp = cellSize)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapCell(alpha: Float, sizeDp: Dp) {
    val color = when {
        alpha < 0f -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f) // future
        alpha == 0f -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.primary.copy(alpha = alpha)
    }
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(color)
    )
}

@Composable
private fun StatsGrid(stats: AppStats, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.ChartColumn,
                label = stringResource(R.string.stats_page_total_conversations),
                value = formatCount(stats.totalConversations.toLong()),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Message01,
                label = stringResource(R.string.stats_page_total_messages),
                value = formatCount(stats.totalMessages.toLong()),
            )
        }
        // 启动次数两个口径并列展示，各自注明数据来源（备份可移植化清洗的区分，见 BackupPortability）
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Rocket01,
                label = stringResource(R.string.stats_page_launch_count_total),
                value = formatCount(stats.totalLaunchCount.toLong()),
                desc = stringResource(R.string.stats_page_launch_count_total_desc),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Rocket01,
                label = stringResource(R.string.stats_page_launch_count_local),
                value = formatCount(stats.launchCount.toLong()),
                desc = stringResource(R.string.stats_page_launch_count_local_desc),
            )
        }
    }
}

// 时段 + 提供商 + 模型三行筛选，三个维度叠加生效（AND）
@Composable
private fun UsageHeader(
    filter: StatsFilter,
    usage: UsageStats?,
    onRangeChange: (UsageRange) -> Unit,
    onPickCustomRange: () -> Unit,
    onProviderChange: (ProviderKey?) -> Unit,
    onModelChange: (ModelKey?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.stats_page_usage_title),
            style = MaterialTheme.typography.titleMediumEmphasized,
        )
        SegmentedPill(
            options = UsageRange.entries,
            selectedOption = filter.range,
            onOptionSelected = onRangeChange,
            optionToString = { option ->
                when (option) {
                    UsageRange.WEEK -> stringResource(R.string.stats_page_range_7d)
                    UsageRange.MONTH -> stringResource(R.string.stats_page_range_30d)
                    UsageRange.QUARTER -> stringResource(R.string.stats_page_range_90d)
                    UsageRange.ALL -> stringResource(R.string.stats_page_range_all)
                    UsageRange.CUSTOM -> customRangeLabel(filter)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        // SegmentedPill 对已选中项不再回调：自定义档选中后需要一个常驻的再入口（改区间）
        if (filter.range == UsageRange.CUSTOM) {
            FilterChip(
                selected = true,
                onClick = onPickCustomRange,
                label = { Text(customRangeLabel(filter)) },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterOptionChip(
                selectedKey = filter.provider,
                options = usage?.providerOptions.orEmpty(),
                allLabel = stringResource(R.string.stats_page_filter_provider_all),
                unknownLabel = stringResource(R.string.stats_page_filter_unknown_provider),
                onKeyChange = onProviderChange,
            )
            FilterOptionChip(
                selectedKey = filter.model,
                options = usage?.modelOptions.orEmpty(),
                allLabel = stringResource(R.string.stats_page_filter_model_all),
                unknownLabel = stringResource(R.string.stats_page_unknown_model),
                onKeyChange = onModelChange,
            )
        }
    }
}

@Composable
private fun customRangeLabel(filter: StatsFilter): String {
    val start = filter.customStart
    val end = filter.customEnd
    if (start == null || end == null) return stringResource(R.string.stats_page_range_custom)
    val format = DateTimeFormatter.ofPattern("MM/dd")
    return "${start.format(format)}~${end.format(format)}"
}

/** 提供商/模型共用的筛选 chip：未选显示「全部」，点开下拉菜单（内部可滚动）选择。 */
@Composable
private fun <K> FilterOptionChip(
    selectedKey: K?,
    options: List<UsageFilterOption<K>>,
    allLabel: String,
    unknownLabel: String,
    onKeyChange: (K?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val label = when (selectedKey) {
        null -> allLabel
        else -> options.firstOrNull { it.key == selectedKey }?.label ?: unknownLabel
    }
    Box {
        FilterChip(
            selected = selectedKey != null,
            onClick = { expanded = true },
            label = {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
        )
        ExpressivePopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(allLabel) },
                onClick = {
                    expanded = false
                    onKeyChange(null)
                },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label ?: unknownLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        onKeyChange(option.key)
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyUsageCard(modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Text(
            text = stringResource(R.string.stats_page_no_usage),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
    }
}

@Composable
private fun UsageTotalsGrid(usage: UsageStats, modifier: Modifier = Modifier) {
    val totals = usage.totals
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Upload02,
                label = stringResource(R.string.stats_page_input_tokens),
                value = formatTokens(totals.promptTokens),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Download04,
                label = stringResource(R.string.stats_page_output_tokens),
                value = formatTokens(totals.completionTokens),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Zap,
                label = stringResource(R.string.stats_page_cached_tokens),
                value = formatTokens(totals.cachedTokens),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.PercentCircle,
                label = stringResource(R.string.stats_page_cache_hit_rate),
                value = if (totals.promptTokens > 0) {
                    "%.1f%%".format(totals.cachedTokens * 100.0 / totals.promptTokens)
                } else {
                    "-"
                },
            )
        }
        val formattedTotalCost = formatCostMap(usage.estimatedCostsByCurrency)
        if (formattedTotalCost.isNotBlank()) {
            StatCard(
                modifier = Modifier.fillMaxWidth(),
                icon = HugeIcons.MoneyBag02,
                label = "估算费用",
                value = "≈$formattedTotalCost",
                desc = "按模型自定义费率或内置参考价估算",
            )
        }
        // DeepSeek 按次/按页计费行（配料 P2-2）：有记录才显示；金额按当前刊例价估算
        // （usage_record 只落计费单位数/页数，价格调整不失真——配料 03 §6）。
        // server_tool_use 的三项单位不同（搜索按查询词条、抓取按成功页、图片按张/区域），
        // 不能加总成「工具调用次数」：分项列出次数，金额单独作为卡片主数值。
        val toolBillingParts = buildList {
            if (totals.toolSearch > 0) add(
                "${stringResource(R.string.stats_page_tool_billing_search)} ${totals.toolSearch.toInt().formatNumber()}"
            )
            if (totals.toolFetch > 0) add(
                "${stringResource(R.string.stats_page_tool_billing_fetch)} ${totals.toolFetch.toInt().formatNumber()}"
            )
            if (totals.toolImageSearch > 0) add(
                "${stringResource(R.string.stats_page_tool_billing_image)} ${totals.toolImageSearch.toInt().formatNumber()}"
            )
        }
        if (toolBillingParts.isNotEmpty()) {
            val toolCost = totals.toolSearch * DeepSeekToolPricing.SEARCH_PER_CALL +
                totals.toolFetch * DeepSeekToolPricing.FETCH_PER_CALL +
                totals.toolImageSearch * DeepSeekToolPricing.SEARCH_PER_CALL
            StatCard(
                modifier = Modifier.fillMaxWidth(),
                icon = HugeIcons.GlobalSearch,
                label = stringResource(R.string.stats_page_deepseek_tool_calls) +
                    "\n" + toolBillingParts.joinToString(" · "),
                value = "≈¥${"%.2f".format(toolCost)}",
            )
        }
        if (totals.pageCount > 0) {
            val ocrCost = totals.pageCount * DeepSeekToolPricing.OCR_PER_PAGE
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = HugeIcons.File01,
                    label = stringResource(R.string.stats_page_ocr_pages),
                    value = "${totals.pageCount.toInt().formatNumber()} (≈¥${"%.2f".format(ocrCost)})",
                )
            }
        }
        // 媒体生成行（张/秒）：只落数量不估金额——媒体刊例价因供应商×模型而异（评估稿 ①）
        if (totals.imageCount > 0 || totals.videoSeconds > 0.0) {
            val mediaParts = buildList {
                if (totals.imageCount > 0) {
                    add(stringResource(R.string.stats_page_media_image_count, totals.imageCount.toInt()))
                }
                if (totals.videoSeconds > 0.0) {
                    add(stringResource(R.string.stats_page_media_video_seconds, "%.0f".format(totals.videoSeconds)))
                }
            }
            StatCard(
                modifier = Modifier.fillMaxWidth(),
                icon = HugeIcons.Image02,
                label = stringResource(R.string.stats_page_media_generated),
                value = mediaParts.joinToString(" · "),
            )
        }
    }
}

/**
 * 每天（全部范围时每月）的总用量柱状图，点一根柱子在上方查看那天的输入、缓存和输出。
 *
 * 只用一种颜色：主题色跟随壁纸变化，没法保证两个角色色在所有主题下都能分清，明细交给读数行。
 */
@Composable
private fun UsageTrendCard(usage: UsageStats, modifier: Modifier = Modifier) {
    var selectedIndex by rememberSaveable(usage.range) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let { usage.points.getOrNull(it) }
    val locale = LocalLocale.current.platformLocale
    val dateFormatter = remember(usage.byMonth, locale) {
        if (usage.byMonth) {
            DateTimeFormatter.ofPattern("yyyy-MM")
        } else {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        }
    }

    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (usage.byMonth) R.string.stats_page_usage_monthly else R.string.stats_page_usage_daily
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            UsageReadout(
                label = selected?.date?.format(dateFormatter)
                    ?: stringResource(R.string.stats_page_usage_period_total),
                promptTokens = selected?.promptTokens ?: usage.totals.promptTokens,
                cachedTokens = selected?.cachedTokens ?: usage.totals.cachedTokens,
                completionTokens = selected?.completionTokens ?: usage.totals.completionTokens,
            )
            UsageColumnChart(
                points = usage.points,
                byMonth = usage.byMonth,
                selectedIndex = selectedIndex,
                onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
            )
        }
    }
}

@Composable
private fun UsageReadout(label: String, promptTokens: Long, cachedTokens: Long, completionTokens: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatTokens(promptTokens + completionTokens),
            style = MaterialTheme.typography.headlineSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                R.string.stats_page_input_tokens to promptTokens,
                R.string.stats_page_cached_tokens to cachedTokens,
                R.string.stats_page_output_tokens to completionTokens,
            ).forEach { (labelRes, tokens) ->
                Text(
                    text = "${stringResource(labelRes)} ${formatTokens(tokens)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 单色柱状图：只用主题色，柱高按 [niceCeil] 取整后的上限归一化。
 *
 * 空数据（没有点或全为 0）时直接不画，交给调用方决定是否展示卡片。
 */
@Composable
private fun UsageColumnChart(
    points: List<UsagePoint>,
    byMonth: Boolean,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    if (points.isEmpty()) return

    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val axisMax = remember(points) { niceCeil(points.maxOfOrNull { it.totalTokens } ?: 0L) }
    val yLabels = remember(axisMax, labelStyle) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it), labelStyle) }
    }
    val xFormatter = remember(byMonth) { DateTimeFormatter.ofPattern(if (byMonth) "yyyy-MM" else "M/d") }
    val xLabels = remember(points, labelStyle) {
        val indexes = if (points.size >= 3) listOf(0, points.lastIndex / 2, points.lastIndex) else points.indices.toList()
        indexes.map { it to textMeasurer.measure(points[it].date.format(xFormatter), labelStyle) }
    }
    val axisWidth = (yLabels.maxOfOrNull { it.size.width } ?: 0).toFloat()

    if (axisMax <= 0) return

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .pointerInput(points.size, axisWidth) {
                detectTapGestures { offset ->
                    val plotLeft = axisWidth + 8.dp.toPx()
                    if (points.isEmpty() || offset.x < plotLeft) return@detectTapGestures
                    val slot = (size.width - plotLeft) / points.size
                    onSelect(((offset.x - plotLeft) / slot).toInt().coerceIn(points.indices))
                }
            },
    ) {
        val plotLeft = axisWidth + 8.dp.toPx()
        val xLabelHeight = (xLabels.maxOfOrNull { it.second.size.height } ?: 0) + 6.dp.toPx()
        val plotTop = yLabels.first().size.height / 2f
        val plotBottom = size.height - xLabelHeight
        val plotHeight = plotBottom - plotTop
        val plotWidth = size.width - plotLeft

        // 三条水平参考线：最大值、一半、0，细线、不抢数据的戏
        yLabels.forEachIndexed { index, label ->
            val y = plotTop + plotHeight * index / 2f
            drawLine(
                color = colorScheme.outlineVariant,
                start = Offset(plotLeft, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            drawText(label, topLeft = Offset(axisWidth - label.size.width, y - label.size.height / 2f))
        }

        val slot = plotWidth / points.size
        // 柱宽最多 24dp，相邻柱子之间留 2dp 空隙；90 天这种密集的范围空隙按比例缩小，柱子才不会细成线
        val gap = minOf(2.dp.toPx(), slot * 0.3f)
        val barWidth = minOf(24.dp.toPx(), slot - gap).coerceAtLeast(1f)
        val radius = minOf(4.dp.toPx(), barWidth / 2)
        points.forEachIndexed { index, point ->
            if (point.totalTokens <= 0) return@forEachIndexed
            val height = (point.totalTokens.toFloat() / axisMax * plotHeight).coerceAtLeast(1.dp.toPx())
            val left = plotLeft + slot * index + (slot - barWidth) / 2
            val color = if (selectedIndex == null || selectedIndex == index) {
                colorScheme.primary
            } else {
                colorScheme.primary.copy(alpha = 0.35f)
            }
            // 顶端圆角，贴着基线的一端保持方角
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = left,
                        top = plotBottom - height,
                        right = left + barWidth,
                        bottom = plotBottom,
                        topLeftCornerRadius = CornerRadius(radius),
                        topRightCornerRadius = CornerRadius(radius),
                        bottomLeftCornerRadius = CornerRadius.Zero,
                        bottomRightCornerRadius = CornerRadius.Zero,
                    )
                )
            }
            drawPath(path, color)
        }

        xLabels.forEach { (index, label) ->
            val center = plotLeft + slot * (index + 0.5f)
            val x = (center - label.size.width / 2f).coerceIn(plotLeft, size.width - label.size.width)
            drawText(label, topLeft = Offset(x, size.height - label.size.height))
        }
    }
}

/** 排行的一行：展示名、可选的副标题（如提供商）、token 用量。 */
private data class RankingEntry(
    val label: String,
    val caption: String?,
    val tokens: Long,
)

@Composable
private fun ModelRankingCard(models: List<ModelUsageItem>, modifier: Modifier = Modifier) {
    val unknownModel = stringResource(R.string.stats_page_unknown_model)
    val entries = models.map { model ->
        val costSuffix = model.estimatedCost?.let { cost ->
            "≈${formatCost(cost, model.costCurrency ?: "USD")}"
        }
        val caption = listOfNotNull(model.providerName, costSuffix).joinToString(" · ").ifBlank { null }
        RankingEntry(
            label = model.name ?: unknownModel,
            caption = caption,
            tokens = model.totalTokens,
        )
    }
    RankingCard(
        title = stringResource(R.string.stats_page_by_model),
        entries = entries,
        modifier = modifier,
    )
}

@Composable
private fun SourceRankingCard(sources: List<SourceUsage>, modifier: Modifier = Modifier) {
    val entries = sources.map { source ->
        RankingEntry(
            label = sourceLabel(source),
            caption = null,
            tokens = source.totalTokens,
        )
    }
    RankingCard(
        title = stringResource(R.string.stats_page_by_source),
        entries = entries,
        modifier = modifier,
    )
}

/** 单色横向条形排行，条长按第一名缩放，右侧标出用量和占比。 */
@Composable
private fun RankingCard(title: String, entries: List<RankingEntry>, modifier: Modifier = Modifier) {
    val otherLabel = stringResource(R.string.stats_page_other)
    val rows = remember(entries, otherLabel) {
        val sorted = entries.filter { it.tokens > 0 }.sortedByDescending { it.tokens }
        if (sorted.size <= RANKING_LIMIT) {
            sorted
        } else {
            sorted.take(RANKING_LIMIT - 1) + RankingEntry(
                label = otherLabel,
                caption = null,
                tokens = sorted.drop(RANKING_LIMIT - 1).sumOf { it.tokens },
            )
        }
    }
    if (rows.isEmpty()) return
    val total = rows.sumOf { it.tokens }
    val max = rows.maxOf { it.tokens }

    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            rows.forEach { row ->
                RankingRow(
                    label = row.label,
                    caption = row.caption,
                    tokens = row.tokens,
                    fraction = row.tokens.toFloat() / max,
                    share = row.tokens.toFloat() / total,
                )
            }
        }
    }
}

@Composable
private fun RankingRow(
    label: String,
    caption: String?,
    tokens: Long,
    fraction: Float,
    share: Float,
) {
    val barColor = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (caption != null) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "${formatTokens(tokens)} · ${formatPercent(share)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val width = (size.width * fraction).coerceAtLeast(size.height)
            val radius = CornerRadius(minOf(4.dp.toPx(), size.height / 2))
            // 起点贴着左侧基线保持方角，末端圆角
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = width,
                        bottom = size.height,
                        topLeftCornerRadius = CornerRadius.Zero,
                        bottomLeftCornerRadius = CornerRadius.Zero,
                        topRightCornerRadius = radius,
                        bottomRightCornerRadius = radius,
                    )
                )
            }
            drawPath(path, barColor)
        }
    }
}

@Composable
private fun sourceLabel(source: SourceUsage): String {
    val usageSource = UsageSource.entries.find { it.name == source.source } ?: return source.source
    return stringResource(
        when (usageSource) {
            UsageSource.CHAT -> R.string.stats_page_source_chat
            UsageSource.SUBAGENT -> R.string.stats_page_source_subagent
            UsageSource.COMPRESSION -> R.string.stats_page_source_compression
            UsageSource.TITLE -> R.string.stats_page_source_title
            UsageSource.SUGGESTION -> R.string.stats_page_source_suggestion
            UsageSource.TRANSLATION -> R.string.stats_page_source_translation
            UsageSource.MEMORY -> R.string.stats_page_source_memory
            UsageSource.OCR -> R.string.stats_page_source_ocr
            UsageSource.MEDIA -> R.string.stats_page_source_media
            UsageSource.TOOL_APPROVAL -> R.string.stats_page_source_tool_approval
        }
    )
}

private val SourceUsage.totalTokens get() = promptTokens + completionTokens

@Composable
private fun StatCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    desc: String? = null,
) {
    Card(modifier = modifier, colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (desc != null) {
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}

// 坐标轴上限取 (1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10) × 10^n 里不小于最大值的那个，刻度整齐又不会空出太多
private fun niceCeil(value: Long): Long {
    if (value <= 0) return 0
    var magnitude = 1L
    while (magnitude * 10 <= value) magnitude *= 10
    return listOf(10L, 15L, 20L, 25L, 30L, 40L, 50L, 60L, 80L, 100L)
        .map { it * magnitude / 10 }
        .first { it >= value }
}

// 刻度用的紧凑数字，去掉末尾多余的 0（500K、2.5M 而不是 500.0K、2.50M）
private fun formatAxis(count: Long): String {
    val (value, unit) = when {
        count >= 1_000_000_000 -> count / 1_000_000_000.0 to "B"
        count >= 1_000_000 -> count / 1_000_000.0 to "M"
        count >= 1_000 -> count / 1_000.0 to "K"
        else -> count.toDouble() to ""
    }
    return BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

private fun formatCount(count: Long): String = when {
    count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
    count >= 1_000 -> "%.1fK".format(count / 1_000.0)
    else -> count.toString()
}

private fun formatTokens(count: Long): String = when {
    count >= 1_000_000_000 -> "%.2fB".format(count / 1_000_000_000.0)
    count >= 1_000_000 -> "%.2fM".format(count / 1_000_000.0)
    count >= 1_000 -> "%.1fK".format(count / 1_000.0)
    else -> count.toString()
}

private fun formatPercent(share: Float): String = "%.0f%%".format(share * 100)
