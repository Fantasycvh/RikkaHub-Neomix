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


@Composable
fun AssistantMemoryPage(id: String, initialMemoryId: String? = null, expectedStoreId: String? = null) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val memories by vm.memories.collectAsStateWithLifecycle()
    // 做梦（V3）的状态：待整理轮数 / 进行中 / 上次结果（含本次建议）
    val consolidationStatus by vm.consolidationStatus.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val storeId = assistant.memoryId()
    val nav = LocalNavController.current
    var showRecovery by remember(storeId, assistant.memoryMode) { mutableStateOf(false) }
    var showTransferMenu by remember { mutableStateOf(false) }
    val transfer = rememberMemoryTransferController(assistant.name, storeId, vm)
    var browseMemory by rememberSaveable(storeId) { mutableStateOf(true) }
    fun launchMemoryAction(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                toaster.show("Unable to change memory: ${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }
    if (showRecovery && assistant.memoryMode == MemoryMode.ENTRIES) {
        key(storeId) {
            MemoryRecoveryDialog(storeId, memories, vm) { showRecovery = false }
        }
    }

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_memory))
                },
                navigationIcon = {
                    BackButton()
                },
                actions = {
                    TextButton(onClick = { nav.navigate(Screen.SharedMemories(assistantId = id)) }) {
                        Text(stringResource(R.string.shared_memory_short))
                    }
                    TextButton(onClick = { showRecovery = true }) {
                        Text(stringResource(R.string.backup_page_restore))
                    }
                    Box {
                        IconButton(onClick = { showTransferMenu = true }, enabled = !transfer.busy) {
                            Icon(
                                HugeIcons.MoreVertical,
                                contentDescription = stringResource(R.string.memory_transfer_more_actions),
                            )
                        }
                        DropdownMenu(
                            expanded = showTransferMenu,
                            onDismissRequest = { showTransferMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.memory_transfer_export)) },
                                leadingIcon = { Icon(Lucide.FileUp, contentDescription = null) },
                                onClick = {
                                    showTransferMenu = false
                                    transfer.exportMemory()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.memory_transfer_import)) },
                                leadingIcon = { Icon(Lucide.FileDown, contentDescription = null) },
                                onClick = {
                                    showTransferMenu = false
                                    transfer.importMemory()
                                },
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
      Column(Modifier.fillMaxSize().padding(innerPadding)) {
        MemoryModeSelector(assistant.memoryMode) { mode ->
            showRecovery = false
            vm.updateMemorySettings { it.copy(memoryMode = mode) }
        }
        if (assistant.memoryMode == MemoryMode.FILES) {
            key(storeId) {
                AssistantFileMemoryContent(assistant, storeId, vm, showRecovery) { showRecovery = false }
            }
        } else {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(browseMemory, { browseMemory = true }, label = { Text(stringResource(R.string.memory_page_tab_browse)) })
            FilterChip(!browseMemory, { browseMemory = false }, label = { Text(stringResource(R.string.memory_page_tab_manage)) })
        }
        if (browseMemory) {
            key(storeId) { MemoryGarden(assistant, memories, vm, initialMemoryId, expectedStoreId) }
        } else {
        AssistantMemoryContent(
            innerPadding = PaddingValues(),
            assistant = assistant,
            memories = memories,
            onMoveMemory = { memoryId, beforeId -> vm.moveMemory(storeId, memoryId, beforeId) },
            onUpdateAssistant = { vm.update(it) },
            onUpdateTimeReminderInterval = { minutes ->
                vm.updateMemorySettings { it.copy(timeReminderIntervalMinutes = minutes) }
            },
            onDeleteMemory = { memory -> launchMemoryAction { vm.deleteMemory(storeId, memory) } },
            onAddMemory = { memory ->
                scope.launch {
                    try {
                        vm.addMemory(memory, storeId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        toaster.show("Unable to save memory: ${failure.message ?: failure.javaClass.simpleName}")
                    }
                }
            },
            onUpdateMemory = { memory -> launchMemoryAction { vm.updateMemory(storeId, memory) } },
            onUpdateAndReviewSharing = { memory ->
                launchMemoryAction {
                    vm.updateMemory(storeId, memory)
                    nav.navigate(Screen.SharedMemories(id, memory.id))
                }
            },
            onTaskDoneChange = { memory, done ->
                launchMemoryAction { vm.setMemoryTaskDone(storeId, memory, done) }
            },
            onDropTask = { memory ->
                launchMemoryAction { vm.setMemoryTaskStatus(storeId, memory, MemoryTaskStatus.DROPPED) }
            },
            consolidationStatus = consolidationStatus,
            onOrganize = { vm.organizeMemory() },
            // 手动固化：动作本身没有可见结果（只影响后续请求的 system 块），
            // 所以用一条带会话数的提示给「作用面」反馈。
            onFreezeAnchors = {
                scope.launch {
                    val count = vm.freezeMemoryAnchors()
                    toaster.show(
                        message = resources.getString(R.string.assistant_page_memory_freeze_done, count)
                    )
                }
            },
            // 应用建议 = **真正改记忆库**。界面已走过二次确认（勾选 → 确认页 → 确认），
            // 这里只负责执行与回执。
            onApplyProposals = { ids ->
                scope.launch {
                    val result = try {
                        vm.applyProposals(ids)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        toaster.show("Unable to apply memory suggestions: ${failure.message ?: failure.javaClass.simpleName}")
                        return@launch
                    }
                    toaster.show(
                        message = when {
                            // Failed dependencies cannot be repaired by merely selecting more pending rows.
                            result.blockedByDecision > 0 ->
                                "Applied ${result.applied}; ${result.blocked} deletes blocked. " +
                                    "A related change was rejected or is stale; review and reorganize first."

                            // Ordinary blocked deletes still require selecting their pending siblings.
                            result.blocked > 0 -> resources.getString(
                                R.string.assistant_page_memory_consolidation_applied_blocked,
                                result.applied,
                                result.blocked,
                            )

                            result.stale > 0 -> resources.getString(
                                R.string.assistant_page_memory_consolidation_applied_stale,
                                result.applied,
                                result.stale,
                            )

                            else -> resources.getString(
                                R.string.assistant_page_memory_consolidation_applied,
                                result.applied,
                            )
                        }
                    )
                }
            },
            onRejectProposals = { ids ->
                scope.launch {
                    try {
                        vm.rejectProposals(ids)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        toaster.show(
                            "Unable to reject memory suggestions: " + (failure.message ?: failure.javaClass.simpleName)
                        )
                    }
                }
            },
        )
        }
        }
      }
    }
}

