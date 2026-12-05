package app.androidrik.rikkahub.data.model

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.repository.computeNodeDiff
import app.androidrik.rikkahub.data.repository.conversationEntityToConversation
import app.androidrik.rikkahub.data.repository.conversationToConversationEntity
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationMissingTopologyTest {
    private fun node(text: String, parentId: Uuid? = null) =
        MessageNode(parentId = parentId, messages = listOf(UIMessage.user(text)))

    private fun Conversation.texts() = currentMessages.map { it.toText() }

    @Test
    fun `fully unreadable active path stays empty instead of falling back to a sibling`() {
        val root = Uuid.random()
        val leaf = Uuid.random()
        val side = node("side", root)
        val conversation = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(side), activeLeafNodeId = leaf,
            missingNodeParents = mapOf(root to null, leaf to root),
        )

        assertEquals(emptyList<MessageNode>(), conversation.messageNodes.pathToLeaf(leaf, conversation.missingNodeParents))
        assertTrue(conversation.pathNodes().isEmpty())
        assertTrue(conversation.currentMessages.isEmpty())

        val continued = conversation.mergeGenerationMessages(listOf(UIMessage.user("new")))
        assertEquals(listOf("new"), continued.texts())
        assertEquals(leaf, continued.messageNodes.last().parentId)
    }

    @Test
    fun `export and import remap preserve missing ancestors and keep sibling off the active path`() {
        val root = node("root")
        val missing = Uuid.random()
        val side = node("side", root.id)
        val leaf = node("leaf", missing)
        val source = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(root, side, leaf), activeLeafNodeId = leaf.id,
            missingNodeParents = mapOf(missing to root.id),
        )

        val parsed = ConversationSerializer.parse(ConversationSerializer.toJson(source))
        assertEquals(listOf("root", "leaf"), parsed.texts())
        assertEquals(source.missingNodeParents, parsed.missingNodeParents)

        val imported = parsed.remapForImport(Uuid.random())
        assertEquals(listOf("root", "leaf"), imported.texts())
        val oldIds = source.messageNodes.map { it.id }.toSet() + source.missingNodeParents.keys
        assertFalse(imported.missingNodeParents.keys.any { it in oldIds })
        assertFalse(imported.missingNodeParents.values.filterNotNull().any { it in oldIds })
        assertEquals(imported.messageNodes.first().id, imported.missingNodeParents.values.single())
        assertEquals(imported.missingNodeParents.keys.single(), imported.messageNodes.last().parentId)
        assertEquals(listOf("root", "leaf"), reloadInserted(imported).texts())
    }

    @Test
    fun `missing root and active leaf survive export import and stored empty placeholders`() {
        val root = Uuid.random()
        val badLeaf = Uuid.random()
        val good = node("active", root)
        val side = node("side", root)
        val source = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(good, side), activeLeafNodeId = badLeaf,
            missingNodeParents = mapOf(root to null, badLeaf to good.id),
        )
        val imported = ConversationSerializer.parse(ConversationSerializer.toJson(source)).remapForImport(Uuid.random())
        val reloaded = reloadInserted(imported)

        assertEquals(listOf("active"), reloaded.texts())
        assertEquals(imported.missingNodeParents, reloaded.missingNodeParents)
        assertEquals(imported.activeLeafNodeId, reloaded.activeLeafNodeId)
        assertEquals(2, reloaded.messageNodes.size)
        assertFalse(reloaded.isSparse)

        val emptyPath = source.copy(missingNodeParents = mapOf(root to null, badLeaf to root))
        val emptyImported = ConversationSerializer.parse(ConversationSerializer.toJson(emptyPath)).remapForImport(Uuid.random())
        assertTrue(reloadInserted(emptyImported).currentMessages.isEmpty())
        assertEquals(2, reloadInserted(emptyImported).messageNodes.size)

        val allMissing = source.copy(messageNodes = emptyList(), missingNodeParents = mapOf(root to null, badLeaf to root))
        val allMissingImported = ConversationSerializer.parse(ConversationSerializer.toJson(allMissing)).remapForImport(Uuid.random())
        val allMissingReloaded = reloadInserted(allMissingImported)
        assertTrue(allMissingReloaded.messageNodes.isEmpty())
        assertEquals(allMissingImported.missingNodeParents, allMissingReloaded.missingNodeParents)
        assertTrue(allMissingReloaded.currentMessages.isEmpty())
    }

    @Test
    fun `historical conversation JSON without missing topology still decodes`() {
        val legacy = """{"id":"00000000-0000-0000-0000-000000000001","assistantId":"00000000-0000-0000-0000-000000000002","messageNodes":[]}"""
        val decoded = JsonInstant.decodeFromString<Conversation>(legacy)
        assertTrue(decoded.missingNodeParents.isEmpty())
        assertTrue(decoded.currentMessages.isEmpty())
    }

    @Test
    fun `placeholder insertion handles long missing chains without recursion`() {
        val ids = List(5_000) { Uuid.random() }
        val leaf = node("leaf", ids.last())
        val source = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(leaf), activeLeafNodeId = leaf.id,
            missingNodeParents = ids.mapIndexed { index, id -> id to ids.getOrNull(index - 1) }.toMap(),
        )
        val stored = source.nodesForInsertion()
        assertEquals(ids + leaf.id, stored.map { it.id })
        assertEquals(listOf("leaf"), reloadInserted(source).texts())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `cyclic missing topology is rejected before inserting a snapshot`() {
        val a = Uuid.random()
        val b = Uuid.random()
        Conversation(assistantId = Uuid.random(), messageNodes = emptyList(),
            missingNodeParents = mapOf(a to b, b to a)).nodesForInsertion()
    }

    /** Use the actual write plan and entity mapper so the test covers losing transient state at reload. */
    private fun reloadInserted(conversation: Conversation): Conversation {
        val rows = computeNodeDiff(conversation.id.toString(), emptyList(), conversation.nodesForInsertion()).toWrite
        val nodes = rows.sortedBy { it.nodeIndex }.map { row ->
            MessageNode(
                id = Uuid.parse(row.id), parentId = row.parentId?.let(Uuid::parse),
                messages = JsonInstant.decodeFromString<List<UIMessage>>(row.messages), selectIndex = row.selectIndex,
            )
        }
        return conversationEntityToConversation(conversationToConversationEntity(conversation), nodes)
    }
}
