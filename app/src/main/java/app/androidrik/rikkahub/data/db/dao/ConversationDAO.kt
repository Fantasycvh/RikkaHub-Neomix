package app.androidrik.rikkahub.data.db.dao

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import app.androidrik.rikkahub.data.db.entity.ConversationEntity
import app.androidrik.rikkahub.data.repository.LightConversationEntity

/**
 * 会话列表的**唯一**排序子句（自定义顺序设计稿 §三.4）。
 *
 * 为什么必须是常量而不是各查询各写一遍：这里曾有 **11 处**硬编码
 * `ORDER BY $CONVERSATION_ORDER_BY`——同类「约束散落多处」正是 2026-10-04
 * 备份打包前缀事故的成因。用 `const val` 拼接进 `@Query`（编译期常量折叠，Room 认）
 * 后，改顺序只需改这一处；配 `ConversationOrderingGuardTest` 钉住"没有旁路"。
 *
 * 语义：①置顶档在前 ②**已排序的在前**（`(sort_order IS NULL) ASC`：0 = 有值 → 先）
 * ③档内按位置值升序（值小者靠上，新会话分配 `min - 1000` 即"顶部最前"）
 * ④同值/未排序时退回 `update_at DESC`（并发同值的降级行为，见设计稿 §三.1）
 * ⑤`id ASC` 兜底保证**确定性**——分页 LIMIT/OFFSET 下顺序不稳会导致跨页重复/漏项。
 */
const val CONVERSATION_ORDER_BY =
    "is_pinned DESC, (sort_order IS NULL) ASC, sort_order ASC, update_at DESC, id ASC"

/**
 * **按时间**的排序子句：置顶档在前、档内按 `update_at DESC`，**完全忽略 `sort_order`**。
 *
 * 为什么需要第二条子句（用户 2026-10-04 拍板）：自定义顺序只定义「列表长什么样」，
 * 有两处**按时间才有意义**、必须不受它影响：
 * - **AI「最近对话」工具**（`getRecentConversationsOfAssistant`）——设计稿 §一.8：模型问"最近聊了什么"，
 *   答案必须是最近的，而不是用户摆过的位置；
 * - **搜索结果**（`searchConversations*`）——搜索是"按相关性/时间找东西"，跟随自定义顺序会让
 *   同一关键词的结果顺序随拖拽变化，反而更难找。
 *
 * 语义与改造前**逐字一致**（`is_pinned DESC, update_at DESC`），只多一个 `id ASC` 兜底
 * 保证分页 LIMIT/OFFSET 的确定性（与 [CONVERSATION_ORDER_BY] 同理）。
 */
const val CONVERSATION_ORDER_BY_TIME = "is_pinned DESC, update_at DESC, id ASC"

/** 「档内 id → 位置值」投影（自定义顺序的拖拽提交用，见 ConversationOrdering）。 */
data class TierOrderRow(
    val id: String,
    val sortOrder: Long,
)

/** 文件关联展示的轻投影（design-file-conversation-link.md Phase A）：标题+时间，不载节点。 */
data class ConversationTitleRow(
    val id: String,
    val title: String,
    val updateAt: Long,
)

@Dao
interface ConversationDAO {
    @Query("""
        SELECT id, assistant_id as assistantId, title, is_pinned as isPinned,
            create_at as createAt, update_at as updateAt, folder_id as folderId,
            last_message_at as lastMessageAt, upstream_config as upstreamConfig, preview
        FROM conversationentity
        WHERE conversation_kind = 'group' AND hidden = 0 AND title LIKE '%' || :query || '%'
          AND (:memberId IS NULL OR EXISTS (
              SELECT 1 FROM json_each(upstream_config, '$.groupChat.members') member
              WHERE json_extract(member.value, '$.assistantId') = :memberId
          ))
        ORDER BY $CONVERSATION_ORDER_BY_TIME
    """)
    fun getGroupConversationsPaging(query: String, memberId: String?): PagingSource<Int, LightConversationEntity>

