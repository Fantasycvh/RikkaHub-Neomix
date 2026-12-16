package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.NodeSummary
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** P19 · design-chatservice-business-boundaries-2026-12-16. Hydration follows the active branch. */
class ConversationHistoryLoaderTest {
    private fun node(text: String, parent: MessageNode? = null) =
        MessageNode(parentId = parent?.id, messages = listOf(UIMessage.user(text)))

    private val root = node("root")
    private val next = node("next", root)
    private val sibling = node("other branch", root)
    private val tail = node("tail", next)
    private val sparse = Conversation(
        assistantId = Uuid.random(),
        messageNodes = listOf(sibling, tail),
        activeLeafNodeId = tail.id,
        nodeSummaries = listOf(root, next, sibling, tail).mapIndexed { index, item ->
            NodeSummary(item.id, item.parentId, index, messageBytes = 100)
        },
    )

    @Test
    fun pageUsesActivePathAndIgnoresLoadedSiblings() {
        assertEquals(listOf(next.id), sparse.earlierNodeIds(1))
        assertEquals(listOf(root.id, next.id), sparse.earlierNodeIds(80))
        assertTrue(sparse.earlierNodeIds(0).isEmpty())
        assertTrue(sparse.copy(messageNodes = listOf(sibling)).earlierNodeIds(80).isEmpty())
        assertTrue(sparse.copy(nodeSummaries = emptyList()).earlierNodeIds(80).isEmpty())
    }

    @Test
    fun hydrationKeepsNewerNodesDeduplicatesAndPreservesUnsummarizedTail() {
        val live = tail.copy(messages = listOf(UIMessage.assistant("newer")))
        val appended = node("new", live)
        val latest = sparse.copy(title = "changed", messageNodes = listOf(sibling, live, appended))
        val result = latest.withHydratedNodes(listOf(tail, next, root, next))
        assertEquals(listOf(root, next, sibling, live, appended), result.messageNodes)
        assertSame(live, result.messageNodes[3])
        assertEquals("changed", result.title)
        assertEquals(latest.nodeSummaries, result.nodeSummaries)
    }

    @Test
    fun onlyEmptyIdlePlaceholdersCanBeRestoredFromNonemptyStorage() {
        val session = FakeChatSessionStore().getOrCreateSession(sparse.id)
        val empty = session.state.value
        assertTrue(session.canRestorePlaceholder(sparse))
        assertFalse(session.canRestorePlaceholder(empty))
        session.state.value = sparse
        assertFalse(session.canRestorePlaceholder(sparse))
        session.state.value = empty
        val job = Job()
        session.setJob(job)
        try {
            assertFalse(session.canRestorePlaceholder(sparse))
        } finally {
            job.complete()
        }
        assertTrue(session.canRestorePlaceholder(sparse))
        session.messageQueue.enqueue(parts = listOf(UIMessagePart.Text("pending")))
        assertFalse(session.canRestorePlaceholder(sparse))
    }
}
