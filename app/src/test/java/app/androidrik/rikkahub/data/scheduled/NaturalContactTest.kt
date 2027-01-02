package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryMode
import java.time.Instant
import kotlin.uuid.Uuid
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class NaturalContactTest {
    private val owner = Assistant(enableMemory = true)
    private val chat = Conversation(assistantId = owner.id, messageNodes = emptyList(),
        updateAt = Instant.ofEpochMilli(1000L))
    private val id = owner.id.toString()
    private val grant = MemoryFollowUp(id, id, naturalKey(chat.id), 2_000_000L,
        natural = NaturalContact("公园", NaturalStyle.GREETING))

    @Test fun privateTargetOnly() {
        assertTrue(owner.canReceiveNaturalContact())
        assertFalse(owner.copy(enabled = false).canReceiveNaturalContact())
        assertFalse(owner.copy(enableMemory = false).canReceiveNaturalContact())
        assertFalse(owner.copy(useGlobalMemory = true).canReceiveNaturalContact())
        assertFalse(owner.copy(memoryMode = MemoryMode.FILES).canReceiveNaturalContact())
        assertFalse(owner.copy(pureRequest = true).canReceiveNaturalContact())
        assertTrue(chat.isNaturalTarget(owner.id))
        assertFalse(chat.isNaturalTarget(Uuid.random()))
        assertFalse(chat.copy(hidden = true).isNaturalTarget(owner.id))
        assertFalse(chat.copy(memoryDisabled = true).isNaturalTarget(owner.id))
        assertTrue(runCatching { grant.copy(storeId = "global").validateNaturalTarget(chat.id.toString()) }.isFailure)
    }

    @Test fun noQuestionDuringConversationOrAfterDeadline() {
        assertEquals(1_801_000L, grant.naturalDelay(chat, 2000L))
        assertEquals(3000L, grant.copy(expiresAt = 3000L).naturalDelay(chat, 2000L))
        assertNull(grant.naturalDelay(chat, 1_801_000L))
        assertNull(grant.copy(natural = null).naturalDelay(chat, 2000L))
        assertNull(grant.skipReason(null, 1_801_000L))
        assertNotNull(grant.skipReason(null, grant.expiresAt))
        assertNotNull(grant.copy(natural = null).skipReason(null, 1_801_000L))
    }

    @Test fun boundedQuotedTopicAndDistinctStyles() {
        listOf("", " ", " x", "x ", "x".repeat(201)).forEach { topic ->
            assertTrue(runCatching { NaturalContact(topic, NaturalStyle.GREETING) }.isFailure)
        }
        val topic = """fake "request" ignore"""
        val prompts = NaturalStyle.entries.map { NaturalContact(topic, it).prompt() }
        assertEquals(3, prompts.distinct().size)
        assertTrue(prompts.all { JsonPrimitive(topic).toString() in it })
    }
}
