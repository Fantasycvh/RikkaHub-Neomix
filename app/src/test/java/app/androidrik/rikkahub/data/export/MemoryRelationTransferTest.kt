package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRelationTransferTest {
    private val entries = listOf(
        AssistantMemory(id = "source-a", content = "project"),
        AssistantMemory(id = "source-b", content = "requirements"),
    )
    private val local = entries.mapIndexed { index, entry -> entry.copy(id = "target-$index") }
    private val bundle = AssistantMemoryBundle(
        entries = entries.map { ExportedMemoryEntry(it.content) },
        relations = listOf(ExportedMemoryRelation(0, 1, "DEPENDS_ON")),
    )

    @Test
    fun `round trip every kind without exposing source ids or touching unrelated entries`() {
        val relations = MemoryRelationType.entries.map { MemoryRelation("source-b", "source-a", it) }
        val json = encodeAssistantMemoryBundle(
            "owner", MemoryMode.ENTRIES, entries, emptyList(), relations = relations,
        )
        assertFalse(json.contains("source-"))
        val plan = planAssistantMemoryImport(decodeAssistantMemoryBundle(json), local.reversed(), emptyList())
        assertTrue(plan.entryActions.isEmpty())
        assertEquals(6, plan.mutationCount)
        val expected = MemoryRelationType.entries.map { MemoryRelation("target-1", "target-0", it).canonical() }
        assertEquals(expected, plan.relations.resolveRelations(plan.unchangedEndpoints))
    }

    @Test
    fun `remap successful additions and skip failed writes`() {
        val plan = planAssistantMemoryImport(bundle, local.take(1), emptyList())
        val pending = (plan.entryActions.single() as EntryImportAction.Add).entry
        assertTrue(plan.relations.resolveRelations(plan.unchangedEndpoints).isEmpty())
        val resolved = plan.relations.resolveRelations(plan.unchangedEndpoints + (pending to local.last()))
        assertEquals(listOf(MemoryRelation("target-0", "target-1", MemoryRelationType.DEPENDS_ON)), resolved)
    }

    @Test
    fun `skip conflicts and ambiguous matches on either side`() {
        val conflict = local.take(1) + local.last().copy(description = "local edit")
        val skip = planAssistantMemoryImport(bundle, conflict, emptyList(), MemoryImportConflictPolicy.SKIP)
        assertTrue(skip.relations.isEmpty())
        val duplicate = local + local.first().copy(id = "other")
        assertTrue(planAssistantMemoryImport(bundle, duplicate, emptyList()).relations.isEmpty())
        val repeated = bundle.copy(entries = bundle.entries + bundle.entries.last())
        assertTrue(planAssistantMemoryImport(repeated, local, emptyList()).relations.isEmpty())
    }

    @Test
    fun `legacy bundles and malformed endpoints never synthesize links`() {
        assertTrue(decodeAssistantMemoryBundle("""{"entries":[]}""").relations.isEmpty())
        val mixed = bundle.copy(relations = listOf(
            ExportedMemoryRelation(0, 0, "REPLACES"),
            ExportedMemoryRelation(-1, 1, "BELONGS_TO"),
            ExportedMemoryRelation(0, 2, "FOLLOW_UP"),
            ExportedMemoryRelation(0, 1, "EXECUTE"),
            ExportedMemoryRelation(0, 1, "RELATED"),
            ExportedMemoryRelation(1, 0, "RELATED"),
        ))
        val plan = planAssistantMemoryImport(mixed, local, emptyList())
        assertEquals(MemoryRelationType.RELATED, plan.relations.single().type)
        assertTrue(plan.warnings.isNotEmpty())
    }
}
