package app.androidrik.rikkahub.ui.pages.assistant.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §8.1（B1-1B）：assistant/detail 子包 P 类纯抽取顺序与 TextField 宿主拓扑守护。
 */
class AssistantPExtractionOrderTest {

    private fun readMain(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/$relativePath"),
            File("app/src/main/java/$relativePath"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("Missing source $relativePath")
        return file.readText().replace("\r\n", "\n")
    }

    private fun assertOrder(source: String, tokens: List<String>) {
        var cursor = -1
        for (token in tokens) {
            val idx = source.indexOf(token, startIndex = cursor + 1)
            assertTrue("Expected '$token' after offset $cursor", idx > cursor)
            cursor = idx
        }
    }

    @Test
    fun `SPEC IA-RoundA §8-1 Basic entry and content signatures stay intact`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt")
        val moved = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicSections.kt")
        assertEquals(1, host.countOccurrences("AssistantBasicContent("))
        assertTrue(moved.contains("internal fun AssistantBasicContent("))
        assertOrder(
            moved,
            listOf(
                "assistant_page_name",
                "assistant_page_tags",
                "assistant_page_workspace",
                "assistant_page_use_assistant_avatar",
                "assistant_page_html_card_mode",
                "assistant_page_chat_model",
                "assistant_page_fallback_model",
                "assistant_page_temperature",
                "assistant_page_top_p",
                "assistant_page_context_message_limit",
                "assistant_page_stream_output",
                "assistant_page_thinking_budget",
                "assistant_page_max_tokens",
                "assistant_page_gradient_background",
            ),
        )
        assertOrder(moved, listOf("imePadding()", "verticalScroll(rememberScrollState())"))
    }

    @Test
    fun `SPEC IA-RoundA §8-1 Prompt keeps hoisted systemPromptValue and verticalScroll topology`() {
        val content = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptContentSection.kt")
        assertOrder(
            content,
            listOf(
                "val systemPromptValue = rememberPersistedTextFieldState(",
                "Column(",
                "imePadding()",
                "verticalScroll(rememberScrollState())",
                "assistant_page_system_prompt",
                "CardPartsCard(",
                "assistant_page_allow_conversation_system_prompt",
                "assistant_page_allow_conversation_prompt_injection",
                "assistant_page_message_template",
                "assistant_page_system_message_template",
                "assistant_page_preset_messages",
                "assistant_page_regex_title",
            ),
        )
        assertTrue(content.contains("GreetingPickerDialog("))
    }

    @Test
    fun `SPEC IA-RoundA §8-1 LocalTool preserves item order and pre-4A PhoneUse guards`() {
        val moved = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolSections.kt")
        assertOrder(
            moved,
            listOf(
                "assistant_page_local_tools_javascript_engine_title",
                "assistant_page_local_tools_time_info_title",
                "assistant_page_local_tools_clipboard_title",
                "assistant_page_local_tools_tts_title",
                "assistant_page_local_tools_ask_user_title",
                "assistant_page_local_tools_screen_time_title",
                "assistant_page_local_tools_calendar_title",
                "assistant_page_local_tools_chart_display_title",
                "assistant_page_local_tools_todo_plan_title",
                "assistant_page_local_tools_goal_title",
                "assistant_page_local_tools_phone_use_title",
                "if (phoneUseEnabled) PhoneUseExperimentSetting()",
                "assistant_page_local_tools_phone_use_approval_title",
                "assistant_page_local_tools_phone_use_intent_title",
                "assistant_page_local_tools_phone_use_blocked_apps_title",
                "assistant_page_task_manage_title",
                "assistant_page_task_manage_create_approval",
                "assistant_page_task_manage_modify_approval",
                "assistant_page_task_manage_delete_approval",
            ),
        )
        assertOrder(moved, listOf("imePadding()", "verticalScroll(rememberScrollState())"))
    }

    @Test
    fun `SPEC IA-RoundA §8-1 Memory content preserves dialog LazyColumn item and browse order`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemoryPage.kt")
        assertOrder(
            host,
            listOf(
                "MemoryListDialogs(",
                "LazyColumn(",
                "memorySettingsItem(",
                "items(visibleMemories, key = { it.id })",
                "MemoryItem(",
            ),
        )
        assertEquals(1, host.countOccurrences("memorySettingsItem("))
        val settings = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemorySettingsItems.kt")
        assertOrder(
            settings,
            listOf(
                "item(key = \"memory-settings\") {",
                "assistant_page_memory",
                "assistant_page_global_memory",
                "assistant_page_memory_modify_approval",
                "assistant_page_memory_create_approval",
                "assistant_page_memory_consolidation",
                "assistant_page_memory_consolidation_kind_change",
                "assistant_page_memory_consolidation_range",
                "assistant_page_memory_freeze",
                "assistant_page_memory_consolidate_now",
                "assistant_page_recent_chats",
                "assistant_page_time_reminder",
            ),
        )
    }

    private fun String.countOccurrences(needle: String): Int =
        Regex("(?<![A-Za-z0-9_])" + Regex.escape(needle)).findAll(this).count()
}
