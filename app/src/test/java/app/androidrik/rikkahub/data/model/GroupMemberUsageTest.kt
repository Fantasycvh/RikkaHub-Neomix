package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMemberUsageTest {

    private val idA = Uuid.random()
    private val idB = Uuid.random()
    private val idRemoved = Uuid.random()

    private fun assistants() = listOf(
        Assistant(id = idA, name = "Alpha"),
        Assistant(id = idB, name = "Beta"),
    )

    @Test
    fun `summarizes active branch vs all branches, falls back to lastUsage and totalTokens sum`() {
        val convId = Uuid.random()
        val group = GroupChatConfig(
            members = listOf(
                GroupChatMember(idA, "OldA"),
                GroupChatMember(idB, "OldB"),
            )
        )
        val aMain = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("main")),
            groupSpeakerId = idA,
            groupSpeakerName = "OldA",
            usage = TokenUsage(promptTokens = 1_200, completionTokens = 300, cachedTokens = 400, totalTokens = 0),
        )
        val aAltBranch = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("alt")),
            groupSpeakerId = idA,
            groupSpeakerName = "OldA",
            usage = TokenUsage(promptTokens = 500, completionTokens = 100, totalTokens = 600),
        )
        val removedMsg = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("legacy")),
            groupSpeakerId = idRemoved,
            groupSpeakerName = "Former",
            lastUsage = TokenUsage(promptTokens = 2_000_000_000, completionTokens = 500_000_000, totalTokens = 0),
        )
        val userMsg = UIMessage.user("hi")
        val noSpeakerMsg = UIMessage.assistant("ignored")

        val node0 = userMsg.toMessageNode()
        val node1 = MessageNode(id = Uuid.random(), messages = listOf(aMain, aAltBranch), selectIndex = 0, parentId = node0.id)
        val node2 = removedMsg.toMessageNode().copy(parentId = node1.id)
        val node3 = noSpeakerMsg.toMessageNode().copy(parentId = node2.id)

        val conversation = Conversation.ofId(convId, idA).copy(
            messageNodes = listOf(node0, node1, node2, node3),
            activeLeafNodeId = node3.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = group),
        )

        val currentOnly = conversation.summarizeGroupMemberUsage(assistants(), allBranches = false)
        assertEquals(3, currentOnly.size)
        val alpha = currentOnly[0]
        assertEquals("Alpha", alpha.name)
        assertEquals(1, alpha.replyCount)
        assertEquals(1_200L, alpha.promptTokens)
        assertEquals(300L, alpha.completionTokens)
        assertEquals(400L, alpha.cachedTokens)
        assertEquals(1_500L, alpha.totalTokens)
        assertFalse(alpha.deleted)

        val beta = currentOnly[1]
        assertEquals("Beta", beta.name)
        assertEquals(0, beta.replyCount)
        assertEquals(0L, beta.totalTokens)

        val former = currentOnly[2]
        assertTrue(former.deleted)
        assertEquals("Former", former.name)
        assertEquals(2_500_000_000L, former.totalTokens)

        val allBranches = conversation.summarizeGroupMemberUsage(assistants(), allBranches = true)
        assertEquals(2, allBranches[0].replyCount)
        assertEquals(2_100L, allBranches[0].totalTokens)
    }

    @Test
    fun `formatCompactTokenCount formats K, M and B cleanly`() {
        assertEquals("950", formatCompactTokenCount(950L))
        assertEquals("1.5K", formatCompactTokenCount(1_500L))
        assertEquals("2.5M", formatCompactTokenCount(2_500_000L))
        assertEquals("2.5B", formatCompactTokenCount(2_500_000_000L))
    }
}