@Composable
internal fun AssistantMemoryContent(
    innerPadding: PaddingValues,
    assistant: Assistant,
    memories: List<AssistantMemory>,
    onMoveMemory: suspend (String, String?) -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateTimeReminderInterval: (Int) -> Unit = { onUpdateAssistant(assistant.copy(timeReminderIntervalMinutes = it)) },
    onAddMemory: (AssistantMemory) -> Unit,
    onUpdateMemory: (AssistantMemory) -> Unit,
    onUpdateAndReviewSharing: ((AssistantMemory) -> Unit)? = null,
    onDeleteMemory: (AssistantMemory) -> Unit,
    onTaskDoneChange: (AssistantMemory, Boolean) -> Unit,
    onDropTask: (AssistantMemory) -> Unit,
    /** 做梦（V3）的状态与手动整理入口（在顶层收集后传进来：CardGroup 的 DSL 不是 composable 作用域） */
    consolidationStatus: MemoryConsolidationStatus,
    onOrganize: () -> Unit,
    onFreezeAnchors: () -> Unit,
    /** 应用所选建议（**二次确认之后**才被调用；内部会真的改记忆库） */
    onApplyProposals: (Set<Long>) -> Unit,
    /** 忽略所选建议（不改记忆库） */
    onRejectProposals: (Set<Long>) -> Unit,
) {
    val memoryDialogState = useEditState<AssistantMemory> {
        if (it.id.isEmpty()) {   // 空 id = 新建（原为 id == 0）
            onAddMemory(it)
        } else {
            onUpdateMemory(it)
        }
    }
    var pendingDeleteMemory by remember { mutableStateOf<AssistantMemory?>(null) }
    var pendingDropTask by remember(assistant.memoryId()) { mutableStateOf<AssistantMemory?>(null) }
    var kindFilter by remember(assistant.memoryId()) { mutableStateOf<MemoryKind?>(null) }
    val listState = rememberLazyListState()
    val listScope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    // 触发方式入口（LazyListScope 不是 composable 作用域，CompositionLocal 在这里先读好）
    val navController = LocalNavController.current
    val triggerModeTitleRes = LocalSettings.current.memoryTriggerConfig.mode.titleRes()
    val sourceOrder = memories.sortedWith(compareBy<AssistantMemory> { it.displayOrder }.thenBy { it.sortKey })
    var pendingIds by remember(assistant.memoryId()) { mutableStateOf<List<String>?>(null) }
    var dragging by remember(assistant.memoryId()) { mutableStateOf(false) }
    val sourceIds = sourceOrder.map { it.id }
    LaunchedEffect(sourceIds, kindFilter) {
        if (!dragging) pendingIds = null
    }
    val byId = memories.associateBy { it.id }
    val displayed = (pendingIds ?: sourceIds).mapNotNull { byId[it] }
    val visibleMemories = filterMemoriesByKind(displayed, kindFilter)
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        if (kindFilter == null) {
            val ids = (pendingIds ?: sourceIds).toMutableList()
            val fromIndex = ids.indexOf(from.key)
            val toIndex = ids.indexOf(to.key)
            if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                ids.add(toIndex, ids.removeAt(fromIndex))
                pendingIds = ids
            }
        }
    }
    var showTimeReminderIntervalDialog by remember(assistant.id) { mutableStateOf(false) }
    // 被点开看详情的建议。按建议本身记住，弹层只读。
    var detailProposal by remember(assistant.id) {
        mutableStateOf<MemoryConsolidationProposal?>(null)
    }
    /** 已勾选待采纳的建议 id（用 id 而不是下标：新一轮整理会把整个列表换掉） */
    var selectedProposals by remember(assistant.id) { mutableStateOf(emptySet<Long>()) }
    /** 二次确认页是否打开。**打开它不写任何东西**，写库发生在确认按钮之后 */
    var confirmProposals by remember(assistant.id) { mutableStateOf(false) }

    // 二次确认的**第二段**：把人将要承受的改动逐条摆出来（删除要显示原内容），
    // 再让用户按一次「确认应用」。不可逆操作不放在一次点击里。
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

    Box(Modifier.fillMaxSize().padding(innerPadding)) {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item(key = "memory-settings") {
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
        items(visibleMemories, key = { it.id }) { memory ->
            ReorderableItem(state = reorderState, key = memory.id) {
                MemoryItem(
                    memory = memory,
                    onEditMemory = { memoryDialogState.open(it) },
                    onShare = if (!assistant.useGlobalMemory && memory.kind != MemoryKind.TASK) ({
                        navController.navigate(Screen.SharedMemories(assistant.id.toString(), memory.id))
                    }) else null,
                    onDeleteMemory = { pendingDeleteMemory = it },
                    onTaskDoneChange = onTaskDoneChange,
                    onDropTask = { pendingDropTask = it },
                    dragHandle = {
                        if (kindFilter == null) {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.longPressDraggableHandle(
                                    onDragStarted = { dragging = true },
                                    onDragStopped = {
                                        dragging = false
                                        val ids = pendingIds
                                        if (ids != null && ids != sourceIds) {
                                            val index = ids.indexOf(memory.id)
                                            if (index >= 0) listScope.launch {
                                                try {
                                                    onMoveMemory(memory.id, ids.getOrNull(index + 1))
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (failure: Exception) {
                                                    toaster.show("Unable to reorder memory: ${failure.message}")
                                                } finally {
                                                    pendingIds = null
                                                }
                                            }
                                        } else pendingIds = null
                                    },
                                ),
                            ) {
                                Icon(Lucide.GripVertical, contentDescription = "Drag to reorder")
                            }
                        }
                    },
                )
            }
        }
      }
      ScrollJumperBar(
          show = listState.canScrollForward || listState.canScrollBackward,
          onLeft = false,
          scope = listScope,
          state = listState,
      )
    }

    RikkaConfirmDialog(
        show = pendingDropTask != null,
        title = stringResource(R.string.assistant_page_memory_task_drop_confirm),
        confirmText = stringResource(R.string.assistant_page_memory_task_drop),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            pendingDropTask?.let(onDropTask)
            pendingDropTask = null
        },
        onDismiss = { pendingDropTask = null },
        text = { Text(pendingDropTask?.content.orEmpty()) },
    )

    RikkaConfirmDialog(
        show = pendingDeleteMemory != null,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            pendingDeleteMemory?.let(onDeleteMemory)
            pendingDeleteMemory = null
        },
        onDismiss = { pendingDeleteMemory = null },
        text = {
            Text(
                text = pendingDeleteMemory?.content.orEmpty(),
                maxLines = 8,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

@Composable
internal fun memoryKindLabel(kind: MemoryKind): String = stringResource(when (kind) {
    MemoryKind.PROFILE -> R.string.assistant_page_memory_kind_profile
    MemoryKind.TOPIC -> R.string.assistant_page_memory_kind_topic
    MemoryKind.TASK -> R.string.assistant_page_memory_kind_task
})

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryDueDateEditor(dueAt: Long, onChange: (Long) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    val date = dueAt.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { showPicker = true }) {
            Text(if (date == null) {
                stringResource(R.string.assistant_page_memory_task_no_due)
            } else {
                stringResource(R.string.assistant_page_memory_task_due, date.toString())
            })
        }
        if (date != null) {
            TextButton(onClick = { onChange(0L) }) {
                Text(stringResource(R.string.assistant_page_memory_task_clear_due))
            }
        }
    }
    if (showPicker) {
        // Material3 represents calendar dates at UTC midnight, not local midnight.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    enabled = pickerState.selectedDateMillis != null,
                    onClick = {
                        pickerState.selectedDateMillis?.let { selected ->
                            val localDate = Instant.ofEpochMilli(selected).atZone(ZoneOffset.UTC).toLocalDate()
                            onChange(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                        }
                        showPicker = false
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}

@Composable
private fun MemoryItem(
    memory: AssistantMemory,
    onEditMemory: (AssistantMemory) -> Unit,
    onShare: (() -> Unit)?,
    onDeleteMemory: (AssistantMemory) -> Unit,
    onTaskDoneChange: (AssistantMemory, Boolean) -> Unit,
    onDropTask: (AssistantMemory) -> Unit,
    dragHandle: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val copiedText = stringResource(R.string.copied)
    val closedTask = memory.kind == MemoryKind.TASK && memory.taskStatus != MemoryTaskStatus.OPEN
    val dueDate = memory.dueAt.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val overdue = !closedTask && dueDate != null && dueDate < LocalDate.now()
    val taskActionLabel = stringResource(
        if (closedTask) R.string.assistant_page_memory_task_reopen else R.string.assistant_page_memory_task_complete
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            dragHandle()
            if (memory.kind == MemoryKind.TASK) {
                Checkbox(
                    checked = closedTask,
                    onCheckedChange = { onTaskDoneChange(memory, it) },
                    modifier = Modifier.semantics {
                        contentDescription = taskActionLabel
                    },
                )
            }
            Column(
                modifier = Modifier.weight(1f).alpha(if (closedTask) 0.55f else 1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = memoryKindLabel(memory.kind),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (memory.kind == MemoryKind.TASK) {
                    Text(
                        text = stringResource(when (memory.taskStatus) {
                            MemoryTaskStatus.OPEN -> R.string.assistant_page_memory_task_open
                            MemoryTaskStatus.DONE -> R.string.assistant_page_memory_task_done
                            MemoryTaskStatus.DROPPED -> R.string.assistant_page_memory_task_dropped
                        }),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (dueDate != null) {
                        Text(
                            text = stringResource(
                                if (overdue) R.string.assistant_page_memory_task_overdue else R.string.assistant_page_memory_task_due,
                                dueDate.toString(),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN) {
                    TextButton(onClick = { onDropTask(memory) }) {
                        Text(stringResource(R.string.assistant_page_memory_task_drop))
                    }
                }
                // id 是随机 opaque token、不便记忆——整行可点复制，方便用户粘到对话里引用该条记忆
                Row(
                    modifier = Modifier
                        .clip(appSkinRoundedShape(6f))
                        .clickable {
                            context.writeClipboardText(memory.id)
                            toaster.show(copiedText)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "#${memory.id}",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = stringResource(R.string.assistant_page_copy_memory_id),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 主题词（渐进披露的清单行主体）：模型没写就不占位置，不拿内容截断冒充
                if (memory.description.isNotBlank()) {
                    Text(
                        text = memory.description,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = memory.content,

                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (onShare != null) {
                    TextButton(onClick = onShare) { Text(stringResource(R.string.shared_memory_manage_grants)) }
                }
                // Old credit is not proof of CHAT use; show unknown legacy and consolidator reads separately.
                if (memory.readCount > 0 || memory.consolidationReadCount > 0) {
                    val lastChat = memory.lastChatReadAt.takeIf { it > 0L }?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    } ?: "-"
                    val lastConsolidation = memory.lastConsolidationReadAt.takeIf { it > 0L }?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    } ?: "-"
                    Text(
                        text = "Chat ${memory.chatReadCount} · legacy/unknown ${memory.legacyReadCount} · " +
                            "consolidation ${memory.consolidationReadCount}\n" +
                            "Last chat $lastChat · last consolidation $lastConsolidation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = { onEditMemory(memory) }
            ) {
                Icon(HugeIcons.PencilEdit01, null)
            }
            IconButton(
                onClick = { onDeleteMemory(memory) }
            ) {
                Icon(
                    HugeIcons.Delete01,
                    stringResource(R.string.assistant_page_delete)
                )
            }
        }
    }
}
