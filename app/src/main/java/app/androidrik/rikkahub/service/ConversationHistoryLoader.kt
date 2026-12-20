package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.repository.ConversationRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 沿激活路径向前取一页，只选取已加载窗口之前的节点。 */
internal fun Conversation.earlierNodeIds(limit: Int): List<Uuid> {
    if (!isSparse) return emptyList()
    val loadedIds = messageNodes.mapTo(HashSet()) { it.id }
    val pathIds = summaryPathNodeIds()
    val firstLoaded = pathIds.indexOfFirst { it in loadedIds }
    if (firstLoaded <= 0) return emptyList()
    return pathIds.subList((firstLoaded - limit).coerceAtLeast(0), firstLoaded)
}

/** 正文读取可挂起。合并时以最新内存态为准，同 ID 的在途消息优先于库中旧版本。 */
internal fun Conversation.withHydratedNodes(loaded: List<MessageNode>): Conversation {
    val order = nodeSummaries.mapIndexed { index, summary -> summary.id to index }.toMap()
    val merged = (messageNodes + loaded).distinctBy { it.id }.sortedBy { order[it.id] ?: Int.MAX_VALUE }
    return copy(messageNodes = merged)
}

/** 新建会话解析目标助手：显式指定且仍存在时优先使用，否则回退当前助手。 */
internal fun resolveNewConversationAssistant(settings: Settings, explicitAssistantId: Uuid?): Assistant =
    explicitAssistantId?.let { settings.getAssistantById(it) } ?: settings.getCurrentAssistant()

internal fun ConversationSession.canRestorePlaceholder(stored: Conversation): Boolean =
    state.value.messageNodes.isEmpty() && stored.messageNodes.isNotEmpty() &&
        !isGenerating && messageQueue.state.value.messages.isEmpty()

