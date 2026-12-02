package app.androidrik.rikkahub.service

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.uuid.Uuid
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupTurnParameters

/** In-memory continuation across tool approvals; a process restart never invents remaining recipients. */
internal class GroupReplyRound(val parameters: List<GroupTurnParameters>) {
    var index: Int = 0
    var stopAfterCurrent: Boolean = false
    val current: GroupTurnParameters? get() = parameters.getOrNull(index)
}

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
