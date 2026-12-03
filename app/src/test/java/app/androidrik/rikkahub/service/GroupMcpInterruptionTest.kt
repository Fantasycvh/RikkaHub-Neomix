package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

class GroupMcpInterruptionTest {
    private val approved = UIMessagePart.Tool(toolCallId = "remote", toolName = "gmcp_fixture", input = "{}", approvalState = ToolApprovalState.Approved)

    @Test fun approvedRemoteCancellationDoesNotPromiseRollbackOrInviteAutomaticRetry() {
        val result = requireNotNull(interruptedGroupMcpTool(approved, InterruptReason.UserCancelled))
        assertTrue(result.isExecuted)
        val reason = (result.approvalState as ToolApprovalState.Denied).reason
        assertTrue(reason.contains("可能已开始")); assertFalse(reason.contains("未执行该工具"))
        assertTrue(result.output.toString().contains("do not assume rollback or retry automatically"))
    }

    @Test fun pendingAndCompletedCallsKeepTheirExistingSemantics() {
        assertNull(interruptedGroupMcpTool(approved.copy(approvalState = ToolApprovalState.Pending), InterruptReason.UserCancelled))
        assertNull(interruptedGroupMcpTool(approved.copy(output = listOf(UIMessagePart.Text("done"))), InterruptReason.UserCancelled))
        assertNull(interruptedGroupMcpTool(approved.copy(toolName = "get_time_info"), InterruptReason.UserCancelled))
        assertTrue(requireNotNull(interruptedGroupMcpTool(approved, InterruptReason.QueueJumped))
            .approvalState.toString().contains("插队发送"))
    }

    @Test fun approvedFileCancellationDoesNotClaimThatAnAtomicCommitWasRolledBack() {
        val file = approved.copy(toolName = "group_workspace")
        val result = requireNotNull(interruptedGroupFileTool(file, InterruptReason.UserCancelled))
        assertTrue((result.approvalState as ToolApprovalState.Denied).reason.contains("可能已提交"))
        assertTrue(result.output.toString().contains("do not replay automatically"))
        assertNull(interruptedGroupFileTool(file.copy(approvalState = ToolApprovalState.Pending), InterruptReason.UserCancelled))
    }
}
