package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.ContextOverflowRecoveryRequest
import app.androidrik.rikkahub.data.ai.MidTurnCompressionOutcome
import app.androidrik.rikkahub.data.ai.MidTurnCompressionRequest
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.CompressionSummary
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P7 · service/ChatService.kt */
class TurnCompressionTest {
    private val id = Uuid.random()
    private val model = Model(modelId = "test")
    private val status = MutableStateFlow<String?>("waiting")
    private val live = listOf(UIMessage.user("old"), UIMessage.user("current"), UIMessage.assistant("partial"))
    private val request = MidTurnCompressionRequest(live, live.last().id, 1, 990, 1000)
    private val overflow = ContextOverflowRecoveryRequest(live, 1, model.id, 1000, null)
    private val summary = CompressionSummary(conversationId = id, content = "summary", messageCount = 1)
    private val errors = mutableListOf<Throwable>()
    private val attempts = mutableListOf<TurnCheckpointRequest>()
    private var result: Result<CompressionSummary?> = Result.success(summary)

    private fun turn(enabled: Boolean = true) = TurnCompression(
        id, Settings(autoCompressEnabled = enabled), model, status, { "busy" },
        checkpoint = {
            assertEquals("busy", status.value)
            attempts += it
            result
        },
        onFailure = {
            assertEquals("waiting", status.value)
            errors += it
        },
    )

    @Test fun failureOnlySuppressesTheSameReplyAndFirstHighCheckStopsFurtherAttempts() = runBlocking {
        val turn = turn()
        val failure = IllegalStateException("failure")
        result = Result.failure(failure)
        assertEquals(MidTurnCompressionOutcome.Failed, turn.compressMidTurn(request))
        assertEquals(listOf(failure), errors)
        assertEquals(MidTurnCompressionOutcome.NotNeeded, turn.compressMidTurn(request))
        result = Result.success(summary)
        assertEquals(MidTurnCompressionOutcome.Compressed, turn.compressMidTurn(request.copy(replyMessageId = Uuid.random())))
        repeat(2) {
            assertEquals(MidTurnCompressionOutcome.NotNeeded, turn.compressMidTurn(request.copy(replyMessageId = Uuid.random())))
        }
        assertEquals(2, attempts.size)
        assertSame(live, attempts.first().messages)
        assertSame(model, attempts.first().followModel)
        assertTrue(attempts.first().compressAll)
        assertEquals("waiting", status.value)
    }

    @Test fun overflowProtectsLatestUserAndRawReplyAndDoesNotReportOrdinaryFailures() = runBlocking {
        val turn = turn()
        assertFalse(turn.recoverContextOverflow(overflow.copy(messages = listOf(live.last()))))
        assertTrue(turn.recoverContextOverflow(overflow))
        assertSame(live, attempts.single().messages)
        assertEquals(2, attempts.single().keepRecentMessages)
        assertFalse(attempts.single().compressAll)
        result = Result.failure(IllegalStateException("failure"))
        assertFalse(turn.recoverContextOverflow(overflow))
        assertTrue(errors.isEmpty())
        assertEquals("waiting", status.value)
    }

    @Test fun disabledAndEmptyResultsSkipAndCancellationRestoresStatus() = runBlocking {
        val disabled = turn(false)
        assertEquals(MidTurnCompressionOutcome.NotNeeded, disabled.compressMidTurn(request))
        assertFalse(disabled.recoverContextOverflow(overflow))
        assertTrue(attempts.isEmpty())
        val empty = turn()
        result = Result.success(null)
        repeat(2) {
            assertEquals(MidTurnCompressionOutcome.NotNeeded, empty.compressMidTurn(request.copy(replyMessageId = Uuid.random())))
        }
        assertEquals(1, attempts.size)
        val cancelled = CancellationException("cancel")
        result = Result.failure(cancelled)
        assertSame(cancelled, runCatching { turn().compressMidTurn(request) }.exceptionOrNull())
        assertSame(cancelled, runCatching { turn().recoverContextOverflow(overflow) }.exceptionOrNull())
        assertEquals("waiting", status.value)
        assertTrue(errors.isEmpty())
    }
}
