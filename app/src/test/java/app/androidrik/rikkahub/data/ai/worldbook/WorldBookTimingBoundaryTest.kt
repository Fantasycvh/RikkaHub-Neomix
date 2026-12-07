package app.androidrik.rikkahub.data.ai.worldbook

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

/** Boundary contracts from design-worldbook-timing-state: D2, D4, D5 and section 11. */
class WorldBookTimingBoundaryTest {
    private fun clock(count: Int) = (1..count).map { WorldBookClockMessage("user", "m$it") }
    private fun candidate(sticky: Int, cooldown: Int, matched: Boolean = false) =
        WorldBookTimingCandidate("book:entry", "sig", sticky, cooldown, keywordMatched = matched)

    @Test fun allStickyCooldownCombinationsRespectInclusiveBoundaries() {
        for ((sticky, cooldown) in listOf(0 to 0, 2 to 0, 0 to 2, 2 to 2)) {
            val first = WorldBookTiming.evaluate(listOf(candidate(sticky, cooldown, true)), clock(1), null)
            assertEquals(WorldBookTimingDecision.KEYWORD, first.decisions["book:entry"])
            if (sticky == 0 && cooldown == 0) assertNull(first.state)
            for (elapsed in 0..(sticky + cooldown + 1)) {
                val result = WorldBookTiming.evaluate(listOf(candidate(sticky, cooldown)), clock(1 + elapsed), first.state)
                val expected = when {
                    sticky == 0 && cooldown == 0 -> WorldBookTimingDecision.INACTIVE
                    elapsed <= sticky -> WorldBookTimingDecision.STICKY
                    elapsed <= sticky + cooldown -> WorldBookTimingDecision.COOLDOWN
                    else -> WorldBookTimingDecision.INACTIVE
                }
                assertEquals("sticky=$sticky cooldown=$cooldown elapsed=$elapsed", expected, result.decisions["book:entry"])
                if (elapsed > sticky + cooldown) assertNull(result.state)
            }
        }
    }

    @Test fun deletionOrDisablingAllEntriesPrunesEffectsAndNotifiesOnce() {
        var callbacks = 0
        val session = WorldBookTimingSession(clock(1)) { callbacks++ }
        session.evaluate(listOf(candidate(2, 0, true)))
        assertEquals(1, callbacks)
        session.evaluate(listOf(candidate(2, 0, true)))
        assertEquals(1, callbacks)
        assertNull(session.evaluate(emptyList()).state)
        assertEquals(2, callbacks)
        session.evaluate(emptyList())
        assertEquals(2, callbacks)
    }

    @Test fun historyRollbackDiscardsEffects() {
        val first = WorldBookTiming.evaluate(listOf(candidate(8, 0, true)), clock(3), null)
        val rollback = WorldBookTiming.evaluate(listOf(candidate(8, 0)), clock(2), first.state)
        assertTrue(rollback.branchReset)
        assertNull(rollback.state)
    }

    @Test fun constantConversionClearsOldTimerWithoutMatchingKeywords() {
        val first = WorldBookTiming.evaluate(listOf(candidate(8, 0, true)), clock(1), null)
        val constant = candidate(8, 0).copy(constantActive = true, delay = 2)
        val blocked = WorldBookTiming.evaluate(listOf(constant), clock(1), first.state)
        assertNull(blocked.state)
        assertEquals(WorldBookTimingDecision.INACTIVE, blocked.decisions[constant.key])
        val active = WorldBookTiming.evaluate(listOf(constant), clock(2), blocked.state)
        assertNull(active.state)
        assertEquals(WorldBookTimingDecision.CONSTANT, active.decisions[constant.key])
    }

    @Test fun extremeDurationsDoNotOverflowIntoImmediateExpiry() {
        val entry = candidate(Int.MAX_VALUE, Int.MAX_VALUE, true)
        val first = WorldBookTiming.evaluate(listOf(entry), clock(1), null)
        val next = WorldBookTiming.evaluate(listOf(entry.copy(keywordMatched = false)), clock(2), first.state)
        assertEquals(WorldBookTimingDecision.STICKY, next.decisions[entry.key])
    }

    @Test fun clockExcludesSystemToolsSyntheticSummariesAndEmptyAssistantPlaceholders() {
        val user = UIMessage.user("hello")
        val reply = UIMessage.assistant("answer")
        val messages = listOf(user, UIMessage.system("summary"),
            UIMessage(role = MessageRole.TOOL, parts = listOf(UIMessagePart.Text("tool"))),
            UIMessage.user("summary").copy(isSynthetic = true), UIMessage.assistant(""), reply)
        assertEquals(listOf(user.id.toString(), reply.id.toString()), WorldBookTiming.clockFor(messages).map { it.messageId })
        assertEquals(WorldBookTiming.clockFor(listOf(user)), WorldBookTiming.clockFor(listOf(user.copy(parts = listOf(UIMessagePart.Text("edited"))))))
    }
}
