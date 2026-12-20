package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

class ConversationHeadersTest {
    private fun conversationOn(date: LocalDate, pinned: Boolean = false): Conversation =
        Conversation(
            id = Uuid.random(),
            assistantId = Uuid.random(),
            messageNodes = emptyList(),
            isPinned = pinned,
            updateAt = date.atStartOfDay(ZoneId.systemDefault()).toInstant(),
        )

    @Test
    fun `first pinned item emits PinnedHeader regardless of wantDateHeader`() {
        val pinned = ConversationListItem.Item(conversationOn(LocalDate.of(2026, 12, 20), pinned = true))
        assertEquals(
            ConversationListItem.PinnedHeader,
            listSeparatorBetween(null, pinned, wantDateHeader = true) { it.toString() },
        )
        assertEquals(
            ConversationListItem.PinnedHeader,
            listSeparatorBetween(null, pinned, wantDateHeader = false) { it.toString() },
        )
    }

    @Test
    fun `date headers emitted on first unpinned, pinned boundary, and day changes`() {
        val day1 = LocalDate.of(2026, 12, 20)
        val day2 = LocalDate.of(2026, 12, 19)
        val pinned = ConversationListItem.Item(conversationOn(day1, pinned = true))
        val pinned2 = ConversationListItem.Item(conversationOn(day2, pinned = true))
        val unpinnedDay1A = ConversationListItem.Item(conversationOn(day1))
        val unpinnedDay1B = ConversationListItem.Item(conversationOn(day1))
        val unpinnedDay2 = ConversationListItem.Item(conversationOn(day2))

        // No date header between pinned rows
        assertNull(listSeparatorBetween(pinned, pinned2, wantDateHeader = true) { it.toString() })

        // Pinned -> unpinned boundary emits DateHeader when enabled
        val boundary = listSeparatorBetween(pinned, unpinnedDay1A, wantDateHeader = true) { "label-$it" }
        assertTrue(boundary is ConversationListItem.DateHeader)
        assertEquals("label-$day1", (boundary as ConversationListItem.DateHeader).label)

        // Same day unpinned emits nothing
        assertNull(listSeparatorBetween(unpinnedDay1A, unpinnedDay1B, wantDateHeader = true) { it.toString() })

        // Cross-day unpinned emits DateHeader
        val nextDay = listSeparatorBetween(unpinnedDay1B, unpinnedDay2, wantDateHeader = true) { "label-$it" }
        assertEquals(ConversationListItem.DateHeader(day2, "label-$day2"), nextDay)

        // Custom order hides all DateHeaders
        assertNull(listSeparatorBetween(null, unpinnedDay1A, wantDateHeader = false) { it.toString() })
        assertNull(listSeparatorBetween(pinned, unpinnedDay1A, wantDateHeader = false) { it.toString() })
        assertNull(listSeparatorBetween(unpinnedDay1B, unpinnedDay2, wantDateHeader = false) { it.toString() })
    }
}
