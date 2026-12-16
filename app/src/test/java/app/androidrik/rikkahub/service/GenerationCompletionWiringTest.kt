package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** P21a · design-chatservice-business-boundaries-2026-12-16. Pin exit ordering before moving projections. */
class GenerationCompletionWiringTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        .resolve("app/androidrik/rikkahub/service")
    private val turn = root.resolve("ChatService.kt").readText()
        .substringAfter("private suspend fun handleMessageComplete(")
        .substringBefore("private suspend fun collectAwaitableBackgroundTasks(")

    private fun String.ordered(vararg steps: String) {
        var offset = 0
        for (step in steps) {
            val index = indexOf(step, offset)
            assertTrue("Missing or out of order: $step", index >= 0)
            offset = index + step.length
        }
    }

    @Test
    fun interruptedTailAndOriginalPreviewSurviveEmptyCandidateRemoval() {
        turn.substringAfter(".onCompletion { completionCause ->").substringBefore(".collect { chunk ->").ordered(
            "restoreInterruptedStream(session)", "val ended = stream.finish {",
            "groupContext == null || completionCause !is CancellationException",
            "chat_generation_empty_reply", "appEventBus.emit(ended)",
        )
        root.resolve("ChatGenerationStream.kt").readText().substringAfter("fun finish(").ordered(
            "sessions.currentConversation(conversationId).finishGenerationReasoning()", "session.replyMessageId.value",
            "completed.withoutEmptyGenerationCandidate(", "sessions.putConversation(conversationId, trimmed ?: completed)",
            "if (trimmed != null) onEmptyReply()", "AppEvent.ChatGenerationEnded(",
            "contentPreview = completed.currentMessages.lastOrNull()",
        )
    }

    @Test
    fun failureEmitsFallbackBeforeBudgetCancellationAndPersistsDraftBeforeReturning() {
        turn.substringAfter("checkpoints.cancelAndJoin()").ordered(
            "workspaceNoticeInbox.suppress(", "appEventBus.tryEmit(AppEvent.ChatGenerationEnded(",
            "if (groupRequestObserver != null && it is CancellationException) throw it",
            "if (it is GenerationPartialFailureException)", "sessionFiles.convertBase64ImagePartToLocalFile(message.finishReasoning())",
            "getConversationFlow(conversationId).value", "mergeGenerationMessages(annotated)",
            "updateConversation(conversationId, updatedConversation)", "saveConversation(conversationId, updatedConversation)",
            "addError(", "partial draft save failed", "return@onFailure",
            "if (it is OutOfMemoryError)", "messageQueue?.pause()", "addError(", "return@onFailure",
        )
    }

    @Test
    fun normalSaveAndItsErrorReportingPrecedeDirectChatAuxiliaryJobs() {
        turn.substringAfter("val finalConversation = getConversationFlow(conversationId).value").ordered(
            "runCatching { saveConversation(conversationId, finalConversation) }", ".onFailure { saveError ->",
            "addError(", "handleMessageComplete: save failed",
            "if (groupContext == null) launchAuxJob(conversationId, AuxJobRegistry.Kind.TITLE)",
            "if (groupContext == null) launchAuxJob(conversationId, AuxJobRegistry.Kind.SUGGESTION)",
        )
    }
}
