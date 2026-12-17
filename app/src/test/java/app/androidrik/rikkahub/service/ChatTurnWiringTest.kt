package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P7 · service/ChatService.kt */
class ChatTurnWiringTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        .resolve("app/androidrik/rikkahub/service")
    private val turn = root.resolve("ChatService.kt").readText()
        .substringAfter("private suspend fun handleMessageComplete(").substringBefore("private suspend fun finishInterruptedPendingTools(")
    private val requestFactory = root.resolve("ChatGenerationRequestFactory.kt").readText()

    private fun String.ordered(vararg steps: String) {
        var start = 0
        steps.forEach { step ->
            val at = indexOf(step, start)
            assertTrue("Missing or out of order: $step", at >= 0)
            start = at + step.length
        }
    }

    @Test
    fun checkpointIntervalCountsVisibleAndReasoningTextAtTheBoundary() {
        assertEquals(2_000L, streamCheckpointIntervalMs(null))
        val short = UIMessage.assistant("x".repeat(31_999))
        assertEquals(2_000L, streamCheckpointIntervalMs(short))
        assertEquals(4_000L, streamCheckpointIntervalMs(short.copy(parts = short.parts + UIMessagePart.Reasoning("y"))))
    }

    @Test
    fun snapshotRecoveryCheckpointsAndNoticeSuppressionRemainOrdered() {
        requestFactory.substringAfter("suspend fun prepareContext(").ordered(
            "val generationMessages =", "session.replyMessageId.value =", "session.lastCommittedMessages.value = null",
            "session.interruptedStreamMessages.value = null", "val generationOwner =", "tools.snapshotTransformers()",
        )
        turn.ordered(
            "maybeAutoCompress(", "generationRequestFactory.prepareContext(", "val turnCompression = TurnCompression(",
            "withContext(Dispatchers.Main.immediate)", "StreamCheckpointWriter(", "val stream = ChatGenerationStream(",
            "syncScheduledMemory = if (prepared.mayNeedScheduledMemorySync)", "recordScheduledMemorySync(",
            "checkpoints.schedule(updated, latest)", "appEventBus.tryEmit(it)", "workspaceNoticeInbox::suppress",
            "errorReporter.reportGenerationNotice(it", "generationHandler.generateText(",
            "frozenFileAnchorIds = generationRequestFactory.freezeFileAnchors(assistant, conversation)",
            "session.lastCommittedMessages.value = committed", "session.interruptedStreamMessages.value = interrupted",
            "coalesceMessageUpdates(onUndelivered = stream::onUndelivered)", ".onCompletion", "restoreInterruptedStream(session)",
            "stream.finish {", "appEventBus.emit(ended)", ".collect { chunk ->", "stream.onChunk(chunk)",
            "checkpoints.join()", "withContext(NonCancellable)", "checkpoints.cancelAndJoin()", "throw t",
            "generationCompletion.failure(", "generationCompletion.success(",
        )
        root.resolve("ChatGenerationCompletion.kt").readText().ordered(
            "is GenerationPartialFailureException", "message.finishReasoning()", "partialMessages.annotatePartialDraft()",
            "sessions.putConversation(conversationId, updatedConversation)", "saveConversation(conversationId, updatedConversation)",
        )
        assertTrue(requestFactory.contains("tools.assembleTools("))
        val adapters = root.resolve("ChatServiceKoinAdapters.kt").readText()
        assertTrue(
            adapters.contains("internal class DefaultGenerationToolGateway(") &&
                adapters.substringAfter("internal class DefaultGenerationToolGateway(").contains("chatToolFactory.createTools("),
        )
        val moduleSrc = root.parentFile!!.resolve("di/ChatServiceModule.kt").readText()
        assertTrue(moduleSrc.contains("DefaultGenerationToolGateway("))
        val factories = root.resolve("ChatCoordinatorFactories.kt").readText()
        assertTrue(factories.contains("generationToolGatewayFactory.create("))
        assertTrue(root.resolve("ChatService.kt").readText().contains("coordinators.createGenerationRequestFactory("))
    }

    @Test
    fun recoveryProtectsTheLiveSuffixAndPropagatesCancellation() {
        turn.ordered(
            "val turnCompression = TurnCompression(", "compressToCheckpoint(", "keepRecentMessages = request.keepRecentMessages",
            "midTurn = true", "compressAll = request.compressAll", "midTurnMessages = request.messages",
            "if (messageRange != null || groupContext != null) null else turnCompression::compressMidTurn",
            "contextOverflowRecover = if (messageRange != null || groupContext != null) null else turnCompression::recoverContextOverflow",
        )
        root.resolve("TurnCompression.kt").readText().ordered(
            "decideMidTurnCompression(", "midTurnCompressedReplyId = request.replyMessageId",
            "withCompressionStatus {", "request.messages",
            "if (error is CancellationException) throw error", "midTurnAwaitingFirstCheck = true",
            "contextOverflowProtectedStart(request.messages)", "keepRecentMessages = protectedCount",
            "compressAll = false",
            "if (error is CancellationException) throw error",
        )
    }
}
