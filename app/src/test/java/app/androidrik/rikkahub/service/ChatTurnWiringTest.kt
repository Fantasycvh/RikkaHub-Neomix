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
    private val runner = root.resolve("ChatGenerationRunner.kt").readText()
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
            "session.interruptedStreamMessages.value = null", "val generationTurn = session.currentTurn",
            "val generationOwner = generationTurn.owner", "tools.snapshotTransformers()",
            "generationTurn = generationTurn,",
        )
        turn.ordered(
            "maybeAutoCompress(", "generationRequestFactory.prepareContext(", "val turnCompression = TurnCompression(",
            "generationRunner.run(", "generationCompletion.failure(", "generationCompletion.success(",
        )
        runner.ordered(
            "val generationTurn = prepared.generationTurn",
            "withStreamCheckpoints(checkpointGeneratingNode)", "val stream = ChatGenerationStream(",
            "syncScheduledMemory = if (prepared.mayNeedScheduledMemorySync)", "scheduledEvidence.recordScheduledMemorySync(",
            "generationTurn,",
            "checkpoints.schedule(updated, latest)", "appEventBus.tryEmit(it)", "workspaceNoticeInbox::suppress",
            "errorReporter.reportGenerationNotice(it",
            "generate(session, base, options, prepared, turnCompression, groupRequestObserver, attempt)",
            "coalesceMessageUpdates(onUndelivered = stream::onUndelivered)", ".onCompletion", "restoreInterruptedStream(session)",
            "stream.finish {", "appEventBus.emit(ended)", ".collect { chunk ->", "stream.onChunk(chunk)",
        )
        runner.substringAfter("private suspend fun generate(").ordered(
            "val generationOwner = prepared.generationOwner",
            "generationHandler.generateText(",
            "if (session.backgroundTaskOwner == generationOwner) workspaceNoticeInbox.atStep",
            "consumeSteering(session, generationOwner, live)",
        )
        runner.substringAfter("internal suspend fun withStreamCheckpoints(").ordered(
            "withContext(Dispatchers.Main.immediate)", "coroutineScope {", "StreamCheckpointWriter(",
            "collect(checkpoints)", "checkpoints.join()", "withContext(NonCancellable)", "checkpoints.cancelAndJoin()", "throw t",
        )
        root.resolve("ChatGenerationCompletion.kt").readText().ordered(
            "is GenerationPartialFailureException", "message.finishReasoning()", "partialMessages.annotatePartialDraft()",
            "sessions.putConversation(conversationId, updatedConversation)", "saveConversation(conversationId, updatedConversation)",
        )
        runner.ordered(
            "generationHandler.generateText(", "messages = prepared.generationMessages,",
            "compressionWindow = prepared.compressionWindow,", "refreshCompressionWindow = if (!allowCompression)",
            "frozenFileAnchorIds = generationRequestFactory.freezeFileAnchors(assistant, conversation)",
            "consumeStepNotices = if (!assistant.pureRequest && messageRange == null && groupContext == null)",
            "consumeMidTurnSteering = if (messageRange == null && groupContext == null)",
            "session.lastCommittedMessages.value = committed", "session.interruptedStreamMessages.value = interrupted",
            "emitIncrementalUpdates = true", "requestObserver = groupRequestObserver",
            "onToolBatchStarted = attempt?.let",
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

    /** design-chatservice-generation-scheduled-memory-2026-12-17 P30 · ranges and group turns differ. */
    @Test
    fun regenerationAndContinuationKeepDistinctInputsAndPreserveSessionBudgets() {
        val facade = root.resolve("ChatService.kt").readText()
        facade.substringAfter("fun regenerateAtMessage(").substringBefore("fun continueMessage(").ordered(
            "scope == RegenerateScope.INCLUDE_FOLLOWING && replyNodeIndex > 0",
            "saveConversation(", "handleMessageComplete(", "messageRange = if (branchRoot)",
            "null", "regenerateBaselineRange(",
        )
        facade.substringAfter("fun continueMessage(").substringBefore("private fun schedulePhoneUseApprovalTimeout(").ordered(
            "session.beginNewTurn()", "handleMessageComplete(", "initialRecoveryHint = if (isOutputLimitTruncation(",
            "CONTINUE_TRUNCATED_HINT", "CONTINUE_INCOMPLETE_HINT",
        )
        turn.ordered("activeSession.replyMessageId.value = null", "val options = ChatGenerationOptions(",
            "generationRequestFactory.prepareBase(", "?: return", "runCatching {", "preparePreCompression(",
            "if (!base.assistant.pureRequest && messageRange == null && groupContext == null)", "maybeAutoCompress(",
            "val session = getOrCreateSession(", "generationRequestFactory.prepareContext(")
        runner.ordered("generationHandler.generateText(", "phoneUseApprovedForTurn = session.phoneUseApprovedForTurn",
            "loopGuard = session.toolLoopGuard", "ruleEngine = if (assistant.pureRequest) RuleEngine() else session.ruleEngine",
            "workspaceBudget = session.workspaceTurnBudget", "phoneUseBudget = session.phoneUseTurnBudget",
            "goalRun = session.goalRun", "thinkingGuard = session.thinkingGuard",
            "loopGate = session.turnLoopGate", "tools = prepared.assembledTools",
            "initialRecoveryHint = options.initialRecoveryHint")
    }

    @Test
    fun recoveryProtectsTheLiveSuffixAndPropagatesCancellation() {
        turn.ordered(
            "val turnCompression = TurnCompression(", "compressToCheckpoint(", "keepRecentMessages = request.keepRecentMessages",
            "midTurn = true", "compressAll = request.compressAll", "midTurnMessages = request.messages",
            "generationRunner.run(",
        )
        runner.ordered(
            "val allowCompression = !assistant.pureRequest && messageRange == null && groupContext == null",
            "if (allowCompression) turnCompression::compressMidTurn else null",
            "contextOverflowRecover = if (allowCompression) turnCompression::recoverContextOverflow else null",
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
