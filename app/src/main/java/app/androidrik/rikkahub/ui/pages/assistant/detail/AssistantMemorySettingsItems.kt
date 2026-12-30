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

internal fun LazyListScope.memorySettingsItem(
    assistant: Assistant,
    memories: List<AssistantMemory>,
    consolidationStatus: MemoryConsolidationStatus,
    navController: Navigator,
    triggerModeTitleRes: Int,
    visibleMemories: List<AssistantMemory>,
    onUpdateAssistant: (Assistant) -> Unit,
    onOrganize: () -> Unit,
    onFreezeAnchors: () -> Unit,
    onRejectProposals: (Set<Long>) -> Unit,
    memoryDialogState: EditState<AssistantMemory>,
    kindFilterState: MutableState<MemoryKind?>,
    showTimeReminderIntervalDialogState: MutableState<Boolean>,
    detailProposalState: MutableState<MemoryConsolidationProposal?>,
    selectedProposalsState: MutableState<Set<Long>>,
    confirmProposalsState: MutableState<Boolean>,
) {
        item(key = "memory-settings") {
        var kindFilter by kindFilterState
        var showTimeReminderIntervalDialog by showTimeReminderIntervalDialogState
        var detailProposal by detailProposalState
        var selectedProposals by selectedProposalsState
        var confirmProposals by confirmProposalsState
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardGroup {
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_memory)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.enableMemory,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    enableMemory = it
                                )
                            )
                        }
                    )
                }
            )
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_global_memory)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_global_memory_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.useGlobalMemory,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    useGlobalMemory = it
                                )
                            )
                        },
                        enabled = assistant.enableMemory
                    )
                }
            )
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_memory_modify_approval)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_modify_approval_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.memoryModifyApproval,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    memoryModifyApproval = it
                                )
                            )
                        },
                        enabled = assistant.enableMemory
                    )
                }
            )
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_memory_create_approval)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_create_approval_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.memoryCreateApproval,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    memoryCreateApproval = it
                                )
                            )
                        },
                        enabled = assistant.enableMemory
                    )
                }
            )
            // 触发方式（全局配置）：什么时候整理。与上面的助手级开关正交——那边管「要不要/从哪算」。
            // 摘要显示当前模式；具体参数在触发页里配。
            if (assistant.enableMemory) {
                item(
                    onClick = { navController.navigate(Screen.SettingMemoryTrigger) },
                    headlineContent = { Text(stringResource(R.string.memory_trigger_page_title)) },
                    // 显式标注「全局」：本行只是快捷跳转，配置对全部助手生效（C3.2）
                    supportingContent = {
                        Text(
                            stringResource(
                                R.string.memory_trigger_global_scope,
                                stringResource(triggerModeTitleRes),
                            )
                        )
                    },
                )
            }
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_memory_consolidation)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_memory_consolidation_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        // 开 = 记下开启时刻（它同时是「只对之后的新内容负责」的基线，见
                        // docs/design/design-memory-consolidation.md §7）；关 = 0
                        checked = assistant.memoryConsolidationSince > 0L,
                        onCheckedChange = { checked ->
                            onUpdateAssistant(
                                assistant.copy(
                                    memoryConsolidationSince = if (checked) System.currentTimeMillis() else 0L
                                )
                            )
                        },
                        enabled = assistant.enableMemory
                    )
                }
            )
            // 整理时改类：默认关，与 A1/A2 的严格纪律一致；开启后只在**新轮次有用户直接证据**时
            // 才允许纠正已有记录的类型。共享库时要求所有相关助手都开启（见 MemoryConsolidator）。
            if (assistant.enableMemory && assistant.memoryConsolidationSince > 0L) {
                item(
                    headlineContent = {
                        Text(stringResource(R.string.assistant_page_memory_consolidation_kind_change))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.assistant_page_memory_consolidation_kind_change_desc))
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.memoryConsolidationReclassify,
                            onCheckedChange = {
                                onUpdateAssistant(
                                    assistant.copy(memoryConsolidationReclassify = it)
                                )
                            },
                            enabled = assistant.enableMemory
                        )
                    }
                )
            }
            // 「整理范围」：开启时刻**同时是基线**（只对之后的新内容负责，见
            // docs/design/design-memory-consolidation.md §7）。存量历史整理要求能把基线回拨到最早 ——
            // 否则开启之前的内容**任何路径都够不到**（手动整理原先也受同一基线约束）。
            // 实现上仍只存一个 Long：0 = 关、1 = 全部历史哨兵、其余 = 开启时刻 ⇒ 无 DB 迁移。
            if (assistant.enableMemory && assistant.memoryConsolidationSince > 0L) {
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
                                                assistant.copy(
                                                    memoryConsolidationSince = System.currentTimeMillis()
                                                )
                                            )
                                        }
                                    },
                                    label = {
                                        Text(stringResource(R.string.assistant_page_memory_consolidation_range_new))
                                    },
                                )
                                FilterChip(
                                    selected = assistant.memoryConsolidationCoversAllHistory(),
                                    onClick = {
                                        if (!assistant.memoryConsolidationCoversAllHistory()) {
                                            onUpdateAssistant(
                                                assistant.copy(
                                                    memoryConsolidationSince = MEMORY_CONSOLIDATION_ALL_HISTORY
                                                )
                                            )
                                        }
                                    },
                                    label = {
                                        Text(stringResource(R.string.assistant_page_memory_consolidation_range_all))
                                    },
                                )
                            }
                        }
                    },
                )
            }
            // L1 锚点集合的手动固化（设计稿 §5 的手动刷新点）。
            // 会话只在**开始时**冻结一次锚点；此后新固化的锚点不会挤进已有会话。
            // 一个明确的入口是必要的：光靠"保存记忆时顺带刷新"用户看不见这个行为，
            // 也无从表达「我现在就要让已有会话采纳当前锚点」。
            if (assistant.enableMemory) {
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_page_memory_freeze)) },
                    supportingContent = {
                        Text(stringResource(R.string.assistant_page_memory_freeze_desc))
                    },
                    trailingContent = {
                        TextButton(onClick = onFreezeAnchors) {
                            Text(stringResource(R.string.assistant_page_memory_freeze_action))
                        }
                    }
                )
            }
            // 做梦（V3）的「整理一下」+ 状态 + 本次建议。
            // 建议**只活在进程内**（决策 B：不落库、不做一键应用），重启即失；要按它改就在下面手动改。
            if (assistant.memoryConsolidationSince > 0L) {
                val lastRun = consolidationStatus.lastRun
                // 建议「黏」在状态里（见 MemoryConsolidationStatus）：随后的空跑不会把它冲掉
                val suggestions = consolidationStatus.suggestions
                item(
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
                            // 闸门状态：必须说出来。静默跳过会让用户以为功能坏了，
                            // 而且这句话本身就是**行动指令**（处理掉建议，自动整理就恢复）。
                            if (consolidationStatus.waitingForReview) {
                                Text(
                                    text = stringResource(
                                        R.string.assistant_page_memory_consolidation_waiting_review
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.assistant_page_memory_consolidation_waiting_review_desc
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            // 全库复核的进度：库有 58K token 而一页装不下（设计稿 §7），
                            // 「全量」是跨多次推进的 —— 不把进度说出来，用户按十次也看不出在往前走。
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
                                    // 勾选 = 待采纳；点文字 = 看完整原文。两个动作分开（勾选框在左，
                                    // 文字可点）——把选择也塞进整行点击就没法再看详情了。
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
                                        // 可点开看**完整原文**：列表这行是 `describe()` 的 60 字摘要，
                                        // 而「照建议手动改」必须先看得到内容（真机反馈：#建议被截断）。
                                        // 用 Text 的 clickable 而不是外层包一层：保持与相邻行同样的左边距，
                                        // 且不给弹层目标加一个会挡住长按选择的父级手势。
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
                                // 二次确认的第一段：这里只是**打开确认页**，不写任何东西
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
                    trailingContent = {
                        if (consolidationStatus.running) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        } else {
                            TextButton(onClick = onOrganize) {
                                Text(stringResource(R.string.assistant_page_memory_consolidate_action))
                            }
                        }
                    }
                )
            }
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_recent_chats)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_recent_chats_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.enableRecentChatsReference,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    enableRecentChatsReference = it
                                )
                            )
                        }
                    )
                }
            )
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder)) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.assistant_page_time_reminder_desc),
                    )
                },
                trailingContent = {
                    Switch(
                        checked = assistant.enableTimeReminder,
                        onCheckedChange = {
                            onUpdateAssistant(
                                assistant.copy(
                                    enableTimeReminder = it
                                )
                            )
                        }
                    )
                }
            )
            if (assistant.enableTimeReminder) {
                item(
                    headlineContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval_desc)) },
                    trailingContent = { Text(stringResource(R.string.assistant_page_time_reminder_interval_value, assistant.timeReminderIntervalMinutes)) },
                    onClick = {
                        showTimeReminderIntervalDialog = true
                    },
                )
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
                onClick = {
                    memoryDialogState.open(AssistantMemory("", ""))
                },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                Icon(
                    imageVector = HugeIcons.Add01,
                    contentDescription = null
                )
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
                        Text(stringResource(
                            R.string.assistant_page_memory_filter_count,
                            memoryKindLabel(kind), kindCounts.getValue(kind),
                        ))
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
