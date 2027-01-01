package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.utils.estimateWindowTokens
import java.io.IOException
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NMoi B0: terminal UI feedback must not become conversation content or disturb a sibling candidate. */
class NmoiFailureBaselineTest {
    private val id = Uuid.parse("403004ae-b066-420d-b768-d897bd467096")
    private val created = LocalDateTime(2026, 12, 31, 23, 55)
    private val user = UIMessage.user("selected").copy(createdAt = created)
    private val source = MessageNode(
        messages = listOf(UIMessage.user("other branch").copy(createdAt = created), user), selectIndex = 1,
    )
    private val original = Conversation(
        id = id, assistantId = Uuid.random(), messageNodes = listOf(source), activeLeafNodeId = source.id,
    )
    private val sessions = FakeChatSessionStore(db = linkedMapOf(id to original))
    private val reporter = ChatErrorReporter()
    private val completion = ChatGenerationCompletion(
        sessions = sessions,
        suppressNotices = {},
        emitFallback = { assertEquals(null, it.contentPreview) },
        convertInlineImage = { it },
        errors = reporter,
        string = { it.toString() },
        launchTitle = { _, _ -> error("no title on failure") },
        launchSuggestion = { _, _ -> error("no suggestions on failure") },
        log = {},
    )

    @Test fun zeroOutputReportsOnceAndCancellationDoesNotCreateAnotherEventOrMessage() = runTest {
        sessions.getOrCreateSession(id)
        val before = original.estimateWindowTokens(null)
        completion.failure(id, "sender", false, IOException("synthetic failure"))
        val event = reporter.errors.value.single()
        assertTrue(event.isVisibleIn(id))
        assertFalse(event.isVisibleIn(Uuid.random()))
        completion.failure(id, "sender", false, CancellationException("stop"))
        assertEquals(listOf(event), reporter.errors.value)
        assertEquals(original, sessions.currentConversation(id))
        reporter.dismissError(event.id)
        assertTrue(reporter.errors.value.isEmpty())
        sessions.removeSession(id)
        val reopened = sessions.getOrCreateSession(id).state.value
        assertEquals(listOf(source), reopened.messageNodes)
        assertEquals(listOf(user), reopened.requestWindowMessages())
        assertEquals(before, reopened.estimateWindowTokens(null))
    }

    @Test fun partialFailurePersistsOnlyTheActualReplyAsDraftUnderSelectedInput() = runTest {
        sessions.getOrCreateSession(id)
        val draft = UIMessage.assistant("partial output").copy(createdAt = created)
        val partial = GenerationPartialFailureException(IOException("synthetic failure"), listOf(user, draft))
        completion.failure(id, "sender", false, partial)
        assertTrue(reporter.errors.value.isEmpty())
        sessions.removeSession(id)
        val reopened = sessions.getOrCreateSession(id).state.value
        assertEquals(source, reopened.messageNodes.first())
        assertEquals(source.id, reopened.messageNodes.last().parentId)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), reopened.currentMessages.map { it.role })
        val reply = reopened.currentMessages.last()
        assertEquals(draft.id, reply.id)
        assertEquals(draft.parts, reply.parts)
        assertTrue(UIMessageAnnotation.PartialFailure in reply.annotations)
    }
}
