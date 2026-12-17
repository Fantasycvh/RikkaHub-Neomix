package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.workspace.WorkspaceTaskSnapshot
import app.androidrik.workspace.WorkspaceTaskStatus
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** design-chatservice-session-stop-2026-12-17 P24 · 固定已提交工具回填的身份和候选范围。 */
class GenerationStopRecoveryTest {
    private val first = UIMessagePart.Tool("one", "read", "{}")
    private val second = UIMessagePart.Tool("two", "write", "{}")
    private val result = first.copy(output = listOf(UIMessagePart.Text("committed")))
    private val live = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Text("new"), first, second))
    private val selected = UIMessage.assistant("other branch")
    private val conversation = Conversation.ofId(
        Uuid.random(), messages = listOf(MessageNode(messages = listOf(live, selected), selectIndex = 1)),
    )

    @Test
    fun restoresOnlyMatchingToolsEvenOnUnselectedCandidateAndNeverReplacesNewText() {
        val snapshot = live.copy(parts = listOf(result, second, UIMessagePart.Text("old")))
        val restored = conversation.withRestoredToolOutputs(listOf(snapshot))
        val node = restored.messageNodes.single()
        assertEquals(1, node.selectIndex)
        assertSame(selected, node.currentMessage)
        assertEquals(listOf(UIMessagePart.Text("new"), result, second), node.messages.first().parts)
        assertSame(restored, restored.withRestoredToolOutputs(listOf(snapshot)))
        val stale = result.copy(output = listOf(UIMessagePart.Text("stale")))
        assertSame(restored, restored.withRestoredToolOutputs(listOf(live.copy(parts = listOf(stale)))))
    }

    @Test
    fun neverCrossesToolOrdinalsOrChangesIdentity() {
        for (parts in listOf(
            listOf(second, result), listOf(result.copy(input = "changed")),
            listOf(result.copy(toolName = "other")), listOf(result.copy(toolCallId = "other")),
        )) {
            assertSame(conversation, conversation.withRestoredToolOutputs(listOf(live.copy(parts = parts))))
        }
    }

    private val speaker = Uuid.random()
    private val group = UpstreamConversationConfig(
        groupChat = GroupChatConfig(listOf(GroupChatMember(speaker, "a"), GroupChatMember(Uuid.random(), "b"))),
    )

    @Test
    fun onlyTheLastSelectedCandidateIsClosedAndRetainedResultsTakePriority() {
        val approved = first.copy(approvalState = ToolApprovalState.Approved)
        val parts = listOf(
            approved.copy(toolName = "dispatch_subagent"),
            approved.copy(toolName = "workspace_run_background", input = """{"command":"sleep 10"}"""),
            approved.copy(toolName = "gmcp_remote"),
            approved.copy(toolName = "group_workspace"),
            first.copy(approvalState = ToolApprovalState.Pending),
            result,
        )
        val previous = MessageNode.of(live)
        val other = live.copy(id = Uuid.random())
        val last = MessageNode(messages = listOf(other, UIMessage.assistant("").copy(parts = parts)), selectIndex = 1)
        val current = conversation.copy(upstreamConfig = group, messageNodes = listOf(previous, last))
        val task = WorkspaceTaskSnapshot("task", "/root", "sleep 10", "", WorkspaceTaskStatus.RUNNING,
            null, "", "", 0, 0, false, 0, null, noticeEventId = "event")
        val reason = InterruptReason.QueueJumped
        val finished = current.withFinishedInterruptedTools(reason, listOf("run"), listOf(task))
        assertSame(previous, finished.messageNodes.first())
        val node = finished.messageNodes.last()
        assertSame(other, node.messages.first())
        assertEquals(1, node.selectIndex)
        val tools = node.currentMessage.getTools()
        assertEquals(retainedSubagentToolResult(parts[0], listOf("run")), tools[0])
        assertEquals(retainedWorkspaceToolResult(parts[1], listOf(task)), tools[1])
        assertEquals(interruptedGroupMcpTool(parts[2], reason), tools[2])
        assertEquals(interruptedGroupFileTool(parts[3], reason), tools[3])
        assertEquals(ToolApprovalState.Denied(reason.approvalReason), tools[4].approvalState)
        assertSame(result, tools[5])
        assertSame(finished, finished.withFinishedInterruptedTools(reason))
    }

    @Test
    fun noticeOnlyTouchesTheActiveSpeakerAndNeverAddsAnotherBranch() {
        val reply = selected.copy(groupSpeakerId = speaker)
        val node = MessageNode(messages = listOf(live, reply), selectIndex = 1)
        val next = MessageNode.of(UIMessage.assistant("another speaker").copy(groupSpeakerId = Uuid.random()))
        val current = conversation.copy(upstreamConfig = group, messageNodes = listOf(node, next))
        assertSame(current.messageNodes, current.messageNodesWithInterruptionNotice(live.id, false) { error("unselected") })
        val nodes = current.messageNodesWithInterruptionNotice(reply.id, false) { "interrupted" }
        assertSame(next, nodes.last())
        assertEquals(2, nodes.first().messages.size)
        assertSame(live, nodes.first().messages.first())
        assertEquals(1, nodes.first().selectIndex)
        assertEquals("interrupted", (nodes.first().currentMessage.parts.last() as UIMessagePart.Text).text)
        assertSame(nodes, current.copy(messageNodes = nodes).messageNodesWithInterruptionNotice(reply.id, false) { "again" })
        val retained = conversation.messageNodesWithInterruptionNotice(null, true) { error("retained") }
        assertEquals("本轮已让路，已启动的子代理和后台任务继续运行，结果稍后送达。",
            (retained.single().currentMessage.parts.last() as UIMessagePart.Text).text)
    }
}
