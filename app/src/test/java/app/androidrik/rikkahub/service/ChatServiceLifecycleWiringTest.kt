package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P6 · service/ChatService.kt */
class ChatServiceLifecycleWiringTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        .resolve("app/androidrik/rikkahub/service")
    private val service = root.resolve("ChatService.kt").readText().replace("\r\n", "\n")

    private fun String.assertOrder(vararg steps: String) {
        var cursor = 0
        for (step in steps) {
            val index = indexOf(step, cursor)
            assertTrue("Missing or out of order: $step", index >= 0)
            cursor = index + step.length
        }
    }

    @Test
    fun previewAndExecutionUseTheSameWindowAfterHydration() {
        val controller = root.resolve("ChatCompressionController.kt").readText().replace("\r\n", "\n")
        service.substringAfter("suspend fun previewCompressionPlan(").assertOrder(
            "compressionController.previewCompressionPlan(",
            "suspend fun compressToCheckpoint(",
            "compressionController.compressToCheckpoint(",
        )
        controller.substringAfter("private suspend fun planCompressionWindow(").assertOrder(
            "hydrateAll(conversationId)", "withContext(Dispatchers.IO)", "conversations.currentConversation(conversationId)",
            "conversation.compressionPlanForWindow(", "suspend fun previewCompressionPlan(", ".withLock {",
            "planCompressionWindow(", "plan.toCompressionPreview()", "suspend fun compressToCheckpoint(",
            ".withLock {", "planCompressionWindow(",
        )
        root.resolve("ConversationCompressionPlan.kt").readText().assertOrder(
            "compressionWindow()", "if (midTurn && compressAll)", "midTurnCompressionPlan(window)",
            "estimateCompressionPlan(",
        )
    }

    @Test
    fun groupValidationAndCheckpointCommitStayInsideTheOriginalCancellationBoundary() {
        val controller = root.resolve("ChatCompressionController.kt").readText().replace("\r\n", "\n")
        controller.substringAfter("suspend fun compressToCheckpoint(").substringBefore("suspend fun updateCompressionSummaryContent(")
            .assertOrder(
                "compressionMutexes", ".withLock", "summaryRunner.summarize(",
                "val boundaryNode = plan.toCompress.lastOrNull()", "content = checkpointBody",
                "suspend fun commit()", "if (groupCompression)", "currentCoroutineContext().ensureActive()",
                "require(conversations.currentConversation(conversationId).areaFingerprintFor(",
                "checkpoints.addCompressionCheckpoint(", "checkpoints.trimCompressionCheckpoints(",
                "settings.pruneCompressedPrefix && !groupCompression", "checkpoints.pruneCompressedPrefix(",
                "conversations.updateConversationState(conversationId)", "currentCoroutineContext().ensureActive()",
                "if (midTurn || groupCompression) withContext(NonCancellable) { commit() } else commit()",
                "notifyNoticeDelivery()",
            )
        root.resolve("CompressionSummaryRunner.kt").readText().replace("\r\n", "\n").assertOrder(
            "runCompressionLadder(", "attachTraceSection(",
        )
    }

    @Test
    fun creationPublishesAfterInsertionAndIdleRemovalCleansUpBeforePublishing() {
        service.assertOrder(
            "@Synchronized\n    private fun getOrCreateSession(", "sessionRegistry.getOrCreate(conversationId)",
            "private fun removeSession(", "sessionRegistry.removeSession(conversationId)",
        )
        root.resolve("ConversationSessionRegistry.kt").readText().assertOrder(
            "fun getOrCreate(", "sessions.computeIfAbsent(",
            "_sessionsVersion.value++", "fun removeSession(", "if (session.isInUse)",
            "sessions.remove(conversationId, session)", "session.cleanup()", "_sessionsVersion.value++",
        )
    }

    @Test
    fun turnCompletionStillDispatchesQueuedMessagesBeforeNoticesAndOptionalPrecompression() {
        service.substringAfter("onGenerationFinished = { sessionId, cause ->").assertOrder(
            "cause !is CancellationException", "messageQueue?.pause()", "failReplyWaiters(",
            "dispatchNextQueuedMessage(sessionId)", "noticeRequests.trySend(Unit)",
            "if (cause == null) maybePreCompress(sessionId)",
        )
    }
}
