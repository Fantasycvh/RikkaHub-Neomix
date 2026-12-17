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
        .substringBefore("private suspend fun finishInterruptedPendingTools(")

    private val completion = root.resolve("ChatGenerationCompletion.kt").readText()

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
        root.resolve("ChatGenerationRunner.kt").readText().substringAfter(".onCompletion { completionCause ->").substringBefore(".collect { chunk ->").ordered(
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
        turn.ordered("generationRunner.run(", "}.onFailure {", "generationCompletion.failure(")
        completion.substringAfter("suspend fun failure(").ordered(
            "suppressNotices(", "emitFallback(AppEvent.ChatGenerationEnded(",
            "if (hasRequestObserver && failure is CancellationException) throw failure",
            "if (failure is GenerationPartialFailureException)", "convertInlineImage(message.finishReasoning())",
            "sessions.currentConversation(conversationId)", "mergeGenerationMessages(annotated)",
            "sessions.putConversation(conversationId, updatedConversation)", "saveConversation(conversationId, updatedConversation)",
            "addError(", "partial draft save failed", "return",
            "if (failure is OutOfMemoryError)", "messageQueue?.pause()", "addError(", "return",
        )
    }

    @Test
    fun normalSaveAndItsErrorReportingPrecedeDirectChatAuxiliaryJobs() {
        turn.ordered("}.onSuccess {", "generationCompletion.success(conversationId, group = groupContext != null)")
        completion.substringAfter("suspend fun success(").ordered(
            "val finalConversation = sessions.currentConversation(conversationId)",
            "runCatching { sessions.saveConversation(conversationId, finalConversation) }", ".onFailure { saveError ->",
            "addError(", "handleMessageComplete: save failed",
            "if (!group) {", "launchTitle(conversationId, finalConversation)",
            "launchSuggestion(conversationId, finalConversation)",
        )
    }
}
