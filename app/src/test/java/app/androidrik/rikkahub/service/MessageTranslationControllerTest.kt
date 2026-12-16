package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import java.util.Locale
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** P18 · design-chatservice-business-boundaries-2026-12-16. The stream callback owns translation text. */
class MessageTranslationControllerTest {
    private val message = UIMessage.assistant("source").copy(
        parts = listOf(UIMessagePart.Text("  A"), UIMessagePart.Image("file:///fixture"), UIMessagePart.Text("B  ")),
    )
    private val other = UIMessage.assistant("other").copy(translation = "keep")
    private val node = MessageNode(messages = listOf(other, message))
    private val row = Conversation(assistantId = Uuid.random(), messageNodes = listOf(node))
    private val saves = mutableListOf<Conversation>()
    private val sessions = FakeChatSessionStore(onSaveConversation = { _, saved -> saves += saved }).apply {
        putConversation(row.id, row)
    }
    private val errors = ChatErrorReporter()
    private var loading = "loading"

    private fun translation() =
        sessions.currentConversation(row.id).messageNodes.first().messages.last().translation

    private fun TestScope.controller(translate: (String, Locale, (String) -> Unit) -> Flow<String>) =
        MessageTranslationController(
            appScope = this,
            sessions = sessions,
            loadSettings = { Settings.dummy() },
            translateText = { _, text, locale, callback -> translate(text, locale, callback) },
            strings = object : MessageTranslationStrings {
                override val translating get() = loading
                override val translationErrorTitle get() = "translation failed"
            },
            errorReporter = errors,
            dispatcher = StandardTestDispatcher(testScheduler),
        )

    @Test
    fun callbackUpdatesLatestStateAndSavesOnceAfterCollection() = runTest {
        val controller = controller { text, locale, update ->
            flow {
                assertEquals("A\n\nB", text)
                assertEquals(Locale.JAPAN, locale)
                assertEquals("translated label", translation())
                update("partial")
                assertEquals("partial", translation())
                sessions.updateConversationState(row.id) { it.copy(title = "new title") }
                update("complete")
                emit("flow value")
                assertTrue(saves.isEmpty())
            }
        }
        loading = "translated label"
        controller.translateMessage(row.id, message, Locale.JAPAN)
        testScheduler.advanceUntilIdle()
        assertEquals("complete", translation())
        assertEquals("new title", saves.single().title)
        assertEquals("complete", saves.single().messageNodes.single().messages.last().translation)
        assertSame(other, saves.single().messageNodes.single().messages.first())
        assertTrue(errors.errors.value.isEmpty())
        controller.clearTranslationField(row.id, message.id)
        assertNull(translation())
        assertEquals(1, saves.size)
    }

    @Test
    fun streamFailureClearsPartialTextAndReportsOnlyForThisConversation() = runTest {
        controller { _, _, update ->
            flow {
                update("partial")
                error("failed")
            }
        }.translateMessage(row.id, message, Locale.US)
        testScheduler.advanceUntilIdle()
        assertNull(translation())
        assertTrue(saves.isEmpty())
        assertEquals(row.id, errors.errors.value.single().conversationId)
        assertEquals("translation failed", errors.errors.value.single().title)
    }

    @Test
    fun blankInputSkipsProviderAndLeavesExistingTranslationAlone() = runTest {
        controller { _, _, _ -> error("unexpected translation") }.translateMessage(
            row.id, other.copy(parts = listOf(UIMessagePart.Text("  "))), Locale.US,
        )
        testScheduler.advanceUntilIdle()
        assertSame(row, sessions.currentConversation(row.id))
        assertTrue(saves.isEmpty())
        assertTrue(errors.errors.value.isEmpty())
    }

    @Test
    fun projectionUpdatesAllMatchingCandidatesWithoutChangingSelection() {
        val untouched = MessageNode(messages = listOf(other))
        val duplicate = node.copy(id = Uuid.random(), selectIndex = 1)
        val original = row.copy(messageNodes = listOf(node, duplicate, untouched))
        val updated = original.withMessageTranslation(message.id, "translated")
        assertEquals(original.messageNodes.map { it.selectIndex }, updated.messageNodes.map { it.selectIndex })
        assertEquals(listOf("translated", "translated"), updated.messageNodes.take(2).map { it.messages.last().translation })
        assertSame(untouched, updated.messageNodes.last())
    }
}
