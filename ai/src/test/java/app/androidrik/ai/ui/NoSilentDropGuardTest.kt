package app.androidrik.ai.ui

import app.androidrik.ai.core.MessageRole
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「管线不静默丢弃」守卫套件（消息侧）。
 *
 * 历史事故反复出现同一形态：**内容产出了，但某个下游环节把它当作「空/未知」跳过**——
 * 外部任务结果（`UIMessagePart.Notice`）落库后是 Notice-only 的 SYSTEM 消息，而
 * `isEmptyUIMessage()` 用 `else -> true` 兜底把它判空，于是：
 * - 助手候选走「空候选占位」，真实正文不渲染；
 * - 操作栏（showActions）被隐藏；
 * - 长图导出 `ExportedChatMessage` 整条 `return`，notice 在 PNG 里消失。
 *
 * 本套件锁三条不变量：
 * 1. **可见性穷举**：`UIMessagePart` 的每个密封子类都必须显式归类为「可见内容」或
 *    「按设计不展示的遗留分片」，新增分片类型时必须来此处补样例；
 * 2. **带内容的分片永不算空**：任何非空白的可见分片（包括 Notice / 工具）都不能被判空；
 * 3. **Notice 展开无损**：`expandNotices()` 只换载体，不丢事件、不重排、不产生空消息。
 */
class NoSilentDropGuardTest {

    @Suppress("DEPRECATION")
    private fun visibleSamples(): List<UIMessagePart> = listOf(
        UIMessagePart.Text("answer"),
        UIMessagePart.Notice("event-1", "external task result"),
        UIMessagePart.Image("https://example.com/a.png"),
        UIMessagePart.Video("https://example.com/a.mp4"),
        UIMessagePart.Audio("https://example.com/a.mp3"),
        UIMessagePart.Document("https://example.com/a.pdf", "a.pdf"),
        UIMessagePart.Reasoning("thinking"),
        UIMessagePart.Tool(toolCallId = "call-1", toolName = "shell", input = "{}"),
        UIMessagePart.ServerTool(toolCallId = "call-2", toolName = "web_search"),
    )

    /** 已废弃且各渲染端（MessagePartsBlock / 导出）明确不展示的旧分片：不构成可见内容。 */
    @Suppress("DEPRECATION")
    private fun invisibleByDesignSamples(): List<UIMessagePart> = listOf(
        UIMessagePart.Search,
        UIMessagePart.ToolCall("call-3", "shell", "{}"),
        UIMessagePart.ToolResult(
            toolCallId = "call-3",
            toolName = "shell",
            content = JsonObject(emptyMap()),
            arguments = JsonObject(emptyMap()),
        ),
    )

    @Test
    fun `every sealed part type has an explicit visibility decision`() {
        val declared = UIMessagePart::class.java.permittedSubclasses.toSet()
        val sampled = (visibleSamples() + invisibleByDesignSamples())
            .map { it.javaClass }
            .toSet()

        assertEquals(
            "新增 UIMessagePart 子类必须在本守卫里显式归类为可见/不可见，并在 isEmptyUIMessage 里给出分支",
            declared,
            sampled,
        )
    }

    @Test
    fun `non blank content part is never treated as empty`() {
        visibleSamples().forEach { part ->
            assertFalse("带内容的分片被判空，会在 UI/导出里静默消失：$part", listOf(part).isEmptyUIMessage())
        }
    }

    @Test
    fun `blank content part is treated as empty`() {
        val blanks = listOf(
            UIMessagePart.Text(" "),
            UIMessagePart.Notice("event-1", "   "),
            UIMessagePart.Image(" "),
            UIMessagePart.Video(""),
            UIMessagePart.Audio(""),
            UIMessagePart.Document("", "a.pdf"),
            UIMessagePart.Reasoning("  "),
        )
        blanks.forEach { part ->
            assertTrue("空白分片不应撑起一条空消息：$part", listOf(part).isEmptyUIMessage())
        }
    }

    @Test
    fun `deprecated parts are not visible content`() {
        invisibleByDesignSamples().forEach { part ->
            assertTrue("遗留分片按设计不展示：$part", listOf(part).isEmptyUIMessage())
        }
    }

