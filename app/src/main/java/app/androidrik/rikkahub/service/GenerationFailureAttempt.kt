package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.util.HttpException
import app.androidrik.rikkahub.data.ai.EmptyGenerationResponseException
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.ai.SharedMemoryChanged
import app.androidrik.rikkahub.data.ai.isAmbiguousGenerationTimeout
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.repository.FailureReason
import app.androidrik.rikkahub.data.repository.GenerationFailure
import app.androidrik.rikkahub.data.repository.GenerationFailureStore
import java.io.IOException
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext

internal fun QueuedMessage.isInteractiveReply() = allowPhoneUse && turnOwner == null && reply == null &&
    annotations.none { it is UIMessageAnnotation.ScheduledTrigger }

internal fun removedFailureMessageIds(before: List<MessageNode>, after: List<MessageNode>): Set<Uuid> {
    if (before.isEmpty() || before === after) return emptySet()
    val current = after.associateBy { it.id }
    val removed = mutableSetOf<Uuid>()
    for (node in before) {
        val kept = current[node.id]?.messages
        if (kept === node.messages) continue
        val keptIds = kept.orEmpty().mapTo(HashSet()) { it.id }
        for (message in node.messages) if (message.id !in keptIds) removed.add(message.id)
    }
    return removed
}

private fun Conversation.sourceNode() = pathNodes().lastOrNull { it.currentMessage.role == MessageRole.USER }
    ?.takeUnless { it.currentMessage.isSynthetic }

/** Bind to selected versions, not just node IDs (two candidates can share their entire downstream tree). */
internal fun GenerationFailure.matches(conversation: Conversation): Boolean {
    if (conversation.id != conversationId || conversation.groupChat != null) return false
    if (conversation.pathNodes().lastOrNull()?.currentMessage?.id != leafId) return false
    val source = conversation.sourceNode() ?: return false
    return source.currentMessage.id == sourceId && conversation.selectedPathFingerprintThrough(source.id) == branch
}

internal fun ConversationSession.canRetryFailure(record: GenerationFailure, retryJob: Job? = null): Boolean {
    val queue = messageQueue.state.value
    if (!record.retryable || record.sourceId != record.leafId || deleting || taskHandoffInProgress ||
        submittingMessage != null || getJob() !== retryJob || processingStatus.value != null ||
        queue.paused || queue.messages.isNotEmpty()
    ) return false
    val conversation = state.value
    return record.matches(conversation) && conversation.currentMessages.none { message ->
        message.parts.any { it is UIMessagePart.Tool && (it.isPending || it.canResumeExecution) }
    }
}

/** Lifetime = one interactive completion, including all provider retries and fallback models. */
internal class GenerationFailureAttempt private constructor(
    private val store: GenerationFailureStore,
    private val session: ConversationSession,
    private val turn: ConversationTurn,
    private val sourceId: Uuid,
    private val branch: String,
    private val previous: GenerationFailure?,
) {
    private val attemptId = Uuid.random()
    private var failed = false
    private var recorded = false

    @Volatile
    private var toolBatchStarted = false

    private fun owned() = !session.deleting && session.currentTurn === turn

    suspend fun startToolBatch() {
        if (toolBatchStarted) return
        toolBatchStarted = true
        // A cancelled retry may never reach success/failure. Retire its former replay action
        // before executing the first potentially side-effecting tool.
        if (previous?.retryable == true && owned()) store.dismiss(session.id, previous.attemptId)
    }

    suspend fun failure(cause: Throwable): Boolean {
        if (failed) return recorded
        failed = true
        val job = currentCoroutineContext()[Job]
        if (!owned() || job?.isActive == false) return false
        val chain = generateSequence(cause) { it.cause }.take(8).toList()
        val excluded = chain.any {
            it is CancellationException || it is Error || it is GenerationPartialFailureException || it is SharedMemoryChanged
        }
        if (excluded) return false
        val status = chain.filterIsInstance<HttpException>().firstOrNull()?.statusCode?.takeIf { it in 100..599 }
        val reason = when {
            chain.any { it is EmptyGenerationResponseException } -> FailureReason.EMPTY
            status != null -> FailureReason.HTTP
            chain.any { it is IOException } -> FailureReason.NETWORK
            cause is IllegalArgumentException || cause is IllegalStateException -> return false
            else -> FailureReason.UNKNOWN
        }
        val conversation = session.state.value
        val leafId = conversation.pathNodes().lastOrNull()?.currentMessage?.id ?: return false
        val record = GenerationFailure(
            session.id, sourceId, branch, leafId, attemptId, reason, status,
            retryable = !toolBatchStarted && leafId == sourceId && !cause.isAmbiguousGenerationTimeout(),
            timestamp = System.currentTimeMillis(),
        )
        if (!record.matches(conversation)) return false
        recorded = store.save(record) { owned() && job?.isActive != false && record.matches(session.state.value) }
        return recorded
    }

    suspend fun success() {
        if (failed || previous == null || !owned()) return
        val current = session.state.value
        val source = current.sourceNode() ?: return
        val reply = current.pathNodes().lastOrNull()?.currentMessage ?: return
        if (source.currentMessage.id != sourceId || current.selectedPathFingerprintThrough(source.id) != branch ||
            reply.role != MessageRole.ASSISTANT || reply.isSynthetic ||
            reply.parts.none { it.isReplyContent() } ||
            reply.getTools().any { it.isPending || it.canResumeExecution }
        ) return
        store.dismiss(session.id, previous.attemptId)
    }

    companion object {
        suspend fun begin(store: GenerationFailureStore?, session: ConversationSession): GenerationFailureAttempt? {
            if (store == null || session.deleting || session.externalNoticeRootScope != null) return null
            val conversation = session.state.value
            if (conversation.groupChat != null) return null
            val node = conversation.sourceNode() ?: return null
            val branch = conversation.selectedPathFingerprintThrough(node.id) ?: return null
            val leaf = conversation.pathNodes().last()
            return GenerationFailureAttempt(
                store, session, session.currentTurn, node.currentMessage.id, branch,
                store.current(session.id, branch, leaf.currentMessage.id),
            ).also { it.toolBatchStarted = leaf.id != node.id }
        }
    }
}

private fun UIMessagePart.isReplyContent(): Boolean = when (this) {
    is UIMessagePart.Text -> text.isNotBlank()
    is UIMessagePart.Image -> url.isNotBlank()
    is UIMessagePart.Audio -> url.isNotBlank()
    is UIMessagePart.Video -> url.isNotBlank()
    is UIMessagePart.Document -> url.isNotBlank()
    else -> false
}
