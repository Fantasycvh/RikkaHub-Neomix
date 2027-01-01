package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.common.android.Logging
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.ai.SharedMemoryChanged
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException

/** Handles the result of one invocation, after stream and checkpoint cleanup. */
internal class ChatGenerationCompletion(
    private val sessions: ChatSessionStore,
    private val suppressNotices: (String) -> Unit,
    private val emitFallback: (AppEvent.ChatGenerationEnded) -> Unit,
    private val convertInlineImage: suspend (UIMessage) -> UIMessage,
    private val errors: ChatErrorReporter,
    private val string: (Int) -> String,
    private val launchTitle: (Uuid, Conversation) -> Unit,
    private val launchSuggestion: (Uuid, Conversation) -> Unit,
    private val log: (String) -> Unit = { Logging.log("ChatService", it) },
) {
    suspend fun failure(
        conversationId: Uuid,
        senderName: String,
        hasRequestObserver: Boolean,
        failure: Throwable,
        attempt: GenerationFailureAttempt? = null,
    ) {
        sessions.sessionOrNull(conversationId)?.let { session ->
            suppressNotices(session.externalNoticeRootScope ?: session.backgroundTaskOwner)
        }
        // 兜底取消 Live Update 通知（生成开始前失败时 onCompletion 不会执行）
        emitFallback(AppEvent.ChatGenerationEnded(conversationId, senderName, null))

        // Budget cancellation must reach the discussion driver even though the parent Job is still active.
        if (hasRequestObserver && failure is CancellationException) throw failure

        if (failure is GenerationPartialFailureException) {
            // #1812：半截输出失败 → 保留为草稿候选并立即落库。
            // 这是失败路径的第一个写库点（正常流程只在 onSuccess 落库），
            // 同时缓解 #1820（切对话后内存态丢失）。
            // Failure skips onGenerationFinish: convert inline images before saving the draft,
            // so an oversized/invalid image cannot prevent the already generated text from persisting.
            val partialMessages = failure.partialMessages.map { message ->
                convertInlineImage(message.finishReasoning())
            }
            val annotated = partialMessages.annotatePartialDraft()
            val updatedConversation = sessions.currentConversation(conversationId)
                .mergeGenerationMessages(annotated)
            sessions.putConversation(conversationId, updatedConversation)
            // D1：落库防护——超大内容(>2MB blob)等写入失败时降级为可见错误，
            // 不能让草稿保存异常在 onFailure 内静默上抛
            runCatching { sessions.saveConversation(conversationId, updatedConversation) }
                .onFailure { saveError ->
                    errors.addError(
                        saveError,
                        conversationId,
                        title = string(R.string.error_title_generation),
                    )
                    log("handleMessageComplete: partial draft save failed: $saveError")
                }
            log("handleMessageComplete: partial generation kept as draft")
            return
        }

        if (failure is OutOfMemoryError) {
            // 上游 #2365（f37f66b31）：组装请求体时一次性分配上百 MB（多张大图的 base64）
            // 会 OOM。裸 OOM 栈对用户无意义；且本方法正常返回后 invokeOnCompletion 会继续
            // 派发队列里的下一条消息，下一轮再 OOM——先暂停队列止损。抛出后那块大分配
            // 已随栈展开释放，进程可以继续运行。
            sessions.sessionOrNull(conversationId)?.messageQueue?.pause()
            errors.addError(
                IllegalStateException(string(R.string.error_generation_oom), failure),
                conversationId,
                title = string(R.string.error_title_generation),
            )
            log("handleMessageComplete: out of memory")
            log(failure.stackTraceToString())
            return
        }

        failure.printStackTrace()
        val title = if (failure is SharedMemoryChanged) R.string.shared_memory_changed_retry else R.string.error_title_generation
        val recorded = attempt?.failure(failure) == true
        errors.addError(failure, conversationId, title = string(title), representedLocally = recorded)
        log("handleMessageComplete: $failure")
        log(failure.stackTraceToString())
    }

    suspend fun success(conversationId: Uuid, group: Boolean): Boolean {
        val finalConversation = sessions.currentConversation(conversationId)
        // D1：落库防护——与 onFailure 半截落库同款降级，防止成功路径写入静默失败
        val saved = runCatching { sessions.saveConversation(conversationId, finalConversation) }
            .onFailure { saveError ->
                errors.addError(
                    saveError,
                    conversationId,
                    title = string(R.string.error_title_generation),
                )
                log("handleMessageComplete: save failed: $saveError")
            }

        if (!group) {
            launchTitle(conversationId, finalConversation)
            launchSuggestion(conversationId, finalConversation)
        }
        return saved.isSuccess
    }
}
