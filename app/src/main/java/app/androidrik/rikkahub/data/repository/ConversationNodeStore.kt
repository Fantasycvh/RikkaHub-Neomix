package app.androidrik.rikkahub.data.repository

import android.database.sqlite.SQLiteBlobTooBigException
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.dao.FavoriteDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDiffRow
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.ai.prompts.filterOutCheckpointMessages
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.NodeSummary
import app.androidrik.rikkahub.data.model.NodeTreeInfo
import app.androidrik.rikkahub.data.model.healMissingParents
import app.androidrik.rikkahub.data.model.repairCorruptedCandidates
import app.androidrik.rikkahub.data.model.selectedMessageIdOrNull
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.encodeSqliteJson
import app.androidrik.rikkahub.utils.decodeSqliteJson
import kotlin.uuid.Uuid

/**
 * 列表加载耗时埋点（诊断会话打开加载耗时，供判断是否需要窗口化）。
 * 埋点日志沿用原 TAG「ConversationRepository」——诊断脚本与台账按此 grep，改值会断线。
 */
private const val TAG = "ConversationRepository"

/** 签名分隔符（控制字符 U+0001，JSON 与 UUID 中不会出现，避免拼接歧义） */
private const val SEP = "\u0001"

/**
 * Legacy repair needs structural evidence, not just a text prefix (ordinary messages can quote it).
 * Nodes containing upstream checkpoints are authoritative, including their unselected alternatives.
 */
internal fun List<MessageNode>.repairLegacyCheckpointCandidates(): List<MessageNode> {
    val nodeCounts = flatMap { node -> node.messages.map { it.id }.distinct() }
        .groupingBy { it }.eachCount()
    val cleaned = map { node ->
        if (node.messages.any { it.isContextCheckpoint } ||
            node.messages.none { (nodeCounts[it.id] ?: 0) > 1 }
        ) return@map node
        val messages = node.messages.filterOutCheckpointMessages()
        // Never turn a node into an empty shell on the strength of a heuristic.
        if (messages.isEmpty() || messages.size == node.messages.size) return@map node
        val selectedId = node.messages.getOrNull(node.selectIndex)?.id
        node.copy(
            messages = messages,
            selectIndex = messages.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: messages.lastIndex,
        )
    }
    val repaired = cleaned.repairCorruptedCandidates()
    return cleaned.mapIndexed { index, node ->
        if (node.messages.any { it.isContextCheckpoint }) node else repaired[index]
    }
}

internal interface NodeStoreTransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

/**
 * 全量加载结果：可解码节点 + 被跳过坏行的拓扑（nodeId → parentId），供路径遍历跨过缺失正文。
 */
internal data class LoadedMessageNodes(
    val nodes: List<MessageNode>,
    val missingNodeParents: Map<Uuid, Uuid?> = emptyMap(),
)

/**
 * 消息节点的分页加载与增量保存（批次 9 从 [ConversationRepository] 拆出）。
 *
 * 加载侧带**页隔离恢复**：读失败先收窄到单行隔离坏行，最坏只丢一行（旧实现整页跳过会
 * 经增量保存放大成不可逆丢数据，见 [loadMessageNodes] 内注释）。
 * 保存侧按 **id 键 signature map diff**（树形分支 P0），常规场景只写 1 行（见 [saveMessageNodes] 内注释）。
 */
