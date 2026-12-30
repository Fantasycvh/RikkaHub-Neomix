package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.ai.GenerationNotice
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.ai.coalesceMessageUpdates
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** P21b · design-chatservice-business-boundaries-2026-12-16. Exercise real snapshots and coalesced flows. */
class ChatGenerationStreamTest {
    private val id = Uuid.random()
    private val user = UIMessage.user("prompt")
    private val reply = UIMessage.assistant("reply")
    private val trace = mutableListOf<String>()
    private val updates = mutableListOf<AppEvent.ChatGenerationUpdate>()
    private val sessions = FakeChatSessionStore(
        onPutStreamingConversation = { _, _ -> trace += "stream" },
        onPutConversation = { _, _ -> trace += "complete" },
        onSaveConversation = { _, _ -> error("stream must not save") },
    )
    private val session = sessions.getOrCreateSession(id).also {
        it.state.value = Conversation.ofId(id, messages = listOf(user.toMessageNode()))
    }

    private fun stream(sync: (suspend (List<UIMessage>) -> Unit)? = null) = ChatGenerationStream(
        sessions = sessions,
        session = session,
        senderName = "sender",
        syncScheduledMemory = sync,
        scheduleCheckpoint = { row, latest ->
            assertSame(session.state.value, row)
            trace += "checkpoint"
            if (latest != null) assertEquals(latest, row.currentMessages.last())
            assertEquals(latest?.takeIf { it.role == reply.role }?.id, session.replyMessageId.value)
        },
        emitUpdate = { trace += "update"; updates += it },
        suppressNotices = { trace += "suppress:$it" },
        reportNotice = { trace += "notice" },
    )

