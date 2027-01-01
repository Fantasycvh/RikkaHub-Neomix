package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.util.HttpException
import app.androidrik.rikkahub.data.ai.EmptyGenerationResponseException
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.repository.FailureReason
import app.androidrik.rikkahub.data.repository.GenerationFailureStore
import java.io.IOException
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** NMoi B1: test the actual persistence boundary with independent stores, not just the in-memory flow. */
class GenerationFailureAttemptTest {
    @get:Rule val folder = TemporaryFolder()
    private val store by lazy { GenerationFailureStore(folder.root) }
    private val node = MessageNode(messages = listOf(UIMessage.user("private prompt"), UIMessage.user("edited")))
    private val chat = Conversation(assistantId = Uuid.random(), messageNodes = listOf(node), activeLeafNodeId = node.id)
    private val sessions = FakeChatSessionStore(db = linkedMapOf(chat.id to chat))
    private val session = sessions.getOrCreateSession(chat.id)
    private suspend fun begin() = requireNotNull(GenerationFailureAttempt.begin(store, session))
    private suspend fun reopen() = GenerationFailureStore(folder.root).observe(chat.id).first()
    private val reporter = ChatErrorReporter()
    private val completion = ChatGenerationCompletion(
        sessions, {}, {}, { it }, reporter, { "title" }, { _, _ -> }, { _, _ -> }, log = {},
    )

    @Test fun `runtime event retained while local state survives restart without raw strings`() = runTest {
        val attempt = begin()
        val failure = HttpException("private url and server details", 429)
        completion.failure(chat.id, "name", false, failure, attempt)
        assertTrue(reporter.errors.value.single().representedLocally)
        assertTrue(attempt.failure(failure))
        val record = reopen().single()
        assertEquals(FailureReason.HTTP, record.reason)
        assertEquals(429, record.status)
        assertTrue(record.matches(chat))
        assertFalse(folder.root.listFiles()!!.single().readText().contains("private"))
        assertEquals(chat, sessions.currentConversation(chat.id))
        assertEquals(listOf(node.currentMessage), chat.requestWindowMessages())
        store.dismiss(chat.id, record.attemptId)
        assertTrue(reopen().isEmpty())
        assertEquals(chat, sessions.currentConversation(chat.id))
    }

    @Test fun `empty normal completion remains a failure and late callbacks cannot clear a later retry`() = runTest {
        val first = begin()
        assertTrue(first.failure(EmptyGenerationResponseException()))
        first.success()
        val original = reopen().single()
        assertEquals(FailureReason.EMPTY, original.reason)
        val stale = begin()
        session.beginNewTurn()
        assertFalse(stale.failure(IOException()))
        assertTrue(begin().failure(IOException()))
        store.dismiss(chat.id, original.attemptId)
        assertEquals(FailureReason.NETWORK, reopen().single().reason)
        val retry = begin()
        val reply = MessageNode.of(UIMessage.assistant("answer")).copy(parentId = node.id)
        session.state.value = chat.copy(messageNodes = listOf(node, reply), activeLeafNodeId = reply.id)
        retry.success()
        assertTrue(reopen().isEmpty())
    }

    @Test fun `selected versions isolate failures and deletion does not erase a surviving sibling`() = runTest {
        begin().failure(IOException())
        val old = reopen().single()
        val other = node.copy(selectIndex = 1)
        session.state.value = chat.copy(messageNodes = listOf(other))
        assertFalse(old.matches(session.state.value))
        assertFalse(session.canRetryFailure(old))
        assertTrue(removedFailureMessageIds(listOf(node), listOf(other)).isEmpty())
        begin().failure(IOException())
        assertEquals(2, reopen().size)
        val removed = removedFailureMessageIds(listOf(other), listOf(node.copy(messages = node.messages.take(1))))
        store.removeMessages(chat.id, removed)
        assertEquals(listOf(old), reopen())
        store.clearConversation(chat.id)
        assertTrue(reopen().isEmpty())
    }

