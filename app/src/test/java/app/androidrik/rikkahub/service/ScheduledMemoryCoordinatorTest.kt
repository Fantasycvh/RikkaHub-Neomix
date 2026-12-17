package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.APPROVAL_TIMEOUT_REASON
import app.androidrik.rikkahub.data.ai.SubagentApprovalQueue
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** design-chatservice-generation-scheduled-memory-2026-12-17 P28 · real queue and session, controlled notifications. */
class ScheduledMemoryCoordinatorTest {
    private val id = Uuid.random()
    private val owner = "sched:$id"
    private val trace = mutableListOf<String>()
    private val store = FakeChatSessionStore(onSaveConversation = { _, _ -> trace += "save" })
    private val session = store.getOrCreateSession(id).also { it.beginNewTurn(owner) }
    private val tool = UIMessagePart.Tool("provider", "memory_tool", "{}", approvalState = ToolApprovalState.Pending)
    private var post: (String) -> Boolean = { true }
    private var available: () -> Boolean = { true }
    private var now = 0L
    private val coordinator = ScheduledMemoryCoordinator(store, {
        ScheduledMemoryNotifications({ available() }, { run, _, tools, parent ->
            assertEquals(owner, run)
            assertEquals(id.toString(), parent)
            trace += "post"
            post(tools.single().toolCallId)
        }, { trace += "cancel" })
    }, { trace += "limit" }, { now })

    private fun pending(vararg tools: UIMessagePart.Tool): List<String> {
        val message = UIMessage.assistant("").copy(parts = tools.toList())
        session.state.value = Conversation.ofId(id, messages = listOf(MessageNode.of(message)))
        return pendingScheduledMemoryTools(listOf(message), owner).map { it.toolCallId }
    }

    private fun saved() = store.db.getValue(id).currentMessages.last().getTools()

    @Test fun earlyDecisionsAndClicksDuringRegistrationAreAppliedBeforeResuming() = runTest {
        val keys = pending(tool, tool.copy(toolCallId = "other"), tool.copy(toolName = "ask_user"))
        coordinator.resolve(session, keys.first(), false)
        coordinator.resolve(session, keys.first(), true)
        available = { coordinator.resolve(session, keys.last(), true); true }
        post = { key ->
            assertEquals(keys.last(), key)
            assertFalse(SubagentApprovalQueue.resolve(key, false))
            true
        }
        coordinator.bridge(session, owner) {
            assertTrue(session.scheduledMemoryDecisions.isEmpty())
            assertTrue(saved()[0].approvalState is ToolApprovalState.Denied)
            assertEquals(ToolApprovalState.Approved, saved()[1].approvalState)
            assertTrue(saved()[2].isPending)
            assertEquals(listOf("provider", "other", "provider"), saved().map { it.toolCallId })
            trace += "resume"
        }
        assertEquals(listOf("post", "cancel", "save", "resume"), trace)
    }

    @Test fun cancellingWaitClosesToolsOnlyForTheSameOwnerAndLeavesQueueRunning() = runTest {
        for (replace in listOf(true, false)) {
            val key = pending(tool).single()
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                coordinator.bridge(session, owner) { error("cancelled wait resumed") }
            }
            assertTrue(SubagentApprovalQueue.requests.value.any { it.runId == owner })
            if (replace) session.beginNewTurn()
            job.cancelAndJoin()
            assertFalse(SubagentApprovalQueue.resolve(key, true))
            assertFalse(session.messageQueue.state.value.paused)
            if (replace) {
                assertTrue(store.db.isEmpty())
                session.beginNewTurn(owner)
            } else {
                assertTrue(saved().single().isExecuted)
            }
        }
        assertEquals(listOf("post", "cancel", "post", "cancel", "save"), trace)
    }

    @Test fun saveFailureDoesNotConsumeTheEarlyDecisionOrResume() = runTest {
        val key = pending(tool).single()
        val broken = object : ChatSessionStore by store {
            override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) = error("save")
        }
        val bridge = ScheduledMemoryCoordinator(broken, {
            ScheduledMemoryNotifications({ error("already decided") }, { _, _, _, _ -> false }, {})
        }, {}, { 0L })
        bridge.resolve(session, key, true)
        assertEquals("save", runCatching {
            bridge.bridge(session, owner) { error("resumed") }
        }.exceptionOrNull()?.message)
        assertEquals(true, session.scheduledMemoryDecisions[key])
    }

    @Test fun threeResumesShareOneDeadlineAndFourthRequestIsDenied() = runTest {
        pending(tool)
        now = 0
        post = { key ->
            if (now == 0L) SubagentApprovalQueue.resolve(key, true)
            true
        }
        coordinator.bridge(session, owner) {
            if (now > 0) assertEquals(ToolApprovalState.Denied(APPROVAL_TIMEOUT_REASON), saved().single().approvalState)
            now = SubagentRunner.APPROVAL_TIMEOUT_MS + 1
            trace += "resume"
            pending(tool)
        }
        assertEquals(2L, testScheduler.currentTime)
        assertEquals(3, trace.count { it == "resume" })
        assertEquals(listOf("save", "limit"), trace.takeLast(2))
        assertTrue(saved().single().approvalState is ToolApprovalState.Denied)
    }
}