internal class ConversationNodeStore(
    private val messageNodeDAO: MessageNodeDAO,
    private val favoriteDAO: FavoriteDAO,
    private val transactionRunner: NodeStoreTransactionRunner,
) {
    constructor(
        messageNodeDAO: MessageNodeDAO,
        favoriteDAO: FavoriteDAO,
        database: AppDatabase,
    ) : this(
        messageNodeDAO = messageNodeDAO,
        favoriteDAO = favoriteDAO,
        transactionRunner = object : NodeStoreTransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction(block)
        },
    )

    internal suspend fun loadMessageNodes(conversationId: String): List<MessageNode> =
        loadMessageNodesWithTopology(conversationId).nodes

    internal suspend fun loadMessageNodesWithTopology(conversationId: String): LoadedMessageNodes {
        val startNs = System.nanoTime()
        val favoriteNodeIds = favoriteDAO
            .getFavoriteNodeIdsOfConversation(conversationId)
            .mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
            .toSet()

        return transactionRunner.run {
            val nodes = mutableListOf<MessageNode>()
            val missingNodeParents = LinkedHashMap<Uuid, Uuid?>()
            var previousRowId: Uuid? = null
            var hasCursorSkippedRow = false
            var offset = 0
            var pageSize = 64
            // 读失败（单节点 messages 超出 cursor 窗口等）：先收窄到单行把坏行隔离出来，
            // 单行仍失败才跳过该行。旧实现整页跳过，内存序列缺一整页，而增量保存按
            // 「内存 ≡ 全量」求公共前缀删除重插 ⇒ 该位置起的库中行（含未读出的好节点）
            // 全被删掉，不可逆丢数据。收窄后最坏只丢一行（该行本就无法渲染）。
            fun onUnreadablePage(e: Exception) {
                e.printStackTrace()
                if (pageSize > 1) {
                    pageSize = 1
                } else {
                    Log.w(TAG, "loadMessageNodes: skip unreadable node row at offset=$offset (conv=$conversationId)")
                    hasCursorSkippedRow = true
                    offset += 1
                }
            }
            while (true) {
                val page = try {
                    messageNodeDAO.getNodesOfConversationPaged(conversationId, pageSize, offset)
                } catch (e: CancellationException) {
                    // ⚠️ 必须排在 IllegalStateException **之前**：CancellationException 是它的子类，
                    // 顺序反了就会被下面那个 catch 吞掉，于是协程取消后继续往下读，
                    // **在本事务里无限循环**（事务永不释放、消息加载永不返回）。
                    // 吸收上游 923ad3d91（Fixes #2151），此处保持同样语义。
                    throw e
                } catch (e: IllegalStateException) {
                    onUnreadablePage(e)
                    continue
                } catch (e: SQLiteBlobTooBigException) {
                    onUnreadablePage(e)
                    continue
                }
                if (page.isEmpty()) break
                // 单行 JSON 解码 / UUID 解析失败（#2418）：只隔离当前坏行，不拖垮整页好节点，
                // 同时保留其 (id → parentId) 拓扑，避免路径遍历在坏行处断链回退全量而混入旁支。
                page.forEach { entity ->
                    val decoded = entity.toMessageNodeOrNull(favoriteNodeIds, conversationId)
                    if (decoded != null) {
                        nodes.add(decoded)
                        previousRowId = decoded.id
                    } else {
                        val badId = runCatching { Uuid.parse(entity.id) }.getOrNull()
                        if (badId != null) {
                            val badParent = entity.parentId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                                ?: previousRowId
                            missingNodeParents[badId] = badParent
                            previousRowId = badId
                        }
                    }
                }
                offset += page.size
                if (pageSize == 1) {
                    // 单行模式读到成功页，恢复批量（坏行会在下一次批量读取中再次被收窄隔离）
                    pageSize = 64
                }
            }
            // 游标跳过超大行时未拿到该行实体：回查不读 messages 列的摘要表补齐缺失行拓扑
            if (hasCursorSkippedRow) {
                val loadedIds = nodes.mapTo(HashSet()) { it.id }
                loadNodeSummaries(conversationId).forEach { summary ->
                    if (summary.id !in loadedIds) {
                        missingNodeParents.putIfAbsent(summary.id, summary.parentId)
                    }
                }
            }
            // 自愈早期压缩 bug 造成的跨节点候选副本（详见 repairCorruptedCandidates）；
            // healMissingParents：给 P0 惰性回填未触达的 null 父行按创建序补前驱
            // （P1 起 parentId 权威，显式父一律保留不覆写——树形分支不能被掰回线性）
            LoadedMessageNodes(
                nodes = nodes.repairLegacyCheckpointCandidates().healMissingParents(),
                missingNodeParents = missingNodeParents,
            )
        }.also { loaded ->
            // 耗时埋点：打开会话、列表加载都经过这里。
            // 触发窗口化的阈值（2026-09-20 实测修正，design-auto-compaction 附录 A §5.2）：
            // 驱动因素是**字节量而非节点数**——1024 节点/334KB 只要 232ms，而节点更少（912）
            // 但 16MB 的要 1706ms。故判据 = 单会话 >1MB 字节量、或此日志 >300ms。
            // 字节量可直接查：SELECT SUM(LENGTH(messages)) FROM message_node GROUP BY conversation_id
            val ms = (System.nanoTime() - startNs) / 1_000_000
            Log.i(TAG, "loadMessageNodes: ${loaded.nodes.size} nodes in ${ms}ms (conv=$conversationId)")
        }
    }

    /**
     * 稀疏加载阶段 2：只读摘要（不含 messages），用于建路径与窗口预算。
     * 本方法尚不改变 [loadMessageNodes] 的现有行为，接线在阶段 3 完成。
     */
    internal suspend fun loadNodeSummaries(conversationId: String): List<NodeSummary> {
        // parent_id 为 null 的存量行按创建序补前驱（与 healMissingParents 同语义）：
        // 否则「边界子树」只剩边界自己，物理清理会把边界之后的正文全删掉。
        var previousId: Uuid? = null
        return messageNodeDAO.getNodeSummaries(conversationId)
            .sortedBy { it.nodeIndex }
            .mapNotNull { row ->
                val id = runCatching { Uuid.parse(row.id) }.getOrNull() ?: return@mapNotNull null
                val parentId = row.parentId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: previousId
                previousId = id
                NodeSummary(
                    id = id,
                    parentId = parentId,
                    nodeIndex = row.nodeIndex,
                    selectIndex = row.selectIndex,
                    selectedMessageId = row.selectedMessageId,
                    messageBytes = row.messageBytes,
                )
            }
    }

    /** 稀疏加载（树面板）：轻量树信息，parent_id 缺失行同样按创建序回填。 */
    internal suspend fun loadNodeTreeInfo(conversationId: String): List<NodeTreeInfo> {
        var previousId: Uuid? = null
        return messageNodeDAO.getNodeTreeRows(conversationId)
            .sortedBy { it.nodeIndex }
            .mapNotNull { row ->
                val id = runCatching { Uuid.parse(row.id) }.getOrNull() ?: return@mapNotNull null
                val parentId = row.parentId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: previousId
                previousId = id
                NodeTreeInfo(
                    id = id,
                    parentId = parentId,
                    // JSON 里的 role 是 @SerialName 小写（user/assistant/…），统一成枚举名给 UI 比对
                    role = MessageRole.fromValueOrNull(row.role)?.name,
                    preview = row.preview,
                    candidateCount = row.candidateCount,
                )
            }
    }

    /** 稀疏加载阶段 2：按 id 批量取正文，返回 id→节点（便于调用方按路径序重组）。 */
    internal suspend fun loadNodeBodies(
        conversationId: String,
        nodeIds: List<Uuid>,
    ): Map<Uuid, MessageNode> {
        if (nodeIds.isEmpty()) return emptyMap()
        val favoriteNodeIds = favoriteDAO
            .getFavoriteNodeIdsOfConversation(conversationId)
            .mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
            .toSet()
        return transactionRunner.run {
            val result = LinkedHashMap<Uuid, MessageNode>(nodeIds.size)
            nodeIds
                .map { it.toString() }
                .chunked(SQLITE_VARIABLE_LIMIT)
                .forEach { chunk ->
                    val entities = loadNodesByIdsWithIsolation(conversationId, chunk)
                    entities.forEach { entity ->
                        entity.toMessageNodeOrNull(favoriteNodeIds, conversationId)?.let { node ->
                            result[node.id] = node
                        }
                    }
                }
            result
        }
    }

    private suspend fun loadNodesByIdsWithIsolation(
        conversationId: String,
        ids: List<String>,
    ): List<MessageNodeEntity> = try {
        messageNodeDAO.getNodesByIds(ids)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        if (ids.size <= 1) {
            Log.w(TAG, "loadNodeBodies: skip unreadable node row id=${ids.firstOrNull()} (conv=$conversationId)", e)
            emptyList()
        } else {
            ids.flatMap { singleId -> loadNodesByIdsWithIsolation(conversationId, listOf(singleId)) }
        }
    } catch (e: SQLiteBlobTooBigException) {
        if (ids.size <= 1) {
            Log.w(TAG, "loadNodeBodies: skip oversized node row id=${ids.firstOrNull()} (conv=$conversationId)", e)
            emptyList()
        } else {
            ids.flatMap { singleId -> loadNodesByIdsWithIsolation(conversationId, listOf(singleId)) }
        }
    }

    /** 稀疏加载阶段 2：向上翻页（返回创建序升序）。 */
    internal suspend fun loadNodesBefore(
        conversationId: String,
        beforeIndex: Int,
        limit: Int,
    ): List<MessageNode> {
        if (limit <= 0) return emptyList()
        val favoriteNodeIds = favoriteDAO
            .getFavoriteNodeIdsOfConversation(conversationId)
            .mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
            .toSet()
        return messageNodeDAO
            .getNodesBefore(conversationId, beforeIndex, limit)
            .mapNotNull { it.toMessageNodeOrNull(favoriteNodeIds, conversationId) }
            .asReversed()
    }

    /**
     * 增量保存消息节点（树形分支 P0：**id 键 signature map diff**，取代公共前缀 diff；
     * 设计稿 design-conversation-tree-branching.md §五.2）。
     *
     * **为何换**：前缀 diff 假定「内存列表 ≡ 库中全量线性序」，树形分支（P1）下不再成立。
     * id 键 diff 只依赖节点身份：变更 upsert、新增分配新创建序——与列表顺序解耦。
     *
     * **阶段 3（稀疏加载前置）**：删除不再由「库 − 内存」推导，必须由调用方显式传入
     * [deletedNodeIds]。原因是内存列表将只含已加载窗口，未加载前缀不能被当成删除。
     * 未声明删除时，库中其余行原样保留；与 `nodes` 冲突的删除 id 会被忽略以防误删。
     *
     * `node_index` 语义 = **全局创建序**（append-only、永不复用）：存活行保持原值，
     * 新行取 max+1。加载按它排序（列表序 = 创建序 ≠ 路径序，路径由 activeLeafNodeId 决定）。
     * `parent_id` **P1 起权威**，随变更行原样写入；内存侧由 [healMissingParents] 兜底补 null
     * （P0 惰性回填未触达的存量行）。
     *
     * 常见场景（尾部追加/修改最后一条）仍只写 1 行；签名计算量与前缀版同量级。
     */
    internal suspend fun saveMessageNodes(
        conversationId: String,
        nodes: List<MessageNode>,
        deletedNodeIds: Collection<Uuid> = emptyList(),
    ): Unit = transactionRunner.run {
        val existing = messageNodeDAO.getNodeDiffRows(conversationId)
        val existingById = existing.associateBy { it.id }
        val chain = nodes.healMissingParents()
        val incomingIds = chain.mapTo(HashSet()) { it.id.toString() }
        val removedIds = deletedNodeIds
            .map { it.toString() }
            .distinct()
            .filter { it !in incomingIds }
        removedIds.chunked(SQLITE_VARIABLE_LIMIT).forEach { ids ->
            messageNodeDAO.deleteByIds(conversationId, ids)
        }
        // 分批序列化并写入、同一事务（吸收上游 7b028a40c，并适配本仓 id 键增量 diff）：
        // 不积累全量 toWrite Entity，每 32 条序列化后即落库释放。
        var nextIndex = (existing.maxOfOrNull { it.nodeIndex } ?: -1) + 1
        chain.chunked(SAVE_NODES_BATCH_SIZE).forEach { batch ->
            val (entities, next) = computeNodeBatch(conversationId, existingById, batch, nextIndex)
            nextIndex = next
            if (entities.isNotEmpty()) {
                messageNodeDAO.insertAll(entities)
            }
        }
    }
}