    @Query("""
        SELECT id, assistant_id as assistantId, title, is_pinned as isPinned,
            create_at as createAt, update_at as updateAt, folder_id as folderId,
            last_message_at as lastMessageAt,
            CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig,
            preview
        FROM conversationentity
        WHERE hidden = 0 AND (:kind IS NULL OR conversation_kind = :kind)
        ORDER BY $CONVERSATION_ORDER_BY_TIME
    """)
    fun getAllLightConversationsPaging(kind: String? = null): PagingSource<Int, LightConversationEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM conversationentity WHERE conversation_kind = 'group' AND hidden = 0)")
    fun observeHasGroupConversations(): Flow<Boolean>

    @Query("SELECT * FROM conversationentity WHERE conversation_kind = 'group' AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY_TIME")
    fun observeGroups(): Flow<List<ConversationEntity>>

    @Query("UPDATE ConversationEntity SET workspace_cwd = :cwd WHERE id = :id")
    suspend fun updateWorkspaceCwd(id: String, cwd: String)

    @Query("UPDATE ConversationEntity SET upstream_config = :config, conversation_kind = :kind WHERE id = :id")
    suspend fun updateUpstreamConfig(id: String, config: String?, kind: String)

    @Query("SELECT * FROM conversationentity WHERE hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversationentity WHERE hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getAllPaging(): PagingSource<Int, ConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getConversationsOfAssistant(assistantId: String): Flow<List<ConversationEntity>>

    /** 只取标题：分叉会话时的序号避让不需要把整份会话（含节点 JSON）读出来。 */
    @Query("SELECT title FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0")
    suspend fun getTitlesOfAssistant(assistantId: String): List<String>

    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getConversationsOfAssistantPaging(assistantId: String): PagingSource<Int, LightConversationEntity>

    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 AND folder_id = '' ORDER BY $CONVERSATION_ORDER_BY")
    fun getUnfiledConversationsOfAssistantPaging(assistantId: String): PagingSource<Int, LightConversationEntity>

    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE folder_id = :folderId AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getConversationsOfFolderPaging(folderId: String): PagingSource<Int, LightConversationEntity>

    // 定位入口只依赖可见会话的元数据，避免读取消息正文。
    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE id = :id AND hidden = 0")
    fun observeLightConversation(id: String): Flow<LightConversationEntity?>

    @Query("SELECT * FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY_TIME LIMIT :limit")
    suspend fun getRecentConversationsOfAssistant(assistantId: String, limit: Int): List<ConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE hidden = 0 AND title LIKE '%' || :searchText || '%' ORDER BY $CONVERSATION_ORDER_BY_TIME")
    fun searchConversations(searchText: String): Flow<List<ConversationEntity>>

    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE hidden = 0 AND title LIKE '%' || :searchText || '%' ORDER BY $CONVERSATION_ORDER_BY_TIME")
    fun searchConversationsPaging(searchText: String): PagingSource<Int, LightConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 AND title LIKE '%' || :searchText || '%' ORDER BY $CONVERSATION_ORDER_BY_TIME")
    fun searchConversationsOfAssistant(assistantId: String, searchText: String): Flow<List<ConversationEntity>>

    @Query("SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, CASE WHEN conversation_kind = 'group' THEN upstream_config ELSE NULL END as upstreamConfig, preview FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 AND title LIKE '%' || :searchText || '%' ORDER BY $CONVERSATION_ORDER_BY_TIME")
    fun searchConversationsOfAssistantPaging(assistantId: String, searchText: String): PagingSource<Int, LightConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    fun getConversationFlowById(id: String): Flow<ConversationEntity?>

    @Query("SELECT id FROM conversationentity")
    suspend fun getAllIds(): List<String>

    /** 文件关联展示：按 id 批量取标题轻投影（不 hidden 过滤——被引用即归属）。 */
    @Query("SELECT id, title, update_at as updateAt FROM conversationentity WHERE id IN (:ids)")
    suspend fun getTitleRowsByIds(ids: List<String>): List<ConversationTitleRow>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM conversationentity WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    @Insert
    suspend fun insert(conversation: ConversationEntity)

    /**
     * 保存会话的**元信息列**（自定义顺序设计稿 §三.1：`sort_order` 的写入点必须唯一）。
     *
     * 为什么不用 `@Update`（全行覆盖）：那会把 `sort_order` 一并写回**内存态里的值**，
     * 而顺序是**只写库**的（拖拽提交走 [updateSortOrder]，不经过内存态）⇒ 一次普通保存
     * 就能把刚拖好的顺序悄悄改回去。这里改成显式列清单，**结构上碰不到 `sort_order`**；
     * 将来新增列若忘了加进来，`ConversationSaveColumnCoverageTest` 会失败（源码扫描护栏）。
     *
     * `last_message_at` 用 `COALESCE(:lastMessageAt, last_message_at)`：元信息保存
     * （置顶/改标题/换文件夹）传 null（无消息可算）时**保留原值**，不会把行内时间抹掉。
     *
     * `frozen_anchors` 与 `sort_order` 同款**不在本清单内**（见 [updateFrozenAnchors]）：
     * 它由会话开始冻结 / 记忆页固化两处专用语句写，而那两处都可能发生在调用方手里的
     * 内存快照之后 ⇒ 放进这里就有「拿旧快照把刚冻结的值写回 null」的静默回退。
     *
     * `export_display_config` 同理**不在本清单内**（见 [updateExportDisplayConfig]）：
     * 列表轻投影不带该列，元信息保存会把会话级覆盖写回 null。
     * `export_display_overrides`（按消息覆盖）同理，见 [updateExportDisplayOverrides]。
     */
    @Query(
        """
        UPDATE conversationentity SET
            assistant_id = :assistantId,
            title = :title,
            create_at = :createAt,
            update_at = :updateAt,
            suggestions = :chatSuggestions,
            is_pinned = :isPinned,
            custom_system_prompt = :customSystemPrompt,
            goal = :goal,
            mode_injection_ids = :modeInjectionIds,
            lorebook_ids = :lorebookIds,
            workspace_cwd = :workspaceCwd,
            folder_id = :folderId,
            memory_disabled = :memoryDisabled,
            hidden = :hidden,
            upstream_config = :upstreamConfig,
            conversation_kind = :conversationKind,
            last_message_at = COALESCE(:lastMessageAt, last_message_at),
            active_leaf_node_id = COALESCE(:activeLeafNodeId, active_leaf_node_id),
            preview = COALESCE(:preview, preview)
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: String,
        assistantId: String,
        title: String,
        createAt: Long,
        updateAt: Long,
        chatSuggestions: String,
        isPinned: Boolean,
        customSystemPrompt: String,
        goal: String,
        modeInjectionIds: String,
        lorebookIds: String,
        workspaceCwd: String,
        folderId: String,
        lastMessageAt: Long?,
        /**
         * 会话级「不使用记忆」（隐身对话）。**这里用直接赋值**（不像 last_message_at 那样 COALESCE）
         * ——它是用户开关，false 本身就是有效值，不能让「没传」把它吞掉。
         */
        memoryDisabled: Boolean,
        /** 隐藏会话（design-proactive-task-management.md §二）。直接赋值，语义同 memoryDisabled。 */
        hidden: Boolean,
        upstreamConfig: String?,
        conversationKind: String,
        /**
         * 树形分支 P0：激活路径叶子节点 id。COALESCE 保原值（同 last_message_at）——
         * 元信息保存（无消息可算）传 null 时不抹掉库里的叶子指向。
         */
        activeLeafNodeId: String?,
        /**
         * 最后一条有效消息纯文本摘要（DB v90→91）。COALESCE 保原值——
         * 元信息保存（无消息可算）传 null 时不抹掉库里的预览。
         */
        preview: String?,
    )

    @Query("UPDATE conversationentity SET last_message_at = :timestamp, active_leaf_node_id = :leaf WHERE id = :id")
    suspend fun setLanMessageMetadata(id: String, timestamp: Long?, leaf: String?)

    @Query("""
        UPDATE conversationentity SET last_message_at = NULL, active_leaf_node_id = NULL, preview = NULL
        WHERE id = :id AND NOT EXISTS (SELECT 1 FROM message_node WHERE conversation_id = :id)
    """)
    suspend fun clearMessageMetadataIfEmpty(id: String): Int

    /**
     * 会话级「不使用记忆」的唯一写入点（与 [updatePinStatus] 同款：调用方算好新值、
     * 并负责同步内存态，两边用同一个值以免分叉）。
     */
    @Query("UPDATE conversationentity SET memory_disabled = :disabled WHERE id = :id")
    suspend fun updateMemoryDisabled(id: String, disabled: Boolean)

    /**
     * 激活叶子的**单列**写入点（流式检查点推进专用）。
     *
     * 为什么不走 [updateMetadata] / 整对象保存：检查点随流式高频触发，而此刻内存态正是
     * 权威来源（merge 已推进叶子）；但整对象写回会把节点列表一并落库——那是流收尾
     * `saveConversation` 的职责，检查点只该补「节点行 + 叶子指向」两件事，让强杀后
     * 重开的会话路径包含半截节点（树形分支：叶子不推进 ⇒ 半截节点 off-path 不可见，
     * P0 时代渲染全量列表时该缺口被掩盖）。
     */
    @Query("UPDATE conversationentity SET active_leaf_node_id = :leaf WHERE id = :id")
    suspend fun updateActiveLeafNode(id: String, leaf: String)

    /**
     * 隐藏会话的唯一写入点（「移出隐藏 / 移入隐藏」手动切换；
     * design-proactive-task-management.md §二.3）。调用方算好新值并同步内存态。
     */
    @Query("UPDATE conversationentity SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: String, hidden: Boolean)

    /**
     * 标题的**单列**写入点（自动起名的回写专用）。
     *
     * 为什么不走 [updateMetadata] / 整对象保存：起名与生成建议都是**网络请求**（数秒），
     * 请求返回时调用方手里的 `Conversation` 早已过期；整对象写回会把「请求发出那一刻」的
     * 快照（尤其 `messageNodes`）盖到内存态上，正在流式接收的正文当场消失
     * （与「停止生成丢内容」同族）。而这两个入口**每轮自动触发**，属于默认路径。
     */
    @Query("UPDATE conversationentity SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    /**
     * 聊天建议列表的**单列**写入点（与 [updateTitle] 同款理由）。
     *
     * `suggestions` 列存 JSON 数组文本（见 `ConversationRepository.conversationToConversationEntity`）。
     */
    @Query("UPDATE conversationentity SET suggestions = :suggestions WHERE id = :id")
    suspend fun updateChatSuggestions(id: String, suggestions: String)

    /**
     * 会话级提示词注入绑定（`mode` / `lorebook`）的**单列**写入点。
     *
     * 两列放在**同一条语句**里：它们由同一次编辑一起决定，分两条 UPDATE 会留下
     * 「mode 已换、lorebook 还是旧的」中间态（读侧会把半套绑定当成用户的完整选择）。
     *
     * 与 [updateTitle] / [updateChatSuggestions] 同族理由：Web/API 的编辑入口手里只有
     * 「读到的那个整对象」，若整对象写回，生成中的会话会用旧快照把在途正文盖掉。
     *
     * `*_ids` 列存 JSON 数组文本，编码与整对象保存共用
     * `ConversationRepository` 的 `encodeConversationInjectionIds`（同一格式，读侧只认一种）。
     */
    @Query(
        "UPDATE conversationentity SET mode_injection_ids = :modeInjectionIds, " +
            "lorebook_ids = :lorebookIds WHERE id = :id"
    )
    suspend fun updateConversationInjections(
        id: String,
        modeInjectionIds: String,
        lorebookIds: String,
    )

    /**
     * **L1 锚点快照**（`docs/design/design-memory-injection-tiering.md` §5）的两个专用写入点。
     *
     * 为什么单列写、不走 [updateMetadata]（与 `sort_order` 同一条教训）：
     * 快照在**会话开始那一刻**（`ChatService` 首次生成前）与**用户点「固化为锚点」那一刻**
     * 写入，而这两处之后调用方手里的 `Conversation` 可能还是写之前的旧副本；一旦允许
     * 整对象/元信息保存带回该列，就会把刚冻好的值**静默写回 null** ⇒ 锚点每轮重算、
     * L1 的缓存收益归零。
     *
     * 三态语义（与 `Conversation.frozenAnchors` 一致）：
     * - `null` = 未冻结（下次生成时冻结）；
     * - `""`  = 冻结，且当时没有锚点 ⇒ **不产生 system 块**（不变式：无锚点 ⇒ 无块）；
     * - 其他 = 冻结的锚点文本，逐字节稳定。
     *
     * **不用 COALESCE**：`null` 是有效取值，不能被「没传」吞掉。
     */
    @Query("UPDATE conversationentity SET frozen_anchors = :frozen WHERE id = :id")
    suspend fun updateFrozenAnchors(id: String, frozen: String?)

    @Query("UPDATE conversationentity SET frozen_file_anchors = :frozen WHERE id = :id")
    suspend fun updateFrozenFileAnchors(id: String, frozen: String?)

    /**
     * **会话级导出显示覆盖**的唯一写入点（`null` = 恢复跟随全局设置）。
     *
     * 为什么不进 [updateMetadata]：列表页/抽屉的导出入口持有的是
     * `LightConversationEntity` 投影（**不带本列**），一次置顶/改标题/移动文件夹的元信息
     * 保存就会把用户刚设好的覆盖静默写回 null —— 与 [updateFrozenAnchors] 同一条教训。
     *
     * **不用 COALESCE**：`null`（跟随全局）是有效取值，不能被「没传」吞掉。
     */
    @Query("UPDATE conversationentity SET export_display_config = :config WHERE id = :id")
    suspend fun updateExportDisplayConfig(id: String, config: String?)

    /**
     * **按消息覆盖导出显示**的唯一写入点（`Map<messageId, ExportDisplayConfig>` 的 JSON；
     * `null`/`{}` = 无覆盖）。
     *
     * 为什么不进 [updateMetadata]：同 [updateExportDisplayConfig] —— 列表轻投影不带该列，
     * 整行元信息保存会把按消息覆盖写回 null。
     *
     * 为什么整张 map 一次写：多选设置/清除要**原子**生效，逐条 UPDATE 会出现「半套覆盖」
     * 的中间态；整列替换也让「清除选中」等价于「map 减去这些键」。
     */
    @Query("UPDATE conversationentity SET export_display_overrides = :overrides WHERE id = :id")
    suspend fun updateExportDisplayOverrides(id: String, overrides: String?)

    /**
     * 单聊会话级配置覆写的**唯一**写入点（`null` = 全部恢复继承助手默认）。
     * 列表轻投影不带本列，禁止放入 [updateMetadata]，避免置顶/改标题把覆写抹回 null。
     */
    @Query("UPDATE conversationentity SET session_overrides = :overrides WHERE id = :id")
    suspend fun updateSessionOverrides(id: String, overrides: String?)

    /**
     * 会话级权限三档的**唯一**写入点（`plan` / `guarded` / `full`）。
     * 列表轻投影不带本列，禁止放入 [updateMetadata]，避免置顶/改标题把档位抹回 `guarded`。
     */
    @Query("UPDATE conversationentity SET permission_mode = :mode WHERE id = :id")
    suspend fun updatePermissionMode(id: String, mode: String)

    /**
     * 一次性重写**某助手全部会话**的锚点集合 —— 记忆页「固化记忆」的手动刷新点。
     *
     * 为什么会是「全部会话」：锚点挂在助手的记忆库上，而记忆页没有「当前会话」这个上下文；
     * 用户固化一条锚点时的意图是「以后都算数」，因此所有会话一起换档。
     *
     * @return 受影响的会话数（用来告诉用户这次固化的作用面有多大）
     */
    @Query("UPDATE conversationentity SET frozen_anchors = :frozen WHERE assistant_id = :assistantId AND conversation_kind = 'direct'")
    suspend fun updateFrozenAnchorsOfAssistant(assistantId: String, frozen: String?): Int

    @Query("UPDATE conversationentity SET frozen_file_anchors = :frozen WHERE assistant_id = :assistantId AND conversation_kind = 'direct'")
    suspend fun updateFrozenFileAnchorsOfAssistant(assistantId: String, frozen: String?): Int

    /** 自定义顺序：**唯一**的位置值写入点（见 [CONVERSATION_ORDER_BY] 与设计稿 §三.1）。 */
    @Query("UPDATE conversationentity SET sort_order = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: String, sortOrder: Long?)

    /** 恢复默认顺序：清空某档的全部位置值（回到按 `update_at` 的自动模式）。 */
    @Query(
        "UPDATE conversationentity SET sort_order = NULL " +
            "WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND is_pinned = :isPinned"
    )
    suspend fun clearSortOrder(assistantId: String, isPinned: Boolean)

    /** 某档位置值（升序，跳过 null）——分配"档位最前"/归一化时读现状。 */
    @Query(
        "SELECT sort_order FROM conversationentity " +
            "WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND is_pinned = :isPinned AND sort_order IS NOT NULL " +
            "ORDER BY sort_order ASC" // guard-allow: order-helper（读位置值现状，不是列表排序）
    )
    suspend fun getSortOrders(assistantId: String, isPinned: Boolean): List<Long>

    /** 单个会话的位置值（档位变动决策用）。 */
    @Query("SELECT sort_order FROM conversationentity WHERE id = :id")
    suspend fun getSortOrder(id: String): Long?

    /** 会话所属助手（档位编号空间按「助手 + 置顶」分组，见 CONVERSATION_ORDER_BY 注释）。 */
    @Query("SELECT assistant_id FROM conversationentity WHERE id = :id")
    suspend fun getAssistantIdOf(id: String): String?

    /** 某档的会话 id（按当前显示顺序）——首次物化/归一化时按它生成位置值。 */
    @Query(
        "SELECT id FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 AND is_pinned = :isPinned " +
            "ORDER BY $CONVERSATION_ORDER_BY"
    )
    suspend fun getTierIds(assistantId: String, isPinned: Boolean): List<String>

    /**
     * 「编辑顺序」模式的非分页轻量列表（不含消息；拖拽需要完整顺序，见仓库同名方法注释）。
     *
     * `folderId` 传空串 = 未归类视图（与列表查询的语义一致）——编辑模式要**镜像当前视图**，
     * 否则用户在文件夹里点「编辑顺序」会看到另一批会话。
     */
    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, " +
            "update_at as updateAt, folder_id as folderId, last_message_at as lastMessageAt, " +
            "NULL as upstreamConfig, preview " +
            "FROM conversationentity WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND hidden = 0 AND folder_id = :folderId " +
            "ORDER BY $CONVERSATION_ORDER_BY"
    )
    fun getLightConversationsForOrdering(
        assistantId: String,
        folderId: String,
    ): Flow<List<LightConversationEntity>>

    /** 某档的 id → 位置值（拖拽提交时算中值用；只含已物化的行）。 */
    @Query(
        "SELECT id, sort_order AS sortOrder FROM conversationentity " +
            "WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND is_pinned = :isPinned AND sort_order IS NOT NULL"
    )
    suspend fun getTierOrderRows(assistantId: String, isPinned: Boolean): List<TierOrderRow>

    /** 观察某档是否已进入自定义顺序（UI 据此决定是否隐藏日期分组头、显示「恢复默认顺序」）。 */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM conversationentity " +
            "WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND is_pinned = :isPinned AND sort_order IS NOT NULL)"
    )
    fun observeTierMaterialized(assistantId: String, isPinned: Boolean): Flow<Boolean>

    /** 该档是否已进入自定义顺序（存在位置值 = 已物化）。 */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM conversationentity " +
            "WHERE assistant_id = :assistantId AND conversation_kind = 'direct' AND is_pinned = :isPinned AND sort_order IS NOT NULL)"
    )
    suspend fun isSortOrderMaterialized(assistantId: String, isPinned: Boolean): Boolean

    @Delete
    suspend fun delete(conversation: ConversationEntity)

    @Query("UPDATE conversationentity SET nodes = '[]' WHERE id = :id")
    suspend fun resetConversationNodes(id: String)

    @Query("DELETE FROM conversationentity WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversationentity")
    suspend fun deleteAll()


    @Query("SELECT * FROM conversationentity WHERE is_pinned = 1 AND hidden = 0 ORDER BY $CONVERSATION_ORDER_BY")
    fun getPinnedConversations(): Flow<List<ConversationEntity>>

    @Query("UPDATE conversationentity SET is_pinned = :isPinned WHERE id = :id")
    suspend fun updatePinStatus(id: String, isPinned: Boolean)

    /**
     * goal 连跑（design-minechat-round2-adoption.md 批次 1）：`Conversation.goal` 的唯一
     * 单列写入点（与 [updatePinStatus] 同款：调用方算好新值）。domain null（未设置）由
     * 仓库层映射为列空串（[app.androidrik.rikkahub.data.repository.ConversationEntityMapper] 同款口径）。
     */
    @Query("UPDATE conversationentity SET goal = :goal WHERE id = :id")
    suspend fun updateGoal(id: String, goal: String): Int

    /** Batch B2：对话系统提示词的单列写入点，避免整对象保存覆盖流式正文或 `sort_order`。 */
    @Query("UPDATE conversationentity SET custom_system_prompt = :prompt WHERE id = :id")
    suspend fun updateCustomSystemPrompt(id: String, prompt: String): Int

    /**
     * 换助手时**一并清空 folder_id**：文件夹是助手内分组，换了助手后原文件夹在新助手下不可见，
     * 留着归属会让会话在列表里「消失」。两条列一起更新，避免中间态。
     */
    @Query("UPDATE conversationentity SET assistant_id = :assistantId, folder_id = '', frozen_file_anchors = NULL WHERE id = :id AND conversation_kind = 'direct'")
    suspend fun updateAssistantId(id: String, assistantId: String)

    @Query("UPDATE conversationentity SET folder_id = :folderId WHERE id = :id AND conversation_kind = 'direct'")
    suspend fun updateFolderId(id: String, folderId: String)

    @Query("UPDATE conversationentity SET folder_id = '' WHERE folder_id = :folderId")
    suspend fun clearFolder(folderId: String)

    @Query("SELECT COUNT(*) FROM conversationentity")
    suspend fun countAll(): Int

    /**
     * 按助手分组统计对话数（数据恢复页用，见 `DebugPage` 的 Recovery）。
     *
     * 用途：找出「聊天记录里引用了、但设置里已不存在」的助手 id —— 这些对话在按助手
     * 过滤的列表（`getConversationsOfAssistant`）里**完全不可见**（无对应助手可选中），
     * 需要为其补一个助手才能重新看到。
     */
    @Query("SELECT assistant_id AS assistantId, COUNT(*) AS count FROM conversationentity WHERE conversation_kind = 'direct' GROUP BY assistant_id")
    suspend fun countByAssistant(): List<AssistantConversationCount>

    @Query(
        "SELECT strftime('%Y-%m-%d', create_at/1000, 'unixepoch', 'localtime') AS day, " +
            "COUNT(*) AS count " +
            "FROM conversationentity " +
            "WHERE create_at >= :startMillis " +
            "GROUP BY day"
    )
    suspend fun getConversationCountPerDay(startMillis: Long): List<ConversationDayCount>
}

data class ConversationDayCount(val day: String, val count: Int)

data class AssistantConversationCount(val assistantId: String, val count: Int)
