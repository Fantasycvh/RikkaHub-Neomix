package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** commit-refactor-audit-2027-01-01 §3 第二批 B: preserve the same ordered tool output in both readable exports. */
class ReadableToolExportTest {
    private suspend fun export(tool: UIMessagePart.Tool): Pair<String, String> {
        val messages = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Reasoning(" "), tool, UIMessagePart.Text("AfterTool")),
            ),
        )
        val conversation = Conversation(assistantId = Uuid.random(), messageNodes = messages.map { MessageNode.of(it) })
        val settings = Settings()
        val markdown = buildConversationMarkdown(conversation, messages, settings, encodeImage = { null })
        val html = buildConversationHtmlDocument(
            conversation, messages, settings,
            cardConfig = CardRenderConfig(
                enabled = false,
                autoRenderFencedHtml = false,
                autoRenderRawHtml = false,
                allowExternalResources = false,
                maxActiveCards = 0,
            ),
            chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") {
                "Series $it"
            },
            encodeImage = { null },
        )
        return markdown to html
    }

    @Test
    fun mixedResultsStayOrderedWithLiteralNoticesAndFormatSpecificImageFallbacks() = runBlocking {
        val notice = "NestedNotice <b>literal</b> & ```"
        val (markdown, html) = export(
            UIMessagePart.Tool(
                toolCallId = "CallMarker", toolName = "ToolMarker", input = "{PartialInput",
                output = listOf(
                    UIMessagePart.Text("FirstText ```"),
                    UIMessagePart.Notice("n1", notice),
                    UIMessagePart.Reasoning("NestedThought"),
                    UIMessagePart.Image("file:///private/image.png"),
                    UIMessagePart.Document("https://example.org/document", "DocumentMarker.pdf"),
                    UIMessagePart.Video("https://example.org/VideoMarker"),
                    UIMessagePart.Audio("https://example.org/AudioMarker"),
                    UIMessagePart.Text("LastText"),
                ),
            ),
        )
        val markers = listOf(
            "ToolMarker", "CallMarker", "PartialInput", "FirstText", "NestedNotice", "NestedThought",
            "DocumentMarker", "VideoMarker", "AudioMarker", "LastText", "AfterTool",
        )
        for (result in listOf(markdown, html)) {
            val positions = markers.map { result.indexOf(it) }
            assertTrue(positions.all { it >= 0 })
            assertEquals(positions.sorted(), positions)
            assertFalse("file:///private" in result)
        }
        assertTrue("````text\n$notice\n````" in markdown)
        assertTrue("*[Tool Image unavailable]*" in markdown)
        val doc = Jsoup.parse(html)
        assertEquals(notice, doc.select(".tool .notice").single().wholeText())
        assertTrue(doc.select(".tool img, .tool .notice b, .message details").isEmpty())
    }

    @Test
    fun absentAndUnsupportedResultsHaveDifferentOutputHeadingsWithoutRecursing() = runBlocking {
        val pending = UIMessagePart.Tool(toolCallId = "", toolName = "pending", input = "{unfinished")
        val nested = UIMessagePart.Tool(toolCallId = "inner", toolName = "HiddenNestedTool", input = "{}")
        for (tool in listOf(pending, pending.copy(output = listOf(nested)))) {
            val (markdown, html) = export(tool)
            val expectHeading = tool.output.isNotEmpty()
            assertEquals(expectHeading, "Output:" in markdown)
            assertEquals(expectHeading, "<strong>Output</strong>" in html)
            for (result in listOf(markdown, html)) {
                assertTrue("{unfinished" in result)
                assertFalse("HiddenNestedTool" in result)
                assertFalse("Call ID:" in result)
            }
        }
    }
}