/** [computeNodeDiff] 的结果：待 upsert 的行 + 待删除的节点 id。 */
internal data class NodeDiffPlan(
    val toWrite: List<MessageNodeEntity>,
    val removedIds: List<String>,
)

/**
 * id 键 diff 的纯计算（JVM 单测钉住；[ConversationNodeStore.saveMessageNodes] 只做 IO）。
 *
 * 签名 = select_index + messages JSON（盖住「编辑后候选变但 id 不变」）。
 * **不比 parent_id**：它由内存树原样落库，签名不变就不重写（避免无谓行写放大）；
 * 语义变更（换父/建分支）必然伴随消息或新增节点变化，不会漏写。
 * **removedIds 语义**：只来自调用方显式传入的 `deletedNodeIds`（阶段 3 起）。
 * `chain` 可以只是已加载窗口；未出现在 `chain` 的库中行不会被删除。与 `chain` 冲突的
 * 删除 id 会被忽略，防止一次误传把刚写入的节点删掉。
 */
internal fun computeNodeDiff(
    conversationId: String,
    existing: List<MessageNodeDiffRow>,
    chain: List<MessageNode>,
    deletedNodeIds: Collection<Uuid> = emptyList(),
): NodeDiffPlan {
    val existingById = existing.associateBy { it.id }
    val incomingIds = chain.mapTo(HashSet()) { it.id.toString() }
    val removedIds = deletedNodeIds
        .map { it.toString() }
        .distinct()
        .filter { it !in incomingIds }
    val startNextIndex = (existing.maxOfOrNull { it.nodeIndex } ?: -1) + 1
    val (toWrite, _) = computeNodeBatch(conversationId, existingById, chain, startNextIndex)
    return NodeDiffPlan(toWrite = toWrite, removedIds = removedIds)
}

