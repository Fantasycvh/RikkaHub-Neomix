package app.androidrik.rikkahub.ui.pages.assistant.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §3.2 / §8.1：助手详情各子页分组顺序与 TextField 宿主拓扑守护（B4-4A 更新）。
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

    private fun String.countOccurrences(needle: String): Int =
        Regex("(?<![A-Za-z0-9_])" + Regex.escape(needle)).findAll(this).count()

    @Test
    fun `SPEC 3-2 Basic has four main units then four sibling folds and non-Lazy IME-safe topology`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt")
        val moved = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicSections.kt")
        assertEquals(1, host.countOccurrences("AssistantBasicContent("))
        assertTrue(moved.contains("internal fun AssistantBasicContent("))
        assertEquals(4, Regex("\\bsettingAdvancedGroup\\(").findAll(moved).count())
        assertFalse(moved.contains("LazyColumn"))
        assertOrder(
            moved,
            listOf(
                "imePadding()",
                "verticalScroll(rememberScrollState())",
                "anchorId = \"assistant.basic.chat_model\"",
                "anchorId = \"assistant.basic.stream_output\"",
                "anchorId = \"assistant.basic.reasoning\"",
                "anchorId = \"assistant.basic.temperature\"",
                "foldId = \"assistant.basic.sampling_limits\"",
                "anchorId = \"assistant.basic.fallback_model\"",
                "anchorId = \"assistant.basic.top_p\"",
                "anchorId = \"assistant.basic.context_limit\"",
                "anchorId = \"assistant.basic.max_tokens\"",
                "foldId = \"assistant.basic.identity_workspace\"",
                "anchorId = \"assistant.basic.name\"",
                "anchorId = \"assistant.basic.tags\"",
                "anchorId = \"assistant.basic.workspace\"",
                "foldId = \"assistant.basic.appearance\"",
                "anchorId = \"assistant.basic.use_avatar\"",
                "anchorId = \"assistant.basic.gradient_background\"",
                "anchorId = \"assistant.basic.background_opacity\"",
                "foldId = \"assistant.basic.cards\"",
                "anchorId = \"assistant.basic.html_card_mode\"",
                "anchorId = \"assistant.basic.visual_guidance_mode\"",
            ),
        )
        assertTrue(moved.contains("rememberPersistedTextFieldState("))
        assertTrue(moved.contains("onCommit = vm::updateName"))
        assertTrue(moved.contains("vm.updateMaxTokens"))
        assertTrue(moved.contains("htmlCardMode = mode"))
        assertTrue(moved.contains("visualCardGuidanceMode = mode"))
    }

    @Test
    fun `SPEC 3-2 Prompt keeps hoisted persisted states and four sibling folds with action area`() {
        val content = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptContentSection.kt")
        assertEquals(4, Regex("\\bsettingAdvancedGroup\\(").findAll(content).count())
        assertFalse(content.contains("LazyColumn"))
        assertOrder(
            content,
            listOf(
                "val systemPromptValue = rememberPersistedTextFieldState(",
                "val messageTemplateState = rememberPersistedTextFieldState(",
                "val systemMessageTemplateState = rememberPersistedTextFieldState(",
                "imePadding()",
                "verticalScroll(rememberScrollState())",
                "\"assistant.prompt.system_prompt\"",
                "foldId = \"assistant.prompt.conversation_overrides\"",
                "anchorId = \"assistant.prompt.allow_conv_system\"",
                "anchorId = \"assistant.prompt.allow_conv_injection\"",
                "foldId = \"assistant.prompt.templates\"",
                "anchorId = \"assistant.prompt.message_template\"",
                "anchorId = \"assistant.prompt.system_template\"",
                "foldId = \"assistant.prompt.greetings_cards\"",
                "anchorId = \"assistant.prompt.preset_messages\"",
                "anchorId = \"assistant.prompt.card_slots\"",
                "assistant_prompt_rebuild_action_hint",
                "foldId = \"assistant.prompt.regex\"",
                "anchorId = \"assistant.prompt.regexes\"",
            ),
        )
        assertTrue(content.contains("GreetingPickerDialog("))
        assertTrue(content.contains("CardSlotsReorderableEditor("))
        assertTrue(content.contains("setTextAndPlaceCursorAtEnd(rebuilt.systemPrompt)"))
    }

    @Test
    fun `SPEC 3-2 LocalTool scope-first main four and six folds with device PhoneUse ungated`() {
        val moved = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolSections.kt")
        val folds = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolFoldSections.kt")
        assertOrder(
            moved,
            listOf(
                "imePadding()",
                "verticalScroll(rememberScrollState())",
                "anchorId = \"assistant.tool.time_info\"",
                "anchorId = \"assistant.tool.calendar\"",
                "anchorId = \"assistant.tool.clipboard\"",
                "anchorId = \"assistant.tool.ask_user\"",
                "localToolAssistantFoldItems(",
                "foldId = \"assistant.tools.phone_use_device\"",
                "anchorId = \"assistant.tool.device_phone_target_mode\"",
                "PhoneUseExperimentSetting()",
                "anchorId = \"assistant.tool.device_phone_intent\"",
                "anchorId = \"assistant.tool.device_phone_blocked_apps\"",
            ),
        )
        assertOrder(
            folds,
            listOf(
                "foldId = \"assistant.tools.expression_script\"",
                "anchorId = \"assistant.tool.tts\"",
                "anchorId = \"assistant.tool.javascript_engine\"",
                "anchorId = \"assistant.tool.chart_display\"",
                "anchorId = \"assistant.tool.screen_time\"",
                "foldId = \"assistant.tools.plan_goal\"",
                "anchorId = \"assistant.tool.todo_plan\"",
                "anchorId = \"assistant.tool.goal\"",
                "foldId = \"assistant.tools.task_manage\"",
                "anchorId = \"assistant.tool.task_manage\"",
                "anchorId = \"assistant.tool.task_create_approval\"",
                "anchorId = \"assistant.tool.task_modify_approval\"",
                "anchorId = \"assistant.tool.task_delete_approval\"",
                "foldId = \"assistant.tools.phone_use_assistant\"",
                "anchorId = \"assistant.tool.phone_use\"",
                "anchorId = \"assistant.tool.phone_use_approval\"",
            ),
        )
        assertEquals(5, Regex("\\bsettingAdvancedGroup\\(").findAll(moved + folds).count())
        assertEquals(3, folds.countOccurrences("enabled = assistant.taskManageEnabled"))
        assertFalse(moved.contains("if (phoneUseEnabled) PhoneUseExperimentSetting()"))
        val deviceBlock = moved.substring(moved.indexOf("foldId = \"assistant.tools.phone_use_device\""))
        assertFalse("Device fold must not be gated by phoneUseEnabled", deviceBlock.contains("if (phoneUseEnabled)"))
    }

    @Test
    fun `SPEC 3-2 Memory keeps browse switch and list topology while settings use two folds and action group`() {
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
        assertEquals(2, Regex("\\bsettingAdvancedGroup\\(").findAll(settings).count())
        assertOrder(
            settings,
            listOf(
                "item(key = \"memory-settings\") {",
                "anchorId = \"assistant.memory.enable\"",
                "anchorId = \"assistant.memory.use_global\"",
                "anchorId = \"assistant.memory.create_approval\"",
                "anchorId = \"assistant.memory.modify_approval\"",
                "foldId = \"assistant.memory.auto_consolidation\"",
                "anchorId = \"assistant.memory.consolidation\"",
                "anchorId = \"assistant.memory.consolidation_reclassify\"",
                "foldId = \"assistant.memory.reference_reminder\"",
                "anchorId = \"assistant.memory.recent_chats\"",
                "anchorId = \"assistant.memory.time_reminder\"",
                "anchorId = \"assistant.memory.time_reminder_interval\"",
                "R.string.assistant_memory_actions_group_title",
                "assistant_page_memory_freeze",
                "assistant_page_memory_consolidate_now",
            ),
        )
        // 一次性动作组内不与 Switch 混排：动作组标题之后的分组中不含 Switch(
        val actionBlock = settings.substring(settings.indexOf("R.string.assistant_memory_actions_group_title"))
        assertFalse(actionBlock.contains("Switch("))

        val files = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantFileMemoryContent.kt")
        assertEquals(2, Regex("\\bsettingAdvancedGroup\\(").findAll(files).count())
        assertTrue(files.contains("scopeHint: String? = null"))
    }
}
