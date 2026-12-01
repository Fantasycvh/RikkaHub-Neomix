package app.androidrik.rikkahub.service

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.uuid.Uuid
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.data.model.Conversation

/** A member awaiting its first token must not mark the preceding member's finished reply. */
internal fun Conversation.groupInterruptionTarget(replyId: Uuid?): Uuid? = replyId?.takeIf { id ->
    currentMessages.any { it.id == id && it.role == MessageRole.ASSISTANT && it.groupSpeakerId != null }
}

/** One bounded round. Cancellation, failure or an unfinished reply leaves later members unstarted. */
internal suspend fun runGroupReplyPlan(plan: List<Uuid>, reply: suspend (Uuid) -> Boolean) {
    for (speaker in plan.toList()) {
        currentCoroutineContext().ensureActive()
        if (!reply(speaker)) break
    }
}
