package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.ui.components.richtext.MessageSelectionGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatSelectionQuotePolicyTest {
    @Test
    fun `selectionGroupMessageId extracts message id from static and message groups`() {
        val messageId = Uuid.random()
        val group = StaticTextGroup(messageId, partIndex = 0, epoch = 1L, nodeId = Uuid.random())
        assertEquals(messageId, selectionGroupMessageId(group))
        assertEquals(messageId, selectionGroupMessageId(MessageSelectionGroup(messageId, slot = "text:0")))
        assertNull(selectionGroupMessageId("other"))
        assertNull(selectionGroupMessageId(null))
    }

    @Test
    fun `canQuoteSelectionGroup enforces multi-select and streaming guards`() {
        val completed = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("done")))
        val streaming = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("typing")))
        val orphanId = Uuid.random()
        val messageById = mapOf(completed.id to completed, streaming.id to streaming)

        val completedGroup = MessageSelectionGroup(completed.id, "text:0")
        val streamingGroup = StaticTextGroup(streaming.id, partIndex = 0, epoch = 2L, nodeId = Uuid.random())
        val orphanGroup = MessageSelectionGroup(orphanId, "reasoning:0")

        assertTrue(canQuoteSelectionGroup(completedGroup, selecting = false, loading = false, streamingMessageId = null, messageById = messageById))
        assertTrue(canQuoteSelectionGroup(completedGroup, selecting = false, loading = true, streamingMessageId = streaming.id, messageById = messageById))
        assertFalse(canQuoteSelectionGroup(streamingGroup, selecting = false, loading = true, streamingMessageId = streaming.id, messageById = messageById))
        assertTrue(canQuoteSelectionGroup(streamingGroup, selecting = false, loading = false, streamingMessageId = null, messageById = messageById))
        assertFalse(canQuoteSelectionGroup(completedGroup, selecting = true, loading = false, streamingMessageId = null, messageById = messageById))
        assertFalse(canQuoteSelectionGroup(orphanGroup, selecting = false, loading = false, streamingMessageId = null, messageById = messageById))
        assertFalse(canQuoteSelectionGroup(null, selecting = false, loading = false, streamingMessageId = null, messageById = messageById))
    }
}
