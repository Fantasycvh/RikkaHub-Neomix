package app.androidrik.rikkahub.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity

/**
 * 增量保存 diff 的投影行（树形分支 P0：id 键 map diff 取代公共前缀 diff，
 * 见 design-conversation-tree-branching.md §五.2）。
 *
 * signature = select_index + messages（盖住「编辑后候选变但 id 不变」）；
 * id / node_index 独立成列——node_index 语义为**全局创建序**（append-only、不复用），
 * P0 兼作线性路径的排序键（创建序 == 路径序）。
 */
data class MessageNodeDiffRow(
    val id: String,
    @ColumnInfo("node_index") val nodeIndex: Int,
    val signature: String,
)

/**
 * 稀疏加载的轻量投影：不含 messages JSON，只带建路径所需的元数据与字节量。
 * 见 `docs/design/in-progress/design-conversation-lazy-load.md` §三.1。
 */
data class MessageNodeSummaryRow(
    val id: String,
    @ColumnInfo("parent_id") val parentId: String?,
    @ColumnInfo("node_index") val nodeIndex: Int,
    @ColumnInfo("select_index") val selectIndex: Int,
    @ColumnInfo("message_bytes") val messageBytes: Long,
    /** 选中候选的消息 id（DB v72）；摘要化指纹 v3 靠它覆盖「原地替换候选、index 不变」。 */
    @ColumnInfo("selected_message_id") val selectedMessageId: String? = null,
)

/**
 * 树面板用的轻量投影：拓扑 + 选中消息的角色/首段文本 + 候选数。
 * 用 JSON1 在 SQL 侧抽取，避免为画树解码整份 messages（稀疏会话不再全量载入）。
 */
data class MessageNodeTreeRow(
    val id: String,
    @ColumnInfo("parent_id") val parentId: String?,
    @ColumnInfo("node_index") val nodeIndex: Int,
    @ColumnInfo("candidate_count") val candidateCount: Int,
    val role: String?,
    val preview: String,
)

/**
 * 文件→会话扫描的投影行（design-file-conversation-link.md Phase A）：
 * 不含 id/node_index 等元数据，只要 JSON 全文供 FileConversationScanner 正则提取。
 */
data class MessageNodeRefRow(
    @ColumnInfo("conversation_id") val conversationId: String,
    val messages: String,
)@Dao
interface MessageNodeDAO {
    /** 节点总数（统计页「总消息数」）。只数行，不碰 messages JSON。 */
    @Query("SELECT COUNT(*) FROM message_node")
    suspend fun countAll(): Int

    @Query("SELECT * FROM message_node WHERE conversation_id = :conversationId ORDER BY node_index ASC")
    suspend fun getNodesOfConversation(conversationId: String): List<MessageNodeEntity>

    @Query(
        "SELECT * FROM message_node WHERE conversation_id = :conversationId " +
            "ORDER BY node_index ASC LIMIT :limit OFFSET :offset"
    )
    suspend fun getNodesOfConversationPaged(
        conversationId: String,
        limit: Int,
        offset: Int
    ): List<MessageNodeEntity>

    /** 稀疏加载：全量摘要（不含 messages），用于建路径与窗口预算。 */
    @Query(
        "SELECT id, parent_id, node_index, select_index, selected_message_id, " +
            "LENGTH(messages) AS message_bytes " +
            "FROM message_node WHERE conversation_id = :conversationId ORDER BY node_index ASC"
    )
    suspend fun getNodeSummaries(conversationId: String): List<MessageNodeSummaryRow>

    /**
     * 稀疏加载（树面板）：不取 messages 全文，只用 JSON1 抽取选中消息的角色与首段文本。
     * `select_index` 越界时 `json_extract` 返回 NULL，`json_array_length` 仍给候选数。
     */
    @Query(
        "SELECT id, parent_id, node_index, " +
            "json_array_length(CASE WHEN json_valid(messages) THEN messages ELSE '[]' END) AS candidate_count, " +
            "json_extract(messages, '\$[' || select_index || '].role') AS role, " +
            "COALESCE(json_extract(messages, '\$[' || select_index || '].parts[0].text'), '') AS preview " +
            "FROM message_node WHERE conversation_id = :conversationId ORDER BY node_index ASC"
    )
    suspend fun getNodeTreeRows(conversationId: String): List<MessageNodeTreeRow>

