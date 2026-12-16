package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P6 · service/ChatService.kt */
class ChatServiceLifecycleWiringTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        .resolve("app/androidrik/rikkahub/service")
    private val service = root.resolve("ChatService.kt").readText().replace("\r\n", "\n")
    private val lifecycle = root.resolve("ChatSessionLifecycle.kt").readText()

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
            "private val sessionLifecycle = ChatSessionLifecycle(", "getOrCreateSession = ::getOrCreateSession",
            "override fun removeSession(", "sessionLifecycle.removeSession(conversationId)",
            "@Synchronized\n    private fun getOrCreateSession(", "sessionLifecycle.getOrCreateUnderServiceLock(conversationId)",
        )
        lifecycle.assertOrder(
            "ConversationSessionRegistry(::createSession)", "registry.getOrCreate(conversationId)",
            "registry.removeSession(conversationId)", "val settings = currentSettings()",
            "loopGuardConfigurationProvider = { currentSettings().loopGuardConfiguration() }", "onIdle = ::removeSession",
        )
        root.resolve("ConversationSessionRegistry.kt").readText().assertOrder(
            "fun getOrCreate(", "sessions.computeIfAbsent(",
            "_sessionsVersion.value++", "fun removeSession(", "if (session.isInUse)",
            "sessions.remove(conversationId, session)", "session.cleanup()", "_sessionsVersion.value++",
        )
    }

    @Test
    fun referenceAcquisitionNotifiesAndAuxiliaryCancellationReleasesInFinally() {
        // design-chatservice-session-stop-2026-12-17 P22
        service.assertOrder(
            "sessionLifecycle.addConversationReference(conversationId)",
            "sessionLifecycle.removeConversationReference(conversationId)",
            "sessionLifecycle.launchWithConversationReference(conversationId, block)",
        )
        lifecycle.substringAfter("fun addConversationReference(").assertOrder(
            "getOrCreateSession(conversationId).acquire()", "notifyNoticeDelivery()",
            "fun removeConversationReference(", "sessions[conversationId]?.release()",
            "fun launchWithConversationReference(", "appScope.launch {", "addConversationReference(conversationId)",
            "try {", "block()", "finally {", "removeConversationReference(conversationId)",
        )
    }

    /** design-chatservice-session-stop-2026-12-17 P23 · 普通更新检查附件，流式更新跳过扫描。 */
    @Test
    fun attachmentScanPrecedesPublicationAndSparseSaveUsesOnlyInMemoryRemovals() {
        service.substringAfter("private fun updateConversation(").substringBefore("private fun updateConversationStreaming(")
            .assertOrder("if (conversation.id != conversationId) return", "if (conversation === session.state.value) return",
                "sessionFiles.checkFilesDelete(conversation, session.state.value)", "session.state.value = conversation")
        val streaming = service.substringAfter("private fun updateConversationStreaming(").substringBefore("fun updateConversationState(")
        root.resolve("ChatSessionFiles.kt").readText().assertOrder(
            "fun checkFilesDelete(", "newConversation.files", "oldConversation.files", "oldFiles.filter",
            "newFiles.none { it == file }", "chatDraftStore?.referencesLocalFile(file.toString(), filesManager.getFilesDir()) != true",
            "if (deletedFiles.isNotEmpty())", "filesManager.deleteChatFiles(deletedFiles)",
        )
        assertFalse("sessionFiles" in streaming)
        assertFalse("checkFilesDelete" in streaming)
        assertFalse(".files" in streaming)
        streaming.assertOrder("getOrCreateSession(conversationId)", "session.state.value = conversation")
        service.substringAfter("suspend fun saveConversation(conversationId: Uuid, conversation: Conversation, force:").assertOrder(
            "if (!force && !exists", "getConversationFlow(conversationId).value.messageNodes",
            "previousNodes.map { it.id }.filterNot { it in currentNodeIds }", "deleteNodeFavorites(",
            "updateConversation(conversationId, updatedConversation)", "if (!exists)",
            "insertConversation(updatedConversation)", "updateConversation(updatedConversation, removedNodeIds)",
        )
    }

    @Test
    fun turnCompletionStillDispatchesQueuedMessagesBeforeNoticesAndOptionalPrecompression() {
        service.substringAfter("private val sessionLifecycle = ChatSessionLifecycle(").substringBefore("private val sessions").assertOrder(
            "dispatchNextQueuedMessage = { dispatchNextQueuedMessage(it) }",
            "notifyNoticeDelivery = { noticeRequests.trySend(Unit) }", "maybePreCompress = ::maybePreCompress",
        )
        lifecycle.substringAfter("onGenerationFinished = ::onGenerationFinished,").assertOrder(
            "private fun onGenerationFinished(",
            "cause !is CancellationException", "messageQueue?.pause()", "failReplyWaiters(",
            "appScope.launch {", "dispatchNextQueuedMessage(sessionId)", "notifyNoticeDelivery()",
            "if (cause == null) maybePreCompress(sessionId)",
        )
    }
}
