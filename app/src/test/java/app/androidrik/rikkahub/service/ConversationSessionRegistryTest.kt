package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P6 · service/ChatService.kt */
class ConversationSessionRegistryTest {
    /** design-chatservice-session-stop-2026-12-17 P22 · 回收期限、重获引用和队列保护。 */
    @Test
    fun idleDeadlineRestartsAfterReacquireAndRechecksQueueBeforeRemoval() = runTest {
        lateinit var sessions: ConversationSessionRegistry
        sessions = ConversationSessionRegistry { key ->
            ConversationSession(key, Conversation.ofId(key), this, onIdle = sessions::removeSession)
        }
        val original = sessions.getOrCreate(id)
        original.acquire()
        original.release()
        advanceTimeBy(4_999)
        assertSame(original, sessions.current[id])
        original.acquire()
        advanceTimeBy(1)
        runCurrent()
        assertSame(original, sessions.current[id])
        original.messageQueue.enqueue(listOf(UIMessagePart.Text("queued")))
        original.release()
        advanceTimeBy(5_000)
        runCurrent()
        assertSame(original, sessions.current[id])
        original.messageQueue.clear()
        original.acquire()
        original.release()
        advanceTimeBy(4_999)
        assertSame(original, sessions.current[id])
        advanceTimeBy(1)
        runCurrent()
        assertNull(sessions.current[id])
        assertNotSame(original, sessions.getOrCreate(id))
        sessions.cleanup().getOrThrow()
    }

    /** design-chatservice-session-stop-2026-12-17 P22 · 旧审批晚结束不能清除新 Job 或触发派发。 */
    @Test
    fun onlyCurrentJobFinishesTheTurn() = runTest {
        val completions = mutableListOf<Throwable?>()
        val session = ConversationSession(id, Conversation.ofId(id), this, onIdle = {},
            onGenerationFinished = { _, cause -> completions += cause })
        val previous = Job()
        val current = Job()
        session.setJob(previous)
        session.setJob(current, cancelPrevious = false)
        previous.completeExceptionally(IllegalStateException("late"))
        assertSame(current, session.getJob())
        assertTrue(completions.isEmpty())
        current.complete()
        assertNull(session.getJob())
        assertEquals(listOf<Throwable?>(null), completions)
        session.cleanup()
    }

    private val id = Uuid.random()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var created = 0
    private val registry = ConversationSessionRegistry { key ->
        created++
        ConversationSession(key, Conversation.ofId(key), scope, onIdle = {})
    }

    @After
    fun tearDown() {
        registry.cleanup().getOrThrow()
        scope.cancel()
    }

    @Test
    fun referencesAndQueuedMessagesProtectSameSessionUntilIdle() {
        val session = registry.getOrCreate(id)
        session.acquire()
        registry.removeSession(id)
        assertSame(session, registry.getOrCreate(id))
        session.messageQueue.enqueue(listOf(UIMessagePart.Text("later")))
        session.release()
        registry.removeSession(id)
        assertSame(session, registry.getOrCreate(id))
        assertEquals(1, created)
        session.messageQueue.clear()
        session.generationStartedAt.value = 123L
        registry.removeSession(id)
        assertNull(session.generationStartedAt.value)
        assertNull(registry.current[id])
        registry.getOrCreate(id)
        assertEquals(2, created)
    }

    @Test
    fun existingObserversSeeInsertedSessionPendingApprovalAndRemoval() = runBlocking {
        withTimeout(5_000) {
            val emissions = Channel<Map<Uuid, Long>>(Channel.UNLIMITED)
            val observer = launch { registry.getFloatingConversationIds().collect { emissions.send(it) } }
            try {
                assertTrue(emissions.receive().isEmpty())
                val session = registry.getOrCreate(id)
                val tool = UIMessagePart.Tool("id", "name", "{}", approvalState = ToolApprovalState.Pending)
                val pending = UIMessage.assistant("").copy(parts = listOf(tool)).toMessageNode()
                session.state.value = Conversation.ofId(id, messages = listOf(pending))
                var visible = emissions.receive()
                while (visible.isEmpty()) visible = emissions.receive()
                assertEquals(mapOf(id to session.turnRevision.value), visible)
                assertTrue(registry.getConversationJobs().first().isEmpty())
                registry.removeSession(id)
                assertTrue(emissions.receive().isEmpty())
            } finally {
                observer.cancel()
            }
        }
    }

    @Test
    fun activeJobPreventsIdleRemovalAndCleanupCancelsIt() = runBlocking {
        val job = Job()
        val session = registry.getOrCreate(id)
        session.setJob(job)
        registry.removeSession(id)
        assertTrue(registry.isAnyTurnProcessing())
        assertSame(job, registry.getConversationJobs().first()[id])
        assertEquals(session.turnRevision.value, registry.getFloatingConversationIds().first()[id])
        registry.cleanup().getOrThrow()
        assertTrue(job.isCancelled)
        assertFalse(registry.isAnyTurnProcessing())
        assertTrue(registry.current.isEmpty())
    }
}
