package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

/**
 * 统一会话只读访问口（第五轮接口收敛，供群聊讨论协调器、拼装预览等只读消费端使用）。
 */
internal interface ChatSessionReadAccess {
    fun sessionOrNull(conversationId: Uuid): ConversationSession?
    fun getOrCreateSession(conversationId: Uuid): ConversationSession
    fun allSessions(): List<ConversationSession>
    fun currentConversation(conversationId: Uuid): Conversation
}

/**
 * 统一会话状态访问与持久化接口（收敛原有 6 套重复会话访问接口；唯一生产实现仍留在 [ChatService]）。
 */
internal interface ChatSessionStore : ChatSessionReadAccess {
    fun putConversation(conversationId: Uuid, conversation: Conversation)
    fun putStreamingConversation(conversationId: Uuid, conversation: Conversation)
    fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) {
        putConversation(conversationId, update(currentConversation(conversationId)))
    }

    suspend fun updateMetadata(
        conversationId: Uuid,
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    )

    suspend fun hydrateAll(conversationId: Uuid)
    suspend fun saveConversation(conversationId: Uuid, conversation: Conversation)
    fun removeSession(conversationId: Uuid)
}

/**
 * 延迟解析 [ChatSessionStore]（参照 `ChatToolFactory` 的 `subagentDispatcher` 断环先例）：
 * 构造阶段只保存提供方 lambda、不解析 [ChatService]，彻底切断 Koin 单例之间的构造期环路，
 * 等首次实际访问会话状态时再原子解析并复用同一个 [ChatSessionStore] 实例。
 */
internal class DeferredChatSessionStore(
    provider: () -> ChatSessionStore,
) : ChatSessionStore {
    private val delegate: ChatSessionStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED, provider)

    override fun sessionOrNull(conversationId: Uuid): ConversationSession? =
        delegate.sessionOrNull(conversationId)

    override fun getOrCreateSession(conversationId: Uuid): ConversationSession =
        delegate.getOrCreateSession(conversationId)

    override fun allSessions(): List<ConversationSession> =
        delegate.allSessions()

    override fun currentConversation(conversationId: Uuid): Conversation =
        delegate.currentConversation(conversationId)

    override fun putConversation(conversationId: Uuid, conversation: Conversation) =
        delegate.putConversation(conversationId, conversation)

    override fun putStreamingConversation(conversationId: Uuid, conversation: Conversation) =
        delegate.putStreamingConversation(conversationId, conversation)

    override fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) =
        delegate.updateConversationState(conversationId, update)

    override suspend fun updateMetadata(
        conversationId: Uuid,
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) = delegate.updateMetadata(conversationId, update, persist)

    override suspend fun hydrateAll(conversationId: Uuid) =
        delegate.hydrateAll(conversationId)

    override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) =
        delegate.saveConversation(conversationId, conversation)

    override fun removeSession(conversationId: Uuid) =
        delegate.removeSession(conversationId)
}
