package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.ai.SharedMemoryChanged
import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** design-chatservice-generation-scheduled-memory-2026-12-17 P29 · observable exit order. */
class ChatGenerationCompletionTest {
    private val id = Uuid.random()
    private val trace = mutableListOf<String>()
    private val errors = ChatErrorReporter()
    private var failSave = false
    private val memory = FakeChatSessionStore(onPutConversation = { _, _ -> trace += "merge" })
    private val session = memory.getOrCreateSession(id).also { it.externalNoticeRootScope = "root" }
    private val store = object : ChatSessionStore by memory {
        override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) {
            trace += "save"
            if (failSave) error("save")
            memory.saveConversation(conversationId, conversation)
        }
    }
    private val completion = ChatGenerationCompletion(
        sessions = store,
        suppressNotices = { trace += "suppress:$it" },
        emitFallback = { assertNull(it.contentPreview); trace += "fallback" },
        convertInlineImage = { trace += "convert"; it },
        errors = errors,
        string = { it.toString() },
        launchTitle = { _, row -> trace += "title:${row.title}:${errors.errors.value.size}" },
        launchSuggestion = { _, row -> trace += "suggestion:${row.title}" },
        log = {},
    )

    @Test fun failedSaveStillStartsBothAuxiliaryJobsOnTheLatestDirectChat() = runTest {
        failSave = true
        session.state.value = session.state.value.copy(title = "live")
        completion.success(id, group = false)
        assertEquals(listOf("save", "title:live:1", "suggestion:live"), trace)
        trace.clear()
        failSave = false
        completion.success(id, group = true)
        assertEquals(listOf("save"), trace)
    }

    @Test fun partialFailureConvertsBeforeMergingAndReportsFailedSave() = runTest {
        failSave = true
        completion.failure(id, "sender", false, GenerationPartialFailureException(
            IllegalStateException("broken"), listOf(UIMessage.assistant("tail")),
        ))
        assertEquals(listOf("suppress:root", "fallback", "convert", "merge", "save"), trace)
        assertTrue(UIMessageAnnotation.PartialFailure in session.state.value.currentMessages.last().annotations)
        assertEquals(1, errors.errors.value.size)
    }

    @Test fun observerCancellationPropagatesAfterFallbackAndOrdinaryCancellationIsFiltered() = runTest {
        val cause = CancellationException("budget")
        assertSame(cause, runCatching { completion.failure(id, "sender", true, cause) }.exceptionOrNull())
        assertEquals(listOf("suppress:root", "fallback"), trace)
        trace.clear()
        completion.failure(id, "sender", false, cause)
        assertTrue(errors.errors.value.isEmpty())
        assertEquals(listOf("suppress:root", "fallback"), trace)
    }

    @Test fun oomPausesAnExistingQueueAndNeverCreatesAMissingSession() = runTest {
        completion.failure(id, "sender", false, OutOfMemoryError("injected"))
        assertTrue(session.messageQueue.state.value.paused)
        val missing = Uuid.random()
        completion.failure(missing, "sender", false, OutOfMemoryError("injected"))
        assertNull(memory.sessionOrNull(missing))
        assertEquals(listOf("suppress:root", "fallback", "fallback"), trace)
        assertEquals(2, errors.errors.value.size)
    }

    @Test fun memoryConflictKeepsItsOwnTitle() = runTest {
        completion.failure(id, "sender", false, SharedMemoryChanged())
        assertEquals(R.string.shared_memory_changed_retry.toString(), errors.errors.value.single().title)
        assertFalse(session.messageQueue.state.value.paused)
    }
}