/** 页面初始化可以切换当前助手。后台入口只补缺失的会话或尚无内容的空占位。 */
internal class ConversationHistoryLoader(
    private val sessions: ChatSessionStore,
    private val conversationRepo: ConversationRepository,
    private val settingsStore: SettingsStore,
    private val logInfo: (String) -> Unit,
) {
    suspend fun initializeConversation(conversationId: Uuid, assistantId: Uuid? = null) {
        val session = sessions.getOrCreateSession(conversationId) // 确保 session 存在
        // 阶段 4：存在有效压缩检查点时只载入边界之后的窗口（摘要全量），其余情况回退全量。
        val conversation = conversationRepo.getConversationByIdSparse(conversationId)
        if (session.isGenerating) {
            // **加载守卫**（b1273a72 同族）：生成中的会话内存态比 DB 新——流式内容只走
            // updateConversation 纯内存，落库点仅在轮次结束/取消收尾。此时无条件用 DB
            // 覆盖内存会把半截内容静默抹掉（web 路由的消息/编辑/分叉/删除/分支切换等
            // 入口、以及重开会话页都会走到这里）。只保证 session 存在与「当前助手」
            // 指针，不覆盖内容；生成结束后再初始化会走下面的正常加载。
            if (conversation != null && conversation.groupChat == null) settingsStore.updateAssistant(conversation.assistantId)
            logInfo("initializeConversation: $conversationId is generating, skip DB overwrite")
            return
        }
        if (conversation != null) {
            sessions.putConversation(conversationId, conversation)
            if (conversation.groupChat == null) settingsStore.updateAssistant(conversation.assistantId)
        } else {
            // 新建对话, 并添加预设消息
            val currentSettings = settingsStore.settingsFlowRaw.first()
            val assistant = resolveNewConversationAssistant(currentSettings, assistantId)
            val newConversation = Conversation.ofId(
                id = conversationId,
                assistantId = assistant.id,
                newConversation = true
            ).mergeGenerationMessages(assistant.presetMessages)
            sessions.putConversation(conversationId, newConversation)
            if (assistantId != null && assistant.id != currentSettings.assistantId) {
                settingsStore.updateAssistant(assistant.id)
            }
        }
    }

    /** 不切换当前助手，不覆盖已有的消息、待审批或在途内容。缺失行返回 false。 */
    suspend fun ensureConversationLoaded(conversationId: Uuid): Boolean {
        val stored = conversationRepo.getConversationByIdSparse(conversationId) ?: return false
        val session = sessions.sessionOrNull(conversationId)
        if (session == null) {
            sessions.putConversation(conversationId, stored)
            logInfo("ensureConversationLoaded: $conversationId (nodes=${stored.messageNodes.size})")
            return true
        }
        // 已有 session：**只在内存态明显未初始化时**才用 DB 覆盖。判据取最保守的一侧——
        // 内存里一条消息都没有、DB 有内容、且没有在途生成/排队。这样既兜住「别处用
        // getConversationFlow 顺手建了个空 session」的漏洞，又不会覆盖用户正在看的会话
        // （待审批工具时内存有节点、生成中有守卫、队列非空说明有发起方）。
        if (session.canRestorePlaceholder(stored)) {
            sessions.putConversation(conversationId, stored)
            logInfo("ensureConversationLoaded: $conversationId (recover empty in-memory, nodes=${stored.messageNodes.size})")
        }
        return true
    }

    // ---- 稀疏加载的按需 hydrate（阶段 4）----

    /**
     * 把指定节点的正文补进内存（已加载的忽略）。稀疏模式下路径/发送窗口据此扩展。
     *
     * 只在内存态替换 messageNodes（保留 nodeSummaries），不落库——hydrate 是读路径。
     */
    suspend fun hydrateNodes(conversationId: Uuid, nodeIds: Collection<Uuid>) {
        val current = sessions.sessionOrNull(conversationId)?.state?.value ?: return
        if (!current.isSparse) return
        val missing = nodeIds.filter { id -> current.messageNodes.none { it.id == id } }
        if (missing.isEmpty()) return
        val loaded = conversationRepo.loadNodesByIds(conversationId, missing)
        if (loaded.isEmpty()) return
        sessions.updateConversationState(conversationId) { latest -> latest.withHydratedNodes(loaded) }
    }

    /**
     * 「加载更早」：按摘要路径向前补一页正文（不越过路径起点）。
     *
     * 用摘要路径而非 `node_index` 区间：分支会话里创建序含 off-path 节点，按创建序取页会把
     * 旁支正文也拉进内存（占预算且不出现在激活路径上）。
     */
    suspend fun loadEarlierMessages(conversationId: Uuid, limit: Int) {
        val current = sessions.sessionOrNull(conversationId)?.state?.value ?: return
        val ids = current.earlierNodeIds(limit)
        if (ids.isNotEmpty()) hydrateNodes(conversationId, ids)
    }

    /**
     * 全量补齐：把稀疏会话换回完整节点集（树面板/分支切换/剪枝/分叉等需要整棵树的入口）。
     *
     * 生成中不动内存态（DL 路径的守卫同款）——此时后续保存会以内存为唯一权威，
     * 换掉它等于丢弃在途内容。
     */
    suspend fun hydrateAll(conversationId: Uuid) {
        val session = sessions.sessionOrNull(conversationId) ?: return
        if (!session.state.value.isSparse || session.isGenerating) return
        // 全量载入的解码/映射在 Default 上跑：入口多在 Main（树面板、压缩、分叉），不卸载会卡 UI
        val full = withContext(Dispatchers.Default) {
            conversationRepo.getConversationById(conversationId)
        } ?: return
        sessions.putConversation(conversationId, full)
    }

    /** 树面板：稀疏会话的轻量树信息（不解码正文）。 */
    suspend fun loadNodeTreeInfo(conversationId: Uuid) = conversationRepo.loadNodeTreeInfo(conversationId)
}
