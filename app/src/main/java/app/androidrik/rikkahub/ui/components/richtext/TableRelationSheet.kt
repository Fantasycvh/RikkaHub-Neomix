package app.androidrik.rikkahub.ui.components.richtext

import android.net.Uri
import android.webkit.WebView
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import app.androidrik.rikkahub.ui.components.cards.CardKey
import app.androidrik.rikkahub.ui.components.cards.CardPreview
import app.androidrik.rikkahub.ui.components.cards.HtmlCardHost
import app.androidrik.rikkahub.ui.components.cards.rememberCurrentCardTheme
import app.androidrik.rikkahub.ui.components.visual.VisualAction
import app.androidrik.rikkahub.ui.components.visual.VisualMenu
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.plainText

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TableRelationSheet(
    table: Table,
    onPreviewWebViewChanged: ((WebView?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val cardTheme = rememberCurrentCardTheme()

    val columnCount = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    val colLabels = (0 until columnCount).map { i ->
        val raw = table.header.getOrNull(i)?.content?.plainText()?.trim().orEmpty()
        raw.ifEmpty { stringResource(R.string.table_relation_column_fallback, i + 1) }
    }

    val labels = RelationSpecLabels(
        title = stringResource(R.string.table_relation_default_title),
        overviewLabel = stringResource(R.string.table_relation_default_overview),
        adjacencyLabel = stringResource(R.string.table_relation_default_adjacency),
    )

    var config by remember(table) { mutableStateOf(TableRelationConfig(kind = TableRelationKind.Sankey)) }
    var result by remember(table) { mutableStateOf<TableRelationResult?>(null) }

    fun updateConfig(next: TableRelationConfig) {
        config = next
        result = null
    }

    val roleError = tableRelationRoleError(config, table)
    val statusHeader = stringResource(R.string.table_relation_status_header)
    val res = result
    val rowStatusTexts = res?.rows?.map { rowStatusText(it) }.orEmpty()
    val matrixHeaders = remember(res, statusHeader) { res?.let { listOf("#") + it.headers + listOf(statusHeader) } }
    val matrixRows = remember(res, rowStatusTexts) {
        res?.rows?.mapIndexed { idx, r -> listOf(r.rowNumber.toString()) + r.cells + listOf(rowStatusTexts[idx]) }
    }

    val summaryText: String = when (res?.status) {
        null -> ""
        RelationMapStatus.Ready -> when (res.config.kind) {
            TableRelationKind.Sankey -> stringResource(R.string.table_relation_summary_sankey, res.nodeCount, res.edgeCount, res.zeroCount)
            TableRelationKind.Treemap -> stringResource(R.string.table_relation_summary_treemap, res.nodeCount, table.rows.size, res.zeroCount)
            TableRelationKind.Network -> stringResource(R.string.table_relation_summary_network, res.nodeCount, res.edgeCount)
        }
        RelationMapStatus.InvalidRows -> stringResource(R.string.table_relation_summary_invalid, res.invalidCount)
        RelationMapStatus.OverBudget -> stringResource(
            R.string.table_relation_summary_over_budget,
            RELATION_MAX_NODES, RELATION_MAX_EDGES, res.nodeCount, res.edgeCount,
        )
        RelationMapStatus.Cycle -> stringResource(R.string.table_relation_summary_cycle)
        RelationMapStatus.Incompatible -> stringResource(R.string.table_relation_role_missing_hint)
    }

    val fragmentHtml: String? = remember(res, matrixHeaders, matrixRows, summaryText, labels) {
        val r = res ?: return@remember null
        val mh = matrixHeaders ?: return@remember null
        val mr = matrixRows ?: return@remember null
        if ((r.status == RelationMapStatus.Ready || r.status == RelationMapStatus.Cycle) && r.spec != null) {
            val kind = if (r.status == RelationMapStatus.Cycle) TableRelationKind.Sankey else r.config.kind
            buildRelationInteractiveHtml(kind, r.specWithTable(mh, mr) ?: r.spec, mh, mr)
        } else {
            buildRelationStaticHtml(labels.title, summaryText, mh, mr)
        }
    }

    // CardPreview reloads the same WebView when opening a cycle as a network.
    // Its callback follows mount/release, not each document update.
    var webView by remember(table) { mutableStateOf<WebView?>(null) }
    val savedMsg = stringResource(R.string.table_chart_save_success)
    val failedMsg = stringResource(R.string.table_relation_export_failed)

    var pendingTextSave by remember { mutableStateOf<String?>(null) }
    val hasResultOwner = LocalActivityResultRegistryOwner.current != null
    val textSaveLauncher = if (hasResultOwner) {
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
            val content = pendingTextSave
            pendingTextSave = null
            if (uri == null || content == null) return@rememberLauncherForActivityResult
            scope.launch {
                val ok = runCatching {
                    withContext(Dispatchers.IO) {
                        val out = context.contentResolver.openTruncatingOutputStream(uri)
                            ?: error("Cannot open destination")
                        out.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    }
                }.isSuccess
                toaster.show(if (ok) savedMsg else failedMsg, type = if (ok) ToastType.Success else ToastType.Error)
            }
        }
    } else null

    fun launchTextSave(fileName: String, content: String) {
        val launcher = textSaveLauncher ?: return
        pendingTextSave = content
        launcher.launch(fileName)
    }

    val rawCsv = remember(table) { buildMarkdownTableCsv(table) }
    val titleName = stringResource(R.string.table_relation_file_base)

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
                .testTag("table-relation-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.table_relation_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            VisualMenu(tag = "table-relation-export-menu") { close ->
                if (textSaveLauncher != null) {
                    VisualAction(R.string.table_chart_export_raw_csv, close) {
                        launchTextSave("${titleName}_raw.csv", rawCsv)
                    }
                }
                VisualAction(R.string.table_relation_share_raw_csv, close) {
                    scope.launch {
                        try {
                            CardImageExporter.shareTextFile(context, rawCsv, titleName, "csv", "text/csv")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            toaster.show(failedMsg, type = ToastType.Error)
                        }
                    }
                }
                if (res != null && matrixHeaders != null && matrixRows != null) {
                    val statusCsv = buildTableCsv(matrixHeaders, matrixRows)
                    if (textSaveLauncher != null) {
                        VisualAction(R.string.table_relation_export_status_csv, close) {
                            launchTextSave("${titleName}_status.csv", statusCsv)
                        }
                    }
                    VisualAction(R.string.table_relation_share_status_csv, close) {
                        scope.launch {
                            try {
                                CardImageExporter.shareTextFile(context, statusCsv, titleName, "csv", "text/csv")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                toaster.show(failedMsg, type = ToastType.Error)
                            }
                        }
                    }
                }
                if (fragmentHtml != null) {
                    suspend fun offlineHtml(): String = withContext(Dispatchers.IO) {
                        val doc = CardDocumentBuilder.buildDocument(fragmentHtml, cardTheme, allowExternalResources = false)
                        inlineCardLocalAssets(doc) { assetPath ->
                            runCatching { context.assets.open("cards/$assetPath").use { it.readBytes() } }.getOrNull()
                        }
                    }
                    if (textSaveLauncher != null) {
                        VisualAction(R.string.table_relation_export_html, close) {
                            scope.launch {
                                try {
                                    val htmlOut = offlineHtml()
                                    launchTextSave("${titleName}.html", htmlOut)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    toaster.show(failedMsg, type = ToastType.Error)
                                }
                            }
                        }
                    }
                    VisualAction(R.string.table_relation_share_html, close) {
                        scope.launch {
                            try {
                                CardImageExporter.shareTextFile(context, offlineHtml(), titleName, "html", "text/html")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                toaster.show(failedMsg, type = ToastType.Error)
                            }
                        }
                    }
                }
                val wv = webView
                if (res?.status == RelationMapStatus.Ready && wv != null) {
                    if (textSaveLauncher != null) {
                        VisualAction(R.string.table_chart_export_svg, close) {
                            scope.launch {
                                try {
                                    val svg = CardImageExporter.exportCleanSvg(wv)
                                    if (svg == null) toaster.show(failedMsg, type = ToastType.Error)
                                    else launchTextSave("${titleName}.svg", svg)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    toaster.show(failedMsg, type = ToastType.Error)
                                }
                            }
                        }
                    }
                    VisualAction(R.string.table_chart_share_svg, close) {
                        scope.launch {
                            try {
                                val svg = CardImageExporter.exportCleanSvg(wv)
                                if (svg == null) toaster.show(failedMsg, type = ToastType.Error)
                                else CardImageExporter.shareTextFile(context, svg, titleName, "svg", "image/svg+xml")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                toaster.show(failedMsg, type = ToastType.Error)
                            }
                        }
                    }
                    if (activity != null) {
                        VisualAction(R.string.card_action_save_png, close) {
                            scope.launch {
                                try {
                                    val ok = CardImageExporter.saveToGallery(context, activity, wv, titleName)
                                    toaster.show(if (ok) savedMsg else failedMsg, type = if (ok) ToastType.Success else ToastType.Error)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    toaster.show(failedMsg, type = ToastType.Error)
                                }
                            }
                        }
                    }
                    VisualAction(R.string.card_action_share_png, close) {
                        scope.launch {
                            val bmp = try {
                                CardImageExporter.captureFullBitmap(wv)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (bmp == null) {
                                toaster.show(failedMsg, type = ToastType.Error)
                            } else {
                                try {
                                    CardImageExporter.shareBitmap(context, bmp, titleName)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    toaster.show(failedMsg, type = ToastType.Error)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val kinds = listOf(
                Triple(TableRelationKind.Sankey, stringResource(R.string.table_relation_kind_sankey), "table-relation-kind-sankey"),
                Triple(TableRelationKind.Treemap, stringResource(R.string.table_relation_kind_treemap), "table-relation-kind-treemap"),
                Triple(TableRelationKind.Network, stringResource(R.string.table_relation_kind_network), "table-relation-kind-network"),
            )
            kinds.forEach { (kind, label, tag) ->
                FilterChip(
                    selected = config.kind == kind,
                    onClick = {
                        updateConfig(
                            when (kind) {
                                TableRelationKind.Network -> config.copy(kind = kind, directed = false)
                                else -> config.copy(kind = kind)
                            },
                        )
                    },
                    label = { Text(label) },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        when (config.kind) {
            TableRelationKind.Sankey -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_source),
                        selected = config.sourceCol,
                        colLabels = colLabels,
                        tag = "table-relation-source-col",
                        allowNone = false,
                        excluded = setOfNotNull(config.targetCol, config.weightCol, config.unitCol),
                        onSelect = { updateConfig(config.copy(sourceCol = it)) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_target),
                        selected = config.targetCol,
                        colLabels = colLabels,
                        tag = "table-relation-target-col",
                        allowNone = false,
                        excluded = setOfNotNull(config.sourceCol, config.weightCol, config.unitCol),
                        onSelect = { updateConfig(config.copy(targetCol = it)) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_weight),
                        selected = config.weightCol,
                        colLabels = colLabels,
                        tag = "table-relation-weight-col",
                        allowNone = false,
                        excluded = setOfNotNull(config.sourceCol, config.targetCol, config.unitCol),
                        onSelect = { updateConfig(config.copy(weightCol = it)) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_unit),
                        selected = config.unitCol,
                        colLabels = colLabels,
                        tag = "table-relation-unit-col",
                        allowNone = true,
                        excluded = setOfNotNull(config.sourceCol, config.targetCol, config.weightCol),
                        onSelect = { updateConfig(config.copy(unitCol = it)) },
                    )
                }
            }

            TableRelationKind.Network -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_source),
                        selected = config.sourceCol,
                        colLabels = colLabels,
                        tag = "table-relation-source-col",
                        allowNone = false,
                        excluded = setOfNotNull(config.targetCol, config.edgeLabelCol, config.groupCol),
                        onSelect = { updateConfig(config.copy(sourceCol = it)) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_target),
                        selected = config.targetCol,
                        colLabels = colLabels,
                        tag = "table-relation-target-col",
                        allowNone = false,
                        excluded = setOfNotNull(config.sourceCol, config.edgeLabelCol, config.groupCol),
                        onSelect = { updateConfig(config.copy(targetCol = it)) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_edge_label),
                        selected = config.edgeLabelCol,
                        colLabels = colLabels,
                        tag = "table-relation-edge-label-col",
                        allowNone = true,
                        excluded = setOfNotNull(config.sourceCol, config.targetCol, config.groupCol),
                        onSelect = { updateConfig(config.copy(edgeLabelCol = it, edgeLabelUnit = "")) },
                    )
                    RoleDropdown(
                        label = stringResource(R.string.table_relation_role_group),
                        selected = config.groupCol,
                        colLabels = colLabels,
                        tag = "table-relation-group-col",
                        allowNone = true,
                        excluded = setOfNotNull(config.sourceCol, config.targetCol, config.edgeLabelCol),
                        onSelect = { updateConfig(config.copy(groupCol = it)) },
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.table_relation_directed), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = config.directed,
                            onCheckedChange = { updateConfig(config.copy(directed = it)) },
                            modifier = Modifier.testTag("table-relation-directed"),
                        )
                    }
                    if (!config.directed) {
                        Text(
                            stringResource(R.string.table_relation_directed_off_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(stringResource(R.string.table_relation_layout_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val layouts = listOf(
                            "auto" to stringResource(R.string.table_relation_layout_auto),
                            "tiered" to stringResource(R.string.table_relation_layout_tiered),
                            "group" to stringResource(R.string.table_relation_layout_group),
                            "circular" to stringResource(R.string.table_relation_layout_circular),
                        )
                        layouts.forEach { (keyName, label) ->
                            FilterChip(
                                selected = config.layout == keyName,
                                onClick = { updateConfig(config.copy(layout = keyName)) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("table-relation-layout-$keyName"),
                            )
                        }
                    }
                }
            }

            TableRelationKind.Treemap -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = config.treemapMode == TreemapMappingMode.FLAT,
                            onClick = { updateConfig(config.copy(treemapMode = TreemapMappingMode.FLAT)) },
                            label = { Text(stringResource(R.string.table_relation_treemap_mode_flat)) },
                            modifier = Modifier.testTag("table-relation-mode-flat"),
                        )
                        FilterChip(
                            selected = config.treemapMode == TreemapMappingMode.LEVELS,
                            onClick = { updateConfig(config.copy(treemapMode = TreemapMappingMode.LEVELS)) },
                            label = { Text(stringResource(R.string.table_relation_treemap_mode_levels)) },
                            modifier = Modifier.testTag("table-relation-mode-levels"),
                        )
                    }
                    if (config.treemapMode == TreemapMappingMode.FLAT) {
                        RoleDropdown(
                            label = stringResource(R.string.table_relation_role_id),
                            selected = config.idCol,
                            colLabels = colLabels,
                            tag = "table-relation-id-col",
                            allowNone = false,
                            excluded = setOfNotNull(config.parentIdCol, config.weightCol, config.labelCol),
                            onSelect = { updateConfig(config.copy(idCol = it)) },
                        )
                        RoleDropdown(
                            label = stringResource(R.string.table_relation_role_parent_id),
                            selected = config.parentIdCol,
                            colLabels = colLabels,
                            tag = "table-relation-parent-col",
                            allowNone = false,
                            excluded = setOfNotNull(config.idCol, config.weightCol, config.labelCol),
                            onSelect = { updateConfig(config.copy(parentIdCol = it)) },
                        )
                        RoleDropdown(
                            label = stringResource(R.string.table_relation_role_label),
                            selected = config.labelCol,
                            colLabels = colLabels,
                            tag = "table-relation-label-col",
                            allowNone = true,
                            excluded = setOfNotNull(config.idCol, config.parentIdCol, config.weightCol),
                            onSelect = { updateConfig(config.copy(labelCol = it)) },
                        )
                        RoleDropdown(
                            label = stringResource(R.string.table_relation_role_weight),
                            selected = config.weightCol,
                            colLabels = colLabels,
                            tag = "table-relation-weight-col",
                            allowNone = false,
                            excluded = setOfNotNull(config.idCol, config.parentIdCol, config.labelCol),
                            onSelect = { updateConfig(config.copy(weightCol = it)) },
                        )
                        Text(
                            stringResource(R.string.table_relation_treemap_flat_weight_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(R.string.table_relation_levels_hint, RELATION_MAX_DEPTH),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            colLabels.indices.forEach { idx ->
                                val orderIdx = config.levelCols.indexOf(idx)
                                FilterChip(
                                    selected = orderIdx >= 0,
                                    onClick = {
                                        val next = if (orderIdx >= 0) {
                                            config.levelCols - idx
                                        } else if (config.levelCols.size < RELATION_MAX_DEPTH) {
                                            config.levelCols + idx
                                        } else {
                                            config.levelCols
                                        }
                                        if (next != config.levelCols) updateConfig(config.copy(levelCols = next))
                                    },
                                    label = {
                                        val text = if (orderIdx >= 0) "${orderIdx + 1} · ${colLabels[idx]}" else colLabels[idx]
                                        Text(text)
                                    },
                                    modifier = Modifier.testTag("relation-level-col-$idx"),
                                )
                            }
                        }
                        TextButton(
                            onClick = { updateConfig(config.copy(levelCols = emptyList())) },
                            modifier = Modifier.testTag("table-relation-levels-clear"),
                        ) { Text(stringResource(R.string.table_relation_levels_clear)) }
                        RoleDropdown(
                            label = stringResource(R.string.table_relation_role_weight),
                            selected = config.weightCol,
                            colLabels = colLabels,
                            tag = "table-relation-weight-col",
                            allowNone = false,
                            excluded = config.levelCols.toSet(),
                            onSelect = { updateConfig(config.copy(weightCol = it)) },
                        )
                    }
                }
            }
        }

        Button(
            onClick = { result = mapTableToRelation(table, config, labels) },
            enabled = roleError == null,
            modifier = Modifier.fillMaxWidth().testTag("table-relation-convert"),
        ) { Text(stringResource(R.string.table_relation_convert)) }

        if (res == null) {
            Text(
                text = if (roleError != null) stringResource(R.string.table_relation_initial_hint)
                else stringResource(R.string.table_relation_role_missing_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("table-relation-summary"),
            )
            if (res.totalMismatchCount > 0) {
                Text(
                    text = stringResource(R.string.table_relation_total_mismatch, res.totalMismatchCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (res.status == RelationMapStatus.Cycle) {
                OutlinedButton(
                    onClick = {
                        val next = TableRelationConfig(
                            kind = TableRelationKind.Network,
                            sourceCol = config.sourceCol,
                            targetCol = config.targetCol,
                            edgeLabelCol = config.weightCol,
                            edgeLabelUnit = res.unit,
                            directed = true,
                            layout = "auto",
                        )
                        config = next
                        result = mapTableToRelation(table, next, labels)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("table-relation-open-network"),
                ) { Text(stringResource(R.string.table_relation_open_network)) }
            }
            if (fragmentHtml != null) {
                Box(Modifier.fillMaxWidth().testTag("table-relation-preview-card")) {
                    HtmlCardHost(
                        conversationId = "table-relation-preview",
                        allowExternalResources = false,
                        maxActiveCards = 2,
                    ) {
                        CardPreview(
                            html = fragmentHtml,
                            cardKey = CardKey.of("table_relation_preview", 0, fragmentHtml),
                            allowExternalResources = false,
                            maxActiveCards = 2,
                            onWebViewChanged = { wv ->
                                webView = wv
                                onPreviewWebViewChanged?.invoke(wv)
                            },
                        )
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleDropdown(
    label: String,
    selected: Int?,
    colLabels: List<String>,
    tag: String,
    allowNone: Boolean,
    excluded: Set<Int>,
    onSelect: (Int?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val noneText = stringResource(R.string.table_relation_role_none)
    val valueText = selected?.let { idx -> "${idx + 1} · ${colLabels[idx]}" } ?: noneText
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().testTag(tag),
            ) { Text(valueText, maxLines = 1) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (allowNone) {
                    DropdownMenuItem(
                        text = { Text(noneText) },
                        onClick = { expanded = false; onSelect(null) },
                        modifier = Modifier.testTag("$tag-option-none"),
                    )
                }
                colLabels.indices.forEach { idx ->
                    DropdownMenuItem(
                        text = { Text("${idx + 1} · ${colLabels[idx]}") },
                        enabled = idx !in excluded,
                        onClick = { expanded = false; onSelect(idx) },
                        modifier = Modifier.testTag("$tag-option-$idx"),
                    )
                }
            }
        }
    }
}

@Composable
private fun rowStatusText(report: RelationRowReport): String {
    val base = when (report.reasonCode) {
        "ok" -> stringResource(R.string.table_relation_reason_ok)
        "zero_weight" -> stringResource(R.string.table_relation_reason_zero_weight)
        "protected_cell" -> stringResource(R.string.table_relation_reason_protected_cell)
        "empty_source" -> stringResource(R.string.table_relation_reason_empty_source)
        "empty_target" -> stringResource(R.string.table_relation_reason_empty_target)
        "empty_id" -> stringResource(R.string.table_relation_reason_empty_id)
        "duplicate_id" -> stringResource(R.string.table_relation_reason_duplicate_id)
        "orphan" -> stringResource(R.string.table_relation_reason_orphan, report.reasonDetail)
        "cycle" -> stringResource(R.string.table_relation_reason_cycle)
        "invalid_weight" -> stringResource(R.string.table_relation_reason_invalid_weight)
        "negative_weight" -> stringResource(R.string.table_relation_reason_negative_weight)
        "missing_unit" -> stringResource(R.string.table_relation_reason_missing_unit)
        "mixed_unit" -> stringResource(R.string.table_relation_reason_mixed_unit, report.reasonDetail)
        "empty_level" -> stringResource(R.string.table_relation_reason_empty_level)
        "depth" -> stringResource(R.string.table_relation_reason_depth)
        "self_loop" -> stringResource(R.string.table_relation_reason_self_loop_ok)
        else -> report.reasonCode
    }
    val detail = report.reasonDetail
    return if (report.reasonCode == "ok" && detail.startsWith("merged_rows:")) {
        val rows = detail.removePrefix("merged_rows:")
        base + " · " + stringResource(R.string.table_relation_reason_merged_rows, rows)
    } else {
        base
    }
}
