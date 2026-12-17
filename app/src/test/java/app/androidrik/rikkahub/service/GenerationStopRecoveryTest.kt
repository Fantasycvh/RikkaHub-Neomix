package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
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
}
