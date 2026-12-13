package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.markGeneratingNodeIncompleteById
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P7 · service/ChatService.kt */
class StreamCheckpointWriterTest {
    private val first = UIMessage.assistant("first")
    private val second = UIMessage.assistant("second")
    private val chat = Conversation.ofId(Uuid.random(), messages = listOf(first.toMessageNode(), second.toMessageNode()))

    @Test fun throttlesUnchangedMessagesAndNeverOverlapsWrites() = runBlocking {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val writes = mutableListOf<Pair<Conversation, Uuid>>()
            val writer = StreamCheckpointWriter(this) { conversation, nodeId ->
                writes += conversation to nodeId
                started.complete(Unit)
                release.await()
            }
            writer.schedule(chat, first, 1999)
            writer.schedule(chat, first, 2000)
            started.await()
            writer.schedule(chat, second, 4000)
            release.complete(Unit)
            writer.join()
            writer.schedule(chat, first, 4000)
            writer.join()
            assertEquals(1, writes.size)
            writer.schedule(chat, second, 4000)
            writer.join()
            assertEquals(chat.messageNodes.map { chat.markGeneratingNodeIncompleteById(it.id) to it.id }, writes)
        }
    }

    @Test fun cancellationWaitsForPendingWriterCleanup() = runBlocking {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val writer = StreamCheckpointWriter(this) { _, _ ->
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
            writer.schedule(chat, first, 2000)
            started.await()
            writer.cancelAndJoin()
            assertTrue(stopped.isCompleted)
        }
    }
}
