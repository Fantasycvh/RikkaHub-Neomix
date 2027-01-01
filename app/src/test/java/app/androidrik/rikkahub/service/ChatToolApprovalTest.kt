package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.pendingApprovalCalls
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** P20 · design-chatservice-business-boundaries-2026-12-16. Approval decisions use the live message tree. */
class ChatToolApprovalTest {
    private fun pending(id: String, name: String = "ask_user") = UIMessagePart.Tool(
        toolCallId = id, toolName = name, input = "{}", approvalState = ToolApprovalState.Pending,
    )
    private val done = pending("old", "phone_use").copy(output = listOf(UIMessagePart.Text("result")))
    private val call = pending("call")
    private val other = pending("other")
    private val first = UIMessage.assistant("previous").copy(groupSpeakerId = Uuid.random())
    private val message = UIMessage.assistant("").copy(
        parts = listOf(done, UIMessagePart.Text("before"), call, other), groupSpeakerId = Uuid.random(),
    )
    private val root = MessageNode(messages = listOf(first))
    private val sibling = UIMessage.assistant("").copy(parts = listOf(pending("sibling", "phone_use")))
    private val leaf = MessageNode(parentId = root.id, messages = listOf(sibling, message), selectIndex = 1)
    private val row = Conversation(
        assistantId = Uuid.random(), messageNodes = listOf(root, leaf), activeLeafNodeId = leaf.id,
    )

    private fun replaceSelected(value: UIMessage) =
        row.copy(messageNodes = listOf(root, leaf.copy(messages = listOf(sibling, value))))

    /** commit-refactor-audit-2027-01-01 §3 第一批 B：审批和停止都数已执行的同 ID 调用，不数正文。 */
    @Test
    fun approvalAndRecoveryKeepDuplicateCallsInTheirOwnSlotsAfterTextChanges() {
        val previous = call.copy(output = listOf(UIMessagePart.Text("old")))
        val source = replaceSelected(message.copy(parts = listOf(previous, call)))
        val captured = pendingApprovalCalls(source.currentMessages).single()
        assertEquals(1, captured.ordinal)
        val live = call.copy()
        val latest = replaceSelected(message.copy(parts = listOf(previous, UIMessagePart.Text("new"), live)))
        assertSame(live, checkNotNull(latest.resolveApprovalTarget(captured)).tool)

        val completed = call.copy(output = listOf(UIMessagePart.Text("committed")))
        val snapshot = message.copy(parts = listOf(previous, completed))
        val restored = latest.withRestoredToolOutputs(listOf(snapshot))
        val parts = restored.currentMessages.last().parts
        assertSame(previous, parts.first())
        assertEquals(UIMessagePart.Text("new"), parts[1])
        assertSame(completed, parts.last())
        assertNull(restored.resolveApprovalTarget(captured))
    }

    @Test
    fun recheckUsesMessageOrdinalAndContentsButWritesToTheLiveInstance() {
        val captured = pendingApprovalCalls(row.currentMessages).first()
        assertEquals(1, captured.ordinal)
        assertNull(replaceSelected(message.copy(id = Uuid.random())).resolveApprovalTarget(captured))
        assertNull(replaceSelected(message.copy(parts = listOf(call, done))).resolveApprovalTarget(captured))
        assertNull(replaceSelected(message.copy(parts = listOf(done, call.copy(input = "new")))).resolveApprovalTarget(captured))
        assertNull(row.copy(messageNodes = listOf(root, leaf.copy(selectIndex = 0))).resolveApprovalTarget(captured))

        val live = call.copy()
        val latest = replaceSelected(message.copy(parts = listOf(done, live, other), groupSpeakerId = first.groupSpeakerId))
        val target = checkNotNull(latest.resolveApprovalTarget(captured))
        assertSame(live, target.tool)
        assertEquals(first.groupSpeakerId, target.groupSpeakerId)
        val result = latest.withToolDecision(target, true, "", null, false)
        assertSame(root, result.messageNodes.first())
        assertSame(sibling, result.messageNodes.last().messages.first())
        assertEquals(1, result.messageNodes.last().selectIndex)
        val tools = result.currentMessages.last().getTools()
        assertSame(done, tools.first())
        assertSame(other, tools.last())
        assertEquals(ToolApprovalState.Approved, tools[1].approvalState)
    }

    @Test
    fun skipOverridesAnswerAndAnswerOverridesApproval() {
        val target = checkNotNull(row.resolveApprovalTarget(pendingApprovalCalls(row.currentMessages).first()))
        fun decide(answer: String?, skip: Boolean) =
            row.withToolDecision(target, true, "", answer, skip).currentMessages.last().getTools()[1]
        assertEquals(ToolApprovalState.Answered("text"), decide("text", false).approvalState)
        val skipped = decide("text", true)
        assertTrue(skipped.isExecuted)
        assertEquals(ToolApprovalState.Denied("用户已跳过此步骤"), skipped.approvalState)
        assertTrue(row.currentMessages.last().getTools()[1].isPending)
    }

    @Test
    fun phoneDecisionIncludesUnselectedCandidatesButSkipsExecutedAndUnrelatedTools() {
        val latest = replaceSelected(message.copy(parts = listOf(done, pending("phone", "phone_use"), other)))
        val target = checkNotNull(latest.resolveApprovalTarget(pendingApprovalCalls(latest.currentMessages).first()))
        for (skip in listOf(false, true)) {
            val result = latest.withToolDecision(target, true, "reason", null, skip)
            val alternative = result.messageNodes.last().messages.first().getTools().single()
            assertEquals(if (skip) ToolApprovalState.Denied("reason") else ToolApprovalState.Approved, alternative.approvalState)
            assertFalse(alternative.isExecuted)
            assertSame(done, result.currentMessages.last().getTools().first())
            assertSame(other, result.currentMessages.last().getTools().last())
        }
    }

    @Test
    fun approveAllUsesLastActivePendingSpeakerAndTracksPhoneAcrossCandidates() {
        val activeRoot = root.copy(messages = listOf(first.copy(parts = listOf(pending("root")))))
        var phoneApprovals = 0
        val result = checkNotNull(row.copy(messageNodes = listOf(activeRoot, leaf)).approveAllPendingTools {
            phoneApprovals++
        })
        assertEquals(message.groupSpeakerId, result.groupSpeakerId)
        assertEquals(1, phoneApprovals)
        val all = result.conversation.messageNodes.flatMap { it.messages }.flatMap { it.getTools() }
        assertEquals(listOf("root", "sibling", "old", "call", "other"), all.map { it.toolCallId })
        assertSame(done, all[2])
        assertTrue(all.filterNot { it.isExecuted }.all { it.approvalState == ToolApprovalState.Approved })
        assertNull(result.conversation.approveAllPendingTools { error("already approved") })
        val ordinary = row.copy(messageNodes = listOf(activeRoot))
        checkNotNull(ordinary.approveAllPendingTools { error("no phone use") })
    }
}
