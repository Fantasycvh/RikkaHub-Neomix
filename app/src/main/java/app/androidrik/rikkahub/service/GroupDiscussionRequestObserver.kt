package app.androidrik.rikkahub.service

import app.androidrik.ai.core.TokenUsage
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.model.GroupDiscussionLedger
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import kotlinx.coroutines.CancellationException

/** Cancellation semantics bypass provider retries and fallback without cancelling the caller's job. */
internal class GroupDiscussionBudgetExceeded(val reason: GroupDiscussionStopReason) : CancellationException(reason.label)

internal class GroupDiscussionRequestObserver(
    private val ledger: GroupDiscussionLedger,
    private val onUsageChanged: () -> Unit = {},
) : ProviderRequestObserver {
    override fun beforeRequest() {
        synchronized(ledger) {
            ledger.exhaustedReason(requireTurnSlot = false)?.let { throw GroupDiscussionBudgetExceeded(it) }
            // Reserve before calling the provider, even if that attempt subsequently fails.
            ledger.recordMemberStepDelta(1, 0)
        }
        onUsageChanged()
    }

    override fun afterRequest(usage: TokenUsage?, estimatedTokens: Int) {
        val reported = usage?.let { it.promptTokens.toLong() + it.completionTokens }
        val tokens = reported?.takeIf { it > 0 } ?: estimatedTokens.toLong()
        ledger.recordMemberStepDelta(0, tokens.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
        onUsageChanged()
    }
}
