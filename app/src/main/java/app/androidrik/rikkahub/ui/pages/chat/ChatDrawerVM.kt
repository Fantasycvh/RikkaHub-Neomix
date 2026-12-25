package app.androidrik.rikkahub.ui.pages.chat

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import android.util.Log
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.dao.AgentRunDAO
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.Folder
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.FolderRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.task.TaskStateMappings
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspaceStorageArea
import app.androidrik.workspace.WorkspaceTaskSnapshot
import kotlin.uuid.Uuid

/** Pure aggregation: maps non-terminal agent runs and run/turn-owned shell tasks back to parent conversations. */
internal fun resolveActiveTaskConversationIds(
    runs: List<AgentRunEntity>,
    shells: List<WorkspaceTaskSnapshot>,
    turnOwners: Map<String, Uuid> = emptyMap(),
): Set<Uuid> {
    val parentByOwner = mutableMapOf<String, Uuid>()
    parentByOwner.putAll(turnOwners)
    val activeIds = mutableSetOf<Uuid>()
    runs.forEach { run ->
        val parentId = run.parentConversationId?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: return@forEach
        parentByOwner["run:${run.id}"] = parentId
        run.scopeToken?.takeIf { it.isNotBlank() }?.let { parentByOwner.putIfAbsent(it, parentId) }
        if (!TaskStateMappings.fromAgentRun(run.status, run.error).isTerminal) {
            activeIds += parentId
        }
    }
    shells.forEach { shell ->
        if (!TaskStateMappings.fromWorkspace(shell.status, shell.exitCode).isTerminal) {
            val owner = shell.owner ?: return@forEach
            parentByOwner[owner]?.let { activeIds += it }
        }
    }
    return activeIds
}

class ChatDrawerVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val folderRepo: FolderRepository,
    private val chatService: ChatService,
    private val workspaceRepo: WorkspaceRepository,
    private val agentRunDAO: AgentRunDAO,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val activeTaskConversationIds: StateFlow<Set<Uuid>> = combine(
        agentRunDAO.observeRuns(),
        workspaceRepo.observeBackgroundTasks(),
        chatService.getConversationJobs(),
    ) { runs, shells, _ ->
        resolveActiveTaskConversationIds(runs, shells, chatService.getActiveTurnOwners())
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    internal val panel = savedStateHandle.getStateFlow("drawerPanel", DrawerPanel.CHATS.name)
    internal fun selectPanel(value: DrawerPanel) { savedStateHandle["drawerPanel"] = value.name }

    private val assistantIdFlow = settingsStore.settingsFlow
        .map { it.assistantId }
        .distinctUntilChanged()

    // 当前选中的文件夹筛选，null 表示「未归类」视图
    private val _selectedFolderId = MutableStateFlow<Uuid?>(null)
    val selectedFolderId: StateFlow<Uuid?> = _selectedFolderId.asStateFlow()

    // 当前助手的文件夹列表（Room Flow，增删改自动刷新）
    val folders: StateFlow<List<Folder>> = assistantIdFlow
        .flatMapLatest { folderRepo.getFoldersOfAssistant(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 该助手是否已进入**自定义顺序**（非置顶档存在位置值）——UI 据此隐藏日期分组头
     * （顺序由用户定义后，按日期分组已无意义）并决定「恢复默认顺序」是否可用。
     */
    val customOrderActive: StateFlow<Boolean> = assistantIdFlow
        .flatMapLatest { conversationRepo.observeTierMaterialized(it, pinned = false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * 「编辑顺序」模式的数据源：**非分页**轻量列表（镜像当前视图：未归类或选中的文件夹）。
     *
     * 为什么编辑模式不分页：拖拽需要一个完整且稳定的顺序——分页只加载已滚动到的部分，
     * 缺项时算出的邻居是错的（见仓库 applyManualOrder 的注释）。
     */
    val editableConversations: Flow<List<Conversation>> =
        combine(assistantIdFlow, _selectedFolderId) { assistantId, folderId -> assistantId to folderId }
            .flatMapLatest { (assistantId, folderId) ->
                conversationRepo.getLightConversationsForOrdering(assistantId, folderId)
            }

    val conversations: Flow<PagingData<ConversationListItem>> =
        // 「是否自定义顺序」决定要不要插日期分组头，因此它也是**分页数据的输入**，
        // 必须与助手/文件夹同层进 flatMapLatest。
        //
        // 不要在分页流之后用 `combine(customOrderActive)` 换标志：PagingData 只能被收集一次，
        // combine 会把**同一个** PagingData 再包一层（pagingData.map{}.insertSeparators{}），
        // 底层 PageFetcherSnapshot.pageEventFlow 因此被二次收集 ⇒
        // `IllegalStateException: Attempt to collect twice from pageEventFlow`。
        // 真机事故（2026-10-04）：某档首次落值（标志 false→true）当帧崩溃——自定义顺序用户必踩。
        // 放进 flatMapLatest 后，标志变化会新建 Pager（新 PagingSource／新快照），合法且顺序正确。
        combine(assistantIdFlow, _selectedFolderId, customOrderActive) { assistantId, folderId, customOrder ->
            Triple(assistantId, folderId, customOrder)
        }
            .flatMapLatest { (assistantId, folderId, customOrder) ->
                val paging = if (folderId == null) {
                    conversationRepo.getUnfiledConversationsOfAssistantPaging(assistantId)
                } else {
                    conversationRepo.getConversationsOfFolderPaging(folderId)
                }
                paging.map { pagingData ->
                    pagingData.withConversationHeaders(wantDateHeader = !customOrder) { date ->
                        context.conversationDateLabel(date)
                    }
                }
            }
            .cachedIn(viewModelScope)

    init {
        // 助手切换时重置文件夹筛选，回到「聊天」视图，
        // 避免继续显示上一个助手文件夹内的会话（文件夹是助手内分组）
        viewModelScope.launch {
            assistantIdFlow.collect {
                _selectedFolderId.value = null
            }
        }
    }

    // Keep only the already-loaded summaries while a deletion replaces Paging's window.
    internal var retainedScrollItems: List<ConversationListItem> = emptyList()

    internal fun savedScrollAnchor(assistantId: Uuid, folderId: Uuid?): ConversationScrollAnchor? {
        val id = savedStateHandle.get<String>("scrollConversationId") ?: return null
        if (savedStateHandle.get<String>("scrollAssistantId") != assistantId.toString() ||
            savedStateHandle.get<String>("scrollFolderId") != folderId?.toString()
        ) return null
        return ConversationScrollAnchor(
            Conversation(id = Uuid.parse(id), assistantId = assistantId, folderId = folderId, messageNodes = emptyList()),
            savedStateHandle["scrollConversationOffset"] ?: 0,
        )
    }

    internal val scrollRemovedIds: Set<Uuid>
        get() = savedStateHandle.get<ArrayList<String>>("scrollRemovedIds").orEmpty().map(Uuid::parse).toSet()

    internal fun saveScrollAnchor(anchor: ConversationScrollAnchor, removedIds: Set<Uuid> = emptySet()) {
        savedStateHandle["scrollRemovedIds"] = ArrayList(removedIds.map(Uuid::toString))
        savedStateHandle["scrollConversationId"] = anchor.conversation.id.toString()
        savedStateHandle["scrollAssistantId"] = anchor.conversation.assistantId.toString()
        savedStateHandle["scrollFolderId"] = anchor.conversation.folderId?.toString()
        savedStateHandle["scrollConversationOffset"] = anchor.scrollOffset
    }

    internal fun clearScrollAnchor() {
        savedStateHandle.remove<String>("scrollConversationId")
        savedStateHandle.remove<ArrayList<String>>("scrollRemovedIds")
    }

    /**
     * 提交一次拖拽（「编辑顺序」模式）。
     *
     * 只传**被拖项与它的新邻居**而非整表：抽屉列表是分页的，全量 id 在未滚到底时并不完整，
     * 而邻居一定是已加载的项。归一化/首次物化的整档写入由仓库按需完成（见 applyManualOrder）。
     */
    fun applyManualOrder(conversationId: Uuid, pinned: Boolean, beforeId: Uuid?, afterId: Uuid?) {
        viewModelScope.launch {
            val assistantId = assistantIdFlow.first()
            runCatching {
                conversationRepo.applyManualOrder(
                    assistantId = assistantId,
                    pinned = pinned,
                    movedId = conversationId.toString(),
                    beforeId = beforeId?.toString(),
                    afterId = afterId?.toString(),
                )
            }.onFailure { Log.w("ChatDrawerVM", "applyManualOrder failed", it) }
        }
    }

    /** 恢复默认顺序：清空非置顶档的位置值 ⇒ 回到按更新时间（设计稿 §一.7）。 */
    fun resetCustomOrder() {
        viewModelScope.launch {
            runCatching { conversationRepo.resetTierOrder(assistantIdFlow.first()) }
                .onFailure { Log.w("ChatDrawerVM", "resetCustomOrder failed", it) }
        }
    }

    fun selectFolder(folderId: Uuid?) {
        _selectedFolderId.value = folderId
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val assistantId = assistantIdFlow.first()
            folderRepo.createFolder(assistantId, trimmed)
        }
    }

    fun renameFolder(folderId: Uuid, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            folderRepo.renameFolder(folderId, trimmed)
        }
    }

    /**
     * 删除文件夹。若文件夹内有正在生成回复的会话，拒绝删除并返回 false（UI 层据此提示用户）。
     */
    fun deleteFolder(folderId: Uuid): Boolean {
        if (chatService.hasGeneratingConversationInFolder(folderId)) {
            return false
        }
        viewModelScope.launch {
            // 经 ChatService 删除：会同步清空活跃 session 内存态的 folderId，避免整对象保存写回已删文件夹
            chatService.deleteFolder(folderId)
            if (_selectedFolderId.value == folderId) {
                _selectedFolderId.value = null
            }
        }
        return true
    }

    fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        viewModelScope.launch {
            // 经 ChatService 移动：活跃会话会先同步内存态，避免后续整对象保存覆盖 folder_id
            chatService.moveConversationToFolder(conversationId, folderId)
        }
    }

    // ---- 抽屉「文件」面板（工作区文件浏览，子集：目录导航 + 缓存 + 文件名搜索）----

    /** 目录级缓存：workspaceId → (path → 文件列表)，切回时秒开且避免跨助手串缓存 */
    private val filesCache: MutableMap<String, MutableMap<String, List<WorkspaceFileEntry>>> = mutableMapOf()
    private var activeWorkspaceKey: String? = null

    private fun syncWorkspaceContext(workspaceKey: String) {
        if (activeWorkspaceKey != workspaceKey) {
            activeWorkspaceKey = workspaceKey
            _filesPath.value = ""
            _filesSearchQuery.value = ""
            _filesSearchResults.value = null
        }
    }

    private val _filesPath = MutableStateFlow("")
    val filesPath: StateFlow<String> = _filesPath.asStateFlow()

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileEntry>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileEntry>> = _workspaceFiles.asStateFlow()

    private val _filesSearchQuery = MutableStateFlow("")
    val filesSearchQuery: StateFlow<String> = _filesSearchQuery.asStateFlow()

    private val _filesSearchResults = MutableStateFlow<List<WorkspaceFileEntry>?>(null)
    val filesSearchResults: StateFlow<List<WorkspaceFileEntry>?> = _filesSearchResults.asStateFlow()

    /** 当前助手绑定的工作区 id；未绑定返回 null */
    val boundWorkspaceId: Uuid? get() = settingsStore.settingsFlow.value.getCurrentAssistant().workspaceId

    fun enterFilesDir(path: String, workspaceIdOverride: Uuid? = null) {
        val workspaceId = workspaceIdOverride ?: boundWorkspaceId
        if (workspaceId != null) syncWorkspaceContext(workspaceId.toString())
        _filesPath.value = path
        loadWorkspaceFiles(workspaceIdOverride)
    }

    fun navigateFilesUp(workspaceIdOverride: Uuid? = null) {
        val workspaceId = workspaceIdOverride ?: boundWorkspaceId
        if (workspaceId != null) syncWorkspaceContext(workspaceId.toString())
        val parent = _filesPath.value.substringBeforeLast('/', "").trim('/')
        enterFilesDir(parent, workspaceIdOverride)
    }

    fun invalidateFilesCache(workspaceIdOverride: Uuid? = null) {
        val targetKey = (workspaceIdOverride ?: boundWorkspaceId)?.toString()
        if (targetKey != null) {
            syncWorkspaceContext(targetKey)
            filesCache.remove(targetKey)
        } else {
            filesCache.clear()
        }
        // 批量操作（导入/删除/重命名）后立刻重拉当前目录与活动搜索结果，
        // 否则界面继续显示旧列表，已被删除/改名的路径还能被再次操作。
        loadWorkspaceFiles(workspaceIdOverride)
        if (_filesSearchQuery.value.isNotBlank()) searchWorkspaceFiles(_filesSearchQuery.value, workspaceIdOverride)
    }

    fun loadWorkspaceFiles(workspaceIdOverride: Uuid? = null) {
        val workspaceId = workspaceIdOverride ?: boundWorkspaceId ?: return
        val workspaceKey = workspaceId.toString()
        syncWorkspaceContext(workspaceKey)
        val path = _filesPath.value
        viewModelScope.launch {
            val dirCache = filesCache.getOrPut(workspaceKey) { mutableMapOf() }
            val entries = dirCache[path] ?: run {
                val loaded = workspaceRepo.listFiles(workspaceKey, WorkspaceStorageArea.FILES, path)
                dirCache[path] = loaded
                loaded
            }
            _workspaceFiles.value = entries
        }
    }

    fun searchWorkspaceFiles(query: String, workspaceIdOverride: Uuid? = null) {
        val workspaceId = workspaceIdOverride ?: boundWorkspaceId
        if (workspaceId != null) syncWorkspaceContext(workspaceId.toString())
        _filesSearchQuery.value = query
        if (workspaceId == null) return
        if (query.isBlank()) {
            _filesSearchResults.value = null
            return
        }
        viewModelScope.launch {
            _filesSearchResults.value = workspaceRepo.searchFilesByName(workspaceId.toString(), query)
        }
    }
}
