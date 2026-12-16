package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** P20 · design-chatservice-business-boundaries-2026-12-16. Exercise the public API and real Room writes. */
@RunWith(AndroidJUnit4::class)
class ChatApprovalDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()
    private val chat get() = koin.get<ChatService>()
    private val repo get() = koin.get<ConversationRepository>()

    private fun pending(id: String, name: String = "ask_user") = UIMessagePart.Tool(
        toolCallId = id, toolName = name, input = "{}", approvalState = ToolApprovalState.Pending,
    )

    private fun isolated(vararg tools: UIMessagePart.Tool, block: suspend (ConversationSession) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        withTimeout(30_000) { koin.get<SettingsStore>().awaitLoaded() }
        // Missing speaker prevents a provider request even if an approval unexpectedly resumes generation.
        val group = GroupChatConfig(listOf(GroupChatMember(Uuid.random(), "a"), GroupChatMember(Uuid.random(), "b")))
        val message = UIMessage.assistant("").copy(parts = tools.toList())
        val row = Conversation(
            assistantId = Uuid.random(),
            upstreamConfig = UpstreamConversationConfig(groupChat = group),
            messageNodes = listOf(MessageNode(messages = listOf(message))),
        )
        val sessions = koin.get<ChatSessionStore>()
        repo.insertConversation(row)
        try {
            withTimeout(30_000) {
                withContext(Dispatchers.Main) {
                    assertTrue(chat.ensureConversationLoaded(row.id))
                    block(checkNotNull(sessions.sessionOrNull(row.id)))
                }
            }
        } finally {
            sessions.sessionOrNull(row.id)?.cancelJobs()?.joinAll()
            sessions.removeSession(row.id)
            koin.get<ChatErrorReporter>().dismissByConversation(row.id)
            repo.deleteConversation(row)
        }
    }

    private suspend fun saved(id: Uuid) = checkNotNull(repo.getConversationById(id)).currentMessages.single().getTools()

    @Test
    fun consecutiveDecisionsWaitForPredecessorAndSaveWithoutResumingWhileBlocked() = isolated(
        pending("answer"), pending("skip"), pending("hold"),
    ) { session ->
        val gate = Job()
        session.setJob(gate)
        chat.handleToolApproval(session.id, "answer", approved = false, answer = "yes")
        chat.handleToolApproval(session.id, "skip", approved = true, skip = true)
        assertTrue(gate.isActive)
        assertTrue(saved(session.id).all { it.isPending })
        gate.complete()
        session.getJob()?.join()
        val tools = saved(session.id)
        assertEquals(ToolApprovalState.Answered("yes"), tools[0].approvalState)
        assertEquals(ToolApprovalState.Denied("用户已跳过此步骤"), tools[1].approvalState)
        assertEquals(
            """{"status":"skipped","error":"User skipped this step without providing a result."}""",
            (tools[1].output.single() as UIMessagePart.Text).text,
        )
        assertTrue(tools[2].isPending)
        assertTrue(chat.errors.value.none { it.conversationId == session.id })
    }

    @Test
    fun changedToolWithSameIdIsNotApprovedAfterWait() = isolated(
        pending("same", "phone_use"), pending("hold"),
    ) { session ->
        val gate = Job()
        session.setJob(gate)
        chat.handleToolApproval(session.id, "same", approved = true)
        val node = session.state.value.messageNodes.single()
        val updated = node.messages.single().copy(parts = listOf(pending("same", "phone_use").copy(input = "new"), pending("hold")))
        chat.updateConversationState(session.id) { it.copy(messageNodes = listOf(node.copy(messages = listOf(updated)))) }
        gate.complete()
        session.getJob()?.join()
        assertFalse(session.phoneUseApprovedForTurn)
        assertEquals(updated, session.state.value.currentMessages.single())
        assertEquals("{}", saved(session.id).first().input)
    }

    @Test
    fun phoneDenialCoversOtherPendingPhoneCallsOnly() = isolated(
        pending("p1", "phone_use"), pending("hold"), pending("p2", "phone_use"),
    ) { session ->
        chat.handleToolApproval(session.id, "p1", approved = false, reason = "no")
        session.getJob()?.join()
        assertTrue(session.phoneUseDeniedForTurn)
        assertFalse(session.phoneUseApprovedForTurn)
        val tools = saved(session.id)
        assertEquals(ToolApprovalState.Denied("no"), tools[0].approvalState)
        assertTrue(tools[1].isPending)
        assertEquals(ToolApprovalState.Denied("no"), tools[2].approvalState)
        assertTrue(chat.errors.value.none { it.conversationId == session.id })
    }

    @Test
    fun approveAllCancelsPreviousJobAndPersistsBeforeGroupResumeFails() = isolated(
        pending("one"), pending("two", "phone_use"),
    ) { session ->
        val previous = Job()
        session.setJob(previous)
        chat.handleApproveAllPending(session.id)
        assertTrue(previous.isCancelled)
        session.getJob()?.join()
        assertTrue(session.phoneUseApprovedForTurn)
        assertTrue(saved(session.id).all { it.approvalState == ToolApprovalState.Approved })
        val error = chat.errors.value.single { it.conversationId == session.id }
        assertEquals("群工具缺少发起成员，无法继续", error.error.message)
    }
}
