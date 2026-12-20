package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.migrations.extractPreviewFromNodeJson
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationPreviewTest {
    private fun conversation(
        vararg nodes: MessageNode,
        activeLeafNodeId: Uuid? = null,
    ) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = nodes.toList(),
        activeLeafNodeId = activeLeafNodeId,
    )

    @Test
    fun `uses the last message with text`() {
        val conv = conversation(
            UIMessage.user("你好").toMessageNode(),
            UIMessage.assistant("你好！有什么可以帮你？").toMessageNode(),
        )
        assertEquals("你好！有什么可以帮你？", conv.computePreview())
    }

    @Test
    fun `follows the selected candidate branch`() {
        val node = MessageNode(
            messages = listOf(UIMessage.assistant("第一版"), UIMessage.assistant("第二版")),
            selectIndex = 1,
        )
        assertEquals("第二版", conversation(UIMessage.user("hi").toMessageNode(), node).computePreview())
    }

    @Test
    fun `follows the active tree branch instead of list order`() {
        val root = UIMessage.user("root").toMessageNode()
        val branchA = UIMessage.assistant("branch A").toMessageNode().copy(parentId = root.id)
        val branchB = UIMessage.assistant("branch B").toMessageNode().copy(parentId = root.id)
        val conv = conversation(root, branchA, branchB, activeLeafNodeId = branchA.id)
        assertEquals("branch A", conv.computePreview())
    }

    @Test
    fun `skips messages without text, tool messages, system prompts, checkpoints and external notices`() {
        val conv = conversation(
            UIMessage.system("system prompt").toMessageNode(),
            UIMessage.user("画一只猫").toMessageNode(),
            UIMessage(role = MessageRole.TOOL, parts = listOf(UIMessagePart.Text("tool output"))).toMessageNode(),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Reasoning("thinking"), UIMessagePart.Image("file:///cat.png")),
            ).toMessageNode(),
            UIMessage.user("summary").copy(isContextCheckpoint = true).toMessageNode(),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Notice(eventId = "evt-1", text = "background event")),
            ).toMessageNode(),
        )
        assertEquals("画一只猫", conv.computePreview())
    }

    @Test
    fun `strips markdown and collapses to one line`() {
        val text = "## 标题\n\n**重点**和`code`，见 [文档](https://example.com)\n> 引用\n```kotlin\nval a = 1\n```"
        val conv = conversation(UIMessage.assistant(text).toMessageNode())
        assertEquals("标题 重点和code，见 文档 引用 val a = 1", conv.computePreview())
    }

    @Test
    fun `truncates long text and is empty without messages`() {
        val conv = conversation(UIMessage.user("a".repeat(500)).toMessageNode())
        assertEquals(100, conv.computePreview().length)
        assertEquals("", conversation().computePreview())
    }

    @Test
    fun `extractPreviewFromNodeJson handles selection clamping, corrupt json, and sqlite merged surrogates`() {
        val multi = JsonInstant.encodeToString(
            listOf(UIMessage.assistant("旧回复"), UIMessage.assistant("**新**回复"))
        )
        assertEquals("新回复", extractPreviewFromNodeJson(multi, selectIndex = 1))
        assertEquals("新回复", extractPreviewFromNodeJson(multi, selectIndex = 99))
        assertEquals("旧回复", extractPreviewFromNodeJson(multi, selectIndex = -1))
        assertNull(extractPreviewFromNodeJson("[{not json", selectIndex = 0))
        assertNull(extractPreviewFromNodeJson("[]", selectIndex = 0))

        // 模拟 SQLite 将落单高代理与紧跟的收尾 '"' (0x22) 拼成补充平面字符，导致 JSON 结构损坏
        val validJson = JsonInstant.encodeToString(listOf(UIMessage.user("ok")))
        val closingQuotePos = validJson.indexOf("\"ok\"") + 3
        val sqliteCorrupt = validJson.substring(0, closingQuotePos) +
            String(charArrayOf('\uD83D', (0xDC00 or '"'.code).toChar())) +
            validJson.substring(closingQuotePos + 1)
        assertEquals("ok\uFFFD", extractPreviewFromNodeJson(sqliteCorrupt, selectIndex = 0))
    }
}
