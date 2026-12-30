package app.androidrik.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 顺序与结构守护：B1 P 类纯抽取顺序 + 3B-1 跨页搬家后的目标/源页双向闭合。
 */
class SettingsPExtractionOrderTest {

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
    fun `SPEC IA-RoundA §2-2 Chat and Input page has five main units two sibling folds and no duplicate IM switch`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt")
        val sections = readMain("app/androidrik/rikkahub/ui/pages/setting/GeneralPageSections.kt")
        assertOrder(
            host,
            listOf(
                "chatInputMainItems(",
                "chatInputReadingDetailsFoldItems(",
                "chatInputModeShellFoldItems(",
            ),
        )
        assertTrue(host.contains("R.string.setting_chat_input_title"))
        assertTrue(host.contains("foldId = \"chat.reading_details\""))
        assertTrue(host.contains("foldId = \"chat.input_mode_shell\""))
        assertEquals(2, Regex("\\bsettingAdvancedGroup\\(").findAll(host).count())
        assertTrue(host.contains(".imePadding()"))
        assertFalse(host.contains("LazyColumn"))

        // IM 主 Switch 唯一保留在 SettingAppearanceInteraction；常规页不挂载 Switch 也不写回 imMode
        assertFalse(host.contains("applyImMode"))
        assertFalse(sections.contains("applyImMode"))
        assertFalse(sections.contains("IM_MODE_PREFERENCE"))
        val imLinkBlock = sections.substring(sections.indexOf("anchorId = \"chat.im_mode_link\""))
        assertFalse("IM link row must not mount a Switch", imLinkBlock.contains("Switch("))
        assertTrue(imLinkBlock.contains("onClick = onOpenInteractionShellSettings"))

        // 输入交互模式与双击从玻璃组同提交移出，不双挂
        val glass = readMain("app/androidrik/rikkahub/ui/pages/setting/components/SettingUiGlassSection.kt")
        assertFalse(glass.contains("chatInputInteractionMode"))
        assertFalse(glass.contains("hubRingDoubleTapEnabled"))
        assertTrue(sections.contains("chatInputInteractionMode = mode"))
        assertTrue(sections.contains("hubRingDoubleTapEnabled = enabled"))
        assertTrue(sections.contains("setting_display_page_chat_config_box_hub_ring_hint"))

        // 生成动效 3 项同提交移入消息外观页 appearance.generation_motion
        val motion = readMain("app/androidrik/rikkahub/ui/pages/setting/AppearanceGenerationMotionFoldSection.kt")
        val msgPage = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceMessagePage.kt")
        for (field in listOf("enableGenerationSizeAnimation", "useAppIconStyleLoadingIndicator", "enableMessageGenerationHapticEffect")) {
            assertFalse("Should have moved out of General: $field", sections.contains(field))
            assertTrue("Should exist in generation motion fold: $field", motion.contains(field))
        }
        assertTrue(msgPage.contains("foldId = \"appearance.generation_motion\""))
        assertTrue(msgPage.contains("appearanceGenerationMotionFoldItems("))