    @Test fun `retry requires a live idle session and never repeats a started tool batch`() = runTest {
        begin().failure(IOException())
        val record = reopen().single()
        assertTrue(session.canRetryFailure(record))
        session.processingStatus.value = "busy"
        assertFalse(session.canRetryFailure(record))
        session.processingStatus.value = null
        session.withTaskHandoff(requestDelivery = {}) {
            assertFalse(session.canRetryFailure(record))
        }
        val job = Job()
        session.setJob(job)
        assertFalse(session.canRetryFailure(record))
        assertTrue(session.canRetryFailure(record, job))
        job.complete()
        session.messageQueue.pause()
        assertFalse(session.canRetryFailure(record))
        begin().apply { startToolBatch() }.failure(IOException())
        assertFalse(reopen().single().retryable)
        begin().failure(HttpException("unknown billable outcome", 524))
        assertFalse(reopen().single().retryable)
    }

    @Test fun `cold retry clears only its own failure when the reply contains only media`() = runTest {
        begin().failure(IOException())
        val cold = GenerationFailureStore(folder.root)
        val retry = requireNotNull(GenerationFailureAttempt.begin(cold, session))
        val image = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("file:///response.png")))
        val reply = MessageNode.of(image).copy(parentId = node.id)
        session.state.value = chat.copy(messageNodes = listOf(node, reply), activeLeafNodeId = reply.id)
        retry.success()
        assertTrue(reopen().isEmpty())
    }

    @Test fun `cancelling after tool dispatch cannot revive the previous retry action`() = runTest {
        begin().failure(IOException())
        val old = reopen().single()
        val retry = begin()
        retry.startToolBatch()
        assertFalse(retry.failure(CancellationException()))
        assertFalse(store.isCurrent(old))
        assertTrue(reopen().isEmpty())
    }

    @Test fun `approvals and synthetic or scheduled input never create a replayable card`() = runTest {
        val tool = UIMessagePart.Tool("id", "tool", "{}", approvalState = ToolApprovalState.Pending)
        val reply = MessageNode.of(UIMessage.assistant("").copy(parts = listOf(tool))).copy(parentId = node.id)
        session.state.value = chat.copy(messageNodes = listOf(node, reply), activeLeafNodeId = reply.id)
        begin().failure(IOException())
        val saved = reopen().single()
        assertFalse(saved.retryable)
        assertFalse(session.canRetryFailure(saved))
        session.state.value = chat.copy(messageNodes = listOf(node.copy(messages = listOf(
            node.currentMessage.copy(isSynthetic = true),
        ))))
        assertEquals(null, GenerationFailureAttempt.begin(store, session))
        session.state.value = chat
        val item = QueuedMessage(parts = node.currentMessage.parts)
        assertTrue(item.isInteractiveReply())
        assertFalse(item.copy(allowPhoneUse = false).isInteractiveReply())
        assertFalse(item.copy(turnOwner = "sched:id").isInteractiveReply())
        session.externalNoticeRootScope = "turn:other"
        assertEquals(null, GenerationFailureAttempt.begin(store, session))
    }

    @Test fun `cancel partial oom and settings failures do not survive and write errors preserve runtime reporting`() = runTest {
        for (cause in listOf(
            CancellationException(), GenerationPartialFailureException(IOException(), chat.currentMessages),
            OutOfMemoryError(), IllegalArgumentException("configuration"),
        )) assertFalse(begin().failure(cause))
        assertTrue(reopen().isEmpty())
        val unwritable = GenerationFailureStore(folder.newFile())
        val attempt = GenerationFailureAttempt.begin(unwritable, session)
        completion.failure(chat.id, "sender", false, IOException(), attempt)
        assertFalse(reporter.errors.value.single().representedLocally)
        assertTrue(unwritable.observe(chat.id).first().isEmpty())
    }

    @Test fun `restore only clears dedicated records and corrupt local data is nonfatal`() = runTest {
        begin().failure(IOException())
        folder.root.listFiles()!!.single().writeText("not-json")
        assertTrue(reopen().isEmpty())
        val keep = folder.newFile("unrelated")
        GenerationFailureStore.clearForDatabaseChange(folder.root)
        assertEquals(listOf(keep), folder.root.listFiles()!!.toList())
    }
}
