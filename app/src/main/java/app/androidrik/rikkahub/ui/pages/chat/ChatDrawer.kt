package app.androidrik.rikkahub.ui.pages.chat

import com.composables.icons.lucide.Import

import androidx.activity.ComponentActivity
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.DrawerDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.appSkinPanelBackground
import app.androidrik.rikkahub.ui.theme.shape
import app.androidrik.rikkahub.ui.theme.ink
import app.androidrik.rikkahub.ui.theme.border
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.LocateFixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUpDown
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.File01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Folder02
import me.rerere.hugeicons.stroke.FolderAdd
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.Folder
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.ui.components.ai.AssistantPicker
import app.androidrik.rikkahub.ui.components.ui.BackupReminderCard
import app.androidrik.rikkahub.ui.components.ui.Greeting
import app.androidrik.rikkahub.ui.components.ui.Tooltip
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.HazeState
import app.androidrik.rikkahub.ui.components.haze.liquidGlassChromeEffect
import app.androidrik.rikkahub.ui.hooks.rememberAmoledDarkMode
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import com.dokar.sonner.ToastType
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.readBooleanPreference
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.ui.modifier.onClick
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import app.androidrik.rikkahub.utils.toDp
import app.androidrik.workspace.WorkspaceFileEntry
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@Composable
fun ChatDrawerContent(
    navController: Navigator,
    vm: ChatVM,
    settings: Settings,
    current: Conversation,
    glassState: HazeState? = null,
    drawerModifier: Modifier = Modifier.width(300.dp),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val repo = koinInject<ConversationRepository>()

    val activity = requireNotNull(androidx.activity.compose.LocalActivity.current as? ComponentActivity)
    val drawerVm: ChatDrawerVM = koinViewModel(viewModelStoreOwner = activity)
    val groupsVm: GroupChatsVM = koinViewModel(viewModelStoreOwner = activity)
    val panelName by drawerVm.panel.collectAsStateWithLifecycle()

    val conversations = drawerVm.conversations.collectAsLazyPagingItems()
    val folders by drawerVm.folders.collectAsStateWithLifecycle()
    val selectedFolderId by drawerVm.selectedFolderId.collectAsStateWithLifecycle()
    // 自定义顺序是否生效（未置顶档已有位置值）——决定置顶提示文案与「恢复默认顺序」可用性
    val customOrderActive by drawerVm.customOrderActive.collectAsStateWithLifecycle()
    // 「编辑顺序」模式（设计稿 §一.4）：进入后长按即拖、退出即锁定；不持久化（每次进来都是浏览态）
    var editOrderMode by rememberSaveable { mutableStateOf(false) }
    var showResetOrderDialog by rememberSaveable { mutableStateOf(false) }

    // 多选批量删除（入口：长按菜单「多选」）：勾选后整批删除，无撤销故加确认对话框
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds.clear()
    }

    fun toggleSelect(conversation: Conversation) {
        val id = conversation.id.toString()
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
    }

    val editableConversations by drawerVm.editableConversations.collectAsStateWithLifecycle(initialValue = emptyList())
    val conversationListState = rememberLazyListState()
    var locateRequested by remember(current.id) { mutableStateOf(false) }
    val savedAnchor = remember(settings.assistantId, selectedFolderId) {
        drawerVm.savedScrollAnchor(settings.assistantId, selectedFolderId)
    }
    var viewportRestore by remember(settings.assistantId, selectedFolderId) {
        mutableStateOf(savedAnchor?.let { ConversationViewportRestore(it, drawerVm.scrollRemovedIds, drawerVm.retainedScrollItems) })
    }
    var pendingDeletionCount by remember { mutableStateOf(0) }
    val deletingConversations = pendingDeletionCount > 0
    var suppressAutoPosition by remember(settings.assistantId, selectedFolderId) {
        mutableStateOf(savedAnchor != null)
    }

    fun prepareDeletion(ids: Set<Uuid>) {
        locateRequested = false
        suppressAutoPosition = true
        val removedIds = ids + viewportRestore?.removedIds.orEmpty()
        val retainedItems = viewportRestore?.retainedItems?.takeIf { it.isNotEmpty() }
            ?: conversations.itemSnapshotList.items.toList()
        drawerVm.retainedScrollItems = retainedItems
        val anchor = captureConversationScrollAnchor(
            retainedItems, conversationListState.layoutInfo.visibleItemsInfo, removedIds,
        )
        if (anchor != null) drawerVm.saveScrollAnchor(anchor, removedIds) else drawerVm.clearScrollAnchor()
        viewportRestore = ConversationViewportRestore(anchor, removedIds, retainedItems)
        pendingDeletionCount++
    }

    val conversationJobs by vm.conversationJobs.collectAsStateWithLifecycle(
        initialValue = emptyMap(),
    )
    val draftConversationIds by vm.draftConversationIds.collectAsStateWithLifecycle(
        initialValue = emptySet(),
    )

    val currentSummary by remember(current.id) {
        repo.observeConversationSummary(current.id)
    }.collectAsStateWithLifecycle(initialValue = null)

    // 昵称编辑状态
    val nicknameEditState = useEditState<String> { newNickname ->
        vm.updateSettings(
            settings.copy(
                displaySetting = settings.displaySetting.copy(
                    userNickname = newNickname
                )
            )
        )
    }

    // 移动对话状态
    var showMoveToAssistantSheet by remember { mutableStateOf(false) }
    var conversationToMove by remember { mutableStateOf<Conversation?>(null) }
    // 批量迁移（多选操作条入口）：batchMoveIds 非空 = 批量模式；
    // batchMoveAssistantIds 用于「所选会话全部已属于某助手」时让迁移静默跳过并 toast 说明
    var batchMoveIds by remember { mutableStateOf<List<Uuid>>(emptyList()) }
    var batchMoveAssistantIds by remember { mutableStateOf<Set<Uuid>>(emptySet()) }
    val bottomSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    // 抽屉面板：当前助手绑定工作区时提供「会话 / 文件」切换（文件段 = 工作区文件浏览）
    val boundWorkspaceId = drawerVm.boundWorkspaceId
    val panel = DrawerPanel.entries.find { it.name == panelName } ?: DrawerPanel.CHATS
    val showGroupsPanel = panel == DrawerPanel.GROUPS
    val showFilesPanel = panel == DrawerPanel.FILES && boundWorkspaceId != null
    LaunchedEffect(current.id, current.upstreamConfig?.groupChat != null) {
        drawerVm.selectPanel(if (current.upstreamConfig?.groupChat != null) DrawerPanel.GROUPS else DrawerPanel.CHATS)
    }
    LaunchedEffect(boundWorkspaceId) {
        if (boundWorkspaceId == null && panel == DrawerPanel.FILES) drawerVm.selectPanel(DrawerPanel.CHATS)
    }

    // 文件面板状态（目录/搜索）
    val workspaceFiles by drawerVm.workspaceFiles.collectAsStateWithLifecycle()
    val filesPath by drawerVm.filesPath.collectAsStateWithLifecycle()
    val filesSearchQuery by drawerVm.filesSearchQuery.collectAsStateWithLifecycle()
    val filesSearchResults by drawerVm.filesSearchResults.collectAsStateWithLifecycle()
    var filesSearchInput by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(filesPath) { drawerVm.loadWorkspaceFiles() }
    // 每次进入文件面板都失效并重载：缓存只服务于「面板内目录导航秒开」，
    // 而 AI 随时可能刚往工作区写过文件，不刷新会让用户看到过期目录。
    LaunchedEffect(showFilesPanel, boundWorkspaceId) {
        if (showFilesPanel && boundWorkspaceId != null) {
            drawerVm.invalidateFilesCache()
            drawerVm.loadWorkspaceFiles()
        }
    }
    // 搜索防抖 250ms（避免每次按键都跑一遍 BFS 遍历）：
    // LaunchedEffect 在 key 变化时会取消上一个协程，delay 因此天然实现防抖。
    LaunchedEffect(filesSearchInput) {
        delay(SEARCH_DEBOUNCE_MS)
        drawerVm.searchWorkspaceFiles(filesSearchInput)
    }

    // 文件夹相关状态
    var showMoveToFolderSheet by remember { mutableStateOf(false) }
    var conversationToMoveFolder by remember { mutableStateOf<Conversation?>(null) }
    val folderSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    // 对话分享/导出状态
    var showExportSheet by remember { mutableStateOf(false) }
    var conversationToShare by remember { mutableStateOf<Conversation?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var folderToRename by remember { mutableStateOf<Folder?>(null) }
    var folderToDelete by remember { mutableStateOf<Folder?>(null) }

    // Menu popup 状态


    // 矮屏（手表、横屏手机）上顶部固定会把会话列表挤没，改为随会话列表一起滚动
    // （吸收上游 9ce1ae1 / #2164）
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    val conversationPanelVisible = !showGroupsPanel && !(showFilesPanel && boundWorkspaceId != null)
    val headerInList = windowHeight < 640.dp && conversationPanelVisible && !editOrderMode

    LaunchedEffect(
        locateRequested, current.id, currentSummary, selectedFolderId,
        settings.assistantId, headerInList, selectionMode, editOrderMode, conversationPanelVisible,
    ) {
        if (!locateRequested) return@LaunchedEffect
        val target = currentSummary
        if (target == null || target.upstreamConfig?.groupChat != null || target.id != current.id || target.assistantId != settings.assistantId ||
            selectionMode || editOrderMode || !conversationPanelVisible
        ) {
            locateRequested = false
            return@LaunchedEffect
        }
        if (selectedFolderId != target.folderId) return@LaunchedEffect
        try {
            val found = withTimeoutOrNull(30_000) {
                locateConversationInPaging(
                    conversations, conversationListState, target,
                    headerCount = if (headerInList) 1 else 0,
                )
            } ?: false
            if (!found) toaster.show(resources.getString(R.string.conversation_locate_current_missing))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            toaster.show(resources.getString(R.string.conversation_locate_current_missing), type = ToastType.Error)
        }
        locateRequested = false
    }

    LaunchedEffect(viewportRestore, deletingConversations, headerInList, selectionMode, editOrderMode, conversationPanelVisible, locateRequested) {
        val restore = viewportRestore ?: return@LaunchedEffect
        if (locateRequested) {
            drawerVm.retainedScrollItems = emptyList()
            viewportRestore = null
            return@LaunchedEffect
        }
        if (deletingConversations || editOrderMode || !conversationPanelVisible) return@LaunchedEffect
        try {
            val ready = withTimeoutOrNull(30_000) {
                snapshotFlow { conversations.itemSnapshotList to conversations.loadState.refresh }
                    .first { (snapshot, refresh) ->
                        refresh is LoadState.Error || (refresh !is LoadState.Loading && snapshot.items.none {
                            it is ConversationListItem.Item && it.conversation.id in restore.removedIds
                        })
                    }
                restore.anchor?.let { loadConversationInPaging(conversations, it.conversation) != null } ?: true
            } ?: false
            if (ready) return@LaunchedEffect // ConversationList applies the position before measuring.
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("ChatDrawer", "Could not restore conversation viewport", error)
        }
        drawerVm.retainedScrollItems = emptyList()
        viewportRestore = null
    }

    LaunchedEffect(conversationListState, settings.assistantId, selectedFolderId, conversationPanelVisible) {
        snapshotFlow {
            if (viewportRestore != null || deletingConversations || editOrderMode || !conversationPanelVisible) null
            else captureConversationScrollAnchor(
                conversations.itemSnapshotList.items, conversationListState.layoutInfo.visibleItemsInfo,
            )?.takeIf {
                it.conversation.assistantId == settings.assistantId && it.conversation.folderId == selectedFolderId
            }
        }.distinctUntilChanged().collectLatest { anchor ->
            if (anchor != null) drawerVm.saveScrollAnchor(anchor)
        }
    }

    val userDragging by conversationListState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(userDragging) {
        if (userDragging) {
            locateRequested = false
            // Complete deletion/navigation first, then let subsequent gestures own the viewport.
            if (!deletingConversations) {
                drawerVm.retainedScrollItems = emptyList()
                viewportRestore = null
            }
            suppressAutoPosition = true
        }
    }

    // 抽屉顶部：备份提醒、用户信息、常用入口（历史 / 媒体创作 / 翻译）、面板切换
    val drawerHeader: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BackupReminderCard(
                settings = settings,
                onClick = { navController.navigate(Screen.Backup) },
            )

            // 用户头像和昵称自定义区域
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                UIAvatar(
                    name = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                    value = settings.displaySetting.userAvatar,
                    onUpdate = { newAvatar ->
                        vm.updateSettings(
                            settings.copy(
                                displaySetting = settings.displaySetting.copy(
                                    userAvatar = newAvatar
                                )
                            )
                        )
                    },
                    modifier = Modifier.size(50.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                nicknameEditState.open(settings.displaySetting.userNickname)
                            }
                        )

                        Icon(
                            imageVector = HugeIcons.PencilEdit01,
                            contentDescription = "Edit",
                            modifier = Modifier
                                .onClick {
                                    nicknameEditState.open(settings.displaySetting.userNickname)
                                }
                                .size(LocalTextStyle.current.fontSize.toDp())
                        )
                    }
                    Greeting(
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            DrawerActions(navController = navController)
            DrawerPanelSwitcher(
                selected = when {
                    showFilesPanel && boundWorkspaceId != null -> DrawerPanel.FILES
                    showGroupsPanel -> DrawerPanel.GROUPS
                    else -> DrawerPanel.CHATS
                },
                hasFiles = boundWorkspaceId != null,
                onSwitch = { panel ->
                    exitSelectionMode()
                    editOrderMode = false
                    locateRequested = false
                    drawerVm.selectPanel(panel)
                },
            )

            if (conversationPanelVisible) {
                // 「排序」入口（设计稿 §四.1）：会话面板顶部，与文件夹条同层；多选模式下隐藏避免语义冲突
                if (!selectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            if (selectionMode) exitSelectionMode()
                            editOrderMode = !editOrderMode
                        }) {
                            Icon(
                                imageVector = HugeIcons.ArrowUpDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.conversation_order_entry))
                        }
                    }
                }

                FolderBar(
                    folders = folders,
                    selectedFolderId = selectedFolderId,
                    onSelect = {
                        locateRequested = false
                        drawerVm.selectFolder(it)
                    },
                    onCreate = { showCreateFolderDialog = true },
                    onRename = { folderToRename = it },
                    onDelete = { folderToDelete = it },
                )
            }
        }
    }

    val drawerSkin = LocalAppSkin.current.skin
    val drawerPanel = drawerSkin.drawer.panel
    val drawerShape = drawerPanel.shape(DrawerDefaults.shape, continuous = drawerSkin.shapes.continuous)
    val drawerInk = drawerPanel.ink(MaterialTheme.colorScheme.onSurface, DrawerDefaults.modalContainerColor)
    val drawerBorder = drawerPanel.border()
    // 方向 C：抽屉玻璃——垫底层只采背景（glassState 由 ChatPage 注册在 AssistantBackground 上），
    // AMOLED 纯黑下自动禁用；皮肤抽屉背景（drawerPanel.background）优先于玻璃（皮肤契约）
    val drawerGlassOn = glassState != null && settings.displaySetting.enablePageGlassTheme &&
        drawerPanel.background == null && !rememberAmoledDarkMode().value
    ModalDrawerSheet(
        modifier = drawerModifier
            .then(
                if (drawerGlassOn) Modifier.clip(drawerShape).liquidGlassChromeEffect(
                    hazeState = glassState!!,
                    effectType = settings.displaySetting.pageGlassEffectType,
                    readabilityMode = settings.displaySetting.liquidGlassReadabilityMode,
                ) else Modifier
            )
            .appSkinPanelBackground(drawerPanel, DrawerDefaults.modalContainerColor, drawerInk, drawerShape)
            .then(if (drawerBorder != null) Modifier.border(drawerBorder, drawerShape) else Modifier),
        drawerShape = drawerShape,
        drawerContainerColor = if (drawerPanel.background == null && !drawerGlassOn) DrawerDefaults.modalContainerColor else Color.Transparent,
        drawerContentColor = drawerInk,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = (drawerPanel.paddingHorizontalDp ?: 8f).dp, vertical = (drawerPanel.paddingVerticalDp ?: 8f).dp),
            verticalArrangement = Arrangement.spacedBy((drawerPanel.gapDp ?: 8f).dp),
        ) {
            if (!headerInList) drawerHeader()

            if (conversationPanelVisible && !selectionMode && !editOrderMode &&
                currentSummary?.upstreamConfig?.groupChat == null &&
                currentSummary?.id == current.id && currentSummary?.assistantId == settings.assistantId
            ) {
                TextButton(
                    enabled = !locateRequested && !deletingConversations,
                    onClick = {
                        drawerVm.retainedScrollItems = emptyList()
                        viewportRestore = null
                        suppressAutoPosition = true
                        drawerVm.selectFolder(currentSummary?.folderId)
                        conversations.retry()
                        locateRequested = true
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(Lucide.LocateFixed, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.conversation_locate_current))
                }
            }

            if (showGroupsPanel) {
                GroupChatsContent(vm = groupsVm, modifier = Modifier.weight(1f), compact = true,
                    currentId = current.id, onOpen = { navigateToChatPage(navController, it) })
            } else if (showFilesPanel && boundWorkspaceId != null) {
                WorkspaceFilesPanel(
                    workspaceId = boundWorkspaceId.toString(),
                    files = workspaceFiles,
                    path = filesPath,
                    searchQuery = filesSearchInput,
                    searchResults = filesSearchResults,
                    onSearchChange = { filesSearchInput = it },
                    onEnterDir = drawerVm::enterFilesDir,
                    onUpDir = drawerVm::navigateFilesUp,
                    onChanged = drawerVm::invalidateFilesCache,
                    navController = navController,
                    modifier = Modifier.weight(1f),
                )
            } else {
                if (editOrderMode) {
                    EditConversationOrderList(
                        conversations = editableConversations,
                        onPersistMove = { movedId, pinned, beforeId, afterId ->
                            drawerVm.applyManualOrder(movedId, pinned, beforeId, afterId)
                        },
                        onExit = { editOrderMode = false },
                        onResetOrder = { showResetOrderDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                } else {
                    if (selectionMode) {
                        // 多选模式操作条：退出 / 已选计数 + 全选 / 删除所选
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { exitSelectionMode() }) {
                                Icon(
                                    imageVector = HugeIcons.Cancel01,
                                    contentDescription = stringResource(R.string.conversation_multi_select_exit)
                                )
                            }
                            // 计数必须单行：三个动作按钮收紧后它才拿得到足够宽度，
                            // 放开软换行会被挤成逐字竖排（真机 2026-11-22 踩过）
                            Text(
                                text = stringResource(R.string.conversation_multi_select_title, selectedIds.size),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    val ids = (0 until conversations.itemCount).mapNotNull { i ->
                                        (conversations[i] as? ConversationListItem)?.let { item ->
                                            when (item) {
                                                is ConversationListItem.Item -> item.conversation.id.toString()
                                                else -> null
                                            }
                                        }
                                    }
                                    selectedIds.clear()
                                    selectedIds.addAll(ids)
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 36.dp),
                            ) {
                                Text(stringResource(R.string.conversation_multi_select_select_all))
                            }
                            TextButton(
                                onClick = {
                                    // 与「全选」同一快照口径：多选只会勾到快照里可见的条目
                                    val selected = (0 until conversations.itemCount).mapNotNull { i ->
                                        (conversations[i] as? ConversationListItem.Item)?.conversation
                                    }.filter { it.id.toString() in selectedIds }
                                    batchMoveIds = selected.map { it.id }
                                    batchMoveAssistantIds = selected.map { it.assistantId }.toSet()
                                    showMoveToAssistantSheet = true
                                },
                                enabled = selectedIds.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 36.dp),
                            ) {
                                Text(stringResource(R.string.conversation_multi_select_move_selected))
                            }
                            TextButton(
                                onClick = { showBatchDeleteDialog = true },
                                enabled = selectedIds.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 36.dp),
                            ) {
                                Text(
                                    // 用短文案「删除」：操作条宽度挤不下「删除所选」，计数会被省略号吃掉
                                    text = stringResource(R.string.chat_page_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    ConversationList(
                    current = current,
                    autoScrollToCurrent = !suppressAutoPosition,
                    viewportRestore = viewportRestore.takeUnless { deletingConversations },
                    retainedItems = viewportRestore?.retainedItems.orEmpty(),
                    onViewportRestored = {
                        drawerVm.retainedScrollItems = emptyList()
                        viewportRestore = null
                    },
                    animateChanges = !deletingConversations && viewportRestore == null,
                    showLastActive = customOrderActive,
                    conversations = conversations,
                    conversationJobs = conversationJobs.keys,
                    draftConversationIds = draftConversationIds,
                    listState = conversationListState,
                    header = if (headerInList) drawerHeader else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    selectionMode = selectionMode,
                    selectedIds = selectedIds.toSet(),
                    onToggleSelect = { toggleSelect(it) },
                    onEnterSelect = { conversation ->
                        // 进入多选：退出排序模式并选中当前条目
                        editOrderMode = false
                        selectionMode = true
                        val id = conversation.id.toString()
                        if (id !in selectedIds) selectedIds.add(id)
                    },
                    onClick = {
                        navigateToChatPage(navController, it.id)
                    },
                onRegenerateTitle = { conversation ->
                    // #1975：标题模型没配好时服务会报错误卡（带「检查标题模型设置」跳转），
                    // 但错误卡渲染在聊天页、此刻被抽屉挡着 ⇒ 这里补一条即时 toast。
                    scope.launch {
                        if (!vm.regenerateTitle(conversation, force = true)) {
                            toaster.show(
                                resources.getString(R.string.error_title_model_unconfigured),
                                type = ToastType.Warning,
                            )
                        }
                    }
                },
                onDelete = {
                    prepareDeletion(setOf(it.id))
                    scope.launch {
                        try {
                            vm.deleteConversation(it).join()
                        } finally {
                            pendingDeletionCount--
                        }
                        if (it.id == current.id) navigateToChatPage(navController)
                    }
                },
                onPin = {
                    val willPin = !it.isPinned
                    vm.updatePinnedStatus(it)
                    // 置顶**保留原 sortOrder**（设计稿 §一.6）：用户既不惊讶于"置顶后没跑到
                    // 最前"，也知道取消置顶会回到原位置。只在自定义顺序生效时提示——
                    // 自动模式下置顶行为与历史一致，多一句反而干扰。
                    if (customOrderActive) {
                        toaster.show(
                            resources.getString(
                                if (willPin) R.string.conversation_pin_keeps_order
                                else R.string.conversation_unpin_restores_position
                            )
                        )
                    }
                },
                onMoveToAssistant = {
                    conversationToMove = it
                    showMoveToAssistantSheet = true
                },
                onMoveToFolder = {
                    conversationToMoveFolder = it
                    showMoveToFolderSheet = true
                },
                onToggleMemory = {
                    val willDisable = !it.memoryDisabled
                    vm.setMemoryDisabled(it, willDisable)
                    // 菜单项关掉后看不出状态，故补一句即时反馈（与置顶提示同款）
                    toaster.show(
                        resources.getString(
                            if (willDisable) R.string.chat_memory_disabled_toast_on
                            else R.string.chat_memory_disabled_toast_off
                        )
                    )
                },
                onFreezeMemory = {
                    // 会话级固化：只让这一条会话采纳当前锚点集合（见 docs/design/
                    // design-memory-injection-tiering.md §5）。动作没有可见结果，故给作用面反馈。
                    scope.launch {
                        val count = vm.freezeMemoryAnchors(it)
                        toaster.show(
                            message = resources.getString(R.string.chat_memory_freeze_toast, count)
                        )
                    }
                },
                onShare = {
                    // 列表项是轻量摘要（messageNodes 为空），导出前加载完整 conversation
                    scope.launch {
                        val full = repo.getConversationById(it.id) ?: it
                        conversationToShare = full
                        showExportSheet = true
                    }
                }
                    )
                } // else：ConversationList（含多选操作条）
            } // else：会话面板（FolderBar + ConversationList）

            // 私聊助手选择器不参与群列表筛选。
            if (!showGroupsPanel) {
                AssistantPicker(
                    settings = settings,
                    onUpdateSettings = {
                        val updateJob = vm.updateSettings(it)
                        scope.launch {
                            updateJob.join()
                            val id = if (context.readBooleanPreference("create_new_conversation_on_start", true)) {
                                Uuid.random()
                            } else {
                                repo.getConversationsOfAssistant(it.assistantId)
                                    .first()
                                    .firstOrNull()
                                    ?.id ?: Uuid.random()
                            }
                            navigateToChatPage(navigator = navController, chatId = id)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    onClickSetting = {
                        val currentAssistantId = settings.assistantId
                        navController.navigate(Screen.AssistantDetail(id = currentAssistantId.toString()))
                    }
                )

            }
            DrawerBottomActions(navController = navController)
        }
    }

    // 「恢复默认顺序」确认（破坏性且不可撤销：清空该档手工顺序 ⇒ 回到按更新时间）
    if (showResetOrderDialog) {
        AlertDialog(
            onDismissRequest = { showResetOrderDialog = false },
            title = { Text(stringResource(R.string.conversation_order_reset_confirm_title)) },
            text = { Text(stringResource(R.string.conversation_order_reset_confirm_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    drawerVm.resetCustomOrder()
                    showResetOrderDialog = false
                }) {
                    Text(stringResource(R.string.conversation_order_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetOrderDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // 多选批量删除确认（抽屉删除无撤销队列，故需二次确认）
    if (showBatchDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text(stringResource(R.string.conversation_multi_select_delete_confirm_title)) },
            text = { Text(stringResource(R.string.conversation_multi_select_delete_confirm_text, selectedIds.size)) },
            confirmButton = {
                TextButton(onClick = {
                    showBatchDeleteDialog = false
                    val ids = selectedIds.toList()
                    prepareDeletion(ids.map(Uuid::parse).toSet())
                    scope.launch {
                        try {
                            ids.forEach { id ->
                                // 列表项是轻量摘要，删除前加载完整会话以清理附件。
                                val full = repo.getConversationById(Uuid.parse(id)) ?: return@forEach
                                vm.deleteConversation(full).join()
                            }
                        } finally {
                            pendingDeletionCount--
                        }
                        exitSelectionMode()
                        if (current.id.toString() in ids) navigateToChatPage(navController)
                        toaster.show(
                            message = resources.getString(
                                R.string.conversation_multi_select_deleted_toast, ids.size
                            )
                        )
                    }
                }) {
                    Text(stringResource(R.string.chat_page_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }

    // 昵称编辑对话框
    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                nicknameEditState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_nickname))
            },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 移动到文件夹 Bottom Sheet
    if (showMoveToFolderSheet) {
        val doMove: (Uuid?) -> Unit = { folderId ->
            conversationToMoveFolder?.let { conversation ->
                drawerVm.moveConversationToFolder(conversation.id, folderId)
                scope.launch {
                    folderSheetState.hide()
                    showMoveToFolderSheet = false
                    conversationToMoveFolder = null
                    conversations.refresh()
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = {
                showMoveToFolderSheet = false
                conversationToMoveFolder = null
            },
            sheetState = folderSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.chat_page_move_to_folder),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                // 移出文件夹（未归类）
                Surface(
                    onClick = { doMove(null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = if (conversationToMoveFolder?.folderId == null) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(HugeIcons.Folder01, null)
                        Text(
                            text = stringResource(R.string.chat_page_remove_from_folder),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(folders) { folder ->
                        val isCurrent = folder.id == conversationToMoveFolder?.folderId
                        Surface(
                            onClick = { doMove(folder.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            tonalElevation = if (isCurrent) 2.dp else 0.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(HugeIcons.Folder01, null)
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 新建文件夹对话框
    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text(stringResource(R.string.chat_page_create_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_folder_name)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.createFolder(name)
                        showCreateFolderDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 重命名文件夹对话框
    folderToRename?.let { folder ->
        var name by remember(folder.id) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text(stringResource(R.string.chat_page_rename_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.renameFolder(folder.id, name)
                        folderToRename = null
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToRename = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 删除文件夹确认
    folderToDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text(stringResource(R.string.chat_page_delete_folder)) },
            text = { Text(stringResource(R.string.chat_page_delete_folder_confirm, folder.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (drawerVm.deleteFolder(folder.id)) {
                            folderToDelete = null
                            conversations.refresh()
                        } else {
                            toaster.show(resources.getString(R.string.chat_page_delete_folder_generating), type = ToastType.Warning)
                        }
                    }
                ) { Text(stringResource(R.string.chat_page_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 移动到助手 Bottom Sheet（单会话长按入口 + 多选批量入口共用）
    if (showMoveToAssistantSheet) {
        val isBatchMove = batchMoveIds.isNotEmpty()
        ModalBottomSheet(
            onDismissRequest = {
                showMoveToAssistantSheet = false
                conversationToMove = null
                batchMoveIds = emptyList()
                batchMoveAssistantIds = emptySet()
            },
            sheetState = bottomSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isBatchMove) {
                        stringResource(R.string.conversation_move_sheet_batch_title, batchMoveIds.size)
                    } else {
                        stringResource(R.string.chat_page_move_to_assistant)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(settings.assistants) { assistant ->
                        AssistantItem(
                            assistant = assistant,
                            isCurrentAssistant = if (isBatchMove) {
                                batchMoveAssistantIds.all { it == assistant.id }
                            } else {
                                assistant.id == conversationToMove?.assistantId
                            },
                            onClick = {
                                if (isBatchMove) {
                                    vm.moveConversationsToAssistant(batchMoveIds, assistant.id) { result ->
                                        // 已属于目标助手的会话由 service 跳过（D3），这里只汇报口径
                                        val message = when {
                                            result.moved == 0 && result.skipped > 0 ->
                                                resources.getString(R.string.conversation_move_result_noop)
                                            else -> buildString {
                                                append(resources.getString(R.string.conversation_move_result_moved, result.moved))
                                                if (result.skipped > 0) {
                                                    append(resources.getString(R.string.conversation_move_result_skipped_suffix, result.skipped))
                                                }
                                            }
                                        }
                                        toaster.show(message)
                                    }
                                    exitSelectionMode()
                                    scope.launch {
                                        bottomSheetState.hide()
                                        showMoveToAssistantSheet = false
                                        batchMoveIds = emptyList()
                                        batchMoveAssistantIds = emptySet()
                                        conversations.refresh()
                                    }
                                } else {
                                    conversationToMove?.let { conversation ->
                                        vm.moveConversationToAssistant(conversation, assistant.id)
                                        scope.launch {
                                            bottomSheetState.hide()
                                            showMoveToAssistantSheet = false
                                            conversationToMove = null
                                            // 文件夹跟随可能改变会话所在分组（未归档 ↔ 文件夹）
                                            conversations.refresh()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // 对话分享/导出 Bottom Sheet（列表页长按入口）
    if (showExportSheet && conversationToShare != null) {
        val shareConversation = conversationToShare!!
        ChatExportSheet(
            visible = showExportSheet,
            onDismissRequest = {
                showExportSheet = false
                conversationToShare = null
            },
            conversation = shareConversation,
            selectedMessages = shareConversation.currentMessages,
        )
    }
}


/** 抽屉「会话 / 文件」面板切换器（助手绑定工作区时显示）。 */
/** 文件面板搜索防抖窗口（避免每次按键触发一次 BFS 遍历）。 */
private const val SEARCH_DEBOUNCE_MS = 250L


private fun formatDrawerFileSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1fMB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.1fKB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