    @Test
    fun `notice only message is visible and keeps its text`() {
        val notice = UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Notice("id", "bounded output")))
        assertFalse("Notice-only 消息不能被判空（否则导出与占位逻辑会吞掉它）", notice.parts.isEmptyUIMessage())
        assertTrue("Notice 是可见内容", notice.isValidToUpload())
        assertEquals("bounded output", notice.toText())
    }

    @Test
    fun `blank text next to a notice does not hide the notice`() {
        val parts = listOf(UIMessagePart.Text(" "), UIMessagePart.Notice("id", "external result"))
        assertFalse(parts.isEmptyUIMessage())
        val history = listOf(UIMessage(role = MessageRole.USER, parts = parts + UIMessagePart.Text(" ")))
        assertEquals(MessageRole.SYSTEM, history.single().semanticRole)
        assertEquals("external result", history.expandNotices().single().toText())
        assertTrue(history.messagesForAuxGeneration().isEmpty())
    }

    @Test
    fun `metadata-bearing separators survive notice expansion`() {
        val signed = UIMessagePart.Text("", metadata = JsonObject(emptyMap()))
        val parts = listOf(signed, UIMessagePart.Notice("event", "done"))
        val history = listOf(UIMessage(role = MessageRole.ASSISTANT, parts = parts))
        assertEquals(signed, history.expandNotices().first().parts.single())
    }

    @Test
    fun `expanding notices preserves order, content and emits no empty messages`() {
        val original = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Text("a"),
                UIMessagePart.Notice("n1", "one"),
                UIMessagePart.Text("b"),
                UIMessagePart.Tool(toolCallId = "call-1", toolName = "shell", input = "{}"),
                UIMessagePart.Notice("n2", "two"),
                UIMessagePart.Reasoning("r"),
            ),
        )
        val expanded = listOf(original).expandNotices()

        assertEquals(listOf(MessageRole.ASSISTANT, MessageRole.SYSTEM, MessageRole.ASSISTANT, MessageRole.SYSTEM, MessageRole.ASSISTANT), expanded.map { it.role })
        assertTrue("任何展开产物都不能是空消息", expanded.none { it.parts.isEmpty() })
        assertTrue("展开后不应残留 Notice 分片", expanded.none { m -> m.parts.any { it is UIMessagePart.Notice } })
        assertEquals(
            listOf("a", "one", "b", "two", "r"),
            expanded.flatMap { m ->
                m.parts.mapNotNull { part ->
                    when (part) {
                        is UIMessagePart.Text -> part.text
                        is UIMessagePart.Reasoning -> part.reasoning
                        else -> null
                    }
                }
            },
        )
        // 非 notice 分片自身（含工具）不得被丢弃或改写
        val flattened = expanded.flatMap { it.parts }
        var cursor = 0
        listOf(original.parts[0], original.parts[2], original.parts[3], original.parts[5]).forEach { expected ->
            while (cursor < flattened.size && flattened[cursor] != expected) cursor++
            assertTrue("展开过程丢弃/改写了原分片：$expected", cursor < flattened.size)
            cursor++
        }
        // 幂等 + 身份唯一
        assertEquals(expanded, expanded.expandNotices())
        assertEquals(expanded.size, expanded.map { it.id }.toSet().size)
    }

    @Test
    fun `notice only message expands to exactly one visible message`() {
        val only = UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Notice("n1", "task done")))
        val expanded = listOf(only).expandNotices()
        assertEquals(1, expanded.size)
        assertFalse(expanded.single().parts.isEmptyUIMessage())
        assertEquals("task done", expanded.single().toText())
    }

    @Test
    fun `repeated event ids preserve both occurrences with deterministic distinct identities`() {
        val first = UIMessagePart.Notice("same", "first")
        val source = UIMessage(role = MessageRole.SYSTEM, parts = listOf(first, first.copy(text = "second")))
        val expanded = listOf(source).expandNotices()
        assertEquals(listOf("first", "second"), expanded.map { it.toText() })
        assertEquals(2, expanded.map { it.id }.distinct().size)
        assertEquals(expanded, listOf(source).expandNotices())
        assertEquals(listOf(source.copy(parts = listOf(first))).expandNotices().single().id, expanded.first().id)
    }

    @Test
    fun `blank notices neither create empty system messages nor split adjacent tools`() {
        val blank = UIMessagePart.Notice("blank", "  \n ")
        val tools = listOf("one", "two").map { UIMessagePart.Tool(it, "shell", "{}") }
        val source = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(tools[0], blank, tools[1]))
        assertEquals(listOf(source.copy(parts = tools)), listOf(source).expandNotices())
        assertTrue(listOf(source.copy(parts = listOf(blank))).expandNotices().isEmpty())
    }

    @Test
    fun `consecutive notices each survive expansion`() {
        val original = UIMessage(
            role = MessageRole.SYSTEM,
            parts = listOf(UIMessagePart.Notice("n1", "first"), UIMessagePart.Notice("n2", "second")),
        )
        val expanded = listOf(original).expandNotices()
        assertEquals(listOf("first", "second"), expanded.map { it.toText() })
        assertEquals(2, expanded.map { it.id }.toSet().size)
    }
}
