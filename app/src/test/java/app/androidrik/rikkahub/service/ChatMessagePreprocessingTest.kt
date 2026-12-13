package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.uuid.Uuid

/** design-longfile-architecture-2026-12-13 P1 · service/ChatService.kt */
class ChatMessagePreprocessingTest {
    @Test
    fun steeringKeepsTheLivePrefixAndSnapshotsEachQuoteInQueueOrder() {
        val assistant = Assistant()
        val previous = UIMessage.assistant("previous")
        val live = listOf(previous)
        assertSame(live, appendMidTurnSteeringMessages(live, emptyList(), assistant))

        val quote = UIMessageAnnotation.QuotedMessage(previous.id, previous.role, "previous")
        val annotations = mutableListOf<UIMessageAnnotation>(quote)
        val image = UIMessagePart.Image("file:///image.png")
        val first = QueuedMessage(parts = listOf(UIMessagePart.Text("one"), image), annotations = annotations)
        val second = QueuedMessage(parts = listOf(UIMessagePart.Text("two")))
        val result = appendMidTurnSteeringMessages(live, listOf(first, second), assistant)
        annotations.clear()

        assertSame(previous, result.first())
        assertEquals(listOf(MessageRole.USER, MessageRole.USER), result.drop(1).map { it.role })
        assertEquals(listOf(first.parts, second.parts), result.drop(1).map { it.parts })
        assertEquals(listOf(quote), result[1].annotations)
        assertEquals(emptyList<UIMessageAnnotation>(), result[2].annotations)
    }

    @Test
    fun userLimitAppliesPerTextAfterExpansionAndNeverTrimsAssistantEdits() {
        val assistant = Assistant(regexes = listOf(AssistantRegex(
            id = Uuid.random(),
            findRegex = "^x",
            replaceString = "XYZ",
            placement = setOf(RegexPlacement.USER_INPUT),
            runOnEdit = true,
        )))
        val input = listOf(UIMessagePart.Text("x" + "a".repeat(199_999)), UIMessagePart.Text("x"))
        val expected = listOf(UIMessagePart.Text("XYZ" + "a".repeat(199_997)), UIMessagePart.Text("XYZ"))
        assertEquals(expected, preprocessUserInputParts(input, assistant))
        assertEquals(expected, preprocessEditedMessageParts(input, MessageRole.USER, assistant))
        val longReply = listOf(UIMessagePart.Text("x".repeat(200_001)))
        assertEquals(longReply, preprocessEditedMessageParts(longReply, MessageRole.ASSISTANT, assistant))
    }
}
