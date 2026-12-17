package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.semanticRole
import app.androidrik.rikkahub.data.scheduled.captureRunEvidence

/** In-flight evidence only. A failed write stays retryable; a 0-row write stops tracking that run in this turn. */
internal class ScheduledMemoryEvidence(
    private val updateMemoryEvidence: suspend (runId: String, state: String, receipts: String) -> Int,
) {
    suspend fun recordScheduledMemorySync(
        session: ConversationSession,
        messages: List<UIMessage>,
        available: Boolean,
        turn: ConversationTurn,
    ) {
        if (session.currentTurn !== turn) return
        val owner = turn.owner
        val trigger = messages.lastOrNull { it.semanticRole == MessageRole.USER }?.annotations
            ?.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>()?.lastOrNull()
        val runId = if (owner.startsWith("sched:")) owner.removePrefix("sched:") else trigger?.runId ?: return
        if (turn.isScheduledMemoryTrackingStopped(runId)) return
        val evidence = captureRunEvidence(runId, messages, available, finished = false)
        val snapshot = ScheduledMemoryEvidenceSnapshot(runId, evidence.memorySync, evidence.receipts)
        if (turn.lastScheduledMemoryEvidence != snapshot) {
            if (updateMemoryEvidence(runId, snapshot.state, snapshot.receipts) > 0) {
                turn.lastScheduledMemoryEvidence = snapshot
            } else {
                turn.stopScheduledMemoryTracking(runId)
            }
        }
    }
}