    /** 稀疏加载：按 id 批量取正文。调用方负责把 id 分批到 SQLite 变量上限以内。 */
    @Query("SELECT * FROM message_node WHERE id IN (:nodeIds)")
    suspend fun getNodesByIds(nodeIds: List<String>): List<MessageNodeEntity>

    /** 稀疏加载：向上翻页（创建序小于 beforeIndex 的最近一页）。 */
    @Query(
        "SELECT * FROM message_node WHERE conversation_id = :conversationId AND node_index < :beforeIndex " +
            "ORDER BY node_index DESC LIMIT :limit"
    )
    suspend fun getNodesBefore(
        conversationId: String,
        beforeIndex: Int,
        limit: Int,
    ): List<MessageNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(nodes: List<MessageNodeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(node: MessageNodeEntity)

    @Update
    suspend fun update(node: MessageNodeEntity)

    @Query("DELETE FROM message_node WHERE conversation_id = :conversationId")
    suspend fun deleteByConversation(conversationId: String)

    @Query("DELETE FROM message_node WHERE id = :nodeId")
    suspend fun deleteById(nodeId: String)

    /**
     * 增量保存 diff 用：该会话全部节点的 id + 创建序 + 内容签名。
     * 不排序（map diff 与顺序无关）；签名不含 id（id 已是独立列）。
     */
    @Query(
        "SELECT id, node_index, select_index || CHAR(1) || messages AS signature FROM message_node " +
            "WHERE conversation_id = :conversationId"
    )
    suspend fun getNodeDiffRows(conversationId: String): List<MessageNodeDiffRow>

    /** 删除内存态已不存在的节点（id 键，替代旧的 deleteFromIndex 尾部删除）。 */
    @Query("DELETE FROM message_node WHERE conversation_id = :conversationId AND id IN (:nodeIds)")
    suspend fun deleteByIds(conversationId: String, nodeIds: List<String>)

    /** 单节点的创建序（流式检查点 upsert 时保持原值用）。 */
    @Query("SELECT node_index FROM message_node WHERE id = :nodeId")
    suspend fun getNodeIndexOf(nodeId: String): Int?

    /** 该会话当前最大创建序（新节点分配 max+1，永不复用旧下标）。 */
    @Query("SELECT COALESCE(MAX(node_index), -1) FROM message_node WHERE conversation_id = :conversationId")
    suspend fun getMaxNodeIndex(conversationId: String): Int

    // 队列附件清理：判断某 file:// URL 是否仍被任何消息 JSON 引用（保守保留所有分支出现的 URL）。
    @Query("SELECT EXISTS(SELECT 1 FROM message_node WHERE instr(messages, :encodedFileUrl) > 0)")
    suspend fun hasFileReference(encodedFileUrl: String): Boolean

    /** 文件→会话全量扫描（FileConversationScanner）：单条 SELECT 原子读，后台 IO 专用。 */
    @Query("SELECT conversation_id, messages FROM message_node")
    suspend fun getAllRefRows(): List<MessageNodeRefRow>

    /**
     * 历史 TikZ 离线固化的 SQL 粗筛：只取可能含 TikZ 的会话 id（键集分页，避免修改后结果集收缩导致跳页）。
     * 粗筛是超集，精确判定由 `TikzBlockLocator` 完成；`begin{` 不带反斜杠以兼容 JSON 双反斜杠转义。
     */
    @Query("SELECT COUNT(*) FROM (SELECT 1 FROM message_node WHERE $TIKZ_CANDIDATE_WHERE GROUP BY conversation_id)")
    suspend fun countTikzCandidateConversations(): Int

    @Query(
        "SELECT conversation_id FROM message_node WHERE conversation_id > :afterId AND ($TIKZ_CANDIDATE_PREDICATE) " +
            "GROUP BY conversation_id ORDER BY conversation_id ASC LIMIT :limit",
    )
    suspend fun findTikzCandidateConversationIds(afterId: String, limit: Int): List<String>

    companion object {
        const val TIKZ_CANDIDATE_PREDICATE: String =
            "instr(messages, 'tikz') > 0 OR instr(messages, 'pgfplots') > 0 OR " +
                "instr(messages, 'chemfig') > 0 OR instr(messages, 'forest') > 0 OR " +
                "instr(messages, 'begin{') > 0 OR instr(messages, 'xymatrix') > 0 OR " +
                "instr(messages, 'smartdiagram') > 0"
        const val TIKZ_CANDIDATE_WHERE: String = "($TIKZ_CANDIDATE_PREDICATE)"
    }

}