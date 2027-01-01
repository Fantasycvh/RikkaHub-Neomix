package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import org.junit.Assert.*
import org.junit.Test

class FollowUpPolicyExecutionTest {
    @Test fun oldGrantsAndUnboundedOrAlreadyConsumedGrants() {
        val old = SchedulePayload.decode("""{"runAt":1,"memoryFollowUp":{
            "assistantId":"a","storeId":"s","memoryId":"m","expiresAt":2}}""")
        assertNull(old.memoryFollowUp!!.policy)
        val hour = 3_600_000L
        val policy = FollowUpPolicy(2, 6)
        policy.validateNew(1, 90 * 24 * hour + 1)
        assertTrue(runCatching { policy.validateNew(1, 90 * 24 * hour + 2) }.isFailure)
        assertTrue(runCatching { policy.validateNew(1, 6 * hour + 1) }.isFailure)
        assertTrue(runCatching { policy.afterSuccess("r", false).validateNew(1, 8 * hour) }.isFailure)
        assertTrue(runCatching { FollowUpPolicy(11, 6) }.isFailure)
        assertTrue(runCatching { FollowUpPolicy(2, 5) }.isFailure)
    }

    @Test fun noReplyDoublesTheIntervalUpToFourTimesAndThenResets() {
        var policy = FollowUpPolicy(8, 24)
        for ((i, factor) in listOf(1, 2, 4, 4, 1, 2).withIndex()) {
            policy = policy.afterSuccess("run-$i", replied = i == 4)
            assertEquals(factor * 86_400_000L, policy.delayMillis)
        }
    }

    @Test fun onlyUserInputAfterTheExactProactiveTurnCounts() {
        val policy = FollowUpPolicy(5, 24).afterSuccess("last", false)
        val text = UIMessage.user("收到")
        val trigger = text.copy(isSynthetic = true,
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger("last", proactive = true)))
        val history = listOf(text, trigger, UIMessage.assistant("有进展吗？"), text.copy(isSynthetic = true))
        assertFalse(policy.repliedSinceLastQuestion(history))
        assertTrue(policy.repliedSinceLastQuestion(history + text))
        assertFalse(policy.repliedSinceLastQuestion(listOf(text)))
        assertFalse(policy.repliedSinceLastQuestion(history + text.copy(isContextCheckpoint = true)))
        assertFalse(policy.repliedSinceLastQuestion(history + trigger.copy(isSynthetic = false)))
    }
}
