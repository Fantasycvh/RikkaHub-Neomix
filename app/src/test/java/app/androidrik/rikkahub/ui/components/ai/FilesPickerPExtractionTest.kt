package app.androidrik.rikkahub.ui.components.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §4.2 / §8.1（B1-1C）：ClassicPanelConfigRows 原位调用、原条件与原顺序守护。
 * B4-4C（F 提交）有意调整分组顺序时同步更新下方“当前原顺序”列表为新的台账目标顺序。
 */
class FilesPickerPExtractionTest {

    private fun readFilesPicker(): String {
        val candidates = listOf(
            File("src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt"),
            File("app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("FilesPicker.kt not found")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `SPEC IA-RoundA §8-1 ClassicPanelConfigRows is called in place under original guard`() {
        val src = readFilesPicker()
        val attachPos = src.indexOf("FlowRow(")
        val guardPos = src.indexOf("if (!pureAttachmentsOnly) {")
        val callPos = src.indexOf("ClassicPanelConfigRows(", guardPos)
        assertTrue("Expected FlowRow before pureAttachmentsOnly guard before ClassicPanelConfigRows call", attachPos in 0 until guardPos && guardPos < callPos)

        val rowsStart = src.indexOf("internal fun ClassicPanelConfigRows(")
        assertTrue(rowsStart > callPos)
        val rowsBody = src.substring(rowsStart)
        val expectedOrder = listOf(
            "files_picker_group_session_env",
            "ChatWorkspaceRow(",
            "ChatWorkspaceCwdRow(",
            "McpPickerListItem(",
            "scheduled_task_create_for_conversation",
            "ChatExtensionsRow(",
            "files_picker_group_dialog_actions",
            "chat_page_conversation_system_prompt",
            "chat_page_conversation_goal",
            "chat_page_compress_context",
            "prompt_inspect_title",
        )
        var cursor = -1
        for (token in expectedOrder) {
            val idx = rowsBody.indexOf(token, cursor + 1)
            assertTrue("Expected '$token' after $cursor in ClassicPanelConfigRows", idx > cursor)
            cursor = idx
        }
        // 条件守卫原样保留
        assertTrue(rowsBody.contains("if (settings.mcpServers.isNotEmpty())"))
        assertTrue(rowsBody.contains("if (assistant.allowConversationSystemPrompt && onEditSystemPrompt != null)"))
        assertTrue(rowsBody.contains("if (onEditGoal != null)"))
        assertEquals(1, Regex("(?m)^\\s+ClassicPanelConfigRows\\(").findAll(src).count())
        assertTrue(rowsBody.contains("Modifier.weight(1f)"))
        assertTrue(rowsBody.contains("Modifier.weight(1.5f)"))
    }
}
