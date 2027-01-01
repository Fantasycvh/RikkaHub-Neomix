package app.androidrik.rikkahub.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.map
import androidx.room.withTransaction
import android.database.sqlite.SQLiteDatabaseCorruptException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.db.fts.MessageFtsManager
import app.androidrik.rikkahub.data.db.fts.MessageSearchSort
import app.androidrik.rikkahub.data.sync.repo.FtsRebuildPending
import app.androidrik.rikkahub.data.draft.ChatDraft
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.draft.localDraftNormalizedPath
import app.androidrik.rikkahub.data.db.dao.CompressionCheckpointDAO
import app.androidrik.rikkahub.data.db.dao.ConversationDAO
import app.androidrik.rikkahub.data.db.dao.FavoriteDAO
import app.androidrik.rikkahub.data.db.dao.LanConversationTombstoneEntity
import app.androidrik.rikkahub.data.favorite.NodeFavoriteAdapter
import app.androidrik.rikkahub.data.db.dao.MessageNodeDAO
import app.androidrik.rikkahub.data.db.dao.MessageFileRefDAO
import app.androidrik.rikkahub.data.db.entity.ConversationEntity
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.files.FileConversationScanner
import app.androidrik.rikkahub.data.files.FileRefSync
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.decideTierMove
import app.androidrik.rikkahub.data.model.TierMoveAction
import app.androidrik.rikkahub.data.model.planOrderWrite
import app.androidrik.rikkahub.data.model.OrderWrite
import app.androidrik.rikkahub.data.model.desiredTierOrder
import app.androidrik.rikkahub.data.model.placementOf
import app.androidrik.rikkahub.data.model.conversationKind
import app.androidrik.rikkahub.data.model.GROUP_CONVERSATION_KIND
import app.androidrik.rikkahub.data.model.ConversationOrdering
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.nodesForInsertion
import app.androidrik.rikkahub.data.model.buildConversationLoadWindow
import app.androidrik.rikkahub.data.model.summaryPathIds
import app.androidrik.rikkahub.data.model.prefixPruneCandidates
import app.androidrik.rikkahub.data.model.hasLegacyToolPairAcrossPruneBoundary
import app.androidrik.rikkahub.data.model.summaryAreaFingerprint
import app.androidrik.rikkahub.data.model.selectedMessageIdOrNull
import app.androidrik.rikkahub.data.model.healMissingParents
import app.androidrik.rikkahub.data.model.NodeSummary
import app.androidrik.rikkahub.data.model.NodeTreeInfo
import android.net.Uri
import android.util.Log
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.encodeSqliteJson
import java.time.Instant
import kotlin.uuid.Uuid

/** 压缩前缀物理清理的结果；[deletedIds] 为空且 [fingerprint] 为 null 表示「无需清理」。 */
data class PrefixPruneResult(
    val deletedIds: Set<Uuid>,
    val remainingSummaries: List<NodeSummary>,
    val fingerprint: String?,
)

/** 日志 TAG：沿用历史名（诊断脚本按它 grep），不随类拆分改名。 */
private const val TAG = "ConversationRepository"

internal data class DraftIndexResult(
    val indexed: Boolean,
    internal val insertedPlaceholder: ConversationEntity? = null,
)

