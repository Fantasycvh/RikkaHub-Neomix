package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isEmptyRefusal
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.ai.GenerationNotice
import app.androidrik.rikkahub.data.ai.isTerminalStop
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.applyGenerationChunk
import app.androidrik.rikkahub.data.model.withoutEmptyGenerationCandidate

/**
 * 一次生成流的消息更新与通知。由收集协程串行调用，任务仅用于校验视口归属，不等待或取消检查点。
 * 每次合并都通过会话表取最新正文。回复 ID 和通知归属仍使用发起本次生成的 session。
 */
internal class ChatGenerationStream(
    private val sessions: ChatSessionStore,
    private val session: ConversationSession,
    private val senderName: String,
    private val syncScheduledMemory: (suspend (List<UIMessage>) -> Unit)?,
    private val scheduleCheckpoint: (Conversation, UIMessage?) -> Unit,
    private val emitUpdate: (AppEvent.ChatGenerationUpdate) -> Unit,
    private val suppressNotices: (String) -> Unit,
    private val reportNotice: (GenerationNotice) -> Unit,
) {
    private val conversationId = session.id
    private val viewport = session.replyViewport.value

    private fun merge(chunk: GenerationChunk.Messages): Conversation {
        val updated = sessions.currentConversation(conversationId).applyGenerationChunk(chunk)
        sessions.putStreamingConversation(conversationId, updated)
        return updated
    }

    /** 被取消的合并窗口只同步补回尾部，不再触发检查点、记忆同步或通知。 */
    fun onUndelivered(pending: GenerationChunk.Messages) {
        merge(pending)
    }

    suspend fun onChunk(chunk: GenerationChunk) {
        when (chunk) {
            is GenerationChunk.Messages -> {
                val updated = merge(chunk)
                syncScheduledMemory?.invoke(if (chunk.isDelta) updated.currentMessages else chunk.messages)
                val latest = chunk.messages.lastOrNull()
                val replyId = latest?.takeIf { it.role == MessageRole.ASSISTANT }?.id
                session.replyMessageId.value = replyId
                if (viewport != null && session.replyViewport.value?.messageId != replyId) {
                    session.publishReplyViewport(viewport.copy(messageId = replyId))
                }
                scheduleCheckpoint(updated, latest)
                latest?.let { emitUpdate(AppEvent.ChatGenerationUpdate(conversationId, it, senderName)) }
            }
            is GenerationChunk.Notice -> {
                if (chunk.notice.isTerminalStop) {
                    suppressNotices(session.externalNoticeRootScope ?: session.backgroundTaskOwner)
                }
                reportNotice(chunk.notice)
            }
        }
    }

    /** #2317 只清理本轮的空候选。通知沿用摘除前的快照，避免把上一条内容当作本轮预览。 */
    fun finish(onEmptyReply: () -> Unit): AppEvent.ChatGenerationEnded {
        val completed = sessions.currentConversation(conversationId).finishGenerationReasoning()
        val trimmed = session.replyMessageId.value?.let { completed.withoutEmptyGenerationCandidate(it) }
        sessions.putConversation(conversationId, trimmed ?: completed)
        if (trimmed != null) onEmptyReply()
        return AppEvent.ChatGenerationEnded(
            conversationId = conversationId,
            senderName = senderName,
            contentPreview = completed.currentMessages.lastOrNull().let { last ->
                if (last?.isEmptyRefusal == true) null else last?.toText()?.take(50)?.trim().orEmpty()
            },
        )
    }
}