/** 计算一批节点的 diff 行并推进 `nextIndex`（与 [computeNodeDiff] 共享同一规则，供分批写入流式调用）。 */
private fun computeNodeBatch(
    conversationId: String,
    existingById: Map<String, MessageNodeDiffRow>,
    batch: List<MessageNode>,
    startNextIndex: Int,
): Pair<List<MessageNodeEntity>, Int> {
    var nextIndex = startNextIndex
    val toWrite = ArrayList<MessageNodeEntity>(batch.size)
    batch.forEach { node ->
        val id = node.id.toString()
        val messagesJson = encodeSqliteJson(node.messages)
        val signature = node.selectIndex.toString() + SEP + messagesJson
        val prev = existingById[id]
        if (prev != null && prev.signature == signature) return@forEach
        toWrite += MessageNodeEntity(
            id = id,
            conversationId = conversationId,
            nodeIndex = prev?.nodeIndex ?: nextIndex++,
            messages = messagesJson,
            selectIndex = node.selectIndex,
            parentId = node.parentId?.toString(),
            selectedMessageId = node.selectedMessageIdOrNull,
        )
    }
    return toWrite to nextIndex
}

/** 单次序列化并写入的节点批大小（上游 7b028a40c）。 */
private const val SAVE_NODES_BATCH_SIZE = 32

