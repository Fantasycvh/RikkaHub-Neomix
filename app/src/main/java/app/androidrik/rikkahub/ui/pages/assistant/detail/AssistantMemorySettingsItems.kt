package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import java.time.LocalDate
import java.time.ZoneOffset
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField as TextField
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import app.androidrik.rikkahub.ui.components.ui.ScrollJumperBar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.GripVertical
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.FileUp
import me.rerere.hugeicons.stroke.MoreVertical
import app.androidrik.rikkahub.utils.toLocalDateTime
import app.androidrik.rikkahub.data.ai.MEMORY_CONSOLIDATION_ALL_HISTORY
import app.androidrik.rikkahub.data.ai.MemoryConsolidationProposal
import app.androidrik.rikkahub.data.ai.MemoryConsolidationStatus
import app.androidrik.rikkahub.data.ai.detailContent
import app.androidrik.rikkahub.data.ai.proposeChangeSummary
import app.androidrik.rikkahub.data.ai.memoryConsolidationCoversAllHistory
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.detailTitle
import app.androidrik.rikkahub.data.ai.describe
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.components.ui.RikkaConfirmDialog
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.titleRes
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.writeClipboardText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.MutableState
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.EditState

internal fun LazyListScope.memorySettingsItem(
    assistant: Assistant,
    memories: List<AssistantMemory>,
    consolidationStatus: MemoryConsolidationStatus,
    navController: Navigator,
    triggerModeTitleRes: Int,
    visibleMemories: List<AssistantMemory>,
    onUpdateAssistant: (Assistant) -> Unit,
    onSuggestFollowUps: (Boolean) -> Unit,
    onOrganize: () -> Unit,
    onFreezeAnchors: () -> Unit,
    onRejectProposals: (Set<Long>) -> Unit,
    memoryDialogState: EditState<AssistantMemory>,
    kindFilterState: MutableState<MemoryKind?>,
    showTimeReminderIntervalDialogState: MutableState<Boolean>,
    detailProposalState: MutableState<MemoryConsolidationProposal?>,
    selectedProposalsState: MutableState<Set<Long>>,
    confirmProposalsState: MutableState<Boolean>,
    activeFold: String?,
    onActiveFoldChange: (String?) -> Unit,
) {
    item(key = "memory-settings") {
        var kindFilter by kindFilterState
        var showTimeReminderIntervalDialog by showTimeReminderIntervalDialogState
        var detailProposal by detailProposalState
        var selectedProposals by selectedProposalsState
        var confirmProposals by confirmProposalsState

        val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
        val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)
        val autoFoldTitle = stringResource(R.string.assistant_memory_auto_consolidation_title)
        val autoFoldHint = buildFoldHint(
            listOf(
                stringResource(R.string.assistant_page_memory_consolidation) + ": " +
                    (if (assistant.memoryConsolidationSince > 0L) enabledChip else disabledChip),
            ),
            fallback = autoFoldTitle,
        )
        val refFoldTitle = stringResource(R.string.assistant_memory_reference_reminder_title)
        val refFoldHint = buildFoldHint(
            listOf(
                stringResource(R.string.assistant_page_recent_chats) + ": " +
                    (if (assistant.enableRecentChatsReference) enabledChip else disabledChip),
                stringResource(R.string.assistant_page_time_reminder) + ": " +
                    (if (assistant.enableTimeReminder) enabledChip else disabledChip),
            ),
            fallback = refFoldTitle,
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 主区「记忆与写入审批」（assistant.memory.enable 等 4 键）
            CardGroup {
                item(
                    anchorId = "assistant.memory.enable",
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_memory_desc)) },
                    trailingContent = {
                        Switch(
                            checked = assistant.enableMemory,
                            onCheckedChange = { enabled ->
                                onUpdateAssistant(assistant.copy(enableMemory = enabled))
                            },
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_memory_suggest_followups_title)) },
                    supportingContent = { Text(stringResource(R.string.assistant_memory_suggest_followups_desc)) },
                    trailingContent = {
                        Switch(
                            checked = assistant.suggestFollowUps,
                            onCheckedChange = onSuggestFollowUps,
                            enabled = assistant.enableMemory && assistant.memoryMode == MemoryMode.ENTRIES,
                        )
                    },
                )
                item(
                    anchorId = "assistant.memory.use_global",
                    headlineContent = { Text(stringResource(R.string.assistant_page_global_memory)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.assistant_page_global_memory_desc))
                            Text(
                                text = stringResource(
                                    if (assistant.useGlobalMemory) {
                                        R.string.assistant_memory_global_hint
                                    } else {
                                        R.string.assistant_memory_isolated_hint
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.useGlobalMemory,
                            onCheckedChange = { enabled ->
                                onUpdateAssistant(assistant.copy(useGlobalMemory = enabled))
                            },
                            enabled = assistant.enableMemory,
                        )
                    },
                )
                item(
                    anchorId = "assistant.memory.create_approval",
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory_create_approval)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.assistant_page_memory_create_approval_desc))
                            SettingScopeBadge(kind = SettingScopeKind.ASSISTANT)
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.memoryCreateApproval,
                            onCheckedChange = { enabled ->
                                onUpdateAssistant(assistant.copy(memoryCreateApproval = enabled))
                            },
                            enabled = assistant.enableMemory,
                        )
                    },
                )
                item(
                    anchorId = "assistant.memory.modify_approval",
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory_modify_approval)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.assistant_page_memory_modify_approval_desc))
                            SettingScopeBadge(kind = SettingScopeKind.ASSISTANT)
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.memoryModifyApproval,
                            onCheckedChange = { enabled ->
                                onUpdateAssistant(assistant.copy(memoryModifyApproval = enabled))
                            },
                            enabled = assistant.enableMemory,
                        )
                    },
                )
            }

            CardGroup {
                settingAdvancedGroup(
                    title = autoFoldTitle,
                    hint = autoFoldHint,
                    foldId = "assistant.memory.auto_consolidation",
                    expanded = activeFold == "assistant.memory.auto_consolidation",
                    onToggle = { open -> onActiveFoldChange(if (open) "assistant.memory.auto_consolidation" else null) },
                ) {
                    item(
                        anchorId = "assistant.memory.consolidation",
                        headlineContent = { Text(stringResource(R.string.assistant_page_memory_consolidation)) },
                        supportingContent = { Text(stringResource(R.string.assistant_page_memory_consolidation_desc)) },
                        trailingContent = {
                            Switch(
                                checked = assistant.memoryConsolidationSince > 0L,
                                onCheckedChange = { checked ->
                                    onUpdateAssistant(
                                        assistant.copy(
                                            memoryConsolidationSince = if (checked) System.currentTimeMillis() else 0L
                                        )
                                    )
                                },
                                enabled = assistant.enableMemory,
                            )
                        },
                    )
                    if (assistant.enableMemory && assistant.memoryConsolidationSince > 0L) {
                        item(
                            anchorId = "assistant.memory.consolidation_reclassify",
                            headlineContent = { Text(stringResource(R.string.assistant_page_memory_consolidation_kind_change)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_memory_consolidation_kind_change_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = assistant.memoryConsolidationReclassify,
                                    onCheckedChange = { onUpdateAssistant(assistant.copy(memoryConsolidationReclassify = it)) },
                                    enabled = assistant.enableMemory,
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.assistant_page_memory_consolidation_range)) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.assistant_page_memory_consolidation_range_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = !assistant.memoryConsolidationCoversAllHistory(),
                                            onClick = {
                                                if (assistant.memoryConsolidationCoversAllHistory()) {
                                                    onUpdateAssistant(
                                                        assistant.copy(memoryConsolidationSince = System.currentTimeMillis())
                                                    )
                                                }
                                            },
                                            label = { Text(stringResource(R.string.assistant_page_memory_consolidation_range_new)) },
                                        )
                                        FilterChip(
                                            selected = assistant.memoryConsolidationCoversAllHistory(),
                                            onClick = {
                                                if (!assistant.memoryConsolidationCoversAllHistory()) {
                                                    onUpdateAssistant(
                                                        assistant.copy(memoryConsolidationSince = MEMORY_CONSOLIDATION_ALL_HISTORY)
                                                    )
                                                }
                                            },
                                            label = { Text(stringResource(R.string.assistant_page_memory_consolidation_range_all)) },
                                        )
                                    }
                                }
                            },
                        )
                    }
                    // 全局触发方式跳转行（标“全局：当前模式”，跳 SettingMemory）
                    if (assistant.enableMemory) {
                        item(
                            onClick = { navController.navigate(Screen.SettingMemory) },
                            headlineContent = { Text(stringResource(R.string.memory_trigger_page_title)) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(stringResource(R.string.memory_trigger_global_scope, stringResource(triggerModeTitleRes)))
                                    SettingScopeBadge(kind = SettingScopeKind.GLOBAL)
                                }
                            },
                        )
                    }
                }

                settingAdvancedGroup(
                    title = refFoldTitle,
                    hint = refFoldHint,
                    foldId = "assistant.memory.reference_reminder",
                    expanded = activeFold == "assistant.memory.reference_reminder",
                    onToggle = { open -> onActiveFoldChange(if (open) "assistant.memory.reference_reminder" else null) },
                ) {
                    item(
                        anchorId = "assistant.memory.recent_chats",
                        headlineContent = { Text(stringResource(R.string.assistant_page_recent_chats)) },
                        supportingContent = { Text(stringResource(R.string.assistant_page_recent_chats_desc)) },
                        trailingContent = {
                            Switch(
                                checked = assistant.enableRecentChatsReference,
                                onCheckedChange = { onUpdateAssistant(assistant.copy(enableRecentChatsReference = it)) },
                            )
                        },
                    )
                    item(
                        anchorId = "assistant.memory.time_reminder",
                        headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder)) },
                        supportingContent = { Text(stringResource(R.string.assistant_page_time_reminder_desc)) },
                        trailingContent = {
                            Switch(
                                checked = assistant.enableTimeReminder,
                                onCheckedChange = { onUpdateAssistant(assistant.copy(enableTimeReminder = it)) },
                            )
                        },
                    )
                    if (assistant.enableTimeReminder) {
                        item(
                            anchorId = "assistant.memory.time_reminder_interval",
                            headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval_desc)) },
                            trailingContent = {
                                Text(stringResource(R.string.assistant_page_time_reminder_interval_value, assistant.timeReminderIntervalMinutes))
                            },
                            onClick = { showTimeReminderIntervalDialog = true },
                        )
                    }
                }
            }

            // 一次性动作独立分组（按钮样式，不与 Switch 混排）
            CardGroup(title = { Text(stringResource(R.string.assistant_memory_actions_group_title)) }) {
                if (assistant.enableMemory) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.assistant_page_memory_freeze)) },
                        supportingContent = { Text(stringResource(R.string.assistant_page_memory_freeze_desc)) },
                    ) {
                        AppButton(
                            onClick = onFreezeAnchors,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.assistant_page_memory_freeze_action))
                        }
                    }
                }
                if (assistant.memoryConsolidationSince > 0L) {
                    val lastRun = consolidationStatus.lastRun
                    val suggestions = consolidationStatus.suggestions
                    formItem(
                        headlineContent = { Text(stringResource(R.string.assistant_page_memory_consolidate_now)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = when {
                                        consolidationStatus.running ->
                                            stringResource(R.string.assistant_page_memory_consolidation_running)

                                        consolidationStatus.pendingTurns > 0 -> stringResource(
                                            R.string.assistant_page_memory_consolidation_pending,
                                            consolidationStatus.pendingConversations,
                                            consolidationStatus.pendingTurns,
                                        )

                                        lastRun != null -> stringResource(
                                            R.string.assistant_page_memory_consolidation_last,
                                            lastRun.changedMemories,
                                            lastRun.proposals.size,
                                        )

                                        else -> stringResource(R.string.assistant_page_memory_consolidation_never)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                lastRun?.error?.let { error ->
                                    Text(text = error, style = MaterialTheme.typography.bodySmall)
                                }
                                if (consolidationStatus.waitingForReview) {
                                    Text(
                                        text = stringResource(R.string.assistant_page_memory_consolidation_waiting_review),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                    Text(
                                        text = stringResource(R.string.assistant_page_memory_consolidation_waiting_review_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                lastRun?.takeIf { it.fullReview && it.libraryTotal > 0 }?.let { run ->
                                    if (!run.libraryPageDone) {
                                        Text(
                                            text = stringResource(
                                                R.string.assistant_page_memory_consolidation_library_progress,
                                                run.libraryReviewed,
                                                run.libraryTotal,
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (suggestions.isNotEmpty()) {
                                    Text(
                                        text = stringResource(
                                            R.string.assistant_page_memory_consolidation_proposals,
                                            Instant.ofEpochMilli(consolidationStatus.suggestionsAt).toLocalDateTime(),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    suggestions.forEach { proposal ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = proposal.id in selectedProposals,
                                                onCheckedChange = { checked ->
                                                    selectedProposals = if (checked) {
                                                        selectedProposals + proposal.id
                                                    } else {
                                                        selectedProposals - proposal.id
                                                    }
                                                },
                                            )
                                            Text(
                                                text = proposal.describe(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { detailProposal = proposal }
                                                    .padding(vertical = 4.dp),
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = { confirmProposals = true },
                                            enabled = selectedProposals.isNotEmpty(),
                                        ) {
                                            Text(
                                                stringResource(
                                                    R.string.assistant_page_memory_consolidation_apply,
                                                    selectedProposals.size,
                                                )
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                val picked = selectedProposals
                                                selectedProposals = emptySet()
                                                onRejectProposals(picked)
                                            },
                                            enabled = selectedProposals.isNotEmpty(),
                                        ) {
                                            Text(stringResource(R.string.assistant_page_memory_consolidation_reject))
                                        }
                                    }
                                }
                            }
                        },
                    ) {
                        if (consolidationStatus.running) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        } else {
                            AppButton(
                                onClick = onOrganize,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.assistant_page_memory_consolidate_action))
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.assistant_page_manage_memory_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .align(Alignment.CenterStart)
                )

                IconButton(
                    onClick = { memoryDialogState.open(AssistantMemory("", "")) },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Icon(imageVector = HugeIcons.Add01, contentDescription = null)
                }
            }

            Text(
                text = stringResource(R.string.assistant_page_memory_capacity, memories.size, 200),
                style = MaterialTheme.typography.labelLarge,
            )
            if (memories.size >= 200) {
                Text(
                    text = stringResource(R.string.assistant_page_memory_capacity_full_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val kindCounts = memoryKindCounts(memories)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = kindFilter == null,
                    onClick = { kindFilter = null },
                    label = { Text(stringResource(R.string.assistant_page_memory_filter_all, memories.size)) },
                )
                MemoryKind.entries.forEach { kind ->
                    FilterChip(
                        selected = kindFilter == kind,
                        onClick = { kindFilter = kind },
                        label = {
                            Text(
                                stringResource(
                                    R.string.assistant_page_memory_filter_count,
                                    memoryKindLabel(kind),
                                    kindCounts.getValue(kind),
                                )
                            )
                        },
                    )
                }
            }
            if (kindFilter == MemoryKind.PROFILE || (kindFilter == null && memories.any { it.kind == MemoryKind.PROFILE })) {
                Text(
                    text = stringResource(R.string.assistant_page_memory_profile_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (visibleMemories.isEmpty()) {
                Text(stringResource(R.string.assistant_page_memory_filter_empty))
            }
        }
    }
}
