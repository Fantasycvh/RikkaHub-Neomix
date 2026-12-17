package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-generation-scheduled-memory-2026-12-17 P31 · final persistence must wait for writer cleanup. */
class GenerationCheckpointScopeTest {
    @Test fun successfulCollectionWaitsForTheLastWrite() = exercise(Exit.SUCCESS)
    @Test fun cancellationWaitsForWriterCleanup() = exercise(Exit.CANCEL)
    @Test fun failureCancelsWriterAndPreservesOriginalCause() = exercise(Exit.FAILURE)

    private enum class Exit { SUCCESS, CANCEL, FAILURE }

    private fun exercise(exit: Exit) = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            withTimeout(10_000) {
                val reply = UIMessage.assistant("tail")
                val chat = Conversation.ofId(Uuid.random(), messages = listOf(reply.toMessageNode()))
                val started = CompletableDeferred<Unit>()
                val cleaning = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val finished = CompletableDeferred<Unit>()
                val failure = IllegalStateException("flow")
                val result = async {
                    runCatching {
                        withStreamCheckpoints({ _, _ ->
                            try {
                                started.complete(Unit)
                                if (exit != Exit.SUCCESS) awaitCancellation()
                            } finally {
                                withContext(NonCancellable) {
                                    cleaning.complete(Unit)
                                    release.await()
                                }
                            }
                        }) { writer ->
                            writer.schedule(chat, reply, 2_000)
                            started.await()
                            when (exit) {
                                Exit.CANCEL -> awaitCancellation()
                                Exit.FAILURE -> throw failure
                                Exit.SUCCESS -> Unit
                            }
                        }
                    }.also { finished.complete(Unit) }
                }
                try {
                    started.await()
                    if (exit == Exit.CANCEL) result.cancel()
                    cleaning.await()
                    assertFalse(finished.isCompleted)
                } finally {
                    release.complete(Unit)
                }
                result.join()
                assertTrue(finished.isCompleted)
                when (exit) {
                    Exit.SUCCESS -> result.await().getOrThrow()
                    Exit.FAILURE -> {
                        // Coroutine stack-trace recovery may copy the exception across a suspend boundary.
                        val thrown = result.await().exceptionOrNull()
                        assertTrue(thrown is IllegalStateException)
                        assertSame(failure, generateSequence(thrown) { it.cause }.last())
                    }
                    Exit.CANCEL -> assertTrue(result.isCancelled)
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
