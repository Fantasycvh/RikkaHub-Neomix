package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.model.Conversation
import java.time.LocalDateTime
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportFileNameTest {

    private val fixedNow: LocalDateTime = LocalDateTime.of(2026, 12, 25, 10, 30, 5)

    // ===== sanitizeExportFileName =====

    @Test
    fun `keeps normal chinese and english titles`() {
        assertEquals("项目需求讨论", sanitizeExportFileName("项目需求讨论"))
        assertEquals("Daily Standup Notes", sanitizeExportFileName("Daily Standup Notes"))
    }

    @Test
    fun `falls back for blank or whitespace titles`() {
        assertEquals("conversation", sanitizeExportFileName(""))
        assertEquals("conversation", sanitizeExportFileName("   \t\n  "))
    }

    @Test
    fun `replaces illegal path characters and collapses duplicates`() {
        assertEquals("a_b_c_d", sanitizeExportFileName("""a/b\c:*?"<>|d"""))
        assertEquals("hello world", sanitizeExportFileName("hello   world"))
        assertEquals("hello_world", sanitizeExportFileName("hello___world"))
    }

    @Test
    fun `falls back when title contains only illegal characters or dots`() {
        assertEquals("conversation", sanitizeExportFileName("///:***?"))
        assertEquals("conversation", sanitizeExportFileName("."))
        assertEquals("conversation", sanitizeExportFileName(".."))
        assertEquals("conversation", sanitizeExportFileName("._ . _"))
    }

    @Test
    fun `trims leading and trailing dots underscores and whitespace`() {
        assertEquals("hidden", sanitizeExportFileName("..hidden.."))
        assertEquals("title", sanitizeExportFileName("  _title._  "))
    }

    @Test
    fun `filters control characters and unicode line separators`() {
        assertEquals(
            "line1_line2",
            sanitizeExportFileName("line1\r\n\t\u007F\u2028\u2029line2"),
        )
    }

    @Test
    fun `truncates emoji without splitting surrogate pairs and enforces utf8 byte limit`() {
        val emoji = "\uD83D\uDE00" // 😀 (4 UTF-8 bytes, 2 UTF-16 chars)
        val result = sanitizeExportFileName(emoji.repeat(40))
        val bytes = result.toByteArray(Charsets.UTF_8).size
        assertEquals(120, bytes)
        assertEquals(30, result.codePointCount(0, result.length))
        for (i in result.indices) {
            val ch = result[i]
            if (Character.isHighSurrogate(ch)) {
                assertTrue("orphaned high surrogate at $i", i + 1 < result.length && Character.isLowSurrogate(result[i + 1]))
            }
            if (Character.isLowSurrogate(ch)) {
                assertTrue("orphaned low surrogate at $i", i > 0 && Character.isHighSurrogate(result[i - 1]))
            }
        }
    }

    @Test
    fun `enforces both 60 code point and 120 utf8 byte limits`() {
        val asciiResult = sanitizeExportFileName("a".repeat(80))
        assertEquals(60, asciiResult.codePointCount(0, asciiResult.length))

        val cjkResult = sanitizeExportFileName("你".repeat(60))
        assertEquals(40, cjkResult.codePointCount(0, cjkResult.length))
        assertEquals(120, cjkResult.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun `avoids windows reserved device names`() {
        assertEquals("CON_chat", sanitizeExportFileName("CON"))
        assertEquals("nul_chat", sanitizeExportFileName("nul"))
        assertEquals("COM1_chat", sanitizeExportFileName("COM1"))
        assertEquals("lpt9_chat", sanitizeExportFileName("lpt9"))
    }

    // ===== buildConversationExportFileName / image / group workspace =====

    @Test
    fun `builds conversation filenames with timestamp for md html and zip`() {
        assertEquals(
            "项目_规划_2026-12-25_10-30-05.md",
            buildConversationExportFileName("项目/规划", "md", fixedNow),
        )
        assertEquals(
            "项目_规划_2026-12-25_10-30-05.html",
            buildConversationExportFileName("项目:规划", ".html", fixedNow),
        )
        assertEquals(
            "conversation_2026-12-25_10-30-05.zip",
            buildConversationExportFileName("   ", "zip", fixedNow),
        )
    }

    @Test
    fun `builds single page and multi page image filenames`() {
        val base = buildConversationExportBaseName("旅行计划", fixedNow)
        assertEquals("旅行计划_2026-12-25_10-30-05.png", buildConversationImagePageFileName(base, 1, 1))
        assertEquals("旅行计划_2026-12-25_10-30-05-p1.png", buildConversationImagePageFileName(base, 1, 3))
        assertEquals("旅行计划_2026-12-25_10-30-05-p2.png", buildConversationImagePageFileName(base, 2, 3))
        // 预估 1 页但异步补页产生第 2 页时仍带页码
        assertEquals("旅行计划_2026-12-25_10-30-05-p2.png", buildConversationImagePageFileName(base, 2, 2))
    }

    @Test
    fun `builds group workspace zip filename with title and fallback`() {
        assertEquals(
            "产品评审_workspace_2026-12-25_10-30-05.zip",
            buildGroupWorkspaceExportFileName("产品评审", fixedNow),
        )
        assertEquals(
            "group-files_workspace_2026-12-25_10-30-05.zip",
            buildGroupWorkspaceExportFileName("", fixedNow),
        )
    }

    @Test
    fun `conversation serializer getExportFileName uses title timestamp zip`() {
        val conversation = Conversation(
            assistantId = Uuid.random(),
            title = "测试:会话",
            messageNodes = emptyList(),
        )
        val fileName = ConversationSerializer.getExportFileName(conversation)
        val pattern = Regex("""^测试_会话_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}\.zip$""")
        assertTrue("unexpected filename: $fileName", pattern.matches(fileName))
    }

    // ===== sanitizeShareDisplayName =====

    @Test
    fun `sanitizes share display names safely`() {
        assertEquals("notes_2026-12-25.md", sanitizeShareDisplayName("notes_2026-12-25.md"))
        assertEquals("b.md", sanitizeShareDisplayName("../../a/b.md"))
        assertEquals("CON_chat.md", sanitizeShareDisplayName("CON.md"))
        assertEquals("report.pdf", sanitizeShareDisplayName("report", fallbackExtension = "pdf"))
        assertEquals("file", sanitizeShareDisplayName("..", fallbackExtension = "bin"))
        val traversal = sanitizeShareDisplayName("../evil/../secret", fallbackExtension = "txt")
        assertFalse(traversal.contains('/'))
        assertFalse(traversal.contains('\\'))
        assertTrue(traversal.endsWith(".txt"))
    }
}
