package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/**
 * design-chatservice-generation-scheduled-memory-2026-12-17 P27 · streaming evidence;
 * design-scheduled-memory-evidence-isolation-2026-12-17 P32a · per-turn cache isolation.
 */
class ScheduledMemoryEvidenceTest {
    private val store = FakeChatSessionStore()
    private val session = store.getOrCreateSession(Uuid.random())
    private val writes = mutableListOf<Triple<String, String, String>>()
    private val evidence = ScheduledMemoryEvidence { id, status, receipts -> writes += Triple(id, status, receipts) }
    private val trigger = UIMessage.user("run").copy(annotations = listOf(
        UIMessageAnnotation.ScheduledTrigger("first"), UIMessageAnnotation.ScheduledTrigger("last"),
    ))

    @Test fun onlyTheLatestUserCanSupplyTheFallbackAndScheduledOwnerWins() = runTest {
        val turn = session.currentTurn
        evidence.recordScheduledMemorySync(session, listOf(trigger, UIMessage.user("next")), false, turn)
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, ConversationTurn("sched:stale"))
        assertTrue(writes.isEmpty())
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, turn)
        session.beginNewTurn("sched:override")
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, session.currentTurn)
        assertEquals(listOf("last", "override"), writes.map { it.first })
        assertTrue(writes.all { it.second == "disabled" })
    }

    @Test fun eitherReceiptOrStatusChangeRequiresAWrite() = runTest {
        suspend fun record(available: Boolean, id: String? = null) {
            val parts = id?.let { listOf(UIMessagePart.Tool(it, "memory_tool", "{}")) }.orEmpty()
            evidence.recordScheduledMemorySync(
                session,
                listOf(trigger, UIMessage.assistant("").copy(parts = parts)),
                available,
                session.currentTurn,
            )
        }
        record(false)
        record(true)
        record(true, "one")
        record(true, "one")
        record(true, "two")
        assertEquals(listOf("disabled", "unassessed", "unassessed", "unassessed"), writes.map { it.second })
        assertTrue("two" in writes.last().third)
    }

    @Test fun failedAndCancelledWritesLeaveTurnCacheRetryableBeforeReturn() = runTest {
        val turn = session.currentTurn
        var failNext = true
        val flakey = ScheduledMemoryEvidence { id, status, receipts ->
            if (failNext) error("write")
            writes += Triple(id, status, receipts)
        }
        assertEquals("write", runCatching {
            flakey.recordScheduledMemorySync(session, listOf(trigger), false, turn)
        }.exceptionOrNull()?.message)
        assertNull(turn.lastScheduledMemoryEvidence)
        failNext = false
        flakey.recordScheduledMemorySync(session, listOf(trigger), false, turn)
        assertEquals(listOf(Triple("last", "disabled", "[]")), writes)
        assertEquals(ScheduledMemoryEvidenceSnapshot("last", "disabled", "[]"), turn.lastScheduledMemoryEvidence)

        session.beginNewTurn("sched:cancel-test")
        val cancelTurn = session.currentTurn
        val entered = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        var blockOnWrite = true
        val cancellable = ScheduledMemoryEvidence { id, status, receipts ->
            if (blockOnWrite) {
                entered.complete(Unit)
                never.await()
            }
            writes += Triple(id, status, receipts)
        }
        val writing = async {
            cancellable.recordScheduledMemorySync(session, listOf(UIMessage.user("c")), false, cancelTurn)
        }
        entered.await()
        assertNull(cancelTurn.lastScheduledMemoryEvidence)
        writing.cancelAndJoin()
        assertNull(cancelTurn.lastScheduledMemoryEvidence)

        blockOnWrite = false
        cancellable.recordScheduledMemorySync(session, listOf(UIMessage.user("c")), false, cancelTurn)
        assertEquals(
            listOf(Triple("last", "disabled", "[]"), Triple("cancel-test", "disabled", "[]")),
            writes,
        )
        assertEquals(
            ScheduledMemoryEvidenceSnapshot("cancel-test", "disabled", "[]"),
            cancelTurn.lastScheduledMemoryEvidence,
        )
    }

    @Test fun cancellationExceptionPropagatesAndLeavesTurnCacheUnset() = runTest {
        session.beginNewTurn("sched:prop")
        val turn = session.currentTurn
        val throwing = ScheduledMemoryEvidence { _, _, _ -> throw CancellationException("cancelled") }
        val error = runCatching {
            throwing.recordScheduledMemorySync(session, listOf(UIMessage.user("x")), false, turn)
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertNull(turn.lastScheduledMemoryEvidence)
    }

    @Test fun sequentialTurnSwitchWritesOncePerTurn() = runTest {
        session.beginNewTurn("sched:A")
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("a")), false, session.currentTurn)
        session.beginNewTurn("sched:B")
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), false, session.currentTurn)
        assertEquals(
            listOf(Triple("A", "disabled", "[]"), Triple("B", "disabled", "[]")),
            writes,
        )
    }

    @Test fun lateWriteAfterTurnSwitchDoesNotSkipNextTurnSameEvidence() = runTest {
        session.beginNewTurn("sched:A")
        val turnA = session.currentTurn
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val gated = ScheduledMemoryEvidence { id, status, receipts ->
            writes += Triple(id, status, receipts)
            if (id == "A") {
                entered.complete(Unit)
                release.await()
            }
        }
        val jobA = async { gated.recordScheduledMemorySync(session, listOf(UIMessage.user("a")), false, turnA) }
        entered.await()
        assertNull(turnA.lastScheduledMemoryEvidence)
        session.beginNewTurn("sched:B")
        val turnB = session.currentTurn
        release.complete(Unit)
        jobA.await()
        assertEquals(ScheduledMemoryEvidenceSnapshot("A", "disabled", "[]"), turnA.lastScheduledMemoryEvidence)
        assertNull(turnB.lastScheduledMemoryEvidence)

        gated.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), false, turnB)
        gated.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), false, turnB)
        assertEquals(
            listOf(Triple("A", "disabled", "[]"), Triple("B", "disabled", "[]")),
            writes,
        )
    }

    @Test fun lateWriteAfterNewTurnWriteDoesNotCauseDuplicateWrite() = runTest {
        session.beginNewTurn("sched:A")
        val turnA = session.currentTurn
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val gated = ScheduledMemoryEvidence { id, status, receipts ->
            writes += Triple(id, status, receipts)
            if (id == "A") {
                entered.complete(Unit)
                release.await()
            }
        }
        val jobA = async { gated.recordScheduledMemorySync(session, listOf(UIMessage.user("a")), false, turnA) }
        entered.await()
        session.beginNewTurn("sched:B")
        val turnB = session.currentTurn
        gated.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), true, turnB)
        release.complete(Unit)
        jobA.await()
        assertEquals(ScheduledMemoryEvidenceSnapshot("A", "disabled", "[]"), turnA.lastScheduledMemoryEvidence)
        assertEquals(ScheduledMemoryEvidenceSnapshot("B", "unassessed", "[]"), turnB.lastScheduledMemoryEvidence)

        gated.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), true, turnB)
        assertEquals(
            listOf(Triple("A", "disabled", "[]"), Triple("B", "unassessed", "[]")),
            writes,
        )
    }

    @Test fun sameOwnerReuseIsolatesTurnsAndBlocksStaleFirstEntry() = runTest {
        session.beginNewTurn("sched:A")
        val turnA1 = session.currentTurn
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var blockFirst = true
        val gated = ScheduledMemoryEvidence { id, status, receipts ->
            writes += Triple(id, status, receipts)
            if (blockFirst) {
                blockFirst = false
                entered.complete(Unit)
                release.await()
            }
        }
        val jobA1 = async { gated.recordScheduledMemorySync(session, listOf(UIMessage.user("a1")), false, turnA1) }
        entered.await()
        session.beginNewTurn("sched:A")
        val turnA2 = session.currentTurn
        assertNotSame(turnA1, turnA2)
        release.complete(Unit)
        jobA1.await()
        gated.recordScheduledMemorySync(session, listOf(UIMessage.user("a2")), false, turnA2)
        assertEquals(
            listOf(Triple("A", "disabled", "[]"), Triple("A", "disabled", "[]")),
            writes,
        )

        // Stale turn entering for the first time after turn switch must write zero times even with same owner.
        writes.clear()
        val staleDiffOwner = session.currentTurn
        session.beginNewTurn("sched:B")
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("late1")), false, staleDiffOwner)
        val staleSameOwner = session.currentTurn
        session.beginNewTurn("sched:B")
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("late2")), false, staleSameOwner)
        assertTrue(writes.isEmpty())
    }

    @Test fun lateWriteDoesNotSkipSubsequentOrdinaryTurnFallback() = runTest {
        session.beginNewTurn("sched:A")
        val turnA = session.currentTurn
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val gated = ScheduledMemoryEvidence { id, status, receipts ->
            writes += Triple(id, status, receipts)
            if (id == "A") {
                entered.complete(Unit)
                release.await()
            }
        }
        val jobA = async { gated.recordScheduledMemorySync(session, listOf(UIMessage.user("a")), false, turnA) }
        entered.await()
        session.beginNewTurn()
        val ordinaryTurn = session.currentTurn
        release.complete(Unit)
        jobA.await()
        gated.recordScheduledMemorySync(session, listOf(trigger), false, ordinaryTurn)
        assertEquals(
            listOf(Triple("A", "disabled", "[]"), Triple("last", "disabled", "[]")),
            writes,
        )
    }

    @Test fun sameTurnOrdinaryFallbackToDifferentRunIdWritesEachRunIdOnce() = runTest {
        session.beginNewTurn()
        val turn = session.currentTurn
        val msgR1 = UIMessage.user("u1").copy(annotations = listOf(UIMessageAnnotation.ScheduledTrigger("r1")))
        val msgR2 = UIMessage.user("u2").copy(annotations = listOf(UIMessageAnnotation.ScheduledTrigger("r2")))
        evidence.recordScheduledMemorySync(session, listOf(msgR1), false, turn)
        evidence.recordScheduledMemorySync(session, listOf(msgR1, msgR2), false, turn)
        evidence.recordScheduledMemorySync(session, listOf(msgR1, msgR2), false, turn)
        assertEquals(
            listOf(Triple("r1", "disabled", "[]"), Triple("r2", "disabled", "[]")),
            writes,
        )
    }

    @Test fun approvalResumeAndGroupSpeakerSwitchPreserveDedupWhileNewSessionStartsClean() = runTest {
        session.beginNewTurn("sched:keep")
        val turn = session.currentTurn
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("u")), false, turn)
        // Approval resume (same turn, no beginNewTurn)
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("u")), false, session.currentTurn)
        // Group speaker switch (retains currentTurn)
        session.beginGroupSpeakerTurn()
        assertSame(turn, session.currentTurn)
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("u")), false, session.currentTurn)
        assertEquals(listOf(Triple("keep", "disabled", "[]")), writes)

        // State change within the preserved turn still writes.
        evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("u")), true, session.currentTurn)
        assertEquals(
            listOf(Triple("keep", "disabled", "[]"), Triple("keep", "unassessed", "[]")),
            writes,
        )

        // A fresh session instance for the same conversation ID does not inherit the old cache.
        val freshSession = FakeChatSessionStore().getOrCreateSession(session.id)
        freshSession.beginNewTurn("sched:keep")
        assertNotSame(turn, freshSession.currentTurn)
        evidence.recordScheduledMemorySync(freshSession, listOf(UIMessage.user("u")), true, freshSession.currentTurn)
        assertEquals(
            listOf(
                Triple("keep", "disabled", "[]"),
                Triple("keep", "unassessed", "[]"),
                Triple("keep", "unassessed", "[]"),
            ),
            writes,
        )
    }
}
