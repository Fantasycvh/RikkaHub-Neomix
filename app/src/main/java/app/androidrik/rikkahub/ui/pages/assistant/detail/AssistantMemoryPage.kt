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
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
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
        Column(modifier = Modifier.settingAnchor("assistant.memory.mode")) {
            MemoryModeSelector(assistant.memoryMode) { mode ->
                showRecovery = false
                vm.updateMemorySettings { it.copy(memoryMode = mode) }
            }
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
            onSuggestFollowUps = { enabled -> vm.updateMemorySettings { it.copy(suggestFollowUps = enabled) } },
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
    onSuggestFollowUps: (Boolean) -> Unit = { onUpdateAssistant(assistant.copy(suggestFollowUps = it)) },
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
    val kindFilterState = remember(assistant.memoryId()) { mutableStateOf<MemoryKind?>(null) }
    var kindFilter by kindFilterState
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
    var memoryActiveFold by rememberSaveable(assistant.id) { mutableStateOf<String?>(null) }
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
    val showTimeReminderIntervalDialogState = remember(assistant.id) { mutableStateOf(false) }
    var showTimeReminderIntervalDialog by showTimeReminderIntervalDialogState
    // 被点开看详情的建议。按建议本身记住，弹层只读。
    val detailProposalState = remember(assistant.id) {
        mutableStateOf<MemoryConsolidationProposal?>(null)
    }
    var detailProposal by detailProposalState
    /** 已勾选待采纳的建议 id（用 id 而不是下标：新一轮整理会把整个列表换掉） */
    val selectedProposalsState = remember(assistant.id) { mutableStateOf(emptySet<Long>()) }
    var selectedProposals by selectedProposalsState
    /** 二次确认页是否打开。**打开它不写任何东西**，写库发生在确认按钮之后 */
    val confirmProposalsState = remember(assistant.id) { mutableStateOf(false) }
    var confirmProposals by confirmProposalsState

    // 二次确认的**第二段**：把人将要承受的改动逐条摆出来（删除要显示原内容），
    // 再让用户按一次「确认应用」。不可逆操作不放在一次点击里。
    MemoryListDialogs(
        assistant = assistant,
        memories = memories,
        consolidationStatus = consolidationStatus,
        memoryDialogState = memoryDialogState,
        onUpdateTimeReminderInterval = onUpdateTimeReminderInterval,
        onApplyProposals = onApplyProposals,
        onUpdateAndReviewSharing = onUpdateAndReviewSharing,
        showTimeReminderIntervalDialogState = showTimeReminderIntervalDialogState,
        detailProposalState = detailProposalState,
        selectedProposalsState = selectedProposalsState,
        confirmProposalsState = confirmProposalsState,
    )

    Box(Modifier.fillMaxSize().padding(innerPadding)) {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        memorySettingsItem(
            assistant = assistant,
            memories = memories,
            consolidationStatus = consolidationStatus,
            navController = navController,
            triggerModeTitleRes = triggerModeTitleRes,
            visibleMemories = visibleMemories,
            onUpdateAssistant = onUpdateAssistant,
            onSuggestFollowUps = onSuggestFollowUps,
            onOrganize = onOrganize,
            onFreezeAnchors = onFreezeAnchors,
            onRejectProposals = onRejectProposals,
            memoryDialogState = memoryDialogState,
            kindFilterState = kindFilterState,
            showTimeReminderIntervalDialogState = showTimeReminderIntervalDialogState,
            detailProposalState = detailProposalState,
            selectedProposalsState = selectedProposalsState,
            confirmProposalsState = confirmProposalsState,
            activeFold = memoryActiveFold,
            onActiveFoldChange = { memoryActiveFold = it },
        )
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
