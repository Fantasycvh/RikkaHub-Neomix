package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal class FakeChatSessionStore(
    val db: MutableMap<Uuid, Conversation> = linkedMapOf(),
    val sessions: MutableMap<Uuid, ConversationSession> = linkedMapOf(),
    private val defaultAssistantId: Uuid = Uuid.random(),
    private val sessionScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    private val sessionFactory: (Uuid, Conversation) -> ConversationSession = { id, initial ->
        ConversationSession(id = id, initial = initial, scope = sessionScope, onIdle = {})
    },
    private val onPutConversation: ((Uuid, Conversation) -> Unit)? = null,
    private val onPutStreamingConversation: ((Uuid, Conversation) -> Unit)? = null,
    private val onUpdateConversationState: ((Uuid) -> Unit)? = null,
    private val onHydrateAll: (suspend (Uuid) -> Unit)? = null,
    private val onSaveConversation: (suspend (Uuid, Conversation) -> Unit)? = null,
    private val onRemoveSession: ((Uuid) -> Unit)? = null,
) : ChatSessionStore {

    override fun sessionOrNull(conversationId: Uuid): ConversationSession? = sessions[conversationId]

    override fun getOrCreateSession(conversationId: Uuid): ConversationSession =
        sessions.getOrPut(conversationId) {
            val initial = db[conversationId] ?: Conversation.ofId(conversationId, defaultAssistantId)
            sessionFactory(conversationId, initial)
        }

    override fun allSessions(): List<ConversationSession> = sessions.values.toList()

    override fun currentConversation(conversationId: Uuid): Conversation =
        sessions[conversationId]?.state?.value ?: db[conversationId] ?: getOrCreateSession(conversationId).state.value

    override fun putConversation(conversationId: Uuid, conversation: Conversation) {
        onPutConversation?.invoke(conversationId, conversation)
        getOrCreateSession(conversationId).state.value = conversation
    }

    override fun putStreamingConversation(conversationId: Uuid, conversation: Conversation) {
        onPutStreamingConversation?.invoke(conversationId, conversation)
        sessions[conversationId]?.state?.value = conversation
    }

    override fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) {
        onUpdateConversationState?.invoke(conversationId)
        val session = getOrCreateSession(conversationId)
        session.state.value = update(session.state.value)
    }

    override suspend fun updateMetadata(
        conversationId: Uuid,
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) = updateMetadataSafely(
        session = sessions[conversationId],
        loadCurrent = { db[conversationId] },
        update = update,
        persist = persist,
    )

    override suspend fun hydrateAll(conversationId: Uuid) {
        onHydrateAll?.invoke(conversationId)
    }

    override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) {
        db[conversationId] = conversation
        sessions[conversationId]?.state?.value = conversation
        onSaveConversation?.invoke(conversationId, conversation)
    }

    override fun removeSession(conversationId: Uuid) {
        onRemoveSession?.invoke(conversationId)
        sessions.remove(conversationId)
    }
}