    @Test
    fun deltaPublishesBeforeMemorySyncAndCheckpointsOnlyAfterSyncAndReplyTracking() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val handler = stream { messages ->
            trace += "sync"
            assertEquals(listOf(user, reply), messages)
            assertEquals(messages, session.state.value.currentMessages)
            assertNull(session.replyMessageId.value)
            started.complete(Unit)
            release.await()
        }
        val job = async { handler.onChunk(GenerationChunk.Messages(listOf(reply), isDelta = true)) }
        started.await()
        assertEquals(listOf("stream", "sync"), trace)
        assertFalse(job.isCompleted)
        release.complete(Unit)
        job.await()
        assertEquals(reply.id, session.replyMessageId.value)
        assertEquals(listOf("stream", "sync", "checkpoint", "update"), trace)
        assertEquals(AppEvent.ChatGenerationUpdate(id, reply, "sender"), updates.single())
    }

    @Test
    fun approvalWaitingForItsPredecessorCannotInheritOrRepublishItsAnchor() = runTest {
        val first = kotlinx.coroutines.Job()
        val approval = kotlinx.coroutines.Job()
        session.setJob(first)
        session.publishReplyViewport(ReplyViewport(first, null, null))
        val originalStream = stream()
        originalStream.onChunk(GenerationChunk.Messages(listOf(user, reply)))
        assertEquals(ReplyViewport(first, reply.id, null), session.replyViewport.value)
        session.setJob(approval, cancelPrevious = false)
        assertNull(session.replyViewport.value)
        originalStream.onChunk(GenerationChunk.Messages(listOf(user, reply)))
        assertNull(session.replyViewport.value)
        first.complete()
        session.publishReplyViewport(ReplyViewport(approval, reply.id, reply.id))
        val resumed = stream()
        resumed.onChunk(GenerationChunk.Messages(listOf(user, reply)))
        assertTrue(requireNotNull(session.replyViewport.value).continuing)
        val next = UIMessage.assistant("after steering")
        resumed.onChunk(GenerationChunk.Messages(listOf(user, reply, UIMessage.user("more"), next)))
        assertEquals(ReplyViewport(approval, next.id, reply.id), session.replyViewport.value)
        assertFalse(requireNotNull(session.replyViewport.value).continuing)
        approval.complete()
        assertNull(session.replyViewport.value)
    }

    @Test
    fun fullSnapshotSyncUsesOriginalListAndUserTailClearsReplyId() = runTest {
        val original = listOf(user, reply)
        val handler = stream { assertSame(original, it) }
        handler.onChunk(GenerationChunk.Messages(original))
        assertEquals(reply.id, session.replyMessageId.value)
        val followUp = UIMessage.user("next")
        stream().onChunk(GenerationChunk.Messages(listOf(followUp), isDelta = true))
        assertNull(session.replyMessageId.value)
        assertEquals(followUp, updates.last().lastMessage)
    }

    @Test
    fun emptyDeltaClearsReplyIdWithoutPublishingAnUpdate() = runTest {
        session.replyMessageId.value = reply.id
        stream().onChunk(GenerationChunk.Messages(emptyList(), isDelta = true))
        assertNull(session.replyMessageId.value)
        assertEquals(listOf("stream", "checkpoint"), trace)
        assertTrue(updates.isEmpty())
    }

    @Test
    fun undeliveredTailUsesLatestTitleAndDoesNotScheduleOtherEffects() {
        val handler = stream { error("undelivered tail must not sync") }
        session.state.value = session.state.value.copy(title = "edited")
        handler.onUndelivered(GenerationChunk.Messages(listOf(reply), isDelta = true))
        assertEquals("edited", session.state.value.title)
        assertEquals(listOf(user, reply), session.state.value.currentMessages)
        assertNull(session.replyMessageId.value)
        assertEquals(listOf("stream"), trace)
    }

    @Test
    fun terminalNoticeSuppressesCurrentRootBeforeReportingAndEvictionOnlyReports() = runTest {
        val handler = stream()
        session.externalNoticeRootScope = "root"
        val terminal = GenerationChunk.Notice(GenerationNotice.ToolLoopStopped("same", 3))
        handler.onChunk(terminal)
        session.externalNoticeRootScope = null
        handler.onChunk(terminal)
        handler.onChunk(GenerationChunk.Notice(GenerationNotice.ToolOutputEvictedOnOverflow("tool", "call", 9, 2, 1)))
        assertEquals(listOf("suppress:root", "notice", "suppress:${session.backgroundTaskOwner}", "notice", "notice"), trace)
        assertEquals(listOf(user), session.state.value.currentMessages)
    }

    @Test
    fun refusalReplacesStreamedCandidateAndCancelsNotificationWithoutEmptyError() = runTest {
        val handler = stream()
        val refused = reply.copy(parts = emptyList(), finishReason = "content_filter")
        handler.onChunk(GenerationChunk.Messages(listOf(user, reply)))
        handler.onChunk(GenerationChunk.Messages(listOf(user, refused)))
        val ended = handler.finish { error("a refusal is a terminal response") }
        assertEquals(listOf(user, refused), session.state.value.currentMessages)
        assertEquals(refused, updates.last().lastMessage)
        assertNull(ended.contentPreview)
    }

    @Test
    fun emptyReplyIsRemovedBeforeErrorAndPreviewDoesNotLeakUserText() = runTest {
        val handler = stream()
        val empty = reply.copy(parts = emptyList())
        handler.onChunk(GenerationChunk.Messages(listOf(user, empty)))
        val ended = handler.finish {
            assertEquals(listOf(user), session.state.value.currentMessages)
            trace += "empty"
        }
        assertEquals(listOf("stream", "checkpoint", "update", "complete", "empty"), trace)
        assertEquals(AppEvent.ChatGenerationEnded(id, "sender", ""), ended)
    }

    @Test
    fun failedFlowDeliversFinalSnapshotBeforeCompletionAndRetainsOriginalCause() = runTest {
        val handler = stream()
        val tail = reply.copy(parts = listOf(UIMessagePart.Text("  " + "x".repeat(60))))
        val failure = GenerationPartialFailureException(IllegalStateException("partial"), listOf(user, tail))
        val result = runCatching {
            flow<GenerationChunk> {
                emit(GenerationChunk.Messages(listOf(user, reply)))
                emit(GenerationChunk.Messages(listOf(tail), coalescible = true, isDelta = true))
                throw failure
            }.coalesceMessageUpdates(onUndelivered = handler::onUndelivered)
                .onCompletion { cause ->
                    assertSame(failure, cause)
                    val ended = handler.finish { error("not empty") }
                    assertEquals("x".repeat(48), ended.contentPreview)
                    trace += "end"
                }.collect { handler.onChunk(it) }
        }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(tail, session.state.value.currentMessages.last())
        assertEquals(listOf("stream", "checkpoint", "update", "stream", "checkpoint", "update", "complete", "end"), trace)
    }

    @Test
    fun skippedStaleTurnEvidenceContinuesProcessingCurrentChunk() = runTest {
        session.beginNewTurn("sched:stale")
        val staleTurn = session.currentTurn
        session.beginNewTurn("sched:next")
        val writes = mutableListOf<Triple<String, String, String>>()
        val evidence = ScheduledMemoryEvidence { id, state, receipts -> writes += Triple(id, state, receipts); 1 }
        val handler = stream { messages ->
            evidence.recordScheduledMemorySync(session, messages, available = false, turn = staleTurn)
        }
        handler.onChunk(GenerationChunk.Messages(listOf(reply), isDelta = true))
        assertTrue(writes.isEmpty())
        assertEquals(reply.id, session.replyMessageId.value)
        assertEquals(listOf(user, reply), session.state.value.currentMessages)
        assertEquals(listOf("stream", "checkpoint", "update"), trace)
        assertEquals(AppEvent.ChatGenerationUpdate(id, reply, "sender"), updates.single())
    }

    @Test
    fun zeroRowWriteStopsTrackingAndStillProcessesCurrentAndSubsequentChunks() = runTest {
        session.beginNewTurn("sched:settled")
        val turn = session.currentTurn
        val writes = mutableListOf<Triple<String, String, String>>()
        val evidence = ScheduledMemoryEvidence { id, state, receipts -> writes += Triple(id, state, receipts); 0 }
        val handler = stream { messages ->
            evidence.recordScheduledMemorySync(session, messages, available = true, turn = turn)
        }
        handler.onChunk(GenerationChunk.Messages(listOf(reply), isDelta = true))
        val second = reply.copy(parts = listOf(UIMessagePart.Tool("t1", "memory_tool", """{"action":"create"}""")))
        handler.onChunk(GenerationChunk.Messages(listOf(second), isDelta = true))
        assertEquals(listOf(Triple("settled", "unassessed", "[]")), writes)
        assertTrue(turn.isScheduledMemoryTrackingStopped("settled"))
        assertNull(turn.lastScheduledMemoryEvidence)
        assertEquals(second.id, session.replyMessageId.value)
        assertEquals(listOf(user, second), session.state.value.currentMessages)
        assertEquals(listOf("stream", "checkpoint", "update", "stream", "checkpoint", "update"), trace)
        assertEquals(2, updates.size)
    }
}
