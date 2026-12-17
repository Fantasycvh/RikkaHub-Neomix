package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** design-chatservice-generation-scheduled-memory-2026-12-17 P27 · streaming evidence. */
class ScheduledMemoryEvidenceTest {
    private val session = FakeChatSessionStore().getOrCreateSession(Uuid.random())
    private val writes = mutableListOf<Triple<String, String, String>>()
    private val evidence = ScheduledMemoryEvidence { id, status, receipts -> writes += Triple(id, status, receipts) }
    private val trigger = UIMessage.user("run").copy(annotations = listOf(
        UIMessageAnnotation.ScheduledTrigger("first"), UIMessageAnnotation.ScheduledTrigger("last"),
    ))

    @Test fun onlyTheLatestUserCanSupplyTheFallbackAndScheduledOwnerWins() = runTest {
        val owner = session.backgroundTaskOwner
        evidence.recordScheduledMemorySync(session, listOf(trigger, UIMessage.user("next")), false, owner)
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, "sched:stale")
        assertTrue(writes.isEmpty())
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, owner)
        session.beginNewTurn("sched:override")
        evidence.recordScheduledMemorySync(session, listOf(trigger), false, session.backgroundTaskOwner)
        assertEquals(listOf("last", "override"), writes.map { it.first })
        assertTrue(writes.all { it.second == "disabled" })
    }

    @Test fun eitherReceiptOrStatusChangeRequiresAWrite() = runTest {
        suspend fun record(available: Boolean, id: String? = null) {
            val parts = id?.let { listOf(UIMessagePart.Tool(it, "memory_tool", "{}")) }.orEmpty()
            evidence.recordScheduledMemorySync(session, listOf(trigger, UIMessage.assistant("").copy(parts = parts)),
                available, session.backgroundTaskOwner)
        }
        record(false)
        record(true)
        record(true, "one")
        record(true, "one")
        record(true, "two")
        assertEquals(listOf("disabled", "unassessed", "unassessed", "unassessed"), writes.map { it.second })
        assertTrue("two" in writes.last().third)
    }

    @Test fun onlyReturnedWritesPopulateTheCacheAndOwnerIsCheckedAtEntry() = runTest {
        val owner = session.backgroundTaskOwner
        val failed = ScheduledMemoryEvidence { _, _, _ -> error("write") }
        assertEquals("write", runCatching {
            failed.recordScheduledMemorySync(session, listOf(trigger), false, owner)
        }.exceptionOrNull()?.message)
        assertNull(session.lastScheduledMemoryState)
        assertNull(session.lastScheduledMemoryReceipts)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocked = ScheduledMemoryEvidence { _, _, _ -> entered.complete(Unit); release.await() }
        val writing = async { blocked.recordScheduledMemorySync(session, listOf(trigger), false, owner) }
        entered.await()
        assertNull(session.lastScheduledMemoryState)
        session.beginNewTurn()
        release.complete(Unit)
        writing.await()
        // Existing check is before the suspend call, not after the write returns.
        assertEquals("disabled", session.lastScheduledMemoryState)
        assertEquals("[]", session.lastScheduledMemoryReceipts)
    }
}
