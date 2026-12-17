package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.canResumeToolExecution
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「插队发送」的打断语义（用户 2026-10-13 拍板）：
 * **两条路径都写 `Denied`，只是理由不同**（用户取消 / 插队发送）。
 *
 * ## 这条修正是有意偏离历史行为的
 *
 * `cancelToolByUser` 原先**不**写 `approvalState`，注释理由是「cancel 后 output 非空
 * ⇒ 不会误标成拒绝待处理」。那确实避免了误标，代价是**审批卡片静默消失**——
 * 用户看不出这个工具是被拒绝、还是从未被请求。插队这条新路径上「我这个工具到底怎么了」
 * 必须能回答，所以现在明确写 `Denied` 并带上**区分来源**的理由。
 *
 * P24 直接验证生产变换，源码守卫覆盖停止和插队入口的理由透传。
 */
class InterruptSemanticsTest {

    private fun pendingTool() = UIMessagePart.Tool(
        toolCallId = "call-1",
        toolName = "write_file",
        input = "{}",
        approvalState = ToolApprovalState.Pending,
    )

    @Test
    fun `interrupt reasons are present and tell the user which one happened`() {
        val reasons = InterruptReason.entries

        assertEquals(
            "打断来源：用户取消 / 插队发送 / 跳过提问（design-ask-user-interrupt §3.1）",
            3,
            reasons.size,
        )
        reasons.forEach { reason ->
            assertTrue(
                "理由 ($reason) 不能为空——它直接显示在审批卡片上",
                reason.approvalReason.isNotBlank(),
            )
            assertTrue(
                "给模型的 error 串 ($reason) 不能为空——它会写进工具结果",
                reason.toolOutputError.isNotBlank(),
            )
        }
        assertNotEquals(
            "两种来源的理由必须能区分：用户取消 vs 插队发送，否则卡片上说的不是实情",
            InterruptReason.UserCancelled.approvalReason,
            InterruptReason.QueueJumped.approvalReason,
        )
        // status 字段：取消/插队 = cancelled；跳过提问 = skipped（模型据此知道用户没答、
        // 该转向新消息，而不是把它当成又一次被拒绝的调用）
        assertEquals("cancelled", InterruptReason.UserCancelled.toolStatus)
        assertEquals("cancelled", InterruptReason.QueueJumped.toolStatus)
        assertEquals("skipped", InterruptReason.SkippedQuestion.toolStatus)
    }

    @Test
    fun `interrupted pending tool is marked denied with the interrupting reason`() {
        val reason = InterruptReason.QueueJumped
        val denied = interrupt(reason)

        val deniedState = denied.approvalState
        assertTrue("必须是 Denied（不是 Pending）", deniedState is ToolApprovalState.Denied)
        assertEquals(
            "理由要落到卡片上，且是这条路径的理由",
            reason.approvalReason,
            (deniedState as ToolApprovalState.Denied).reason,
        )
        assertFalse("已收尾的工具不再算 pending", denied.isPending)
        assertTrue(
            "审批闸门必须放开，否则队列派发会被这一项挡住",
            denied.approvalState.canResumeToolExecution(),
        )
        assertFalse(
            "但不能再「批准一次去执行」——output 已填，工具不再有执行余地",
            denied.canResumeExecution,
        )
    }

    private fun interrupt(reason: InterruptReason): UIMessagePart.Tool {
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(pendingTool()))
        val current = Conversation.ofId(Uuid.random(), messages = listOf(MessageNode.of(message)))
        return current.withFinishedInterruptedTools(reason).currentMessages.single().getTools().single()
    }

    @Test
    fun allReasonsReachTheApprovalCardAndToolOutput() {
        for (reason in InterruptReason.entries) {
            val tool = interrupt(reason)
            assertEquals(ToolApprovalState.Denied(reason.approvalReason), tool.approvalState)
            assertEquals(
                """{"status":"${reason.toolStatus}","error":"${reason.toolOutputError}"}""",
                (tool.output.single() as UIMessagePart.Text).text,
            )
        }
    }

    @Test
    fun `service wires the reason through to both interrupt paths`() {
        val candidates = listOf(File("src/main/java"), File("app/src/main/java"))
        val root = candidates.firstOrNull { it.isDirectory }
            ?: error("找不到源码目录，工作目录=${File(".").absolutePath}")
        val source = root.resolve("app/androidrik/rikkahub/service/ChatService.kt").readText()

        val stop = root.resolve("app/androidrik/rikkahub/service/GenerationStopCoordinator.kt").readText()
        assertTrue("sessionStore.finishInterruptedPendingTools(conversationId, reason)" in source)
        assertTrue("sessions.finishInterruptedPendingTools(conversationId, reason, retainedRuns," in stop)
        assertTrue("current.withFinishedInterruptedTools(reason, retainedRuns, retainedShellTasks)" in stop)
        assertTrue(
            "stopGeneration 必须能接收打断来源（默认 UserCancelled 保持「点停止」语义）",
            source.contains("reason: InterruptReason = InterruptReason.UserCancelled"),
        )
        assertTrue(
            "插队发送默认必须是 QueueJumped（保持既有插队语义）",
            source.contains("reason: InterruptReason = InterruptReason.QueueJumped"),
        )
        assertTrue(
            "插队路径必须复用 stopGeneration（而不是自己另写一套取消），" +
                "两条路径共用同一套半截落库/待审批收尾",
            source.contains("fun sendInterrupting("),
        )
        val dispatcher = root.resolve("app/androidrik/rikkahub/service/ChatMessageDispatcher.kt").readText()
        val sendInterruptingBody = dispatcher.substringAfter("fun sendInterrupting(").substringBefore("fun sendRetainingTasks(")
        assertTrue(
            "ChatMessageDispatcher.sendInterrupting 必须走 turnHooks.stopGeneration 并透传 reason",
            "turnHooks.stopGeneration(" in sendInterruptingBody && "reason = reason," in sendInterruptingBody,
        )
        assertTrue(
            "中断链必须定义 SkippedQuestion（跳过提问语义，design-ask-user-interrupt §3.1）",
            source.contains("InterruptReason.SkippedQuestion"),
        )
    }
}
