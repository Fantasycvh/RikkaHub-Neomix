package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isInterruptedNotice
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.workspace.WorkspaceTaskSnapshot
import app.androidrik.workspace.WorkspaceTaskStatus
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-session-stop-2026-12-17 P26 · 使用真实的会话、互斥锁与 Job，控制交接、取消和保存。 */
class GenerationStopCoordinatorTest {
    private val id = Uuid.random()
    private val pending = UIMessagePart.Tool("call", "ask_user", "{}", approvalState = ToolApprovalState.Pending)
    private val message = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Text("partial"), pending))
    private val trace = mutableListOf<String>()
    private val saves = mutableListOf<Conversation>()
    private val memory = FakeChatSessionStore(onPutConversation = { _, _ -> trace += "merge" })
    private val session = memory.getOrCreateSession(id).also {
        it.state.value = Conversation.ofId(id, messages = listOf(MessageNode.of(message)))
        it.externalNoticeRootScope = "root"
    }
    private val owner = session.backgroundTaskOwner
    private var failSave = 0
    private var duringConversion: suspend () -> Unit = {}
    private var afterSuppress: suspend () -> Unit = {}
    private val store = object : ChatSessionStore by memory {
        override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) {
            trace += "save"
            saves += conversation
            if (saves.size == failSave) error("failed save $failSave")
            memory.saveConversation(conversationId, conversation)
        }
    }

    private val handoff = object : TurnTaskHandoff {
        override fun markRetained(owner: String): List<String> {
            assertTrue(Thread.holdsLock(session))
            assertTrue(session.messageQueue.state.value.paused)
            assertTrue(session.getJob()?.isActive == true)
            trace += "mark:$owner"
            return listOf("registered")
        }

        override suspend fun retainNotices(owner: String): List<WorkspaceTaskSnapshot> {
            assertFalse(Thread.holdsLock(session))
            assertNull(session.getJob())
            trace += "retain:$owner"
            return listOf(WorkspaceTaskSnapshot("task", "/root", "cmd", "", WorkspaceTaskStatus.RUNNING,
                null, "", "", 0, 0, false, 0, null, noticeEventId = "seen"))
        }

        override suspend fun unreceiptedRuns(
            owner: String, retained: List<String>, receipted: Set<String>,
        ): List<String> {
            assertEquals(listOf("registered"), retained)
            assertEquals(setOf("existing"), receipted)
            trace += "runs:$owner"
            return retained
        }
    }

    private val coordinator = GenerationStopCoordinator(
        sessions = store,
        turnTasks = handoff,
        suppressNotices = { trace += "suppress:$it" },
        suppressAndPersist = {
            assertFalse(Thread.holdsLock(session))
            assertTrue(session.immediateSendMutex.isLocked)
            assertTrue(session.messageQueue.state.value.paused)
            trace += "persist:$it"
            afterSuppress()
        },
        requestNoticeDelivery = { trace += "notify" },
        killBackgroundTasksOfCancelledTurn = { trace += "kill:$it" },
        interruptionNotice = { "interrupted" },
        convertInlineImage = {
            trace += "convert"
            duringConversion()
            it
        },
    )

    private suspend fun stop(persist: Boolean = true, preserve: Boolean = false) = withTimeout(5_000) {
        session.immediateSendMutex.withLock {
            session.withRefSuspend {
                coordinator.stopGenerationLocked(session, persist, InterruptReason.UserCancelled, preserve)
            }
        }
    }

    /** commit-refactor-audit-2027-01-01 §3 第一批 B：降档覆盖停轮与落库，异常仍唤醒，升档不交接。 */
    @Test
    fun permissionChangeOrdersStopPersistenceAndNotificationEvenOnFailure() = runTest {
        fun change(downgrade: Boolean, failAt: String? = null): List<String> {
            val events = mutableListOf<String>()
            val failure = IllegalStateException("failed $failAt")
            fun record(stage: String) {
                events += "$stage:${session.taskHandoffInProgress}"
                if (stage == failAt) throw failure
            }
            val result = runCatching {
                session.changePermissionLocked(
                    downgrade = downgrade,
                    stop = { record("stop") },
                    persist = { record("persist") },
                    requestDelivery = { record("notify") },
                )
            }
            if (failAt == null) result.getOrThrow() else assertSame(failure, result.exceptionOrNull())
            assertFalse(session.taskHandoffInProgress)
            return events
        }

        session.immediateSendMutex.withLock {
            assertEquals(listOf("persist:false"), change(downgrade = false))
            val complete = listOf("stop:true", "persist:true", "notify:false")
            assertEquals(complete, change(downgrade = true))
            assertEquals(complete, change(downgrade = true, failAt = "persist"))
            assertEquals(listOf("stop:true", "notify:false"), change(downgrade = true, failAt = "stop"))
        }
    }

    @Test
    fun idleDowngradeLeavesQueueAndHistoryAlone() = runTest {
        session.state.value = Conversation.ofId(id, messages = listOf(MessageNode.of(UIMessage.assistant("done"))))
        session.immediateSendMutex.withLock { coordinator.stopForPermissionDowngradeLocked(session) }
        assertTrue(trace.isEmpty())
        assertFalse(session.messageQueue.state.value.paused)
    }

    @Test
    fun noJobClosesPendingApprovalBeforeCancellationAndFinalSave() = runTest {
        stop()
        assertEquals(listOf("suppress:root", "persist:root", "save", "kill:$owner", "convert", "save"), trace)
        assertFalse(saves.first().currentMessages.single().parts.any { it.isInterruptedNotice })
        val stored = memory.db.getValue(id).currentMessages.single()
        assertTrue(stored.parts.last().isInterruptedNotice)
        assertEquals(ToolApprovalState.Denied(InterruptReason.UserCancelled.approvalReason), stored.getTools().single().approvalState)
        assertFalse(session.isInUse)
        stop(persist = false)
        assertEquals(2, saves.size)
    }

    @Test
    fun pendingSaveFailurePropagatesAndPreventsFinalSave() = runTest {
        failSave = 1
        assertEquals("failed save 1", runCatching { stop() }.exceptionOrNull()?.message)
        assertEquals(listOf("suppress:root", "persist:root", "save"), trace)
        assertTrue(memory.db.isEmpty())
        assertFalse(session.immediateSendMutex.isLocked)
        assertFalse(session.isInUse)
    }

    @Test
    fun finalSaveFailureLeavesTheAlreadySavedDecisionIntact() = runTest {
        failSave = 2
        stop()
        assertEquals(2, saves.size)
        assertSame(saves.first(), memory.db[id])
        assertTrue(saves.first().currentMessages.single().getTools().single().isExecuted)
        assertTrue(saves.last().currentMessages.single().parts.last().isInterruptedNotice)
    }

    @Test
    fun cancellationDuringConversionCannotDropTheFinalSave() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        duringConversion = {
            entered.complete(Unit)
            release.await()
        }
        val stopping = launch { stop() }
        try {
            withTimeout(5_000) { entered.await() }
            stopping.cancel()
            runCurrent()
            assertFalse(stopping.isCompleted)
        } finally {
            release.complete(Unit)
        }
        stopping.join()
        assertEquals(2, saves.size)
        assertTrue(memory.db.getValue(id).currentMessages.single().parts.last().isInterruptedNotice)
        assertFalse(session.immediateSendMutex.isLocked)
    }

    @Test
    fun deletingOrReplacedSessionNeverWritesTheFinalSnapshot() = runTest {
        session.state.value = Conversation.ofId(id, messages = listOf(MessageNode.of(UIMessage.assistant("text"))))
        session.deleting = true
        stop()
        session.deleting = false
        afterSuppress = {
            memory.removeSession(id)
            memory.getOrCreateSession(id)
        }
        stop()
        assertTrue(saves.isEmpty())
        assertEquals(listOf("suppress:root", "persist:root", "suppress:root", "persist:root"), trace)
    }

    @Test
    fun handoffWaitsForOldJobThenUsesReceiptsFromCommittedToolsAndStreamTail() = runTest {
        val run = pending.copy(toolName = "dispatch_subagent")
        val receipt = requireNotNull(retainedSubagentToolResult(run, listOf("existing")))
        val shell = pending.copy(toolCallId = "shell", toolName = "workspace_run_background",
            input = """{"command":"cmd"}""")
        val completed = shell.copy(output = listOf(UIMessagePart.Text("""{"completionEventId":"seen"}""")))
        val live = message.copy(parts = listOf(run))
        session.state.value = Conversation.ofId(id, messages = listOf(MessageNode.of(live)))
        val release = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    release.await()
                    trace += "completed"
                    session.lastCommittedMessages.value = listOf(live.copy(parts = listOf(receipt)))
                    session.interruptedStreamMessages.value = listOf(UIMessage.assistant("").copy(
                        parts = listOf(completed, shell.copy(toolCallId = "new"))))
                }
            }
        }
        session.setJob(job)
        val stopping = async {
            session.immediateSendMutex.withLock {
                session.withRefSuspend {
                    session.changePermissionLocked(
                        downgrade = true,
                        stop = { coordinator.stopForPermissionDowngradeLocked(session) },
                        persist = {
                            assertTrue(session.taskHandoffInProgress)
                            assertEquals(2, saves.size)
                            trace += "permission"
                        },
                        requestDelivery = { trace += "workspace:${session.taskHandoffInProgress}" },
                    )
                }
            }
        }
        try {
            runCurrent()
            assertTrue(job.isCancelled)
            assertFalse(stopping.isCompleted)
            assertTrue(session.taskHandoffInProgress)
            assertEquals(listOf("suppress:root", "mark:$owner", "persist:root"), trace)
        } finally {
            release.complete(Unit)
        }
        stopping.await()
        assertEquals(listOf("permission", "workspace:false"), trace.takeLast(2))
        assertEquals(listOf("completed", "retain:$owner", "notify", "merge", "merge", "runs:$owner", "save"), trace.drop(3).take(7))
        assertFalse("kill:$owner" in trace)
        assertEquals(2, saves.size)
        assertNull(session.lastCommittedMessages.value)
        assertNull(session.interruptedStreamMessages.value)
        val last = saves.first().currentMessages.last().getTools()
        assertSame(completed, last.first())
        assertTrue(last.last().approvalState is ToolApprovalState.Denied)
    }
}
