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

@Composable
internal fun MemoryListDialogs(
    assistant: Assistant,
    memories: List<AssistantMemory>,
    consolidationStatus: MemoryConsolidationStatus,
    memoryDialogState: EditState<AssistantMemory>,
    onUpdateTimeReminderInterval: (Int) -> Unit,
    onApplyProposals: (Set<Long>) -> Unit,
    onUpdateAndReviewSharing: ((AssistantMemory) -> Unit)?,
    showTimeReminderIntervalDialogState: MutableState<Boolean>,
    detailProposalState: MutableState<MemoryConsolidationProposal?>,
    selectedProposalsState: MutableState<Set<Long>>,
    confirmProposalsState: MutableState<Boolean>,
) {
    var showTimeReminderIntervalDialog by showTimeReminderIntervalDialogState
    var detailProposal by detailProposalState
    var selectedProposals by selectedProposalsState
    var confirmProposals by confirmProposalsState
    if (confirmProposals) {
        val picked = consolidationStatus.suggestions.filter { it.id in selectedProposals }
        val deletes = picked.count { it.action == "delete" }
        AlertDialog(
            onDismissRequest = { confirmProposals = false },
            title = {
                Text(stringResource(R.string.assistant_page_memory_consolidation_confirm_title, picked.size))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_consolidation_confirm_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    picked.forEach { proposal ->
                        val target = memories.firstOrNull { it.id == proposal.targetId }
                        Text(
                            text = proposeChangeSummary(proposal, target),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (proposal.action == "delete") {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (deletes > 0) {
                        Text(
                            text = stringResource(
                                R.string.assistant_page_memory_consolidation_confirm_delete_warning,
                                deletes,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmProposals = false
                    val ids = selectedProposals
                    selectedProposals = emptySet()
                    onApplyProposals(ids)
                }) {
                    Text(stringResource(R.string.assistant_page_memory_consolidation_confirm_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmProposals = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    detailProposal?.let { proposal ->
        AlertDialog(
            onDismissRequest = { detailProposal = null },
            title = { Text(proposal.detailTitle()) },
            text = {
                Column(
                    modifier = Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 全文，不截断——这正是这个弹层存在的理由
                    Text(text = proposal.detailContent())
                    proposal.expectedRevision?.let { Text("Expected revision: v$it") }
                    if (proposal.dependsOn.isNotEmpty()) {
                        Text("Requires ${proposal.dependsOn.size} specific operation(s) to remain applied and unchanged.")
                    }
                    proposal.importance?.let { importance ->
                        Text(
                            text = stringResource(
                                R.string.assistant_page_memory_consolidation_detail_importance,
                                importance,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    proposal.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Text(
                            text = stringResource(
                                R.string.assistant_page_memory_consolidation_detail_description,
                                description,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 说明「这条为什么没进库」——避免再被读成一次失败的写入
                    Text(
                        text = stringResource(R.string.assistant_page_memory_consolidation_detail_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { detailProposal = null }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    if (showTimeReminderIntervalDialog) {
        MemoryTimeReminderIntervalDialog(
            initialMinutes = assistant.timeReminderIntervalMinutes,
            onDismiss = { showTimeReminderIntervalDialog = false },
            onSave = { minutes ->
                onUpdateTimeReminderInterval(minutes)
                showTimeReminderIntervalDialog = false
            },
        )
    }

    // 记忆对话框
    memoryDialogState.EditStateContent { memory, update ->
        val canShare = onUpdateAndReviewSharing != null && !assistant.useGlobalMemory &&
            memory.id.isNotBlank() && memory.kind != MemoryKind.TASK
        var reviewSharing by remember(memory.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                memoryDialogState.dismiss()
            },
            title = {
                Text(stringResource(R.string.assistant_page_manage_memory_title))
            },
            text = {
                Column(
                    modifier = Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MemoryKind.entries.forEach { kind ->
                            FilterChip(
                                selected = memory.kind == kind,
                                // The user must explicitly turn off the anchor switch first.
                                // Saving then combines unanchoring and reclassification in one CAS.
                                enabled = kind != MemoryKind.TASK || !memory.isAnchor,
                                onClick = {
                                    update(memory.copy(
                                        kind = kind,
                                        dueAt = if (kind == MemoryKind.TASK) memory.dueAt else 0L,
                                    ))
                                },
                                label = { Text(memoryKindLabel(kind)) },
                            )
                        }
                    }
                    if (memory.isAnchor) {
                        Text(
                            stringResource(R.string.assistant_page_memory_task_unanchor_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (memory.kind == MemoryKind.TASK) {
                        MemoryDueDateEditor(memory.dueAt) { update(memory.copy(dueAt = it)) }
                    }
                    TextField(
                        value = memory.content,
                        onValueChange = {
                            update(memory.copy(content = it))
                        },
                        label = {
                            Text(stringResource(R.string.assistant_page_manage_memory_title))
                        },
                        minLines = 2,
                        maxLines = 8
                    )
                    // 主题词（清单行主体）：预算外的记忆只以这一行露出，故可在此补/改。
                    // 留空=不写清单主题（渲染时用内容截断兜底），不是错误状态。
                    TextField(
                        value = memory.description,
                        onValueChange = { update(memory.copy(description = it)) },
                        label = {
                            Text(stringResource(R.string.assistant_page_memory_description_label))
                        },
                        supportingText = {
                            Text(stringResource(R.string.assistant_page_memory_description_hint))
                        },
                        minLines = 1,
                        maxLines = 3
                    )
                    // 别名（批次 3）：原始文本是本弹层的本地权威（逐键解析只作投影，不回写
                    // 文本框——否则尾随逗号/空行会被吞掉、光标漂移）；确认时以解析结果落库，
                    // 越限截断交给仓库（encodeAliases）。
                    var aliasesText by remember(memory.id.ifEmpty { "new" }) {
                        mutableStateOf(memory.aliases.joinToString("\n"))
                    }
                    TextField(
                        value = aliasesText,
                        onValueChange = {
                            aliasesText = it
                            update(memory.copy(aliases = it.split('\n', ',')
                                .map(String::trim).filter(String::isNotEmpty).distinct()))
                        },
                        label = {
                            Text(stringResource(R.string.assistant_page_memory_aliases_label))
                        },
                        supportingText = {
                            Text(stringResource(R.string.assistant_page_memory_aliases_hint))
                        },
                        minLines = 1,
                        maxLines = 3
                    )
                    // 重要度：决定该记忆在预算内能否进上下文（模型写入时给初值，用户可在此覆盖）。
                    // 注入预算有限，故这个值直接影响「谁会出现在后续对话里」。
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.assistant_page_memory_importance),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = "%.2f".format(memory.importance),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = memory.importance,
                            onValueChange = { update(memory.copy(importance = it)) },
                            valueRange = 0f..1f,
                        )
                    }
                    // L1 固化：进 system 层的「Anchors」块 —— 换来 system 级权重。
                    // 配额仅 5 条、且只由用户在此手动固化（AI 不得自填，见 MemoryRepository）。
                    // **只对新会话生效**：已有会话在它开始时冻过集合了，要采纳得显式按下
                    // 会话菜单「本对话固化记忆」或本页的「固化记忆」（设计稿 §5）。
                    if (memory.kind != MemoryKind.TASK) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.assistant_page_memory_anchor),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = stringResource(R.string.assistant_page_memory_anchor_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = memory.isAnchor,
                                onCheckedChange = { update(memory.copy(isAnchor = it)) },
                            )
                        }
                    }
                    if (canShare) ReviewSharingAfterSave(reviewSharing) { reviewSharing = it }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (canShare && reviewSharing) {
                            memoryDialogState.dismiss()
                            onUpdateAndReviewSharing(memory)
                        } else memoryDialogState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        memoryDialogState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            }
        )
    }
}
