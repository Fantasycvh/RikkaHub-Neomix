package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.NodeSummary
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.data.repository.PrefixPruneResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

/** design-longfile-architecture-2026-12-13 P6 · service/ChatService.kt */
class CompressionCheckpointStateTest {
    private val root = UIMessage.user("first").toMessageNode()
    private val side = UIMessage.assistant("other").toMessageNode().copy(parentId = root.id)
    private val leaf = UIMessage.assistant("active").toMessageNode().copy(parentId = root.id)
    private val chat = Conversation.ofId(Uuid.random(), messages = listOf(root, side, leaf))
        .copy(activeLeafNodeId = leaf.id)

    @Test
    fun activePathSuppliesBoundaryAndFingerprintAndNativeCountsCarryOver() {
        val previous = chat.prepareCompressionCheckpoint(chat.id, root, "first", 4).checkpoint.copy(seq = 7)
        val current = chat.copy(compressionSummaries = listOf(previous))
        val (index, checkpoint) = current.prepareCompressionCheckpoint(chat.id, leaf, "second", 1)
        assertEquals(1, index)
        assertEquals(leaf.id.toString(), checkpoint.boundaryNodeId)
        assertNotNull(checkpoint.areaFingerprint)
        assertEquals(current.areaFingerprintFor(1), checkpoint.areaFingerprint)
        assertEquals(5, checkpoint.messageCount)
        assertEquals(8, checkpoint.seq)
        assertEquals(1, checkpoint.batchCount)
        assertEquals("second", checkpoint.content)
    }

    @Test
    fun importedCountContributesWithoutAdvancingNativeSequence() {
        val imported = UIMessage.assistant("summary").copy(isContextCheckpoint = true)
            .toMessageNode().copy(parentId = root.id)
        val next = leaf.copy(parentId = imported.id)
        val current = chat.copy(messageNodes = listOf(root, imported, next))
        val checkpoint = current.prepareCompressionCheckpoint(chat.id, next, "new", 1).checkpoint
        assertEquals(2, checkpoint.messageCount)
        assertEquals(1, checkpoint.seq)
    }

    @Test
    fun previewAndRecoveryKeepRecentMessagesWhileMidTurnOnlyUsesUncoveredActivePath() {
        val previous = chat.prepareCompressionCheckpoint(chat.id, root, "existing", 1).checkpoint
        val current = chat.copy(compressionSummaries = listOf(previous))
        fun plan(midTurn: Boolean, compressAll: Boolean) =
            current.compressionPlanForWindow(100, 0.2, 2, midTurn, compressAll)

        val preview = plan(midTurn = false, compressAll = true)
        assertNull(preview.toCompressionPreview())
        assertEquals(preview, plan(midTurn = true, compressAll = false))
        val all = plan(midTurn = true, compressAll = true)
        assertEquals(listOf(leaf), all.toCompress)
        assertEquals(1, all.toCompressionPreview()?.toCompressCount)
        assertEquals(0, all.toCompressionPreview()?.keptCount)
    }

    @Test
    fun pruneOnlyRemovesDeletedBodiesAndPreservesConcurrentMetadata() {
        val saved = chat.prepareCompressionCheckpoint(chat.id, leaf, "saved", 2).checkpoint
        val latest = chat.copy(title = "updated")
        val summaries = listOf(NodeSummary(leaf.id, null, 0, messageBytes = 1L))
        val unchanged = latest.copy(compressionSummaries = listOf(saved))
        assertEquals(unchanged, latest.withCompressionCheckpoint(saved, null))
        assertEquals(unchanged, latest.withCompressionCheckpoint(saved, PrefixPruneResult(emptySet(), summaries, null)))
        val pruned = latest.withCompressionCheckpoint(
            saved, PrefixPruneResult(setOf(root.id, side.id), summaries, saved.areaFingerprint)
        )
        assertEquals(unchanged.copy(messageNodes = listOf(leaf), nodeSummaries = summaries), pruned)
    }
}
