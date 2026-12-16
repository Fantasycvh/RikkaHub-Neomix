package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ToolCallLoopGuard
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-session-stop-2026-12-17 P22 · 使用真实注册表、任务和队列验证完成顺序。 */
class ChatSessionLifecycleTest {
    private val id = Uuid.random()
    private val events = mutableListOf<String>()
    private var settings = Settings(assistants = listOf(Assistant(id = Uuid.random())))

    private fun lifecycle(scope: CoroutineScope): ChatSessionLifecycle {
        lateinit var lifecycle: ChatSessionLifecycle
        lifecycle = ChatSessionLifecycle(
            appScope = scope,
            currentSettings = { settings },
            getOrCreateSession = { key ->
                events += "lookup"
                lifecycle.getOrCreateUnderServiceLock(key)
            },
            onTurnCancelled = { events += "cancel:$it" },
            approvalMessage = { "approval" },
            dispatchNextQueuedMessage = { events += "dispatch" },
            notifyNoticeDelivery = { events += "notice" },
            maybePreCompress = { events += "compress" },
        )
        assertTrue(events.isEmpty())
        return lifecycle
    }

    @Test
    fun cancelledAuxiliaryJobReleasesOnlyItsOwnReferenceAndRecreationUsesNewSettings() = runTest {
        val lifecycle = lifecycle(this)
        lifecycle.addConversationReference(id)
        val original = lifecycle.sessions.getValue(id)
        val originalAssistantId = settings.assistants.single().id
        assertEquals(originalAssistantId, original.state.value.assistantId)
        settings = settings.copy(assistants = listOf(Assistant(id = Uuid.random())))
        val job = lifecycle.launchWithConversationReference(id) {
            events += "start"
            awaitCancellation()
        }
        runCurrent()
        assertEquals(listOf("lookup", "notice", "lookup", "notice", "start"), events)
        job.cancel()
        job.join()
        advanceTimeBy(5_000)
        runCurrent()
        assertSame(original, lifecycle.sessions[id])
        lifecycle.removeConversationReference(id)
        advanceTimeBy(5_000)
        runCurrent()
        assertNull(lifecycle.sessions[id])
        assertEquals(settings.assistants.single().id, lifecycle.getOrCreateUnderServiceLock(id).state.value.assistantId)
        lifecycle.cleanup().getOrThrow()
    }

    @Test
    fun existingSessionKeepsItsAssistantButReadsTheLatestGuardSettings() = runTest {
        val lifecycle = lifecycle(this)
        val session = lifecycle.getOrCreateUnderServiceLock(id)
        val originalAssistantId = settings.assistants.single().id
        settings = settings.copy(assistants = listOf(Assistant(id = Uuid.random())), loopGuardRepeatLimit = 1)
        assertTrue(session.toolLoopGuard.record("tool", "input") is ToolCallLoopGuard.Verdict.Loop)
        settings = settings.copy(loopGuardEnabled = false)
        assertEquals(ToolCallLoopGuard.Verdict.Continue, session.toolLoopGuard.record("tool", "input"))
        assertEquals(originalAssistantId, session.state.value.assistantId)
        lifecycle.cleanup().getOrThrow()
    }

    @Test
    fun pendingApprovalFailsWaitersBeforeDispatchThenNotifiesAndPrecompresses() = runTest {
        val lifecycle = lifecycle(this)
        val session = lifecycle.getOrCreateUnderServiceLock(id)
        val pending = UIMessagePart.Tool("call", "name", "{}", approvalState = ToolApprovalState.Pending)
        val node = UIMessage.assistant("").copy(parts = listOf(pending)).toMessageNode()
        session.state.value = Conversation.ofId(id, messages = listOf(node))
        val reply = CompletableDeferred<String?>()
        session.messageQueue.enqueue(listOf(UIMessagePart.Text("later")), reply = reply)
        val job = Job()
        session.setJob(job)
        job.complete()
        assertTrue(reply.isCompleted)
        assertEquals("approval", runCatching { reply.await() }.exceptionOrNull()?.message)
        assertFalse(session.messageQueue.state.value.paused)
        assertTrue(events.isEmpty())
        runCurrent()
        assertEquals(listOf("dispatch", "notice", "compress"), events)
        lifecycle.cleanup().getOrThrow()
    }

    @Test
    fun failurePausesButCancellationPreservesQueueAndNeitherPrecompresses() = runTest {
        val lifecycle = lifecycle(this)
        val session = lifecycle.getOrCreateUnderServiceLock(id)
        val failed = Job()
        session.setJob(failed)
        failed.completeExceptionally(IllegalStateException("failed"))
        assertTrue(session.messageQueue.state.value.paused)
        runCurrent()
        assertEquals(listOf("dispatch", "notice"), events)
        events.clear()
        session.messageQueue.resume()
        val cancelled = Job()
        session.setJob(cancelled)
        cancelled.cancel()
        assertFalse(session.messageQueue.state.value.paused)
        runCurrent()
        assertEquals(listOf("cancel:${session.backgroundTaskOwner}", "dispatch", "notice"), events)
        lifecycle.cleanup().getOrThrow()
    }
}
