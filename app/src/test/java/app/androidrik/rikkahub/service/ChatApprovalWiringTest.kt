package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** P20 · design-chatservice-business-boundaries-2026-12-16. Keep the two job policies distinct. */
class ChatApprovalWiringTest {
    private val source = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        .resolve("app/androidrik/rikkahub/service/ChatService.kt").readText()

    private fun String.ordered(vararg steps: String) {
        var offset = 0
        for (step in steps) {
            val index = indexOf(step, offset)
            assertTrue("Missing or out of order: $step", index >= 0)
            offset = index + step.length
        }
    }

    @Test
    fun singleApprovalCapturesBeforeWaitingAndPersistsBeforeCheckingForResume() {
        source.substringAfter("fun handleToolApproval(").substringBefore("fun prewarmPromptTokenCounts(").ordered(
            "pendingApprovalCalls(", "singleOrNull", "scheduledMemory.resolve(session, target.queueKey(owner)",
            "val previousJob = session.getJob()", "afterPreviousGeneration(previousJob)",
            "val conversation = session.state.value", "conversation.resolveApprovalTarget(target)",
            "conversation.withToolDecision(", "withContext(Dispatchers.IO)",
            "saveConversation(conversationId, decidedConversation)", "if (!hasPendingTools)", "yield()",
            "resumeAfterGroupApproval(", "_generationDoneFlow.emit(conversationId)",
            "session.setJob(job, cancelPrevious = false)",
        )
    }

    @Test
    fun batchApprovalRoutesScheduledMemoryBeforeCancellationAndPersistsBeforeResume() {
        source.substringAfter("fun handleApproveAllPending(").substringBefore("private suspend fun resumeAfterGroupApproval(").ordered(
            "pendingScheduledMemoryTools(", "scheduledMemory.resolve(", "return", "session.getJob()?.cancel()",
            "appScope.launch", "session.state.value.approveAllPendingTools", "session.phoneUseApprovedForTurn = true",
            "return@launch", "withContext(Dispatchers.IO)",
            "saveConversation(", "yield()", "resumeAfterGroupApproval(", "_generationDoneFlow.emit(conversationId)",
            "session.setJob(job)",
        )
    }

    @Test
    fun phoneTimeoutRechecksLivePendingCallBeforeDenying() {
        source.substringAfter("private fun schedulePhoneUseApprovalTimeout(").substringBefore("fun handleToolApproval(").ordered(
            "delay(PHONE_USE_APPROVAL_TIMEOUT_MS", "sessions[conversationId]", "session.state.value",
            "it.toolCallId == toolCallId && it.isPending && it.toolName == PHONE_USE_TOOL_NAME",
            "if (stillPending)", "handleToolApproval(", "approved = false", "reason = PHONE_USE_APPROVAL_TIMEOUT_REASON",
        )
    }
}
