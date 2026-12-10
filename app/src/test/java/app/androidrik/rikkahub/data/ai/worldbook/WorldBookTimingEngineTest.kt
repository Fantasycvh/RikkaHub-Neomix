package app.androidrik.rikkahub.data.ai.worldbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldBookTimingEngineTest {
    private fun clock(vararg ids: String) = ids.map { WorldBookClockMessage("user", it) }

    private fun candidate(
        key: String = "book:entry",
        signature: String = "sig",
        sticky: Int = 0,
        cooldown: Int = 0,
        delay: Int = 0,
        constantActive: Boolean = false,
        keywordMatched: Boolean = true,
    ) = WorldBookTimingCandidate(key, signature, sticky, cooldown, delay, constantActive, keywordMatched)

    /** STICKY/KEYWORD/CONSTANT 才会把条目注入请求；COOLDOWN 只是冷却期内的「不可见」。 */
    private fun WorldBookTimingDecision?.isEntryActive(): Boolean =
        this == WorldBookTimingDecision.KEYWORD ||
            this == WorldBookTimingDecision.STICKY ||
            this == WorldBookTimingDecision.CONSTANT

    @Test
    fun firstKeywordMatchIsNotSwallowedByCooldown() {
        val result = WorldBookTiming.evaluate(
            candidates = listOf(candidate(cooldown = 2)),
            clock = clock("m1"),
            previous = null,
        )

        assertEquals(WorldBookTimingDecision.KEYWORD, result.decisions["book:entry"])
        assertEquals(1, result.state?.effects?.get("book:entry")?.activatedAt)
    }

    @Test
    fun stickyKeepsEntryActiveAfterKeywordLeavesHistory() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2)),
            clock = clock("m1"),
            previous = null,
        )
        val second = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2, keywordMatched = false)),
            clock = clock("m1", "m2", "m3"),
            previous = first.state,
        )

        assertEquals(WorldBookTimingDecision.STICKY, second.decisions["book:entry"])
        assertEquals(1, second.state?.effects?.get("book:entry")?.activatedAt)
    }

    @Test
    fun stickyThenCooldownThenRetrigger() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 1, cooldown = 2)),
            clock = clock("m1"),
            previous = null,
        )
        val sticky = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 1, cooldown = 2, keywordMatched = false)),
            clock = clock("m1", "m2"),
            previous = first.state,
        )
        val cooldown = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 1, cooldown = 2, keywordMatched = true)),
            clock = clock("m1", "m2", "m3"),
            previous = sticky.state,
        )
        val retrigger = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 1, cooldown = 2, keywordMatched = true)),
            clock = clock("m1", "m2", "m3", "m4", "m5"),
            previous = cooldown.state,
        )

        assertEquals(WorldBookTimingDecision.STICKY, sticky.decisions["book:entry"])
        assertEquals(WorldBookTimingDecision.COOLDOWN, cooldown.decisions["book:entry"])
        assertEquals(WorldBookTimingDecision.KEYWORD, retrigger.decisions["book:entry"])
        assertEquals(5, retrigger.state?.effects?.get("book:entry")?.activatedAt)
    }

    @Test
    fun constantActiveUsesDelayButNeverCreatesEffect() {
        val blocked = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 3, cooldown = 2, delay = 2, constantActive = true)),
            clock = clock("m1"),
            previous = null,
        )
        val active = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 3, cooldown = 2, delay = 2, constantActive = true)),
            clock = clock("m1", "m2"),
            previous = blocked.state,
        )

        assertEquals(WorldBookTimingDecision.INACTIVE, blocked.decisions["book:entry"])
        assertEquals(WorldBookTimingDecision.CONSTANT, active.decisions["book:entry"])
        assertNull(active.state)
    }

    @Test
    fun branchPrefixMismatchDropsAllEffects() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4)),
            clock = clock("m1", "m2"),
            previous = null,
        )
        val forked = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4, keywordMatched = false), candidate(key = "book:other", sticky = 2)),
            clock = clock("different", "m2", "m3"),
            previous = first.state,
        )

        assertTrue(forked.branchReset)
        assertEquals(WorldBookTimingDecision.INACTIVE, forked.decisions["book:entry"])
        assertEquals(WorldBookTimingDecision.KEYWORD, forked.decisions["book:other"])
        assertNotNull(forked.state)
        assertFalse(forked.state!!.effects.containsKey("book:entry"))
    }

    @Test
    fun suffixForkKeepsSharedActivation() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4)),
            clock = clock("m1", "m2"),
            previous = null,
        )
        val forked = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4, keywordMatched = false)),
            clock = clock("m1", "m2", "branch"),
            previous = first.state,
        )

        assertFalse(forked.branchReset)
        assertEquals(WorldBookTimingDecision.STICKY, forked.decisions["book:entry"])
    }

    @Test
    fun sameClockIsIdempotent() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2)),
            clock = clock("m1"),
            previous = null,
        )
        val repeated = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2, keywordMatched = true)),
            clock = clock("m1"),
            previous = first.state,
        )

        assertEquals(first.state, repeated.state)
        assertEquals(WorldBookTimingDecision.STICKY, repeated.decisions["book:entry"])
    }

    @Test
    fun signatureChangeInvalidatesOldEffect() {
        val first = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2, signature = "old")),
            clock = clock("m1"),
            previous = null,
        )
        val changed = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 2, signature = "new", keywordMatched = false)),
            clock = clock("m1", "m2"),
            previous = first.state,
        )

        assertEquals(WorldBookTimingDecision.INACTIVE, changed.decisions["book:entry"])
        assertNull(changed.state)
    }

    @Test
    fun kelivoVectorDelayStickyCooldownSequenceAndRetryIdempotence() {
        val candidates = listOf(candidate(sticky = 3, cooldown = 2, delay = 2))
        var state: WorldBookTimingState? = null
        val active = mutableListOf<Boolean>()

        repeat(8) { index ->
            val history = clock(*(1..index + 1).map { "m$it" }.toTypedArray())
            val result = WorldBookTiming.evaluate(candidates, history, state)
            active += result.decisions["book:entry"].isEntryActive()

            // Same clock evaluated twice (UI retry / recomposition) must not advance timing.
            // A retry re-enters via the persisted effect, so the decision label becomes STICKY;
            // what matters is visibility parity and an unchanged state.
            val retry = WorldBookTiming.evaluate(candidates, history, result.state)
            assertEquals(
                result.decisions["book:entry"].isEntryActive(),
                retry.decisions["book:entry"].isEntryActive(),
            )
            assertEquals(result.state, retry.state)
            state = retry.state
        }

        // delay 挡住第 1 条；sticky 覆盖 3 条；cooldown 2 条不可见；冷却结束后重新命中
        assertEquals(listOf(false, true, true, true, true, false, false, true), active)
    }

    @Test
    fun cooldownOnlyEntryAllowsTriggerRequestAndRetryWindow() {
        val candidates = listOf(candidate(cooldown = 2))
        val active = mutableListOf<Boolean>()
        var state: WorldBookTimingState? = null

        for (count in 1..4) {
            val history = clock(*(1..count).map { "m$it" }.toTypedArray())
            val result = WorldBookTiming.evaluate(candidates, history, state)
            active += result.decisions["book:entry"].isEntryActive()
            state = result.state
        }

        assertEquals(listOf(true, false, false, true), active)
    }

    @Test
    fun keywordDelayGatesFreshActivationAndRepeatedMatchesKeepOriginalActivation() {
        val blocked = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4, delay = 2)),
            clock = clock("m1"),
            previous = null,
        )
        assertEquals(WorldBookTimingDecision.INACTIVE, blocked.decisions["book:entry"])
        assertNull(blocked.state)

        val activated = WorldBookTiming.evaluate(
            candidates = listOf(candidate(sticky = 4, delay = 2)),
            clock = clock("m1", "m2"),
            previous = blocked.state,
        )
        assertEquals(WorldBookTimingDecision.KEYWORD, activated.decisions["book:entry"])
        assertEquals(2, activated.state?.effects?.get("book:entry")?.activatedAt)

        // 已经激活后重复命中只延长可见窗口，不刷新 activatedAt（否则 sticky 永不结束）
        for (count in 3..4) {
            val repeated = WorldBookTiming.evaluate(
                candidates = listOf(candidate(sticky = 4, delay = 2)),
                clock = clock(*(1..count).map { "m$it" }.toTypedArray()),
                previous = activated.state,
            )
            assertEquals(WorldBookTimingDecision.STICKY, repeated.decisions["book:entry"])
            assertEquals(2, repeated.state?.effects?.get("book:entry")?.activatedAt)
        }
    }
}