        // 3B-1、3D、3E 移出项均不得在常规页残留双挂
        for (removed in listOf(
            "GeneralRetrySection(", "PureRequestGeneralSection(", "GenerationBehaviorGeneralSection(",
            "PhoneUseSpeedGeneralSection(", "ToolContextBudgetSettingsCard(", "GuardrailsSettingGroup(",
            "AppLockSettingGroup(", "KeepAliveSettingGroup(", "GeneralInputDisplaySection(",
        )) {
            assertFalse("Should have moved out of General: $removed", host.contains(removed))
        }
    }

    @Test
    fun `SPEC IA-RoundA §2-3 §2-7 and §2-1 system app home about network structure is consistent`() {
        val navHost = readMain("app/androidrik/rikkahub/AppNavHost.kt")
        val sysPage = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt")
        assertTrue(navHost.contains("initialFoldId = \"system.notification_keepalive\""))
        assertTrue(sysPage.contains("initialFoldId: String? = null"))
        assertTrue(sysPage.contains("AppLockSettingGroup("))
        assertTrue(sysPage.contains("foldId = \"system.notification_keepalive\""))
        assertTrue(sysPage.contains("\"system.export_redact\""))

        val typo = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt")
        assertFalse(typo.contains("settings.exportRedactEnabled"))

        val home = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt")
        assertOrder(
            home,
            listOf(
                "item(\"groupChatPersonal\")",
                "item(\"groupModels\")",
                "item(\"groupMemoryCapability\")",
                "item(\"groupSystemData\")",
            ),
        )
        assertTrue(home.contains("foldId = \"setting.permission_reminder\""))
        assertTrue(home.contains("Screen.SettingMemory"))
        assertFalse(home.contains("navController.navigate(Screen.Log)"))
        assertFalse(home.contains("navController.navigate(Screen.SettingWeb)"))
        assertFalse(home.contains("navController.navigate(Screen.SettingMcp)"))

        val about = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingAboutPage.kt")
        assertTrue(about.contains("item(key = \"diagnostics\")"))
        assertTrue(about.contains("navController.navigate(Screen.Log)"))
        assertTrue(about.contains("onLongClick = { navController.navigate(Screen.Debug) }"))

        val network = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt")
        assertTrue(network.contains("R.string.setting_network_web_remote_title"))
        assertTrue(network.contains("navController.navigate(Screen.SettingWeb)"))
    }

    @Test
    fun `SPEC IA-RoundA §2-4 ModelPage is single-page accordion with six sibling folds and no bottom tabs`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt")
        assertFalse(host.contains("HorizontalPager("))
        assertFalse(host.contains("BottomAppBar("))
        assertFalse(host.contains("PromptSettingsPage"))
        assertFalse(host.contains("ModelCardScaleSetting("))
        assertFalse(host.contains("OcrBackendSettingItem("))
        assertFalse(host.contains("ContextLengthOverrideSetting("))
        assertTrue(host.contains("var activeFold by rememberSaveable"))
        assertTrue(host.contains("rememberSettingRevealHost("))

        assertOrder(
            host,
            listOf(
                "\"model.chat_model\"",
                "\"model.fallback_chat_model\"",
                "\"model.fast_model\"",
                "\"model.auto_compress_enabled\"",
                "foldId = \"model.title_generation\"",
                "titleGenerationFoldItems(",
                "foldId = \"model.chat_suggestions\"",
                "suggestionFoldItems(",
                "foldId = \"model.translate\"",
                "translateFoldItems(",
                "foldId = \"model.ocr\"",
                "ocrFoldItems(",
                "foldId = \"model.compress_context\"",
                "compressContextFoldItems(",
                "foldId = \"model.retry_request_compat\"",
                "retryRequestCompatFoldItems(",
            ),
        )

        // 迁入内容确实落在模型页各折叠对应 section 文件中
        val retrySrc = readMain("app/androidrik/rikkahub/ui/pages/setting/ModelRetryFoldSection.kt")
        assertOrder(
            retrySrc,
            listOf(
                "\"model.retry.enabled\"",
                "\"model.retry.delays\"",
                "\"model.retry.keep_partial\"",
                "\"model.retry.after_partial\"",
                "\"model.retry.partial_min_chars\"",
                "\"model.retry.first_chunk_timeout\"",
                "\"model.retry.stream_idle_timeout\"",
                "\"model.retry.auto_continue_incomplete\"",
                "\"model.retry.auto_continue_length\"",
                "\"model.retry.max_auto_continuations\"",
                "\"model.pure_request\"",
                "\"model.pure_request_keep_tools\"",
            ),
        )

        // 卡片尺寸 4 滑杆同一提交移入字体页 typography.card_density 折叠，模型页不再挂载
        val typoSrc = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt")
        assertTrue(typoSrc.contains("foldId = \"typography.card_density\""))
        assertTrue(typoSrc.contains("modelCardScaleFoldItems("))
        assertFalse(typoSrc.contains("LazyColumn("))
        assertTrue(typoSrc.contains(".imePadding()\n"))
    }
}
