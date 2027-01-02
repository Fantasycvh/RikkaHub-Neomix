package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import app.androidrik.rikkahub.ui.pages.assistant.detail.ProposalReview
import org.junit.Assert.*
import org.junit.Test

class RelationProposalTest {
    private val input = listOf(
        ProposalInput("private-a", 11, 3, "面试前准备作品集"),
        ProposalInput("private-b", 12, 4, "整理作品集"),
    )
    private val row = """{"from":"M1","to":"M2","type":"DEPENDS_ON","reason":"面试需要作品集",
        "fromQuote":"面试前","toQuote":"整理作品集"}"""
    private fun parse(vararg rows: String) =
        parseRelationProposals(rows.joinToString(",", "[", "]"), input, emptyList())

    @Test fun onlyTemporaryLabelsAndChosenTextAreSent() {
        val payload = proposalPayload(input)
        assertEquals("""[{"label":"M1","text":"面试前准备作品集"},{"label":"M2","text":"整理作品集"}]""", payload)
        assertFalse(RELATION_PROPOSAL_PROMPT.contains(input.first().text))
        assertTrue(runCatching { proposalPayload(input.take(1)) }.isFailure)
        assertTrue(runCatching { proposalPayload(input + input.first()) }.isFailure)
        assertTrue(runCatching { proposalPayload(List(7) { input.first().copy(id = "item-$it") }) }.isFailure)
    }

    @Test fun readonlyUnsavedOrBlankEntriesAreNotEligible() {
        val row = AssistantMemory(id = "opaque", content = "x".repeat(599) + "😀", sortKey = 4)
        assertEquals("x".repeat(599), ProposalInput.from(row)?.text)
        assertNull(ProposalInput.from(row.copy(sharedReadOnly = true)))
        assertNull(ProposalInput.from(row.copy(sortKey = 0)))
        assertNull(ProposalInput.from(row.copy(content = "   ")))
        assertNull(ProposalInput.from(row.copy(id = "")))
    }

    @Test fun onlyValidTypesLocalLabelsAndVerbatimQuotesSurvive() {
        val invalid = listOf(
            row.replace("M2", "M3"), row.replace("M1", "M2"), row.replace("M1", "private-a"),
            row.replace("DEPENDS_ON", "DELETE"), row.replace("面试前", "伪造"), row.replace("整理作品集", "面试前"),
            row.replace("面试需要作品集", " "), row.replace("面试需要作品集", "x".repeat(151)),
            row.replace("\"M2\"", "2"), row.replace("}", ",\"auto\":true}"),
        )
        invalid.forEach { assertNull(parse(it)) }
        val accepted = checkNotNull(parse(invalid.first(), row, invalid.last())).single()
        assertEquals(MemoryRelation("private-a", "private-b", MemoryRelationType.DEPENDS_ON), accepted.edge)
        assertEquals("整理作品集", accepted.toQuote)
    }

    @Test fun malformedOrOversizedEnvelopesAreNotNoSuggestions() {
        assertTrue(checkNotNull(parse()).isEmpty())
        assertNull(parseRelationProposals("not json", input, emptyList()))
        assertNull(parseRelationProposals(row, input, emptyList()))
        assertNull(parseRelationProposals("[]" + " ".repeat(16_384), input, emptyList()))
        assertNull(parse(*Array(7) { row }))
    }

    @Test fun collapseDuplicatesAndSuppressIncompatibleOrExistingPairs() {
        val related = row.replace("DEPENDS_ON", "RELATED")
        val reverse = """{"from":"M2","to":"M1","type":"RELATED","reason":"面试需要作品集",
            "fromQuote":"整理作品集","toQuote":"面试前"}"""
        assertEquals(1, checkNotNull(parse(related, reverse)).size)
        assertEquals(1, checkNotNull(parse(row, row)).size)
        assertTrue(checkNotNull(parse(row, related)).isEmpty())
        val existing = MemoryRelation("private-b", "private-a", MemoryRelationType.FOLLOW_UP)
        assertTrue(checkNotNull(parseRelationProposals("[$row]", input, listOf(existing))).isEmpty())
    }

    @Test fun mustBeCurrentEnabledPrivateEntryStoreAndEnabledChatProvider() {
        val model = Model(modelId = "offline-fixture")
        val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "fixture")
        val owner = Assistant(enableMemory = true, chatModelId = model.id)
        val settings = Settings.dummy().copy(providers = listOf(provider), assistants = listOf(owner))
        val store = owner.memoryId()
        val target = checkNotNull(settings.proposalTarget(store))
        assertEquals(model, target.model)
        assertNull(settings.proposalTarget("global"))
        assertNull(settings.copy(pureRequestEnabled = true).proposalTarget(store))
        assertNull(settings.copy(providers = listOf(provider.copy(enabled = false))).proposalTarget(store))
        assertNull(settings.copy(providers = emptyList()).proposalTarget(store))
        listOf(owner.copy(enabled = false), owner.copy(enableMemory = false), owner.copy(pureRequest = true),
            owner.copy(useGlobalMemory = true), owner.copy(memoryMode = MemoryMode.FILES)).forEach {
            assertNull(settings.copy(assistants = listOf(it)).proposalTarget(store))
        }
        val review = ProposalReview(store, target, input, 100L, emptyList())
        assertFalse(review.isFresh(99L))
        assertTrue(review.isFresh(100L + PROPOSAL_TTL_MS - 1L))
        assertFalse(review.isFresh(100L + PROPOSAL_TTL_MS))
    }
}
