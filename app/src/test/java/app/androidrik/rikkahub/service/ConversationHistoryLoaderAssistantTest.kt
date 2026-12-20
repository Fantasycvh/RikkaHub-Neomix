package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationHistoryLoaderAssistantTest {
    private val primary = Assistant(id = Uuid.random(), name = "Primary")
    private val secondary = Assistant(id = Uuid.random(), name = "Secondary")
    private val settings = Settings(
        assistantId = primary.id,
        assistants = listOf(primary, secondary),
    )

    @Test
    fun `explicit existing assistantId overrides current assistant`() {
        assertEquals(secondary, resolveNewConversationAssistant(settings, secondary.id))
    }

    @Test
    fun `null assistantId falls back to current assistant`() {
        assertEquals(primary, resolveNewConversationAssistant(settings, null))
    }

    @Test
    fun `deleted or unknown assistantId falls back to current assistant`() {
        assertEquals(primary, resolveNewConversationAssistant(settings, Uuid.random()))
    }
}
