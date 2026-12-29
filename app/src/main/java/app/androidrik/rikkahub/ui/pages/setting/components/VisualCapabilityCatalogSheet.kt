package app.androidrik.rikkahub.ui.pages.setting.components

import android.content.ClipData
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.visual.VisualCapabilityAvailability
import app.androidrik.rikkahub.data.visual.VisualCapabilityCatalog
import app.androidrik.rikkahub.data.visual.VisualCapabilityCategory
import app.androidrik.rikkahub.data.visual.VisualCapabilityEnvironment
import app.androidrik.rikkahub.data.visual.VisualCapabilityItem
import app.androidrik.rikkahub.data.visual.VisualCapabilityRenderKind
import app.androidrik.rikkahub.ui.components.cards.ChatCardBlock
import app.androidrik.rikkahub.ui.components.cards.HtmlCardHost
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import com.dokar.sonner.ToastType
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

private val CATALOG_PREVIEW_MESSAGE_ID = Uuid.parse("00000000-0000-0000-0000-000000000042")

@StringRes
private fun VisualCapabilityCategory?.labelRes(): Int = when (this) {
    null -> R.string.visual_catalog_all_categories
    VisualCapabilityCategory.MARKDOWN_NATIVE -> R.string.visual_catalog_cat_markdown
    VisualCapabilityCategory.DATA_CHARTS -> R.string.visual_catalog_cat_data
    VisualCapabilityCategory.MATH_SCIENCE -> R.string.visual_catalog_cat_math
    VisualCapabilityCategory.INTERACTIVE_LEARNING -> R.string.visual_catalog_cat_learning
    VisualCapabilityCategory.PROJECT_DOCS -> R.string.visual_catalog_cat_docs
    VisualCapabilityCategory.MEDIA_COMPARE -> R.string.visual_catalog_cat_media
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisualCapabilityCatalogSheet(
    displaySetting: DisplaySetting,
    chartToolEnabled: Boolean? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val allItems = VisualCapabilityCatalog.items
    val environment = remember(displaySetting, chartToolEnabled) {
        VisualCapabilityEnvironment(displaySetting = displaySetting, chartToolEnabled = chartToolEnabled)
    }
    val activeCount = remember(environment) { VisualCapabilityCatalog.availableItems(environment).size }
    var selectedCategory by rememberSaveable { mutableStateOf<VisualCapabilityCategory?>(null) }
    var expandedPreviewId by rememberSaveable { mutableStateOf<String?>(null) }
    val filteredItems = remember(selectedCategory) { VisualCapabilityCatalog.byCategory(selectedCategory) }
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val copiedMsg = stringResource(R.string.visual_catalog_copied)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Lucide.Sparkles,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.visual_catalog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.visual_catalog_enabled_count, activeCount, allItems.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(R.string.visual_catalog_close),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val categories: List<VisualCapabilityCategory?> = listOf(null) + VisualCapabilityCategory.entries
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = {
                            selectedCategory = cat
                            if (cat != null && filteredItems.none { it.id == expandedPreviewId }) {
                                expandedPreviewId = null
                            }
                        },
                        modifier = Modifier.testTag("visual-catalog-cat-${cat?.name ?: "ALL"}"),
                        label = { Text(stringResource(cat.labelRes())) },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Box(modifier = Modifier.weight(1f, fill = false)) {
                HtmlCardHost(
                    conversationId = "visual-capability-catalog-preview",
                    allowExternalResources = false,
                    maxActiveCards = 1,
                ) {
                    CompositionLocalProvider(
                        LocalSettings provides LocalSettings.current.copy(displaySetting = displaySetting),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            filteredItems.forEach { item ->
                                VisualCapabilityRow(
                                    item = item,
                                    availability = VisualCapabilityCatalog.availability(item, environment),
                                    htmlCardsEnabled = displaySetting.enableHtmlCards,
                                    previewExpanded = expandedPreviewId == item.id,
                                    onTogglePreview = {
                                        expandedPreviewId = if (expandedPreviewId == item.id) null else item.id
                                    },
                                    onCopySample = {
                                        val payload = if (item.renderKind == VisualCapabilityRenderKind.HTML_CARD) {
                                            "```html-card\n${item.sampleContent}\n```"
                                        } else {
                                            item.sampleContent
                                        }
                                        scope.launch {
                                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(item.id, payload)))
                                            toaster.show(copiedMsg, type = ToastType.Success)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualCapabilityRow(
    item: VisualCapabilityItem,
    availability: VisualCapabilityAvailability,
    htmlCardsEnabled: Boolean,
    previewExpanded: Boolean,
    onTogglePreview: () -> Unit,
    onCopySample: () -> Unit,
) {
    val shape = appSkinRoundedShape(12f)
    val badgeBg = when (availability) {
        VisualCapabilityAvailability.READY -> MaterialTheme.colorScheme.primaryContainer
        VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL -> MaterialTheme.colorScheme.secondaryContainer
        VisualCapabilityAvailability.DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val badgeFg = when (availability) {
        VisualCapabilityAvailability.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL -> MaterialTheme.colorScheme.onSecondaryContainer
        VisualCapabilityAvailability.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeTextRes = when (availability) {
        VisualCapabilityAvailability.READY -> R.string.visual_catalog_status_ready
        VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL -> R.string.visual_catalog_status_needs_tool
        VisualCapabilityAvailability.DISABLED -> R.string.visual_catalog_status_disabled
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("visual-catalog-item-${item.id}"),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(item.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = appSkinRoundedShape(8f),
                    color = badgeBg,
                    modifier = Modifier.testTag("visual-catalog-status-${item.id}"),
                ) {
                    Text(
                        text = stringResource(badgeTextRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = stringResource(item.summaryRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = appSkinRoundedShape(8f),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    text = item.syntaxSummary,
                    fontFamily = JetbrainsMono,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppFilledTonalButton(
                    onClick = onTogglePreview,
                    modifier = Modifier.testTag("visual-catalog-preview-${item.id}"),
                ) {
                    Icon(
                        imageVector = if (previewExpanded) Lucide.X else Lucide.Eye,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = stringResource(
                            if (previewExpanded) R.string.visual_catalog_collapse
                            else R.string.visual_catalog_preview,
                        ),
                    )
                }
                AppTextButton(
                    onClick = onCopySample,
                    modifier = Modifier.testTag("visual-catalog-copy-${item.id}"),
                ) {
                    Icon(
                        imageVector = Lucide.Copy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(text = stringResource(R.string.visual_catalog_copy))
                }
            }

            if (previewExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                when (item.renderKind) {
                    VisualCapabilityRenderKind.HTML_CARD -> {
                        if (htmlCardsEnabled) {
                            ChatCardBlock(
                                cardKey = "catalog-${item.id}",
                                messageId = CATALOG_PREVIEW_MESSAGE_ID,
                                html = item.sampleContent,
                                title = stringResource(item.titleRes),
                                sourceLanguage = "html",
                                allowExternalResources = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visual-catalog-card-${item.id}"),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.visual_catalog_cards_disabled_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    VisualCapabilityRenderKind.CHART_TOOL -> {
                        var showJson by rememberSaveable(item.id) { mutableStateOf(false) }
                        val parsed = remember(item.sampleContent) { ChartModel.parse(item.sampleContent) }
                        if (availability == VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL) {
                            Text(
                                text = stringResource(R.string.visual_catalog_chart_tool_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("visual-catalog-chart-hint-${item.id}"),
                            )
                        }
                        if (parsed is ChartParseResult.Success) {
                            AppTextButton(
                                onClick = { showJson = !showJson },
                                modifier = Modifier.testTag("visual-catalog-chart-toggle-${item.id}"),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (showJson) R.string.visual_catalog_show_chart
                                        else R.string.visual_catalog_show_json,
                                    ),
                                )
                            }
                        }
                        if (!showJson && parsed is ChartParseResult.Success) {
                            ChartCard(
                                spec = parsed.model,
                                modifier = Modifier.fillMaxWidth().testTag("visual-catalog-chart-${item.id}"),
                            )
                        } else {
                            // This is a tool argument sample, never an importable assistant card.
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(
                                    text = item.sampleContent,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth().testTag("visual-catalog-json-${item.id}"),
                                )
                            }
                        }
                    }

                    VisualCapabilityRenderKind.MARKDOWN,
                    VisualCapabilityRenderKind.MERMAID,
                    -> {
                        MarkdownBlock(
                            content = item.sampleContent,
                            documentKey = "catalog-md-${item.id}",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
