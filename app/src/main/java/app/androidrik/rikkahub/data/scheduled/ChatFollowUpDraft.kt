package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.MemoryChatSource
import java.time.ZonedDateTime

/** Ephemeral: only confirmation may create a TASK or a one-shot grant. */
internal data class ChatFollowUpDraft(
    val source: MemoryChatSource,
    val storeId: String,
    val topic: String,
    val runAt: Long,
    val startHour: Int = 9,
    val endHour: Int = 21,
    // Only suggestions bind a completed reply. Manual long-press drafts do not require opt-in.
    val suggestedBy: MemoryChatSource? = null,
) {
    fun stillValid(conversation: Conversation, assistant: Assistant): Boolean =
        conversation.canDraftFollowUp(assistant) && assistant.memoryId() == storeId &&
            MemoryChatSource.capture(conversation, source.messageId) == source &&
            (suggestedBy == null || (assistant.canSuggestFollowUps() && !conversation.hidden &&
                MemoryChatSource.capture(conversation, suggestedBy.messageId) == suggestedBy &&
                conversation.suggestionTurn(suggestedBy.messageId)?.id == source.messageId))
}

internal fun Conversation.canDraftFollowUp(assistant: Assistant): Boolean =
    groupChat == null && !hidden && !memoryDisabled && assistant.enabled && assistantId == assistant.id &&
        assistant.enableMemory && assistant.memoryMode == MemoryMode.ENTRIES

internal fun UIMessage.followUpText(): String {
    if (isSynthetic || isContextCheckpoint || role !in setOf(MessageRole.USER, MessageRole.ASSISTANT)) return ""
    return parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }.trim()
}

internal fun Conversation.followUpDraft(
    assistant: Assistant,
    message: UIMessage,
    now: ZonedDateTime = ZonedDateTime.now(),
): ChatFollowUpDraft? {
    if (!canDraftFollowUp(assistant)) return null
    val source = MemoryChatSource.capture(this, message.id) ?: return null
    val actual = currentMessages.singleOrNull { it.id == message.id } ?: return null
    val text = actual.followUpText().takeIf { it.isNotBlank() && it == message.followUpText() } ?: return null
    val tomorrow = now.toLocalDate().plusDays(1).atTime(18, 0).atZone(now.zone)
    return ChatFollowUpDraft(source, assistant.memoryId(), text.take(500), tomorrow.toInstant().toEpochMilli())
}
