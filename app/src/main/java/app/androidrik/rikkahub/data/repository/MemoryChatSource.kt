package app.androidrik.rikkahub.data.repository

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.hasScheduledMemoryTrigger
import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.pathNodes
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.security.MessageDigest
import kotlin.uuid.Uuid

/** Identifies the initiating turn, not a claim that every fact came from this message. No chat text is copied. */
@Serializable
data class MemoryChatSource internal constructor(
    val assistantId: Uuid,
    val conversationId: Uuid,
    val nodeId: Uuid,
    val messageId: Uuid,
    val version: String,
) {
    companion object {
        fun capture(conversation: Conversation, messageId: Uuid): MemoryChatSource? {
            if (conversation.memoryDisabled || conversation.groupChat != null) return null
            val node = conversation.pathNodes().singleOrNull {
                it.messages.getOrNull(it.safeSelectIndex)?.id == messageId
            } ?: return null
            val message = node.currentMessage
            if (message.isSynthetic || message.isContextCheckpoint ||
                message.role !in setOf(MessageRole.USER, MessageRole.ASSISTANT)
            ) return null
            return MemoryChatSource(conversation.assistantId, conversation.id, node.id, messageId, message.version())
        }

        // Rebuild from the actual request window on approval resume, never from later turns on the same path.
        internal fun forTurn(conversation: Conversation, window: List<UIMessage>): MemoryChatSource? {
            if (window.hasScheduledMemoryTrigger()) return null
            val anchor = window.lastOrNull { it.role == MessageRole.USER } ?: return null
            return capture(conversation, anchor.id)
        }

        private fun UIMessage.version(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(role.name.encodeToByteArray())
            return digest.digest(Json.encodeToString(parts).encodeToByteArray()).toHexString()
        }
    }

    internal fun matchesStore(storeId: String): Boolean =
        storeId == assistantId.toString() || storeId == MemoryRepository.GLOBAL_MEMORY_ID

    internal fun resolve(conversation: Conversation?): SourceStatus {
        if (conversation == null || conversation.id != conversationId || conversation.assistantId != assistantId ||
            conversation.memoryDisabled || conversation.groupChat != null
        ) return SourceStatus.UNAVAILABLE
        val node = conversation.messageNodes.singleOrNull { it.id == nodeId } ?: return SourceStatus.UNAVAILABLE
        val message = node.messages.singleOrNull { it.id == messageId } ?: return SourceStatus.UNAVAILABLE
        if (message.version() != version) return SourceStatus.CHANGED
        return if (capture(conversation, messageId) == this) SourceStatus.ACTIVE else SourceStatus.OTHER_BRANCH
    }
}

internal enum class SourceStatus { ACTIVE, OTHER_BRANCH, CHANGED, UNAVAILABLE }

// History snapshots already ignore unknown fields. Keep metadata on the event, never on live or exported memories.
private const val CHAT_SOURCE = "_chatSourceV1"

internal fun Json.historySnapshot(memory: MemoryEntity, chatSource: MemoryChatSource?): String {
    if (chatSource == null || !chatSource.matchesStore(memory.assistantId)) return encodeToString(memory)
    val fields = encodeToJsonElement(memory).jsonObject + (CHAT_SOURCE to encodeToJsonElement(chatSource))
    return JsonObject(fields).toString()
}

internal fun Json.chatSourceOrNull(snapshot: String): MemoryChatSource? = runCatching {
    parseToJsonElement(snapshot).jsonObject[CHAT_SOURCE]?.let { decodeFromJsonElement<MemoryChatSource>(it) }
}.getOrNull()