class ConversationRepository(
    private val conversationDAO: ConversationDAO,
    private val messageNodeDAO: MessageNodeDAO,
    private val favoriteDAO: FavoriteDAO,
    private val database: AppDatabase,
    private val filesManager: FilesManager,
    private val messageFtsManager: MessageFtsManager,
    private val checkpointDAO: CompressionCheckpointDAO,
    private val messageFileRefDAO: MessageFileRefDAO,
    private val mediaCreationRepository: MediaCreationRepository? = null,
    private val chatDraftStore: ChatDraftStore? = null,
    /** 交互式卡片的会话级状态（包 4）；删除会话时随之清理，避免孤儿文件。 */
    private val cardStateStore: app.androidrik.rikkahub.data.cards.CardStateStore? = null,
    /** 索引损坏后在后台重建全部索引用；测试不传时退化为同步重建。 */
    private val appScope: AppScope? = null,
    internal val generationFailures: GenerationFailureStore? = null,
) {
    /** filesDir 是启动后不变的应用目录；同步核心无状态，lazy 单份即可 */
    private val fileRefSync by lazy {
        FileRefSync(messageNodeDAO, messageFileRefDAO, filesManager.getFilesDir())
    }
    private val groupWorkspaceFiles by lazy { app.androidrik.rikkahub.data.files.GroupWorkspaceStore(java.io.File(filesManager.getFilesDir(), "workspaces")) }

    // 批次 9 拆出的两个存储：Koin 不动，仓库内部组装（调用面保持原样）。
    private val checkpointStore = CompressionCheckpointStore(checkpointDAO)
    private val nodeStore = ConversationNodeStore(messageNodeDAO, favoriteDAO, database)
    /** 历史页可撤销删除暂存的草稿：撤销恢复时还原草稿，到期清理时一并回收其独占临时附件。 */
    private val pendingUndoDrafts = java.util.concurrent.ConcurrentHashMap<Uuid, ChatDraft>()
    /** 串行化全量索引重建，避免损坏恢复调度与手动重建同时跑（上游 a09e4dc54）。 */
    private val rebuildIndexMutex = Mutex()
    private val recoveryLock = Any()
    private var recoveryGeneration = 0L
    suspend fun updateConversationWorkspaceCwd(conversationId: Uuid, cwd: String?) {
        conversationDAO.updateWorkspaceCwd(conversationId.toString(), cwd.orEmpty())
    }

    suspend fun updateConversationUpstreamConfig(
        conversationId: Uuid,
        config: app.androidrik.rikkahub.data.model.UpstreamConversationConfig?,
    ) {
        conversationDAO.updateUpstreamConfig(
            conversationId.toString(),
            config?.let { encodeSqliteJson(it) },
            config.conversationKind(),
        )
    }

    fun getAllLightConversationsPaging(kind: String? = null): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(pageSize = 30, initialLoadSize = 30, enablePlaceholders = false),
        pagingSourceFactory = { conversationDAO.getAllLightConversationsPaging(kind) },
    ).flow.map { page -> page.map(::conversationSummaryToConversation) }

    fun observeHasGroupConversations(): Flow<Boolean> = conversationDAO.observeHasGroupConversations()

    fun getGroupConversationsPaging(query: String, memberId: Uuid?): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(pageSize = 30, initialLoadSize = 30, enablePlaceholders = false),
        pagingSourceFactory = { conversationDAO.getGroupConversationsPaging(query, memberId?.toString()) },
    ).flow.map { page -> page.map(::conversationSummaryToConversation) }

    fun observeGroups(): Flow<List<Conversation>> = conversationDAO.observeGroups().map { rows ->
        rows.map { conversationEntityToConversation(it, emptyList()) }
    }

    // 队列附件清理：判断某 file:// URL 是否仍被任何消息 JSON 引用（保守保留所有分支出现的 URL）
    suspend fun hasFileReference(fileUrl: String): Boolean =
        messageNodeDAO.hasFileReference(JsonInstant.encodeToString(fileUrl))

    companion object {
        private const val PAGE_SIZE = 20
        private const val INITIAL_LOAD_SIZE = 40
    }

    /** 委托到节点存储（批次 9 拆出，见 [ConversationNodeStore]）。 */
    private suspend fun loadMessageNodesWithTopology(conversationId: String): LoadedMessageNodes =
        nodeStore.loadMessageNodesWithTopology(conversationId)

    private suspend fun saveMessageNodes(
        conversationId: String,
        nodes: List<MessageNode>,
        deletedNodeIds: Collection<Uuid> = emptyList(),
    ) = nodeStore.saveMessageNodes(conversationId, nodes, deletedNodeIds)

    /**
     * 文件→会话关联的保存边界同步（design-file-conversation-link.md §4.2）。
     * 必须在 [saveMessageNodes] 之后、**同一事务内**调用；语义细节见 [FileRefSync]
     * （稀疏=增量合并+被删节点精确移除，全量=diff 重写；checkpointGeneratingNode 不收口）。
     */
    private suspend fun syncFileRefsOnSave(
        conversation: Conversation,
        deletedNodeIds: Collection<Uuid>,
    ) {
        fileRefSync.syncOnSave(
            conversationId = conversation.id.toString(),
            messageNodes = conversation.messageNodes,
            deletedNodeIds = deletedNodeIds,
            sparse = conversation.isSparse,
        )
    }

    /**
     * 最近会话。[加载节点] 默认 false（仅需 id/标题/时间的调用方不应付出
     * 全量 JSON 解析代价——如 get_recent_chats 工具）。
     */
    suspend fun getRecentConversations(
        assistantId: Uuid,
        limit: Int = 10,
        loadNodes: Boolean = false,
    ): List<Conversation> {
        return conversationDAO.getRecentConversationsOfAssistant(
            assistantId = assistantId.toString(),
            limit = limit
        ).map { entity ->
            if (loadNodes) {
                val loaded = loadMessageNodesWithTopology(entity.id)
                conversationEntityToConversation(
                    entity,
                    loaded.nodes,
                    loadCompressionSummaries(entity.id),
                    loaded.missingNodeParents,
                )
            } else {
                conversationEntityToConversation(entity, emptyList())
            }
        }
    }

    /** 某助手下的会话标题集合（分叉序号避让用；只查标题列，不加载节点）。 */
    suspend fun getTitlesOfAssistant(assistantId: Uuid): Set<String> =
        conversationDAO.getTitlesOfAssistant(assistantId.toString()).toSet()

    fun getConversationsOfAssistant(assistantId: Uuid): Flow<List<Conversation>> {
        return conversationDAO
            .getConversationsOfAssistant(assistantId.toString())
            .map { flow ->
                flow.map { entity ->
                    // 列表视图不需要完整的 nodes，使用空列表
                    conversationEntityToConversation(entity, emptyList())
                }
            }
    }

    fun getConversationsOfAssistantPaging(assistantId: Uuid): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = INITIAL_LOAD_SIZE,
            enablePlaceholders = false
        ),
        pagingSourceFactory = { conversationDAO.getConversationsOfAssistantPaging(assistantId.toString()) }
    ).flow.map { pagingData ->
        pagingData.map { entity ->
            conversationSummaryToConversation(entity)
        }
    }

    fun getUnfiledConversationsOfAssistantPaging(assistantId: Uuid): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = INITIAL_LOAD_SIZE,
            enablePlaceholders = false
        ),
        pagingSourceFactory = { conversationDAO.getUnfiledConversationsOfAssistantPaging(assistantId.toString()) }
    ).flow.map { pagingData ->
        pagingData.map { entity ->
            conversationSummaryToConversation(entity)
        }
    }

    fun getConversationsOfFolderPaging(folderId: Uuid): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = INITIAL_LOAD_SIZE,
            enablePlaceholders = false
        ),
        pagingSourceFactory = { conversationDAO.getConversationsOfFolderPaging(folderId.toString()) }
    ).flow.map { pagingData ->
        pagingData.map { entity ->
            conversationSummaryToConversation(entity)
        }
    }

    fun observeConversationSummary(id: Uuid): Flow<Conversation?> =
        conversationDAO.observeLightConversation(id.toString())
            .map { entity -> entity?.let(::conversationSummaryToConversation) }

    suspend fun getConversationsOfAssistantPage(
        assistantId: Uuid,
        offset: Int,
        limit: Int,
    ): ConversationPageResult {
        val pagingSource = conversationDAO.getConversationsOfAssistantPaging(assistantId.toString())
        return try {
            when (
                val result = pagingSource.load(
                    PagingSource.LoadParams.Refresh(
                        key = if (offset == 0) null else offset,
                        loadSize = limit,
                        placeholdersEnabled = false
                    )
                )
            ) {
                is PagingSource.LoadResult.Page -> ConversationPageResult(
                    items = result.data.map { entity ->
                        conversationSummaryToConversation(entity)
                    },
                    nextOffset = result.nextKey
                )

                is PagingSource.LoadResult.Error -> throw result.throwable
                is PagingSource.LoadResult.Invalid -> ConversationPageResult(emptyList(), null)
            }
        } finally {
            pagingSource.invalidate()
        }
    }

    suspend fun searchConversationsOfAssistantPage(
        assistantId: Uuid,
        titleKeyword: String,
        offset: Int,
        limit: Int,
    ): ConversationPageResult {
        val pagingSource = conversationDAO.searchConversationsOfAssistantPaging(
            assistantId = assistantId.toString(),
            searchText = titleKeyword
        )
        return try {
            when (
                val result = pagingSource.load(
                    PagingSource.LoadParams.Refresh(
                        key = if (offset == 0) null else offset,
                        loadSize = limit,
                        placeholdersEnabled = false
                    )
                )
            ) {
                is PagingSource.LoadResult.Page -> ConversationPageResult(
                    items = result.data.map { entity ->
                        conversationSummaryToConversation(entity)
                    },
                    nextOffset = result.nextKey
                )

                is PagingSource.LoadResult.Error -> throw result.throwable
                is PagingSource.LoadResult.Invalid -> ConversationPageResult(emptyList(), null)
            }
        } finally {
            pagingSource.invalidate()
        }
    }

    suspend fun getUnfiledConversationsOfAssistantPage(
        assistantId: Uuid,
        offset: Int,
        limit: Int,
    ): ConversationPageResult = loadConversationPage(
        conversationDAO.getUnfiledConversationsOfAssistantPaging(assistantId.toString()),
        offset,
        limit,
    )

    suspend fun getConversationsOfFolderPage(
        folderId: Uuid,
        offset: Int,
        limit: Int,
    ): ConversationPageResult = loadConversationPage(
        conversationDAO.getConversationsOfFolderPaging(folderId.toString()),
        offset,
        limit,
    )

    private suspend fun loadConversationPage(
        pagingSource: PagingSource<Int, LightConversationEntity>,
        offset: Int,
        limit: Int,
    ): ConversationPageResult {
        return try {
            when (
                val result = pagingSource.load(
                    PagingSource.LoadParams.Refresh(
                        key = if (offset == 0) null else offset,
                        loadSize = limit,
                        placeholdersEnabled = false
                    )
                )
            ) {
                is PagingSource.LoadResult.Page -> ConversationPageResult(
                    items = result.data.map { entity ->
                        conversationSummaryToConversation(entity)
                    },
                    nextOffset = result.nextKey
                )

                is PagingSource.LoadResult.Error -> throw result.throwable
                is PagingSource.LoadResult.Invalid -> ConversationPageResult(emptyList(), null)
            }
        } finally {
            pagingSource.invalidate()
        }
    }

    fun searchConversations(titleKeyword: String): Flow<List<Conversation>> {
        return conversationDAO
            .searchConversations(titleKeyword)
            .map { flow ->
                flow.map { entity ->
                    conversationEntityToConversation(entity, emptyList())
                }
            }
    }

    fun searchConversationsPaging(titleKeyword: String): Flow<PagingData<Conversation>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            initialLoadSize = INITIAL_LOAD_SIZE,
            enablePlaceholders = false
        ),
        pagingSourceFactory = { conversationDAO.searchConversationsPaging(titleKeyword) }
    ).flow.map { pagingData ->
        pagingData.map { entity ->
            conversationSummaryToConversation(entity)
        }
    }

    fun searchConversationsOfAssistant(assistantId: Uuid, titleKeyword: String): Flow<List<Conversation>> {
        return conversationDAO
            .searchConversationsOfAssistant(assistantId.toString(), titleKeyword)
            .map { flow ->
                flow.map { entity ->
                    conversationEntityToConversation(entity, emptyList())
                }
            }
    }

    fun searchConversationsOfAssistantPaging(assistantId: Uuid, titleKeyword: String): Flow<PagingData<Conversation>> =
        Pager(
            config = PagingConfig(
                pageSize = PAGE_SIZE,
                initialLoadSize = INITIAL_LOAD_SIZE,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                conversationDAO.searchConversationsOfAssistantPaging(
                    assistantId.toString(),
                    titleKeyword
                )
            }
        ).flow.map { pagingData ->
            pagingData.map { entity ->
                conversationSummaryToConversation(entity)
            }
        }

    suspend fun getConversationById(uuid: Uuid): Conversation? {
        val entity = conversationDAO.getConversationById(uuid.toString()) ?: return null
        return loadConversation(entity)
    }

    suspend fun getConversationForAssistant(uuid: Uuid, assistantId: Uuid): Conversation? =
        database.withTransaction {
            // Check ownership and load the messages from the same snapshot if the conversation is moved.
            val entity = conversationDAO.getConversationById(uuid.toString()) ?: return@withTransaction null
            if (entity.assistantId != assistantId.toString() || entity.conversationKind == GROUP_CONVERSATION_KIND) return@withTransaction null
            loadConversation(entity)
        }

    private suspend fun loadConversation(entity: ConversationEntity): Conversation {
        val loaded = loadMessageNodesWithTopology(entity.id)
        val conversation = conversationEntityToConversation(
            entity,
            loaded.nodes,
            loadCompressionSummaries(entity.id),
            loaded.missingNodeParents,
        )
        val media = mediaCreationRepository ?: return conversation
        return app.androidrik.rikkahub.data.media.materializeChatMediaSnapshot(conversation, media::getRecord, resolveOutput = { record, index, output ->
            val gallery = media.resolve(app.androidrik.rikkahub.data.media.chatMediaGalleryPath(record.id, index, output))
            // Only the existing gallery attachment directory participates in export/sync snapshots.
            gallery.absolutePath
        }, loadGallery = media::getChatGalleryImages)
    }

    /**
     * **稀疏加载**（懒加载阶段 4，设计稿 `design-conversation-lazy-load.md` §三.2）：
     * 摘要全量、正文只读「压缩边界之后」的窗口。
     *
     * 只在**能确定安全窗口**时启用，其余一律回退 [getConversationById]（全量）：
     * - 无检查点 / 检查点无边界（旧数据）⇒ 无边可依，全量；
     * - 边界不在摘要路径上（已被剪枝）⇒ 检查点失效，全量；
     * - 边界节点是**导入的原版检查点消息** ⇒ 稀疏窗口只能用摘要合成检查点，
     *   会改写外部原文，故回退全量（P1 起仍按上游原文发送）；
     * - 窗口为空 ⇒ 全量（避免空会话）。
     *
     * 导出/备份/Web 等需要完整历史的入口继续走 [getConversationById]。
     */
    suspend fun getConversationByIdSparse(uuid: Uuid): Conversation? {
        val startNs = System.nanoTime()
        val conversation = loadConversationSparseOrFull(uuid)
        // 耗时埋点：与 loadMessageNodes 同口径，稀疏/全量都打一条，便于对比打开会话的 DB 侧开销
        val ms = (System.nanoTime() - startNs) / 1_000_000
        Log.i(
            TAG,
            "getConversationByIdSparse: ${conversation?.messageNodes?.size ?: 0} nodes, " +
                "sparse=${conversation?.isSparse == true} in ${ms}ms (conv=$uuid)",
        )
        return conversation
    }

    /**
     * 树面板：稀疏会话的轻量树信息（拓扑 + 角色/预览 + 候选数），SQL 侧抽取，不解码整份正文。
     * 返回列表按创建序；在 Default 上执行，避免 7000 行的 JSON 抽取占住主线程。
     */
    suspend fun loadNodeTreeInfo(conversationId: Uuid): List<NodeTreeInfo> =
        withContext(Dispatchers.Default) {
            nodeStore.loadNodeTreeInfo(conversationId.toString())
        }

    private suspend fun loadConversationSparseOrFull(uuid: Uuid): Conversation? =
        // 打开会话由 ChatVM init（Main）触发。Room 的 suspend 查询本身在查询线程执行，但续体与
        // 摘要行映射、路径/窗口计算会回到调用者线程；7000 行摘要的 O(n) 处理占住主线程既拖慢首帧，
        // 也让 wall time 混入主线程排队。整段挪到 Default，主线程只负责最后的状态写入。
        withContext(Dispatchers.Default) {
            val entity = conversationDAO.getConversationById(uuid.toString()) ?: return@withContext null
            val summaries = nodeStore.loadNodeSummaries(entity.id)
            val checkpoints = loadCompressionSummaries(entity.id)
            suspend fun fullLoad(): Conversation {
                val loaded = loadMessageNodesWithTopology(entity.id)
                return conversationEntityToConversation(
                    entity,
                    loaded.nodes,
                    checkpoints,
                    loaded.missingNodeParents,
                )
            }
            if (summaries.isEmpty() || checkpoints.isEmpty()) return@withContext fullLoad()
            val leafId = entity.activeLeafNodeId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
            val boundaryId = checkpoints.last().boundaryNodeId
                ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                ?: return@withContext fullLoad()
            if (boundaryId !in summaryPathIds(summaries, leafId)) return@withContext fullLoad()
            val boundaryNode = nodeStore.loadNodeBodies(entity.id, listOf(boundaryId))[boundaryId]
                ?: return@withContext fullLoad()
            if (boundaryNode.messages.any { it.isContextCheckpoint }) return@withContext fullLoad()
            val window = buildConversationLoadWindow(
                summaries = summaries,
                activeLeafNodeId = leafId,
                boundaryNodeId = boundaryId,
            )
            if (window.loadedIds.isEmpty()) return@withContext fullLoad()
            val bodies = nodeStore.loadNodeBodies(entity.id, window.loadedIds)
            val nodes = window.loadedIds.mapNotNull { bodies[it] }
            if (nodes.isEmpty()) return@withContext fullLoad()
            conversationEntityToConversation(entity, nodes, checkpoints)
                .copy(nodeSummaries = summaries)
        }

    /** 按 id 补齐正文（稀疏加载的 hydrate；返回顺序不保证，调用方按摘要序重排）。 */
    suspend fun loadNodesByIds(conversationId: Uuid, nodeIds: Collection<Uuid>): List<MessageNode> =
        nodeStore.loadNodeBodies(conversationId.toString(), nodeIds.toList()).values.toList()

    /**
     * **压缩前缀物理清理**（阶段 6，`Settings.pruneCompressedPrefix` 开启时调用）：
     * 删除「边界节点子树之外」的节点行与 FTS 行，并按保留子树重写检查点指纹。
     *
     * 安全守卫（任一不满足即整体放弃，绝不部分删除）：
     * - 边界必须在摘要路径上，且激活叶子仍在保留集合内；
     * - 被删区域不能含收藏节点（删除会留下悬空收藏）；
     * - **守卫六**：删除集与保留集之间不得存在遗留工具配对（[hasLegacyToolPairAcrossPruneBoundary]，
     *   物理删除不可回溯，配对任何一侧悬空都是永久损伤）；
     * - 重写指纹必须可计算（否则检查点会立刻自我失效，等于静默丢上下文）。
     *
     * @param nodeBodies 全量节点正文（调用方 hydrate 后的内存态），守卫六的配对检查数据源；
     *   候选节点缺正文（DB/内存错位）时宁可整体放弃。
     */
    suspend fun pruneCompressedPrefix(
        conversationId: Uuid,
        boundaryNodeId: Uuid,
        activeLeafNodeId: Uuid?,
        nodeBodies: List<MessageNode>,
    ): PrefixPruneResult? = withIndexRecovery(null) {
        pruneCompressedPrefixInner(conversationId, boundaryNodeId, activeLeafNodeId, nodeBodies)
    }

    private suspend fun pruneCompressedPrefixInner(
        conversationId: Uuid,
        boundaryNodeId: Uuid,
        activeLeafNodeId: Uuid?,
        nodeBodies: List<MessageNode>,
    ): PrefixPruneResult? {
        val summaries = nodeStore.loadNodeSummaries(conversationId.toString())
        if (summaries.isEmpty()) return null
        // 边界必须在摘要路径上（检查点确实覆盖前缀）；否则整批放弃。
        if (boundaryNodeId !in summaryPathIds(summaries, activeLeafNodeId)) return null
        val boundaryIndex = summaries.firstOrNull { it.id == boundaryNodeId }?.nodeIndex ?: return null
        val indexById = summaries.associate { it.id to it.nodeIndex }
        val candidates = prefixPruneCandidates(summaries, boundaryNodeId)
        if (candidates.any { (indexById[it] ?: Int.MAX_VALUE) > boundaryIndex }) {
            // 出现「比边界更晚却不在其子树」的节点 = 父链异常，拒绝清理（宁可留数据）。
            Log.w(TAG, "pruneCompressedPrefix skipped: inconsistent tree (conv=$conversationId)")
            return null
        }
        if (candidates.isEmpty()) return PrefixPruneResult(emptySet(), summaries, null)
        val remaining = summaries.filter { it.id !in candidates }
        val remainingIds = remaining.mapTo(HashSet()) { it.id }
        if (boundaryNodeId !in remainingIds) return null
        if (activeLeafNodeId != null && activeLeafNodeId !in remainingIds) return null
        val bodyById = nodeBodies.associateBy { it.id }
        if (candidates.any { it !in bodyById }) {
            Log.w(TAG, "pruneCompressedPrefix skipped: candidate node body missing (conv=$conversationId)")
            return null
        }
        if (nodeBodies.hasLegacyToolPairAcrossPruneBoundary(candidates)) {
            Log.w(TAG, "pruneCompressedPrefix skipped: legacy tool pair across prune boundary (conv=$conversationId)")
            return null
        }
        val favoriteIds = favoriteDAO.getFavoriteNodeIdsOfConversation(conversationId.toString())
            .mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
        if (favoriteIds.any { it in candidates }) {
            Log.w(TAG, "pruneCompressedPrefix skipped: favorited node in prefix (conv=$conversationId)")
            return null
        }
        val fingerprint = summaryAreaFingerprint(remaining, activeLeafNodeId, boundaryNodeId)
            ?: return null
        database.withTransaction {
            messageNodeDAO.deleteByIds(conversationId.toString(), candidates.map { it.toString() })
            messageFtsManager.deleteNodes(conversationId.toString(), candidates.map { it.toString() })
            checkpointDAO.updateAreaFingerprint(
                conversationId = conversationId.toString(),
                boundaryNodeId = boundaryNodeId.toString(),
                fingerprint = fingerprint,
            )
        }
        // 物理清理直接删库，不经过 ChatService.saveConversation 的消息差集。
        generationFailures?.let { store ->
            val removed = mutableSetOf<Uuid>()
            candidates.forEach { id -> bodyById.getValue(id).messages.mapTo(removed) { it.id } }
            store.removeMessages(conversationId, removed)
        }
        Log.i(
            TAG,
            "pruneCompressedPrefix: removed ${candidates.size}/${summaries.size} nodes (conv=$conversationId)",
        )
        return PrefixPruneResult(candidates, remaining, fingerprint)
    }

    suspend fun existsConversationById(uuid: Uuid): Boolean {
        return conversationDAO.existsById(uuid.toString())
    }

    suspend fun countConversations(): Int {
        return conversationDAO.countAll()
    }

    /**
     * 聊天记录中引用的助手 id → 对话数（数据恢复页用）。
     *
     * 解析失败的 id 直接跳过（脏数据不该让整张统计表崩掉）。
     */
    suspend fun countConversationsByAssistant(): Map<Uuid, Int> {
        return conversationDAO.countByAssistant().mapNotNull { row ->
            runCatching { Uuid.parse(row.assistantId) }.getOrNull()?.let { it to row.count }
        }.toMap()
    }

    /** 草稿只补建缺失的会话入口，绝不覆盖已发送消息或复活已删除会话。 */
    suspend fun ensureDraftConversation(conversation: Conversation): Boolean =
        indexDraftConversation(conversation).indexed

    internal suspend fun indexDraftConversation(conversation: Conversation): DraftIndexResult = database.withTransaction {
        val id = conversation.id.toString()
        if (conversationDAO.existsById(id)) return@withTransaction DraftIndexResult(indexed = true)
        if (database.lanConversationTombstoneDao().time(id) != null ||
            chatDraftStore?.getImmediate(conversation.id) == null
        ) return@withTransaction DraftIndexResult(indexed = false)
        insertConversation(conversation)
        val placeholder = if (conversation.messageNodes.isEmpty()) conversationDAO.getConversationById(id) else null
        DraftIndexResult(indexed = true, insertedPlaceholder = placeholder)
    }

    /** 仅回收本次草稿索引新建且未再编辑的空行。检查原始节点，避免损坏或超大正文被跳过后误删。 */
    internal suspend fun removeEmptyDraftPlaceholder(index: DraftIndexResult): Boolean = database.withTransaction {
        val original = index.insertedPlaceholder ?: return@withTransaction false
        if (original.conversationKind != "direct" || conversationDAO.getConversationById(original.id) != original ||
            messageNodeDAO.getNodeSummaries(original.id).isNotEmpty() ||
            chatDraftStore == null || chatDraftStore.getImmediate(Uuid.parse(original.id)) != null
        ) return@withTransaction false
        // 只清数据库，不广播用户删除事件或移除可能在另一页刚写入的新草稿。
        deleteConversationRows(original, propagatedAt = null)
        true
    }

    suspend fun insertConversation(conversation: Conversation) {
        database.withTransaction {
            val id = conversation.id.toString()
            val tombstones = database.lanConversationTombstoneDao()
            val deletedAt = tombstones.time(id)
            val restored = if (deletedAt != null && conversation.updateAt.toEpochMilli() <= deletedAt) {
                conversation.copy(updateAt = Instant.ofEpochMilli(deletedAt + 1))
            } else conversation
            val entity = conversationToConversationEntity(restored)
            // 自定义顺序：新会话落在**所在档位的最前**（设计稿 §一.1）。
            // 自动模式（该档无位置值）不需要任何写入——新会话的 update_at 最新，本来就排最前；
            // 只有该档已物化时才需要分配 min-STEP（否则它会因 null 沉到已排序项之后）。
            val pinned = conversation.isPinned
            val sortOrder = if (conversationDAO.isSortOrderMaterialized(
                    conversation.assistantId.toString(),
                    pinned,
                )
            ) {
                ConversationOrdering.topSlot(
                    conversationDAO.getSortOrders(conversation.assistantId.toString(), pinned)
                )
            } else {
                null
            }
            conversationDAO.insert(entity.copy(sortOrder = sortOrder))
            saveMessageNodes(id, conversation.nodesForInsertion())
            // 撤销恢复/会话导入走这里：insertConversation = 全量保存语义，关联一并重建
            syncFileRefsOnSave(conversation, emptyList())
            if (deletedAt != null) tombstones.clear(id)
        }
        withIndexRecovery(Unit) { messageFtsManager.indexConversation(conversation) }
        pendingUndoDrafts.remove(conversation.id)?.let { draft ->
            chatDraftStore?.restore(conversation.id, draft)
        }
    }

    internal suspend fun applyLanConversation(incoming: Conversation, previous: Conversation?) {
        val id = incoming.id.toString()
        val tombstones = database.lanConversationTombstoneDao()
        val deletedAt = tombstones.time(id)
        require(deletedAt == null || incoming.updateAt.toEpochMilli() >= deletedAt)
        if (deletedAt != null) tombstones.clear(id)
        val incomingNodes = incoming.nodesForInsertion().healMissingParents()
        val receivedIds = incomingNodes.map { it.id }
        receivedIds.map(Uuid::toString).chunked(500).forEach { chunk ->
            require(messageNodeDAO.getNodesByIds(chunk).all { it.conversationId == id }) { "LAN node belongs to another conversation" }
        }
        val previousIds = previous?.let { it.messageNodes.map { node -> node.id }.toSet() + it.missingNodeParents.keys }
            .orEmpty()
        val obsolete = previousIds - receivedIds.toSet()
        if (previous == null) {
            insertConversation(incoming)
        } else {
            val replacement = incoming.copy(
                folderId = previous.folderId.takeIf { previous.assistantId == incoming.assistantId },
                workspaceCwd = previous.workspaceCwd,
                modeInjectionIds = previous.modeInjectionIds,
                lorebookIds = previous.lorebookIds,
            )
            obsolete.map(Uuid::toString).chunked(500).forEach { messageNodeDAO.deleteByIds(id, it) }
            deleteNodeFavorites(incoming.id, obsolete)
            updateConversation(replacement)
        }
        // Regular saves derive local message time and merge null fields. LAN receives a full snapshot.
        conversationDAO.setLanMessageMetadata(id, incoming.lastMessageAt?.toEpochMilli(), incoming.activeLeafNodeId?.toString())
        if (incomingNodes.isEmpty()) conversationDAO.clearMessageMetadataIfEmpty(id)
        // The wire carries the full tree, including changed parents and deterministic order after a conflict.
        messageNodeDAO.insertAll(incomingNodes.mapIndexed { index, node ->
            MessageNodeEntity(node.id.toString(), id, index, encodeSqliteJson(node.messages),
                node.selectIndex, node.parentId?.toString(), node.selectedMessageIdOrNull)
        })
        messageFileRefDAO.deleteByConversation(id)
        syncFileRefsOnSave(incoming, emptyList())
        checkpointStore.deleteCompressionCheckpoints(incoming.id)
        incoming.compressionSummaries.forEach { checkpointStore.addCompressionCheckpoint(it) }
    }

    internal suspend fun markLanDeletion(id: String, deletedAt: Long) {
        val dao = database.lanConversationTombstoneDao()
        dao.insert(LanConversationTombstoneEntity(id, deletedAt))
        dao.advance(id, deletedAt)
    }

    /** 某档是否已进入自定义顺序（UI 与写入决策共用的判定）。 */
    suspend fun isTierMaterialized(assistantId: Uuid, pinned: Boolean): Boolean =
        conversationDAO.isSortOrderMaterialized(assistantId.toString(), pinned)

    /** 观察某档是否已进入自定义顺序（UI：隐藏日期分组头 / 显示「恢复默认顺序」）。 */
    fun observeTierMaterialized(assistantId: Uuid, pinned: Boolean): Flow<Boolean> =
        conversationDAO.observeTierMaterialized(assistantId.toString(), pinned)

    /**
     * 「编辑顺序」模式的**非分页**列表：该助手全部会话（轻量投影，不含消息），按当前显示顺序。
     *
     * 为什么编辑模式不分页：拖拽需要一个**完整且稳定**的顺序（分页只加载已滚动到的部分，
     * 缺项时算出的兄弟节点是错的）。会话数在此量级（几十~几百）下，一次性加载代价可接受。
     */
    fun getLightConversationsForOrdering(
        assistantId: Uuid,
        folderId: Uuid?,
    ): Flow<List<Conversation>> =
        conversationDAO.getLightConversationsForOrdering(
            assistantId.toString(),
            folderId?.toString() ?: "",
        ).map { entities -> entities.map(::conversationSummaryToConversation) }

    /**
     * 提交一次手工排序（「编辑顺序」模式松手时调用）——`sort_order` 的**唯一**业务写入口。
     *
     * 入参是「被拖项 + 它的新邻居」而**不是整表**：抽屉列表是分页的，未滚到底时全量 id 并不完整，
     * 而邻居一定是已加载的项（分页安全）。整档写入只在必要时发生：
     * - **常规**：只把被拖那条写到前后邻居的中值（1 行）；
     * - **首次物化 / 间距耗尽**：由仓库读该档完整顺序后按目标位次整档重排
     *   （归一化只在**提交时**发生，绝不在拖拽过程中改数据）。
     */
    suspend fun applyManualOrder(
        assistantId: Uuid,
        pinned: Boolean,
        movedId: String,
        beforeId: String?,
        afterId: String?,
    ) {
        database.withTransaction {
            val tierIds = conversationDAO.getTierIds(assistantId.toString(), pinned)
            if (movedId !in tierIds) return@withTransaction
            val currentValues = conversationDAO.getTierOrderRows(assistantId.toString(), pinned)
                .associate { it.id to it.sortOrder }

            // 目标顺序：把 movedId 摘出后按邻居信息插回。锚点语义与落点换算都下沉到
            // ConversationOrdering 的纯函数（desiredTierOrder / placementOf），单测钉住了
            // 两个真机踩过的错：afterId 必须插在它**前**面（否则整体差一位）、
            // 末尾落点必须是 Bottom（否则拖到最底会跳到最前）。
            val desired = desiredTierOrder(tierIds, movedId, beforeId, afterId)

            val write: OrderWrite = if (currentValues.isEmpty()) {
                // 该档还没进过自定义顺序：按目标顺序一次性物化（顺带覆盖「间距耗尽」的整档重排）
                OrderWrite.Renormalize(desired, ConversationOrdering.materialize(desired.size))
            } else {
                planOrderWrite(
                    movedId,
                    placementOf(desired, movedId, currentValues),
                    currentValues.values.toList(),
                    desired,
                )
            }

            when (write) {
                is OrderWrite.Single -> conversationDAO.updateSortOrder(write.conversationId, write.sortOrder)
                is OrderWrite.Renormalize -> write.orderedIds.forEachIndexed { index, id ->
                    conversationDAO.updateSortOrder(id, write.values[index])
                }
            }
        }
    }

    /**
     * 「恢复默认顺序」：清空该助手**两档**（置顶 + 未置顶）的全部位置值 ⇒ 回到按 `update_at`
     * 的自动模式（设计稿 §一.7）。
     *
     * 为什么必须清两档：编辑模式里**两档都能拖**（置顶档也有自己的编号空间），只清未置顶档会
     * 留下"清不干净"的手工顺序——用户拖过的置顶档仍按旧值排，而对话框文案承诺的是
     * 「列表回到按更新时间的排序」。用户 2026-10-04 手动验证时正是先拖了置顶档才暴露这点。
     * 两条 `clearSortOrder` 放在同一事务里，避免出现"一档清了、另一档没清"的中间态。
     */
    suspend fun resetTierOrder(assistantId: Uuid) {
        database.withTransaction {
            conversationDAO.clearSortOrder(assistantId.toString(), isPinned = false)
            conversationDAO.clearSortOrder(assistantId.toString(), isPinned = true)
        }
    }

    /**
     * 更新会话元数据与已加载节点。
     *
     * [deletedNodeIds] 必须是**调用方显式声明**的删除集合（阶段 3）：稀疏加载下
     * `conversation.messageNodes` 只是窗口，未出现的库中行不能被当作删除。
     */
    suspend fun updateConversation(
        conversation: Conversation,
        deletedNodeIds: Collection<Uuid> = emptyList(),
    ) {
        database.withTransaction {
            // 目标列 UPDATE（不是全行）——见 ConversationDAO.updateMetadata 的注释：
            // 全行覆盖会把 sort_order 写回内存态的旧值，把刚拖好的顺序改回去。
            conversationToConversationEntity(conversation).let { entity ->
                conversationDAO.updateMetadata(
                    id = entity.id,
                    assistantId = entity.assistantId,
                    title = entity.title,
                    createAt = entity.createAt,
                    updateAt = entity.updateAt,
                    chatSuggestions = entity.chatSuggestions,
                    isPinned = entity.isPinned,
                    customSystemPrompt = entity.customSystemPrompt,
                    goal = entity.goal,
                    modeInjectionIds = entity.modeInjectionIds,
                    lorebookIds = entity.lorebookIds,
                    workspaceCwd = entity.workspaceCwd,
                    folderId = entity.folderId,
                    lastMessageAt = entity.lastMessageAt,
                    memoryDisabled = entity.memoryDisabled,
                    hidden = entity.hidden,
                    upstreamConfig = entity.upstreamConfig,
                    conversationKind = entity.conversationKind,
                    activeLeafNodeId = entity.activeLeafNodeId,
                    preview = entity.preview,
                )
            }
            // 增量保存（不再删全表重插；见 saveMessageNodes）。
            // 空列表可能来自轻量投影，只有显式给出删除集合时才允许删除对应行。
            if (conversation.messageNodes.isNotEmpty()) {
                saveMessageNodes(
                    conversation.id.toString(),
                    conversation.messageNodes,
                    deletedNodeIds,
                )
                // 文件→会话关联（design-file-conversation-link.md §4.2），与节点同一事务
                syncFileRefsOnSave(conversation, deletedNodeIds)
            } else if (deletedNodeIds.isNotEmpty()) {
                val id = conversation.id.toString()
                deletedNodeIds.map(Uuid::toString).chunked(500).forEach { messageNodeDAO.deleteByIds(id, it) }
                // 删除最后一条消息后清空列表摘要。稀疏窗口以外仍有节点时保留元信息与文件关联。
                if (conversationDAO.clearMessageMetadataIfEmpty(id) > 0) {
                    messageFileRefDAO.deleteByConversation(id)
                }
            }
        }
        // 稀疏窗口只含尾部：FTS 不能把未加载前缀当成「已删除」。
        withIndexRecovery(Unit) {
            messageFtsManager.indexConversation(conversation, removeMissing = !conversation.isSparse)
        }
    }

    /**
     * 流式生成期间的**检查点落库**：只 upsert 正在生成的那**一个节点**，使进程被杀/崩溃后
     * 重进会话仍能看到断点前的输出（此前流式内容只存在于内存，见 [saveMessageNodes] 的落库点）。
     *
     * 为什么不是复用 [updateConversation] / [saveMessageNodes]：
     * - 后两者按「公共前缀」增量保存，需要先把**整会话所有节点**序列化一遍求签名。检查点每 2 秒
     *   一次，长会话下这个代价远超收益；这里只序列化末尾一个节点、只写一行。
     * - **不写 FTS 索引**：索引是整会话重建，每 2 秒重建一次不可接受；库内节点已最新，索引在
     *   下一次正常保存（轮次结束）时补齐。进程若恰在生成中被杀，该会话暂不参与搜索，
     *   下次任意交互即恢复——可接受的取舍。
     *
     * 语义约束（调用方保证）：[nodeId] 是**正在生成的那个节点**的 id——由末位消息 id 反查
     * （`getMessageNodeByMessageId`），**不能假定它是末节点**：`THIS_ONLY` scope 的重生成只改动
     * 中间节点，其后仍有下游节点。节点 id 与已落库行一致（节点原地 `copy`）⇒ `@Insert(REPLACE)`
     * 按主键覆盖即 upsert。`node_index`（创建序）保持库中原值；新节点（首个检查点）取 max+1，
     * 永不复用旧下标（树形分支 P0，design-conversation-tree-branching.md §五.2）。
     *
     * 会话行尚不存在时（首条消息生成中）整会话落库——否则节点外键指向不存在的会话。
     */
    suspend fun checkpointGeneratingNode(conversation: Conversation, nodeId: Uuid) {
        val position = conversation.messageNodes.indexOfFirst { it.id == nodeId }
        val node = conversation.messageNodes.getOrNull(position) ?: return
        database.withTransaction {
            if (!conversationDAO.existsById(conversation.id.toString())) {
                conversationDAO.insert(conversationToConversationEntity(conversation))
                // 新会话：全部节点一并写入（只写变动节点会缺历史节点）
                saveMessageNodes(conversation.id.toString(), conversation.messageNodes)
                return@withTransaction
            }
            val nodeIndex = messageNodeDAO.getNodeIndexOf(nodeId.toString())
                ?: (messageNodeDAO.getMaxNodeIndex(conversation.id.toString()) + 1)
            messageNodeDAO.insert(
                MessageNodeEntity(
                    id = node.id.toString(),
                    conversationId = conversation.id.toString(),
                    nodeIndex = nodeIndex,
                    messages = encodeSqliteJson(node.messages),
                    selectIndex = node.selectIndex,
                    // P1：父 = 节点自身的权威 parentId（merge/发送边界已显式带父）；
                    // null（根/存量漏父）回退列表前驱（与 healMissingParents 同口径）
                    parentId = node.parentId?.toString()
                        ?: conversation.messageNodes.getOrNull(position - 1)?.id?.toString(),
                    selectedMessageId = node.selectedMessageIdOrNull,
                )
            )
            // 叶子推进与节点行同一事务（强杀恢复，树形分支）：流式中叶子只在内存推进，
            // 若检查点不落叶子，强杀后重开的会话路径停在发送基线 ⇒ 半截节点 off-path 不可见。
            // 内存叶即权威值（新建节点已由 merge 推进；候选追加叶子不动、此处为幂等写）。
            conversation.activeLeafNodeId?.let { leaf ->
                conversationDAO.updateActiveLeafNode(conversation.id.toString(), leaf.toString())
            }
        }
    }

    suspend fun deleteConversation(conversation: Conversation, deleteFiles: Boolean = true) =
        deleteConversation(conversation, deleteFiles, propagatedAt = null)

    internal suspend fun deleteConversation(conversation: Conversation, deleteFiles: Boolean, propagatedAt: Long?) {
        val fullConversation = if (conversation.messageNodes.isEmpty()) {
            getConversationById(conversation.id) ?: conversation
        } else {
            conversation
        }
        val conversationId = conversation.id.toString()
        // 索引与会话必须同进同退。索引损坏时先回滚，再恢复索引并重试一次整个删除事务。
        suspend fun deleteRows() = database.withTransaction {
            val present = conversationDAO.getConversationById(conversationId) ?: return@withTransaction
            messageFtsManager.deleteConversation(conversationId)
            deleteConversationRows(present, propagatedAt)
        }
        val deleted = withIndexRecovery(false) {
            deleteRows()
            true
        }
        if (!deleted) deleteRows()
        // 失败提示不是可撤销的会话内容。LAN 删除需等待外层同步事务提交后统一清理。
        if (propagatedAt == null) generationFailures?.clearConversation(conversation.id)
        val removedDraft = chatDraftStore?.onConversationDeleted(conversation.id)
        // 历史页撤销场景：deleteFiles=false 时保留附件文件，
        // 撤销窗口结束后由调用方清理（否则撤销恢复的对话附件会永久丢失）。
        if (deleteFiles) {
            pendingUndoDrafts.remove(conversation.id)
            val draftUris = removedDraft?.referencedLocalFileUrls().orEmpty().map { Uri.parse(it) }
            deleteFilesWithReferenceCheck(fullConversation.files + draftUris)
            groupWorkspaceFiles.delete(conversation.id) { !conversationDAO.existsById(conversation.id.toString()) }
            // 卡片交互状态（包 4）与会话同生命周期：撤销删除时 deleteFiles=false 会保留，
            // 撤销窗口结束后由调用方真正删除，与本处语义一致。
            cardStateStore?.deleteConversation(conversationId)
        } else if (propagatedAt == null && removedDraft != null) {
            pendingUndoDrafts[conversation.id] = removedDraft
        }
    }

    /** 必须在校验会话的同一事务内调用。收藏和文件引用无外键，message_node 由 CASCADE 删除。 */
    private suspend fun deleteConversationRows(present: ConversationEntity, propagatedAt: Long?) {
        favoriteDAO.deleteNodeFavoritesOfConversation(present.id)
        messageFileRefDAO.deleteByConversation(present.id)
        conversationDAO.delete(present)
        val deletedAt = propagatedAt ?: maxOf(System.currentTimeMillis(), present.updateAt + 1)
        markLanDeletion(present.id, deletedAt)
    }

    /**
     * 删除会话附件前做引用计数保护：fork/分支复制、同一附件发到多个会话时，
     * 文件 URI 可能仍被其他会话的消息或草稿引用，此时跳过物理删除避免他处裂图。
     *
     * 调用时机必须在**会话行（含节点）与该会话草稿已移除**之后——[MessageNodeDAO.hasFileReference]
     * 与 [ChatDraftStore.allReferencedLocalFileUrls] 此时天然只统计「剩余的其他会话」。
     */
    private suspend fun deleteFilesWithReferenceCheck(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val filesDir = runCatching { filesManager.getFilesDir() }.getOrNull()
        val draftUrls = chatDraftStore?.allReferencedLocalFileUrls().orEmpty()
        val draftPaths = if (filesDir != null) {
            draftUrls.mapNotNullTo(HashSet()) { localDraftNormalizedPath(it, filesDir) }
        } else {
            emptySet()
        }
        val orphaned = uris.distinct().filter { uri ->
            val urlStr = uri.toString()
            val normPath = filesDir?.let { localDraftNormalizedPath(urlStr, it) }
            urlStr !in draftUrls &&
                (normPath == null || normPath !in draftPaths) &&
                !messageNodeDAO.hasFileReference(JsonInstant.encodeToString(urlStr))
        }
        if (orphaned.isNotEmpty()) {
            filesManager.deleteChatFiles(orphaned)
        }
    }

    suspend fun deleteConversationFiles(conversation: Conversation) {
        val draftUris = pendingUndoDrafts.remove(conversation.id)
            ?.referencedLocalFileUrls().orEmpty().map { Uri.parse(it) }
        deleteFilesWithReferenceCheck(conversation.files + draftUris)
        groupWorkspaceFiles.delete(conversation.id) { !conversationDAO.existsById(conversation.id.toString()) }
    }

    /** 删除这些节点的收藏，节点从会话里移除后调用（#2299 同构） */
    suspend fun deleteNodeFavorites(conversationId: Uuid, nodeIds: Collection<Uuid>) {
        nodeIds
            .map { NodeFavoriteAdapter.buildRefKey(conversationId.toString(), it.toString()) }
            .chunked(500)
            .forEach { favoriteDAO.deleteByRefKeys(it) }
    }

    suspend fun searchMessages(
        keyword: String,
        sort: MessageSearchSort = MessageSearchSort.RELEVANCE,
    ) = withIndexRecovery(emptyList()) { messageFtsManager.search(keyword, sort) }

    suspend fun searchMessagesForAssistant(assistantId: Uuid, keyword: String) =
        withIndexRecovery(emptyList()) {
            messageFtsManager.search(keyword, MessageSearchSort.RELEVANCE, assistantIds = listOf(assistantId.toString()))
        }

    /**
     * 消息索引只是搜索用的派生数据，出错不能连累会话的保存和删除。
     * 索引报 SQLITE_CORRUPT 且主库完好时，重置索引表、在后台重建全部索引，本次操作返回 [fallback]；
     * 主库本身损坏则原样抛出。
     */
    private suspend fun <T> withIndexRecovery(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: SQLiteDatabaseCorruptException) {
        Log.e(TAG, "withIndexRecovery: message index operation hit corruption", e)
        // 删表和安排重建要一起做完：调用方（比如被 collectLatest 取消的搜索）若在两者之间被取消，
        // 索引表已经清空又不会再报错，搜索就一直是空的
        val recovered = withContext(NonCancellable) {
            messageFtsManager.resetIfOnlyIndexCorrupt {
                // 在清空索引前落盘，进程中断或后台重建失败时下次启动继续。
                synchronized(recoveryLock) {
                    FtsRebuildPending.markRecovery(filesManager.getFilesDir())
                    recoveryGeneration++
                }
            }.also { reset ->
                if (reset) {
                    val scope = appScope
                    if (scope != null) {
                        scope.launch {
                            runCatching { rebuildAllIndexes() }.onFailure {
                                if (it is CancellationException) throw it
                                Log.e(TAG, "withIndexRecovery: rebuilding message index failed", it)
                            }
                        }
                    } else {
                        runCatching { rebuildAllIndexes() }.onFailure {
                            Log.e(TAG, "withIndexRecovery: rebuilding message index failed", it)
                        }
                    }
                }
            }
        }
        if (!recovered) throw e
        fallback
    }

    suspend fun rebuildAllIndexes(onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }) =
        rebuildIndexMutex.withLock {
            val generation = synchronized(recoveryLock) { recoveryGeneration }
            // 整段包在**一个** Room 事务里：indexConversation/deleteAll 内部再 withTransaction 会加入
            // 外层事务，避免每个会话都提交一次 WAL（真机 269 次提交约 10s 级开销）。
            // 事务第一步 deleteAll 即取得写锁，后续每个会话的「读会话 + 写索引」都在同一写事务内，
            // 并发的保存只能排在整个重建之前或之后，不会用旧内容覆盖新索引（上游 a09e4dc54 的语义）。
            database.withTransaction {
                messageFtsManager.deleteAll()
                val allIds = conversationDAO.getAllIds()
                val total = allIds.size
                allIds.forEachIndexed { index, id ->
                    val entity = conversationDAO.getConversationById(id) ?: return@forEachIndexed
                    val loaded = loadMessageNodesWithTopology(entity.id)
                    val conversation = conversationEntityToConversation(
                        entity,
                        loaded.nodes,
                        missingNodeParents = loaded.missingNodeParents,
                    )
                    messageFtsManager.indexConversation(conversation, incremental = false)
                    onProgress(index + 1, total)
                }
            }
            withContext(Dispatchers.IO) {
                // 重建提交后又发生过重置时，不能清除新一轮的重试标记。
                synchronized(recoveryLock) {
                    if (recoveryGeneration == generation) FtsRebuildPending.clearRecovery(filesManager.getFilesDir())
                }
            }
        }

    suspend fun deleteConversationOfAssistant(assistantId: Uuid) {
        getConversationsOfAssistant(assistantId).first().forEach { conversation ->
            deleteConversation(conversation)
        }
    }

    // ---- 压缩检查点读写（批次 9 拆出，见 [CompressionCheckpointStore]）----

    /** 加载会话的全部检查点（末行 = 最新边界 = active） */
    suspend fun getCompressionCheckpoints(conversationId: Uuid): List<CompressionSummary> =
        checkpointStore.getCompressionCheckpoints(conversationId)

    /**
     * 追加一条检查点（轨迹只追加）。返回落库后的 Summary（含自增 id）。
     * 调用方负责在合并旧摘要后调 [trimCompressionCheckpoints] 清理冗余行。
     */
    suspend fun addCompressionCheckpoint(summary: CompressionSummary): CompressionSummary =
        checkpointStore.addCompressionCheckpoint(summary)

    /** 只保留最新检查点，删除更早的行（新摘要已合并旧摘要时调用） */
    suspend fun trimCompressionCheckpoints(conversationId: Uuid) {
        checkpointStore.trimCompressionCheckpoints(conversationId)
    }

    /** 删除会话的全部检查点（取消压缩） */
    suspend fun deleteCompressionCheckpoints(conversationId: Uuid) {
        checkpointStore.deleteCompressionCheckpoints(conversationId)
    }

    /** 按主键删除单条检查点（「删线即还原」，NMoi D324–D327）。 */
    suspend fun deleteCompressionCheckpoint(summaryId: Long): Boolean =
        checkpointStore.deleteById(summaryId)

    /**
     * 用户编辑摘要正文（只改 content 单列）。
     *
     * @return false = 该检查点已不存在（被新压缩替换等），调用方据此提示
     */
    suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String): Boolean =
        checkpointStore.updateContent(summaryId, content)

    fun getPinnedConversations(): Flow<List<Conversation>> {
        return conversationDAO
            .getPinnedConversations()
            .map { flow ->
                flow.map { entity ->
                    conversationEntityToConversation(entity, emptyList())
                }
            }
    }

    /**
     * goal 连跑（批次 1）：单列写 `goal`。domain null（未设置）→ 列空串，与
     * [ConversationEntityMapper] 的整对象口径一致；内存态同步由 ChatService 的统一
     * 元数据入口负责（本方法只管库）。
     */
    suspend fun updateConversationGoal(conversation: Conversation) {
        database.withTransaction {
            val affected = conversationDAO.updateGoal(conversation.id.toString(), conversation.goal.orEmpty())
            if (affected == 0 && !conversation.goal.isNullOrBlank() &&
                database.lanConversationTombstoneDao().time(conversation.id.toString()) == null
            ) insertConversation(conversation)
        }
    }

    /**
     * 设置置顶状态（由调用方算好新值并负责同步内存态）。
     *
     * 为什么由调用方传值而不在此处「自行取反」：一次切换要同时更新**内存态与数据库**，
     * 两边必须用同一个新值。若这里取反、调用方再取反，两者读到的基线不同就会分叉
     * （内存说已置顶、DB 说未置顶，下一次整对象保存即把 DB 覆盖回去）。
     * 入口在 `ChatService.togglePinStatus`——它持有 session，能同时改内存。
     */
    suspend fun updateConversationPinStatus(conversationId: Uuid, isPinned: Boolean) {
        database.withTransaction {
            conversationDAO.updatePinStatus(conversationId.toString(), isPinned)

            // 档位变动时的位置值一致性（设计稿 §一.6 + ConversationOrdering.decideTierMove）：
            // 「保留原值」只覆盖「两边都已物化」；源无值/目标自动等组合各有规则，
            // 不处理就会出现**档内混用 null 与非 null**（局部顺序无法解释）。
            val assistantId = conversationDAO.getAssistantIdOf(conversationId.toString()) ?: return@withTransaction
            val action = decideTierMove(
                hasValue = conversationDAO.getSortOrder(conversationId.toString()) != null,
                destinationMaterialized = conversationDAO.isSortOrderMaterialized(assistantId, isPinned),
            )
            when (action) {
                TierMoveAction.NOTHING, TierMoveAction.KEEP_VALUE -> Unit

                // 目标档还是自动模式：先按现状物化，再让这条带着原值进来
                // （位次由该值决定，通常是新档的最前——正是置顶想要的观感）
                TierMoveAction.MATERIALIZE_THEN_KEEP -> materializeTier(assistantId, isPinned)

                // 源从未有过位置值（null 会沉到已排序项之后）⇒ 物化目标档并给它档位最前
                TierMoveAction.MATERIALIZE_AND_PLACE_TOP -> {
                    materializeTier(assistantId, isPinned)
                    conversationDAO.updateSortOrder(
                        conversationId.toString(),
                        ConversationOrdering.topSlot(conversationDAO.getSortOrders(assistantId, isPinned)),
                    )
                }
            }
        }
    }

    /** 按当前显示顺序把某档整档物化为 1000 步长序列（已有的值会被覆盖为规范序列）。 */
    private suspend fun materializeTier(assistantId: String, pinned: Boolean) {
        val ids = conversationDAO.getTierIds(assistantId, pinned)
        ConversationOrdering.materialize(ids.size).forEachIndexed { index, value ->
            conversationDAO.updateSortOrder(ids[index], value)
        }
    }

    /**
     * 单列更新会话归属的助手（并清空 folder_id，见 DAO 注释）。
     *
     * 由 `ChatService.moveConversationToAssistant` 经统一元数据原语调用——
     * 不整对象写回，故不会用旧快照覆盖活跃 session 的在途内容。
     */
    suspend fun updateConversationAssistant(conversationId: Uuid, assistantId: Uuid) {
        conversationDAO.updateAssistantId(conversationId.toString(), assistantId.toString())
    }

    /**
     * 单列更新会话的文件夹归属，folderId 为 null 表示移出文件夹（未归类）。
     */
    suspend fun updateConversationFolderId(conversationId: Uuid, folderId: Uuid?) {
        conversationDAO.updateFolderId(
            id = conversationId.toString(),
            folderId = folderId?.toString() ?: ""
        )
    }

    /**
     * 设置会话级「不使用记忆」（隐身对话；设计见 `docs/design/design-memory-discipline.md` §4.4）。
     *
     * 与 [updateConversationPinStatus] 同款：**调用方算好新值并同步内存态**，两边用同一个值。
     * 入口在 `ChatService.setConversationMemoryDisabled`——它持有 session，能同时改内存。
     */
    suspend fun updateConversationMemoryDisabled(conversationId: Uuid, disabled: Boolean) {
        conversationDAO.updateMemoryDisabled(conversationId.toString(), disabled)
    }

    /** 隐藏会话的单列回写（「移出隐藏 / 移入隐藏」；见 [ConversationDAO.setHidden]）。 */
    suspend fun updateConversationHidden(conversationId: Uuid, hidden: Boolean) {
        conversationDAO.setHidden(conversationId.toString(), hidden)
    }

    /**
     * 自动起名的**单列回写**（只写 `title`）。
     *
     * 为什么不走 [updateConversation]：起名是数秒的网络请求，返回时调用方手里的会话快照
     * 已经过期（期间还在流式接收）；整对象写回会把旧快照的 `messageNodes` 盖到活跃内存态上
     * ⇒ 标题回来的那一刻，在途正文当场消失。这个入口**每轮自动触发**，是默认路径。
     */
    suspend fun updateTitle(conversationId: Uuid, title: String) {
        conversationDAO.updateTitle(conversationId.toString(), title)
    }

    /**
     * 聊天建议的**单列回写**（只写 `suggestions`，JSON 编码与整对象保存共用同一格式）。
     *
     * 理由与 [updateTitle] 同款（网络请求 + 每轮自动触发 + 生成中回写）。
     */
    suspend fun updateChatSuggestions(conversationId: Uuid, suggestions: List<String>) {
        conversationDAO.updateChatSuggestions(
            conversationId.toString(),
            encodeSqliteJson(suggestions),
        )
    }

    /**
     * 会话级提示词注入绑定（mode / lorebook）的**单列回写**（两条 `*_ids` 列，同一条语句）。
     *
     * 理由与 [updateTitle] 同族：Web/API 的编辑入口当时手里只有「读到的整对象」，
     * 整对象写回会把正在流式生成的在途正文换成旧快照。只动这两列 ⇒ 与生成互不干扰。
     */
    suspend fun updateConversationInjections(
        conversationId: Uuid,
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
    ) {
        conversationDAO.updateConversationInjections(
            id = conversationId.toString(),
            modeInjectionIds = encodeConversationInjectionIds(modeInjectionIds),
            lorebookIds = encodeConversationInjectionIds(lorebookIds),
        )
    }

    /**
     * L1 锚点快照的**单会话**写入点（会话开始冻结；见 `ConversationDAO.updateFrozenAnchors`）。
     *
     * 只写 `frozen_anchors` 一列 —— 不走 [updateConversation]，否则会把调用方手里的
     * 旧快照（尤其是刚冻结之前的 `null`）一并写回其他列。
     */
    suspend fun updateConversationFrozenAnchors(conversationId: Uuid, frozen: String?) {
        conversationDAO.updateFrozenAnchors(conversationId.toString(), frozen)
    }

    /**
     * L1 锚点快照的**按助手批量**写入点（记忆页「固化为锚点」的手动刷新；见设计稿 §5）。
     *
     * 用户改的是助手的锚点集合，而记忆页没有「当前会话」上下文 ⇒ 该助手所有会话一起换档。
     */
    suspend fun updateFrozenAnchorsForAssistant(assistantId: Uuid, frozen: String?): Int =
        conversationDAO.updateFrozenAnchorsOfAssistant(assistantId.toString(), frozen)

    /** 对话系统提示词的单列回写（与 [updateConversationInjections] 同族）。返回受影响行数供未落库空会话兜底。 */
    suspend fun updateConversationCustomSystemPrompt(
        conversationId: Uuid,
        prompt: String?,
    ): Int = conversationDAO.updateCustomSystemPrompt(
        id = conversationId.toString(),
        prompt = prompt.orEmpty(),
    )

    suspend fun updateConversationFrozenFileAnchors(conversationId: Uuid, frozen: String) =
        conversationDAO.updateFrozenFileAnchors(conversationId.toString(), frozen)

    suspend fun updateFrozenFileAnchorsForAssistant(assistantId: Uuid, frozen: String): Int =
        conversationDAO.updateFrozenFileAnchorsOfAssistant(assistantId.toString(), frozen)

    /**
     * 会话级导出显示覆盖的**单列**写入点（`null` = 恢复跟随全局设置）。
     *
     * 只写 `export_display_config` 一列 —— 不走 [updateConversation]，理由同
     * [updateConversationFrozenAnchors]：列表轻投影不带该列，整对象保存会把覆盖写回 null。
     */
    suspend fun updateConversationExportDisplayConfig(
        conversationId: Uuid,
        config: ExportDisplayConfig?,
    ) {
        conversationDAO.updateExportDisplayConfig(
            id = conversationId.toString(),
            config = config?.let { encodeSqliteJson(it) },
        )
    }

    /**
     * **按消息覆盖导出显示**的整列写入点（`messageId → config`；空 map 存 null）。
     *
     * 多选设置/清除用整列替换，保证「一次操作要么全生效、要么全不生效」。
     * 理由同 [updateConversationExportDisplayConfig]：列表轻投影不带该列。
     */
    suspend fun updateConversationExportDisplayOverrides(
        conversationId: Uuid,
        overrides: Map<String, ExportDisplayConfig>,
    ) {
        conversationDAO.updateExportDisplayOverrides(
            id = conversationId.toString(),
            overrides = overrides.takeIf { it.isNotEmpty() }?.let { encodeSqliteJson(it) },
        )
    }

    /** 单聊会话级配置覆写的单列写入点（`null` = 全部恢复继承助手默认）。 */
    suspend fun updateConversationSessionOverrides(
        conversationId: Uuid,
        overrides: app.androidrik.rikkahub.data.model.SessionOverrides?,
    ) {
        conversationDAO.updateSessionOverrides(
            id = conversationId.toString(),
            overrides = overrides?.normalized()?.let { encodeSqliteJson(it) },
        )
    }

    /** 会话级权限三档的单列写入点。 */
    suspend fun updateConversationPermissionMode(
        conversationId: Uuid,
        mode: app.androidrik.rikkahub.data.model.SessionPermissionMode,
    ) {
        conversationDAO.updatePermissionMode(
            id = conversationId.toString(),
            mode = mode.storageValue,
        )
    }

    /** 加载会话的压缩检查点（末行 = active）；失败静默返回空（不阻塞会话打开） */
    private suspend fun loadCompressionSummaries(conversationId: String): List<CompressionSummary> =
        checkpointStore.loadCompressionSummaries(conversationId)
}

/**
 * 轻量级的会话查询结果，不包含 nodes 和 suggestions 字段
 */
data class LightConversationEntity(
    val id: String,
    val assistantId: String,
    val title: String,
    val isPinned: Boolean,
    val createAt: Long,
    val updateAt: Long,
    val folderId: String = "",
    /** 末尾消息的 createdAt（毫秒）；旧数据为 null，UI 回退 `updateAt`（见 ConversationEntity 注释） */
    val lastMessageAt: Long? = null,
    val upstreamConfig: String? = null,
    val preview: String? = null,
)

data class ConversationPageResult(
    val items: List<Conversation>,
    val nextOffset: Int?,
)
