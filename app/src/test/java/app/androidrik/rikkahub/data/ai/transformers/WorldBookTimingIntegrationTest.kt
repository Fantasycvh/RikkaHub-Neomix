package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTiming
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Lorebook
import app.androidrik.rikkahub.data.model.PromptInjection
import org.junit.Assert.*
import org.junit.Test

/** Activation is decided before regex/budget/position stages, per the timing design. */
class WorldBookTimingIntegrationTest {
    private val entry = PromptInjection.RegexInjection(keywords = listOf("dragon"), content = "lore", scanDepth = 1, sticky = 2, cooldown = 2)
    private val book = Lorebook(entries = listOf(entry))
    private val assistant = Assistant(lorebookIds = setOf(book.id))
    private fun collect(messages: List<UIMessage>, session: WorldBookTimingSession?, books: List<Lorebook> = listOf(book), budget: Int = 0) =
        collectInjections(messages, assistant, emptyList(), books, lorebookBudgetTokens = budget, worldBookTimingSession = session)

    @Test fun firstHitPersistsAndSurvivesKeywordLeavingScanWindow() {
        val history = listOf(UIMessage.user("dragon"))
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        assertEquals(listOf(entry.id), collect(history, session).map { it.id })
        val later = history + UIMessage.assistant("answer") + UIMessage.user("plain")
        val restarted = WorldBookTimingSession(WorldBookTiming.clockFor(later), session.state)
        assertEquals(listOf(entry.id), collect(later, restarted).map { it.id })
        val cooled = later + UIMessage.assistant("answer") + UIMessage.user("dragon")
        assertTrue(collect(cooled, WorldBookTimingSession(WorldBookTiming.clockFor(cooled), restarted.state)).isEmpty())
    }

    @Test fun disablingLastBookPrunesItsEffect() {
        val history = listOf(UIMessage.user("dragon"))
        var updates = 0
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history)) { updates++ }
        collect(history, session)
        assertFalse(session.state.effects.isEmpty())
        collect(history, session, listOf(book.copy(enabled = false)))
        assertTrue(session.state.effects.isEmpty())
        assertEquals(2, updates)
    }

    @Test fun disabledEntryAndChangedSignatureDoNotReuseStickyEffect() {
        val history = listOf(UIMessage.user("dragon"))
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        collect(history, session)
        val later = history + UIMessage.user("plain")
        for (changed in listOf(entry.copy(enabled = false), entry.copy(content = "edited"))) {
            val next = WorldBookTimingSession(WorldBookTiming.clockFor(later), session.state)
            assertTrue(collect(later, next, listOf(book.copy(entries = listOf(changed)))).isEmpty())
            assertTrue(next.state.effects.isEmpty())
        }
    }

    @Test fun zeroDurationDelayPreservesLegacyNonSystemMessageCount() {
        val zero = entry.copy(sticky = 0, cooldown = 0, delay = 2)
        val history = listOf(UIMessage(role = MessageRole.TOOL, parts = listOf(UIMessagePart.Text("tool"))), UIMessage.user("dragon"))
        val books = listOf(book.copy(entries = listOf(zero)))
        val without = collect(history, null, books)
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        assertEquals(without, collect(history, session, books))
        assertEquals(listOf(zero.id), without.map { it.id })
        assertTrue(session.state.effects.isEmpty())
    }

    @Test fun constantEntryHonorsDelayAndDoesNotCreateEffectEvenWithKeywords() {
        val constant = entry.copy(constantActive = true, delay = 2)
        val books = listOf(book.copy(entries = listOf(constant)))
        val short = listOf(UIMessage.user("plain"))
        val history = short + UIMessage.user("plain")
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(short))
        assertTrue(collect(short, session, books).isEmpty())
        val ready = WorldBookTimingSession(WorldBookTiming.clockFor(history), session.state)
        assertEquals(listOf(constant.id), collect(history, ready, books).map { it.id })
        assertTrue(ready.state.effects.isEmpty())
    }

    @Test fun budgetTrimmingDoesNotEraseActivationPoint() {
        val preferred = entry.copy(id = kotlin.uuid.Uuid.random(), constantActive = true, priority = 100, content = "A")
        val expensive = entry.copy(content = "worldbook ".repeat(100))
        val history = listOf(UIMessage.user("dragon"))
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        val result = collect(history, session, listOf(book.copy(entries = listOf(preferred, expensive))), budget = 1)
        assertEquals(listOf(preferred.id), result.map { it.id })
        assertEquals(1, session.state.effects[book.id.toString() + ":" + expensive.id]?.activatedAt)
    }

    @Test fun toolStepReusesTheSameClockAndEffectWithoutAdvancing() {
        val history = listOf(UIMessage.user("dragon"))
        var writes = 0
        val session = WorldBookTimingSession(WorldBookTiming.clockFor(history)) { writes++ }
        collect(history, session)
        val first = session.state
        val duringTools = history + UIMessage.assistant("step") + UIMessage(role = MessageRole.TOOL, parts = emptyList())
        collect(duringTools, session)
        assertEquals(first, session.state)
        assertEquals(1, writes)
    }
}
