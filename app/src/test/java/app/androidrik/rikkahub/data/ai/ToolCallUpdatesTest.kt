package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-longfile-architecture-2026-12-13 P2 · data/ai/GenerationHandler.kt */
class ToolCallUpdatesTest {
    private fun call(id: String) = UIMessagePart.Tool(toolCallId = id, toolName = "test", input = "{}")

    @Test
    fun approvalChecksVisitEveryCallInOrderAndHeadlessDenialOnlyChangesNewRequests() {
        val done = call("done").copy(output = finalizeToolOutput(emptyList()))
        val waiting = call("waiting").copy(approvalState = ToolApprovalState.Pending)
        val auto = call("auto")
        val restricted = call("restricted")
        val batch = listOf(done, waiting, auto, restricted)
        val visited = mutableListOf<String>()
        val marked = markPendingApprovals(batch, requiresApproval = {
            visited += it.toolCallId
            it !== auto
        }, autoDeny = true)

        assertEquals(batch.map { it.toolCallId }, visited)
        assertTrue(done.isExecuted)
        assertEquals(listOf(UIMessagePart.Text("(no output)")), done.output)
        assertSame(done, marked[0])
        assertSame(waiting, marked[1])
        assertSame(auto, marked[2])
        val denied = restricted.copy(approvalState = ToolApprovalState.Denied(reason = HEADLESS_DENIAL_REASON))
        assertEquals(listOf(waiting, auto, denied), toolsToExecute(marked))
    }
}
