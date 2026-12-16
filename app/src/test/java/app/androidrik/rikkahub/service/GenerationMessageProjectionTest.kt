package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.withoutEmptyGenerationCandidate
import java.time.Instant
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** P21a · design-chatservice-business-boundaries-2026-12-16. Completion and draft projections only. */
class GenerationMessageProjectionTest {
    @Test
    fun finishesReasoningAcrossCandidatesAndLeavesTheInputAndCompletedPartsAlone() {
        val open = UIMessagePart.Reasoning("open", finishedAt = null)
        val closed = UIMessagePart.Reasoning("closed")
        val first = UIMessage.assistant("").copy(parts = listOf(open, closed))
        val second = UIMessage.assistant("").copy(parts = listOf(open))
        val node = MessageNode(messages = listOf(first, second), selectIndex = 1)
        val row = Conversation(assistantId = Uuid.random(), messageNodes = listOf(node), updateAt = Instant.EPOCH)
        val result = row.finishGenerationReasoning()
        val updated = result.messageNodes.single()
        assertNotEquals(Instant.EPOCH, result.updateAt)
        assertEquals(node.id, updated.id)
        assertEquals(second.id, result.currentMessages.single().id)
        updated.messages.forEach {
            val part = it.parts.first() as UIMessagePart.Reasoning
            assertEquals(open.createdAt, part.createdAt)
            assertNotNull(part.finishedAt)
        }
        assertSame(closed, updated.messages.first().parts.last())
        assertNull(open.finishedAt)
    }

    @Test
    fun emptyCandidateCanBeRemovedWithoutChangingTheNotificationSnapshot() {
        val previous = UIMessage.assistant("previous")
        val empty = UIMessage.assistant("").copy(parts = emptyList())
        val node = MessageNode(messages = listOf(previous, empty), selectIndex = 1)
        val snapshot = Conversation(assistantId = Uuid.random(), messageNodes = listOf(node)).finishGenerationReasoning()
        val stored = checkNotNull(snapshot.withoutEmptyGenerationCandidate(empty.id))
        assertEquals(empty.id, snapshot.currentMessages.single().id)
        assertEquals(previous.id, stored.currentMessages.single().id)
    }

    @Test
    fun partialFailureIsAppendedOnlyToTheFinalAssistantAndDoesNotSearchBackward() {
        val citation = UIMessageAnnotation.UrlCitation("source", "https://example.org")
        val first = UIMessage.assistant("old")
        val last = UIMessage.assistant("partial").copy(annotations = listOf(citation))
        val annotated = listOf(first, last).annotatePartialDraft()
        assertSame(first, annotated.first())
        assertEquals(last.id, annotated.last().id)
        assertEquals(last.parts, annotated.last().parts)
        assertEquals(listOf(citation, UIMessageAnnotation.PartialFailure), annotated.last().annotations)
        val user = UIMessage.user("next")
        val unchanged = listOf(last, user).annotatePartialDraft()
        assertSame(last, unchanged.first())
        assertSame(user, unchanged.last())
        assertTrue(emptyList<UIMessage>().annotatePartialDraft().isEmpty())
    }
}
