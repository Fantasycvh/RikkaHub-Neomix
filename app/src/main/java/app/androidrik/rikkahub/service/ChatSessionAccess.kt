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
