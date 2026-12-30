package app.androidrik.rikkahub.ui.components.richtext

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.asChartArguments
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import app.androidrik.rikkahub.ui.components.cards.rememberCurrentCardTheme
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.charts.exportChartToSvg
import app.androidrik.rikkahub.ui.components.charts.filterVisibleSeries
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.visual.VisualAction
import app.androidrik.rikkahub.ui.components.visual.VisualFrame
import app.androidrik.rikkahub.ui.components.visual.VisualMenu
import app.androidrik.rikkahub.ui.components.visual.rememberVisualReader
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.utils.tryExportImage
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.bettertext.markdown.MarkdownBlock.Table

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TableChartSheet(table: Table, onDismiss: () -> Unit) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val context = LocalContext.current
    val activity = LocalActivity.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val savedMsg = stringResource(R.string.table_chart_save_success)
    val exportFailedMsg = stringResource(R.string.card_export_failed)
    var pendingTextExport by remember { mutableStateOf<String?>(null) }
    val hasResultRegistry = LocalActivityResultRegistryOwner.current != null
    val saveTextLauncher = if (hasResultRegistry) {
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
            val payload = pendingTextExport
            pendingTextExport = null
            if (uri == null || payload == null) return@rememberLauncherForActivityResult
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    withContext(Dispatchers.Main) { toaster.show(savedMsg, type = ToastType.Success) }
                }.onFailure {
                    withContext(Dispatchers.Main) { toaster.show(exportFailedMsg, type = ToastType.Error) }
                }
            }
        }
    } else null

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        val cacheKey = remember(table) { table.chartCacheKey() }
        val parseAsync = table.rows.size > 200
        val initialData = remember(table) { if (parseAsync) null else table.toTableChart() }
        var data by remember(table) { mutableStateOf(initialData) }
        var loading by remember(table) { mutableStateOf(parseAsync) }
        LaunchedEffect(table) {
            if (parseAsync) {
                data = withContext(Dispatchers.Default) { table.toTableChart() }
                loading = false
            }
        }
        var configState by remember(table) {
            mutableStateOf(
                initialData?.let { loaded ->
                    TableChartSessionCache.get(cacheKey)?.let { loaded.sanitizeConfig(it) } ?: loaded.defaultConfig()
                },
            )
        }
        LaunchedEffect(data) {
            val loaded = data ?: return@LaunchedEffect
            if (configState == null) {
                val cached = TableChartSessionCache.get(cacheKey)?.let { loaded.sanitizeConfig(it) }
                configState = cached ?: loaded.defaultConfig()
            }
        }
        val chart = data
        val config = configState
        val projection = remember(chart, config) {
            if (chart != null && config != null) chart.project(config) else null
        }
        val visibleModelPair = remember(projection?.model, config?.hiddenSeries) {
            val model = projection?.model ?: return@remember null
            val hidden = config?.hiddenSeries.orEmpty()
            filterVisibleSeries(model, hidden)
        }

        val palette = MaterialTheme.colorScheme
        val cardTheme = rememberCurrentCardTheme()
        val defaultSeriesLabel = stringResource(R.string.chart_series_name, 1)
        val titleText = stringResource(R.string.markdown_table_chart)
        val visibleSpec = visibleModelPair?.first
        val sourceJson = remember(visibleSpec) { visibleSpec?.asChartArguments()?.toString() }
        val openReader = if (visibleSpec != null) {
            rememberVisualReader(visibleSpec, visibleSpec.title ?: titleText, sourceJson) {
                val act = activity ?: return@rememberVisualReader null
                val image = BitmapComposer(scope).composableToBitmap(
                    act,
                    width = 560.dp,
                    screenDensity = Density(act),
                ) {
                    CompositionLocalProvider(LocalExportContext provides true) {
                        MaterialTheme(colorScheme = palette) {
                            ChartCard(spec = visibleSpec, interactive = false)
                        }
                    }
                }
                VisualFrame(image)
            }
        } else null

        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titleText, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (visibleSpec != null && openReader != null) {
                    IconButton(
                        onClick = openReader,
                        modifier = Modifier.testTag("table-chart-fullscreen"),
                    ) {
                        Icon(Lucide.Maximize2, stringResource(R.string.card_action_fullscreen))
                    }
                }
                if (chart != null && config != null) {
                    VisualMenu(tag = "table-chart-export-menu") { close ->
                        if (visibleSpec != null && activity != null) {
                            VisualAction(R.string.card_action_save_png, close) {
                                scope.launch(Dispatchers.Main.immediate) {
                                    try {
                                        val bmp = BitmapComposer(scope).composableToBitmap(
                                            activity,
                                            width = 560.dp,
                                            screenDensity = Density(activity),
                                        ) {
                                            CompositionLocalProvider(LocalExportContext provides true) {
                                                MaterialTheme(colorScheme = palette) {
                                                    ChartCard(spec = visibleSpec, interactive = false)
                                                }
                                            }
                                        }
                                        val ok = try {
                                            withContext(Dispatchers.IO) {
                                                context.tryExportImage(activity, bmp, "table_chart_${System.currentTimeMillis()}.png")
                                            }
                                        } finally {
                                            bmp.recycle()
                                        }
                                        toaster.show(
                                            if (ok) savedMsg else exportFailedMsg,
                                            type = if (ok) ToastType.Success else ToastType.Error,
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        toaster.show(exportFailedMsg, type = ToastType.Error)
                                    }
                                }
                            }
                        }
                        if (visibleSpec != null && activity != null) {
                            VisualAction(R.string.card_action_share_png, close) {
                                scope.launch(Dispatchers.Main.immediate) {
                                    try {
                                        val bmp = BitmapComposer(scope).composableToBitmap(
                                            activity,
                                            width = 560.dp,
                                            screenDensity = Density(activity),
                                        ) {
                                            CompositionLocalProvider(LocalExportContext provides true) {
                                                MaterialTheme(colorScheme = palette) {
                                                    ChartCard(spec = visibleSpec, interactive = false)
                                                }
                                            }
                                        }
                                        try {
                                            CardImageExporter.shareBitmap(context, bmp, "table_chart")
                                        } finally {
                                            bmp.recycle()
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        toaster.show(exportFailedMsg, type = ToastType.Error)
                                    }
                                }
                            }
                        }
                        if (visibleSpec != null) {
                            val svgNames = visibleSpec.series.mapIndexed { idx, s -> s.name ?: defaultSeriesLabel.replace("1", "${idx + 1}") }
                            if (saveTextLauncher != null) {
                                VisualAction(R.string.table_chart_export_svg, close) {
                                    pendingTextExport = exportChartToSvg(visibleSpec, svgNames, cardTheme)
                                    saveTextLauncher.launch("table_chart_${System.currentTimeMillis()}.svg")
                                }
                            }
                            VisualAction(R.string.table_chart_share_svg, close) {
                                val svg = exportChartToSvg(visibleSpec, svgNames, cardTheme)
                                scope.launch {
                                    runCatching {
                                        CardImageExporter.shareTextFile(context, svg, "table_chart", "svg", "image/svg+xml")
                                    }.onFailure {
                                        toaster.show(exportFailedMsg, type = ToastType.Error)
                                    }
                                }
                            }
                        }
                        val projTable = projection?.projectedTable
                        if (saveTextLauncher != null && projTable != null) {
                            VisualAction(R.string.table_chart_export_csv, close) {
                                pendingTextExport = buildTableCsv(projTable.headers, projTable.rows)
                                saveTextLauncher.launch("table_projected_${System.currentTimeMillis()}.csv")
                            }
                        }
                        if (saveTextLauncher != null) {
                            VisualAction(R.string.table_chart_export_raw_csv, close) {
                                pendingTextExport = buildMarkdownTableCsv(table)
                                saveTextLauncher.launch("table_raw_${System.currentTimeMillis()}.csv")
                            }
                        }
                        VisualAction(R.string.table_chart_reset_filter, close) {
                            val reset = chart.defaultConfig()
                            TableChartSessionCache.put(cacheKey, reset)
                            configState = reset
                        }
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
            }
            if (config != null && projection != null &&
                (projection.shownRows != projection.totalRows || config.sortOrder != TableSortOrder.ORIGINAL)
            ) {
                Text(
                    text = stringResource(R.string.table_chart_projection_summary, projection.shownRows, projection.totalRows),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("table-chart-projection-summary"),
                )
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    chart == null || config == null || projection == null ->
                        Text(stringResource(R.string.markdown_table_not_numeric))
                    else -> ChartOptions(
                        chart = chart,
                        config = config,
                        projection = projection,
                        onConfigChange = { next ->
                            val clean = chart.sanitizeConfig(next)
                            TableChartSessionCache.put(cacheKey, clean)
                            configState = clean
                        },
                    )
                }
            }
        }
    }
}

