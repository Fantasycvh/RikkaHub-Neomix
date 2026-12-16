package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

/** P16 · design-chatservice-business-boundaries-2026-12-16. Preserve live metadata before the bulk write. */
class ConversationAnchorManagerTest {
    @Test
    fun refreshUsesLatestMessagesAndWaitsForEveryMatchingSession() = runTest {
        val owner = Uuid.random()
        val store = FakeChatSessionStore(defaultAssistantId = owner)
        val first = store.getOrCreateSession(Uuid.random())
        val second = store.getOrCreateSession(Uuid.random())
        val other = store.getOrCreateSession(Uuid.random())
        val untouched = Conversation.ofId(other.id, Uuid.random())
        other.state.value = untouched
        val resume = CompletableDeferred<Unit>()
        val writes = mutableListOf<Uuid>()
        val refresh = async(start = CoroutineStart.UNDISPATCHED) {
            refreshAnchorSnapshots(
                owner, store.sessions,
                update = { it.copy(frozenAnchors = "snapshot") },
                persist = { id ->
                    assertEquals("snapshot", store.currentConversation(id).frozenAnchors)
                    writes += id
                    if (id == first.id) resume.await()
                },
                bulkUpdate = {
                    assertEquals(listOf(first.id, second.id), writes)
                    7
                },
            )
        }
        assertFalse(refresh.isCompleted)
        assertEquals(listOf(first.id), writes)
        val node = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("streaming delta")),
        ).toMessageNode()
        val live = second.state.value.copy(title = "edited", messageNodes = listOf(node))
        second.state.value = live
        resume.complete(Unit)
        assertEquals(7, refresh.await())
        assertEquals(live.copy(frozenAnchors = "snapshot"), second.state.value)
        assertSame(untouched, other.state.value)
    }

    @Test
    fun failedActiveWriteDoesNotStartBulkUpdate() = runTest {
        val owner = Uuid.random()
        val store = FakeChatSessionStore(defaultAssistantId = owner)
        store.getOrCreateSession(Uuid.random())
        val failure = IllegalStateException("write failed")
        var bulkStarted = false
        val result = runCatching {
            refreshAnchorSnapshots(
                owner, store.sessions,
                update = { it.copy(frozenFileAnchors = "store:") },
                persist = { throw failure },
                bulkUpdate = {
                    bulkStarted = true
                    1
                },
            )
        }
        assertSame(failure, result.exceptionOrNull())
        assertFalse(bulkStarted)
    }
}