/** SQLite `IN (...)` 的保守分批上限（老版本变量上限 999）。 */
private const val SQLITE_VARIABLE_LIMIT = 500

internal fun MessageNodeEntity.toMessageNodeOrNull(
    favoriteNodeIds: Set<Uuid>,
    conversationId: String = this.conversationId,
): MessageNode? = try {
    toMessageNode(favoriteNodeIds)
} catch (e: SerializationException) {
    Log.w(TAG, "skip corrupted node row id=$id index=$nodeIndex (conv=$conversationId): ${e.message}", e)
    null
} catch (e: IllegalArgumentException) {
    Log.w(TAG, "skip invalid node row id=$id index=$nodeIndex (conv=$conversationId): ${e.message}", e)
    null
}

private fun MessageNodeEntity.toMessageNode(favoriteNodeIds: Set<Uuid>): MessageNode {
    val nodeId = Uuid.parse(id)
    return MessageNode(
        id = nodeId,
        parentId = parentId?.let { runCatching { Uuid.parse(it) }.getOrNull() },
        messages = decodeMessagesOrThrow(),
        selectIndex = selectIndex,
        isFavorite = favoriteNodeIds.contains(nodeId),
    )
}

/**
 * 旧版本可能把落单代理字符写进 messages：SQLite 在 UTF-16→UTF-8 时会把它和紧邻的 `"` 或 `\`
 * 合并，JSON 结构因此损坏（整个会话打不开）。解析失败时先尝试还原被吞掉的结构字符，
 * 仍失败则抛给调用方，由 [MessageNodeEntity.toMessageNode] 的上游 try/catch 跳过该行。
 */
internal fun MessageNodeEntity.decodeMessagesOrThrow(): List<UIMessage> =
    messages.decodeSqliteJson { JsonInstant.decodeFromString<List<UIMessage>>(it) }