private val styleLabels = listOf(
    ChartStyle.Bar to R.string.markdown_chart_bar,
    ChartStyle.HorizontalBar to R.string.table_chart_horizontal_bar,
    ChartStyle.Line to R.string.markdown_chart_line,
    ChartStyle.Area to R.string.markdown_chart_area,
    ChartStyle.Step to R.string.markdown_chart_step,
    ChartStyle.StackedBar to R.string.markdown_chart_stack,
    ChartStyle.StackedPercentBar to R.string.table_chart_stacked_percent_bar,
    ChartStyle.Pie to R.string.table_chart_pie,
    ChartStyle.Donut to R.string.table_chart_donut,
    ChartStyle.Radar to R.string.table_chart_radar,
    ChartStyle.Combo to R.string.table_chart_combo,
    ChartStyle.Scatter to R.string.table_chart_scatter,
)

@Composable
private fun ChartOptions(
    chart: MarkdownTableChart,
    config: TableChartConfig,
    projection: TableChartProjectionResult,
    onConfigChange: (TableChartConfig) -> Unit,
) {
    val activeY = projection.activeColumns

    when (projection.status) {
        SelectionStatus.Ready -> {
            val model = checkNotNull(projection.model)
            if (config.style == ChartStyle.StackedBar && activeY.firstOrNull()?.unit == ColumnUnit.Percent &&
                remember(activeY) { activeY.invalidComposition() }
            ) {
                Text(stringResource(R.string.chart_bad_composition), color = MaterialTheme.colorScheme.error)
            }
            key(config.style, config.xColumnIndex, config.yColumnIndices, config.comboLineColumnIndices, config.sortOrder, config.topN, config.rangeStart, config.rangeEnd) {
                ChartCard(
                    spec = model,
                    modifier = Modifier.testTag("table-chart-${config.style.wireName}"),
                    hiddenSeries = config.hiddenSeries,
                    onHiddenSeriesChange = { hidden -> onConfigChange(config.copy(hiddenSeries = hidden)) },
                )
            }
        }

        SelectionStatus.EmptyFilter -> {
            Text(stringResource(R.string.table_chart_empty_filter), color = MaterialTheme.colorScheme.error)
            TextButton(
                onClick = { onConfigChange(config.copy(topN = null, rangeStart = 1, rangeEnd = null)) },
                modifier = Modifier.testTag("table-chart-reset-filter"),
            ) {
                Text(stringResource(R.string.table_chart_reset_filter))
            }
        }

        SelectionStatus.Overflow -> {
            Text(stringResource(R.string.markdown_chart_overflow), color = MaterialTheme.colorScheme.error)
        }

        SelectionStatus.ConfirmUnits,
        SelectionStatus.ConfirmPercent,
        -> {
            val percent = projection.status == SelectionStatus.ConfirmPercent
            Text(stringResource(if (percent) R.string.chart_confirm_percent else R.string.chart_confirm_units))
            if (percent && remember(activeY) { activeY.invalidComposition() }) {
                Text(stringResource(R.string.chart_bad_composition), color = MaterialTheme.colorScheme.error)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onConfigChange(
                            if (percent) config.copy(percentConfirmed = true)
                            else config.copy(unitsConfirmed = true),
                        )
                    },
                    modifier = Modifier.testTag("chart-confirm"),
                ) {
                    Text(stringResource(R.string.chart_continue))
                }
                TextButton(
                    onClick = {
                        val firstY = activeY.firstOrNull()?.index ?: chart.columns.first().index
                        onConfigChange(
                            config.copy(
                                style = if (config.style == ChartStyle.StackedBar) ChartStyle.Bar else config.style,
                                yColumnIndices = setOf(firstY),
                                hiddenSeries = emptySet(),
                                unitsConfirmed = false,
                                percentConfirmed = false,
                            ),
                        )
                    },
                ) {
                    Text(stringResource(R.string.chart_single))
                }
            }
        }

        SelectionStatus.Incompatible -> {
            Text(stringResource(R.string.chart_conflict), color = MaterialTheme.colorScheme.error)
        }
    }

    val effectiveRows = projection.shownRows.takeIf { it > 0 } ?: chart.rowCount
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((option, label) in styleLabels) {
            if (option == ChartStyle.StackedBar && config.yColumnIndices.size < 2) continue
            if (option == ChartStyle.Scatter && !chart.supportsScatter) continue
            val candidateCount = chart.allNumericColumns.count { it.index != config.xColumnIndex }
            val styleEnabled = when (option) {
                ChartStyle.Pie, ChartStyle.Donut -> effectiveRows in 1..ChartModel.MAX_PIE_SLICES &&
                    config.yColumnIndices.size == 1 &&
                    chart.allNumericColumns.firstOrNull { it.index in config.yColumnIndices }?.let { col ->
                        col.values.all { it >= 0.0 } && col.values.sum() > 0.0
                    } == true
                ChartStyle.StackedPercentBar -> config.yColumnIndices.size >= 2 &&
                    chart.allNumericColumns.filter { it.index in config.yColumnIndices }
                        .all { col -> col.values.all { it >= 0.0 } }
                ChartStyle.Radar -> config.yColumnIndices.size in 1..ChartModel.MAX_RADAR_SERIES &&
                    effectiveRows in ChartModel.MIN_RADAR_AXES..ChartModel.MAX_RADAR_AXES &&
                    chart.allNumericColumns.filter { it.index in config.yColumnIndices }
                        .all { col -> col.values.all { it >= 0.0 } }
                ChartStyle.Combo -> candidateCount >= 2
                else -> true
            }
            FilterChip(
                selected = config.style == option,
                enabled = styleEnabled,
                onClick = {
                    val nextConfig = when {
                        option == ChartStyle.Scatter && config.style != ChartStyle.Scatter -> {
                            val currentXIsNum = chart.allNumericColumns.any { it.index == config.xColumnIndex }
                            val xNumIdx = if (currentXIsNum) config.xColumnIndex
                            else chart.allNumericColumns.firstOrNull { it.index !in config.yColumnIndices }?.index
                                ?: chart.allNumericColumns.first().index
                            val yCandidates = chart.allNumericColumns.filter { it.index != xNumIdx }
                            val keepY = config.yColumnIndices.filter { idx -> idx != xNumIdx && yCandidates.any { it.index == idx } }.toSet()
                                .ifEmpty { setOf(yCandidates.first().index) }
                            config.copy(
                                style = option,
                                xColumnIndex = xNumIdx,
                                yColumnIndices = keepY,
                                hiddenSeries = emptySet(),
                            )
                        }
                        option == ChartStyle.Combo && config.style != ChartStyle.Combo -> {
                            val yCandidates = chart.allNumericColumns.filter { it.index != config.xColumnIndex }
                            val barCols = config.yColumnIndices.filter { idx -> yCandidates.any { it.index == idx } }.toSet()
                                .ifEmpty { yCandidates.firstOrNull()?.let { setOf(it.index) } ?: emptySet() }
                            val lineCols = config.comboLineColumnIndices.filter { idx ->
                                idx !in barCols && yCandidates.any { it.index == idx }
                            }.toSet().ifEmpty {
                                yCandidates.firstOrNull { it.index !in barCols }?.let { setOf(it.index) } ?: emptySet()
                            }
                            config.copy(
                                style = option,
                                yColumnIndices = barCols,
                                comboLineColumnIndices = lineCols,
                                hiddenSeries = emptySet(),
                                unitsConfirmed = false,
                                percentConfirmed = false,
                            )
                        }
                        else -> config.copy(style = option, hiddenSeries = emptySet())
                    }
                    onConfigChange(nextConfig)
                },
                modifier = Modifier.testTag("table-chart-style-${option.wireName}"),
                label = { Text(stringResource(label)) },
            )
        }
    }

    // Horizontal axis column picker
    val axisCandidates = if (config.style == ChartStyle.Scatter) {
        chart.allNumericColumns.map { it.index to it.name }
    } else {
        chart.allAxisColumns.map { it.index to it.name }
    }
    if (axisCandidates.size > 1) {
        Text(stringResource(R.string.table_chart_x_axis), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            axisCandidates.forEach { (colIdx, colName) ->
                FilterChip(
                    selected = config.xColumnIndex == colIdx,
                    onClick = {
                        val remainingY = chart.allNumericColumns.filter { it.index != colIdx }
                        val nextY = config.yColumnIndices.filter { it != colIdx }.toSet()
                            .ifEmpty { remainingY.firstOrNull()?.let { setOf(it.index) } ?: emptySet() }
                        val nextStyle = if (config.style == ChartStyle.StackedBar && nextY.size < 2) ChartStyle.Bar else config.style
                        onConfigChange(
                            config.copy(
                                style = nextStyle,
                                xColumnIndex = colIdx,
                                yColumnIndices = nextY,
                                hiddenSeries = emptySet(),
                                unitsConfirmed = false,
                                percentConfirmed = false,
                            ),
                        )
                    },
                    modifier = Modifier.testTag("chart-axis-$colIdx"),
                    label = { Text("${colIdx + 1} · $colName") },
                )
            }
        }
    }

    // Sort and row-slice controls
    if (chart.rowCount > 1) {
        Text(stringResource(R.string.table_chart_sort), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(TableSortOrder.ORIGINAL, R.string.table_chart_sort_original, "table-chart-sort-original"),
                Triple(TableSortOrder.DESCENDING, R.string.table_chart_sort_desc, "table-chart-sort-desc"),
                Triple(TableSortOrder.ASCENDING, R.string.table_chart_sort_asc, "table-chart-sort-asc"),
            ).forEach { (order, labelRes, tag) ->
                FilterChip(
                    selected = config.sortOrder == order,
                    onClick = { onConfigChange(config.copy(sortOrder = order)) },
                    modifier = Modifier.testTag(tag),
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        if (chart.rowCount > 4) {
            Text(stringResource(R.string.table_chart_filter_top), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = config.topN == null && config.rangeStart == 1 && config.rangeEnd == null,
                    onClick = { onConfigChange(config.copy(topN = null, rangeStart = 1, rangeEnd = null)) },
                    modifier = Modifier.testTag("table-chart-top-all"),
                    label = { Text(stringResource(R.string.table_chart_top_all)) },
                )
                listOf(5, 10, 20).forEach { n ->
                    if (chart.rowCount >= n) {
                        FilterChip(
                            selected = config.topN == n,
                            onClick = { onConfigChange(config.copy(topN = n, rangeStart = 1, rangeEnd = null)) },
                            modifier = Modifier.testTag("table-chart-top-$n"),
                            label = { Text(stringResource(R.string.table_chart_top_n, n)) },
                        )
                    }
                }
            }
            val effectiveMax = (config.topN ?: chart.rowCount).coerceAtLeast(1)
            val curEnd = (config.rangeEnd ?: effectiveMax).coerceIn(config.rangeStart, effectiveMax)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.table_chart_range_rows, config.rangeStart, curEnd, effectiveMax),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { onConfigChange(config.copy(rangeStart = (config.rangeStart - 1).coerceAtLeast(1))) },
                    enabled = config.rangeStart > 1,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("table-chart-range-start-minus"),
                ) { Text("S-") }
                OutlinedButton(
                    onClick = { onConfigChange(config.copy(rangeStart = (config.rangeStart + 1).coerceAtMost(curEnd))) },
                    enabled = config.rangeStart < curEnd,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("table-chart-range-start-plus"),
                ) { Text("S+") }
                OutlinedButton(
                    onClick = { onConfigChange(config.copy(rangeEnd = (curEnd - 1).coerceAtLeast(config.rangeStart))) },
                    enabled = curEnd > config.rangeStart,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("table-chart-range-end-minus"),
                ) { Text("E-") }
                OutlinedButton(
                    onClick = {
                        val nextEnd = (curEnd + 1).coerceAtMost(effectiveMax)
                        onConfigChange(config.copy(rangeEnd = if (nextEnd >= effectiveMax) null else nextEnd))
                    },
                    enabled = curEnd < effectiveMax,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("table-chart-range-end-plus"),
                ) { Text("E+") }
            }
        }
    }

    val candidateYColumns = chart.allNumericColumns.filter { it.index != config.xColumnIndex }
    if (config.style == ChartStyle.Combo) {
        TableChartComboControls(chart, config, onConfigChange)
    } else if (candidateYColumns.size > 1) {
        Text(stringResource(R.string.markdown_chart_columns), style = MaterialTheme.typography.titleSmall)
        val anchorUnit = candidateYColumns.firstOrNull { it.index in config.yColumnIndices }?.unit
        if (anchorUnit != null && candidateYColumns.any { it.unit != anchorUnit }) {
            Text(stringResource(R.string.chart_conflict), style = MaterialTheme.typography.bodySmall)
        }
        candidateYColumns.forEach { column ->
            val checked = column.index in config.yColumnIndices
            val compatible = anchorUnit == null || anchorUnit == column.unit
            val label = when (val unit = column.unit) {
                ColumnUnit.Unknown -> stringResource(R.string.chart_unknown)
                ColumnUnit.Percent -> "%"
                is ColumnUnit.Known -> unit.symbol
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = checked,
                    enabled = if (checked) config.yColumnIndices.size > 1 else compatible && config.yColumnIndices.size < ChartModel.MAX_SERIES,
                    onClick = {
                        val nextSet = if (checked) config.yColumnIndices - column.index else config.yColumnIndices + column.index
                        val nextStyle = if (nextSet.size == 1 && config.style == ChartStyle.StackedBar) ChartStyle.Bar else config.style
                        onConfigChange(
                            config.copy(
                                style = nextStyle,
                                yColumnIndices = nextSet,
                                hiddenSeries = emptySet(),
                                unitsConfirmed = false,
                                percentConfirmed = false,
                            ),
                        )
                    },
                    label = { Text("${column.index + 1} · ${column.name} · $label") },
                    modifier = Modifier.weight(1f, fill = false).testTag("chart-column-${column.index}"),
                )
                if (!checked || config.yColumnIndices.size > 1) {
                    TextButton(
                        onClick = {
                            onConfigChange(
                                config.copy(
                                    style = if (config.style == ChartStyle.StackedBar) ChartStyle.Bar else config.style,
                                    yColumnIndices = setOf(column.index),
                                    hiddenSeries = emptySet(),
                                    unitsConfirmed = false,
                                    percentConfirmed = false,
                                ),
                            )
                        },
                        modifier = Modifier.testTag("chart-only-${column.index}"),
                    ) {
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
