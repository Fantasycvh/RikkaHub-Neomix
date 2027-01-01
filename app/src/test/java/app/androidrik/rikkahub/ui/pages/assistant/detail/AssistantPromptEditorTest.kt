package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.text.input.TextFieldState
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.CardSlot
import app.androidrik.rikkahub.data.model.hasCardParts
import app.androidrik.rikkahub.data.model.rebuildSystemPromptFromCardParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class AssistantPromptEditorTest {
    @Test
    fun `alternate greeting preserves user-led history and only swaps an assistant opening`() {
        val user = UIMessage.user("question")
        val reply = UIMessage.assistant("answer")
        val initial = Assistant(presetMessages = listOf(user, reply), alternateGreetings = listOf("A", "B"))
        val inserted = initial.pickAlternateGreeting(0, "A", user.id, "question")
        assertEquals("A", inserted.presetMessages.first().toText())
        assertEquals(initial.presetMessages, inserted.presetMessages.drop(1))
        assertEquals(listOf("B"), inserted.alternateGreetings)

        val id = inserted.presetMessages.first().id
        val swapped = inserted.pickAlternateGreeting(0, "B", id, "unfinished edit")
        assertEquals("B", swapped.presetMessages.first().toText())
        assertEquals(initial.presetMessages, swapped.presetMessages.drop(1))
        assertEquals(listOf("unfinished edit"), swapped.alternateGreetings)
        assertSame(inserted, inserted.pickAlternateGreeting(0, "A", id, "stale choice"))
        assertSame(inserted, inserted.pickAlternateGreeting(0, "B", user.id, "stale editor"))
    }

    @Test
    fun `alternate greeting keeps a draft before the opening is first saved`() {
        val initial = Assistant(alternateGreetings = listOf("alternate"))
        val result = initial.pickAlternateGreeting(0, "alternate", Uuid.random(), "pending")
        assertEquals("alternate", result.presetMessages.single().toText())
        assertEquals(listOf("pending"), result.alternateGreetings)
    }

    @Test
    fun `a new greeting uses the editor id and never replaces a user-led preset`() {
        val id = Uuid.random()
        val empty = Assistant(systemPrompt = "manual")
        assertSame(empty, empty.commitOpening(id, "  ", canCreate = true))
        val created = empty.commitOpening(id, "你好", canCreate = true)
        assertEquals(id, created.presetMessages.single().id)
        assertEquals(MessageRole.ASSISTANT, created.presetMessages.single().role)
        assertEquals("你好", created.presetMessages.single().toText())
        assertEquals("manual", created.systemPrompt)
        // Another commit may arrive before the first DataStore emission reaches the editor.
        assertEquals("你好！", created.commitOpening(id, "你好！", canCreate = true).presetMessages.single().toText())
        val cleared = created.commitOpening(id, "", canCreate = false)
        assertTrue(cleared.presetMessages.isEmpty())
        assertSame(cleared, cleared.commitOpening(id, "late update", canCreate = false))
        val userLed = empty.copy(presetMessages = listOf(UIMessage.user("question"), UIMessage.assistant("reply")))
        assertSame(userLed, userLed.commitOpening(id, "late commit", canCreate = true))
    }

    @Test
    fun `rebuild includes in-flight edits without activating empty slots or changing the original prompt`() {
        val manual = Assistant(systemPrompt = "manual", disabledCardSlots = setOf(CardSlot.PERSONALITY))
        val editors = CardSlot.entries.filterNot { it == CardSlot.GREETING }.associateWith { TextFieldState() }
        assertFalse(manual.withCardDrafts(editors).hasCardParts)
        val edited = editors + mapOf(
            CardSlot.DESCRIPTION to TextFieldState("fresh identity"),
            CardSlot.PERSONALITY to TextFieldState("disabled voice"),
            CardSlot.SCENARIO to TextFieldState("fresh setting"),
        )
        val draft = manual.withCardDrafts(edited)
        assertEquals("manual", draft.systemPrompt)
        val rebuilt = draft.rebuildSystemPromptFromCardParts().systemPrompt
        assertTrue(rebuilt.contains("fresh identity"))
        assertTrue(rebuilt.contains("fresh setting"))
        assertFalse(rebuilt.contains("disabled voice"))
    }
}
