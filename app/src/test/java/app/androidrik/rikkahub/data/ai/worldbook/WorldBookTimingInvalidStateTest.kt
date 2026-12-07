package app.androidrik.rikkahub.data.ai.worldbook

import org.junit.Assert.*
import org.junit.Test

class WorldBookTimingInvalidStateTest {
    private val clock = listOf(WorldBookClockMessage("user", "stable-id"))
    private val candidate = WorldBookTimingCandidate("book:entry", "sig", sticky = 5)

    @Test fun unsupportedVersionAndNegativeClockMetadataDiscardState() {
        val initial = WorldBookTiming.evaluate(listOf(candidate.copy(keywordMatched = true)), clock, null).state!!
        for (invalid in listOf(initial.copy(version = 99), initial.copy(messageCount = -1))) {
            val result = WorldBookTiming.evaluate(listOf(candidate), clock, invalid)
            assertTrue(result.branchReset)
            assertNull(result.state)
        }
    }

    @Test fun activationInTheFutureDoesNotHoldAnEntry() {
        val state = WorldBookTimingState(messageCount = 1, historyHash = WorldBookTiming.historyHash(clock),
            effects = mapOf(candidate.key to WorldBookTimingEffect("sig", Int.MAX_VALUE)))
        val result = WorldBookTiming.evaluate(listOf(candidate), clock, state)
        assertNull(result.state)
        assertEquals(WorldBookTimingDecision.INACTIVE, result.decisions[candidate.key])
    }

    @Test fun signaturesRespectFieldAndListBoundaries() {
        assertNotEquals(WorldBookTiming.signature("a", "bc"), WorldBookTiming.signature("ab", "c"))
        assertEquals(WorldBookTiming.signature("a", "bc"), WorldBookTiming.signature("a", "bc"))
        assertNotEquals(WorldBookTiming.historyHash(clock), WorldBookTiming.historyHash(clock.map { it.copy(role = "assistant") }))
        assertNotEquals(WorldBookTiming.historyHash(clock), WorldBookTiming.historyHash(clock.map { it.copy(messageId = "other-id") }))
    }
}
