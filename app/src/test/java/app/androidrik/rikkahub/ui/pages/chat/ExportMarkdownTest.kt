package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ServerToolStatus
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportMarkdownTest {
    @Test fun tableAndMetricsKeepOriginalCellsAndDelimiters() = runBlocking {
        val table = "|Month|Value|Change|\n|---|---|---|\n|Jan|**1,200**|−4%|"
        val source = "$table\n\n::: metrics Q1\n$table\n:::"
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(source)))
        val markdown = buildConversationMarkdown(
            Conversation(assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(message))),
            messages = listOf(message),
            settings = Settings(),
        )
        assertTrue(markdown, source in markdown)
    }

    @Test fun calloutsKeepTheirOriginalSyntax() = runBlocking {
        val source = "> [!Tip]- **Example**\n> text\n\n::: warning\nfirst\n\nsecond\n:::\n\n??? note\n    body"
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(source)))
        val markdown = buildConversationMarkdown(
            Conversation(assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(message))),
            messages = listOf(message),
            settings = Settings(),
        )
        assertTrue(markdown, source in markdown)
    }


    @Test
    fun `raw tags in reasoning cannot hide later messages in HTML enabled readers`() = runBlocking {
        val messages = listOf(
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
                UIMessagePart.Reasoning(reasoning = "literal <i> <s>\nthen <script> and <STYLE>"),
                UIMessagePart.Text("`<script>` and `<style>`"),
                UIMessagePart.Text("````html\r\n<style>\r\n```"),
                UIMessagePart.Notice(eventId = "n1", text = "    <script>"),
                UIMessagePart.Text("<!-- interrupted\n<details><summary>Details</summary>"),
            )),
            UIMessage.user("**TAIL_TEST**"),
        )
        val md = buildConversationMarkdown(
            conversation = Conversation(
                assistantId = Uuid.random(),
                title = "Example <script>",
                messageNodes = messages.map { MessageNode.of(it) },
            ),
            messages = messages,
            settings = Settings(),
        )
        assertTrue(md.contains("> literal &lt;i> &lt;s>\n> then &lt;script> and &lt;STYLE>"))
        assertTrue(md.contains("`<script>` and `<style>`"))
        assertTrue(md.contains("````html\n<style>\n```\n````\n\n"))
        assertTrue(md.contains("```text\n    <script>\n```\n\n"))
        assertTrue(md.contains("&lt;!-- interrupted"))
        assertTrue(md.indexOf("</details>") in 0 until md.indexOf("**User**"))
        assertTrue(md.contains("Example &lt;script>"))
        assertTrue(md.contains("**TAIL_TEST**"))
    }

    @Test
    fun `close only unfinished blocks and preserve literal samples`() {
        val complete = "````md\n```\n<script>\n<!--\n`````\n\n~~~html\n<style>\n~~~"
        org.junit.Assert.assertEquals(complete, boundExportMarkdown(complete))
        org.junit.Assert.assertEquals("~~~~js\nx()\n~~~~", boundExportMarkdown("~~~~js\nx()\n"))
        org.junit.Assert.assertEquals("$$\nx+y\n$$", boundExportMarkdown("$$\nx+y"))
        org.junit.Assert.assertEquals("`<style>`", boundExportMarkdown("`<style>`", quoted = true))
        org.junit.Assert.assertEquals("    ```\n    code", boundExportMarkdown("    ```\n    code"))
    }

    @Test
    fun `reasoning lines preserve line breaks across LF and CRLF`() = runBlocking {
        val messages = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning(reasoning = "Step 1\r\nStep 2\n\nStep 3"),
                    UIMessagePart.Text("Final answer"),
                ),
            ),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Reasoning Test",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val md = buildConversationMarkdown(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            exportedAt = "2026-12-27 13:30",
        )
        assertTrue(md.contains("> Step 1\n> Step 2\n> Step 3\n"))
        assertFalse(md.contains("> Step 1> Step 2"))
    }

    @Test
    fun `partial tool input survives export even for ordinary tools`() {
        val tool = UIMessagePart.Tool(toolCallId = "1", toolName = "shell", input = "{broken")
        assertTrue(markdownToolInput(tool).contains("{broken"))
    }

    @Test
    fun `tool text output containing backticks uses dynamic fence`() = runBlocking {
        val toolOutputText = "Here is code:\n```kotlin\nprintln(1)\n```\nDone."
        val messages = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "call_1",
                        toolName = "shell",
                        input = """{"cmd":"echo ```hi```"}""",
                        output = listOf(UIMessagePart.Text(toolOutputText)),
                    ),
                    UIMessagePart.Text("AFTER_TOOL_TEXT"),
                ),
            ),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Fence Test",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val md = buildConversationMarkdown(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            exportedAt = "2026-12-27 13:30",
        )
        assertTrue(md.contains("````text\n$toolOutputText\n````"))
        assertTrue(md.contains("AFTER_TOOL_TEXT"))
    }

    @Test
    fun `failed image encoding never emits literal null and preserves http url`() = runBlocking {
        val messages = listOf(
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(
                    UIMessagePart.Image(url = "file:///missing/local.png"),
                    UIMessagePart.Image(url = "https://example.com/pic.png"),
                    UIMessagePart.Tool(
                        toolCallId = "t_img",
                        toolName = "read_image",
                        input = "{}",
                        output = listOf(UIMessagePart.Image(url = "file:///missing/tool.png")),
                    ),
                ),
            ),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Image Test",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val md = buildConversationMarkdown(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            exportedAt = "2026-12-27 13:30",
            encodeImage = { null },
        )
        assertFalse(md.contains("![Image](null)"))
        assertFalse(md.contains("![Tool Image](null)"))
        assertTrue(md.contains("*[Image unavailable]*"))
        assertTrue(md.contains("*[Tool Image unavailable]*"))
        assertTrue(md.contains("![Image](https://example.com/pic.png)"))
    }

    @Test
    fun `top level document video audio notice and server tool are exported`() = runBlocking {
        val messages = listOf(
            UIMessage(
                role = MessageRole.SYSTEM,
                parts = listOf(UIMessagePart.Notice(eventId = "n1", text = "Scheduled trigger\nLine 2")),
            ),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(
                    UIMessagePart.Document(url = "file:///tmp/spec.pdf", fileName = "spec.pdf"),
                    UIMessagePart.Video(url = "file:///tmp/demo.mp4"),
                    UIMessagePart.Audio(url = "file:///tmp/clip.m4a"),
                ),
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.ServerTool(
                        toolCallId = "srv_1",
                        toolName = "web_search",
                        status = ServerToolStatus.COMPLETED,
                        input = JsonPrimitive("query ```k"),
                        output = JsonPrimitive("result"),
                    ),
                ),
            ),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "All Parts Test",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val md = buildConversationMarkdown(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            exportedAt = "2026-12-27 13:30",
        )
        assertTrue(md.contains("> *Scheduled trigger*\n> *Line 2*"))
        assertTrue(md.contains("[Document: spec.pdf](file:///tmp/spec.pdf)"))
        assertTrue(md.contains("[Video](file:///tmp/demo.mp4)"))
        assertTrue(md.contains("[Audio](file:///tmp/clip.m4a)"))
        assertTrue(md.contains("**Tool**: `web_search`"))
        assertTrue(md.contains("srv_1"))
    }

    @Test
    fun `markdown export preserves batch 2 syntax verbatim`() = runBlocking {
        val raw = """
            ::: steps
            ### Prepare
            Press <kbd>Ctrl+K</kbd>, review ==highlights== and ||spoilers||[^fn1].
            :::

            ::: tabs
            ::: tab Linux
            echo ok
            :::
            :::

            ```tree
            app/
            └── Main.kt
            ```

            [^fn1]: Raw footnote source.
        """.trimIndent()
        val messages = listOf(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(raw))))
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Batch 2 Raw Markdown",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val md = buildConversationMarkdown(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            exportedAt = "2026-12-29 13:45",
        )
        assertTrue(md.contains(raw))
    }

    @Test fun noticeOnlyMessageIsNotDroppedFromMarkdownExport() = runBlocking {
        // 不静默丢弃：Notice-only 的 SYSTEM 消息（外部任务结果）必须完整进入 Markdown 导出
        val output = "external task result\n    value = **literal**\n\n```\n<status> & done"
        val notice = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = Uuid.random(),
            groupSpeakerName = "STALE_SPEAKER",
            parts = listOf(UIMessagePart.Notice("event-1", output)),
        )
        val md = buildConversationMarkdown(
            conversation = Conversation(
                assistantId = Uuid.random(),
                messageNodes = listOf(MessageNode.of(notice)),
            ),
            messages = listOf(notice),
            settings = Settings(),
            exportedAt = "2026-12-31 12:00",
        )
        assertTrue(md, "STALE_SPEAKER" !in md)
        assertTrue(md, markdownCodeFence(output, "text") in md)
        assertTrue(md, "**System**" in md)
    }
}
