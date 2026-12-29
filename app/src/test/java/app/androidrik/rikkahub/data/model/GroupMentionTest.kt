package app.androidrik.rikkahub.data.model

import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMentionTest {

    private val idA = Uuid.random()
    private val idB = Uuid.random()
    private val idC = Uuid.random()

    private val members = listOf(
        GroupChatMember(idA, "Alice"),
        GroupChatMember(idB, "Alice Bob"),
        GroupChatMember(idC, "审查员"),
    )

    private val assistants = listOf(
        Assistant(id = idA, name = "Alice"),
        Assistant(id = idB, name = "Alice Bob"),
        Assistant(id = idC, name = "审查员"),
    )

    @Test
    fun `resolves single and multiple leading mentions in order with deduplication`() {
        assertEquals(
            listOf(idA),
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@Alice 请回答")), members, assistants),
        )
        assertEquals(
            listOf(idA, idC, idB),
            resolveDirectGroupMentions(
                listOf(UIMessagePart.Text("  @alice、@审查员 @Alice @Alice Bob: 总结一下")),
                members,
                assistants,
            ),
        )
    }

    @Test
    fun `longest prefix match handles spaces in names and enforces boundaries`() {
        assertEquals(
            listOf(idB),
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@Alice Bob：帮我看这段")), members, assistants),
        )
        assertTrue(
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@Alice2 你好")), members, assistants).isEmpty()
        )
        assertTrue(
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("请让 @Alice 回答")), members, assistants).isEmpty()
        )
    }

    @Test
    fun `skips deleted assistants when loaded and falls back to member names when cold-starting`() {
        val loadedWithoutC = assistants.filterNot { it.id == idC }
        assertTrue(
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@审查员 请回答")), members, loadedWithoutC).isEmpty()
        )

        val loadedWithoutB = assistants.filterNot { it.id == idB }
        assertEquals(
            listOf(idA),
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@Alice Bob")), members, loadedWithoutB),
        )

        // 冷启动 assistants 尚未加载完成时回退 member.name
        assertEquals(
            listOf(idC),
            resolveDirectGroupMentions(listOf(UIMessagePart.Text("@审查员，请查收")), members, emptyList()),
        )
    }
}
