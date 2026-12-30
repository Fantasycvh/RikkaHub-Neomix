package app.androidrik.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §8.1 P 类纪律守护：纯抽取后宿主内 section 调用顺序与原页面顺序完全一致。
 * 1B / 1C 子包的顺序断言分别放在各自子包测试文件中。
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
    fun `SPEC IA-RoundA §8-1 GeneralPage sections keep original call order and conditions`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt")
        assertOrder(
            host,
            listOf(
                "GeneralInputDisplaySection(",
                "GeneralRetrySection(settings = settings, vm = vm)",
                "PureRequestGeneralSection(settings = settings, vm = vm)",
                "GenerationBehaviorGeneralSection(settings = settings, vm = vm)",
                "PhoneUseSpeedGeneralSection(settings = settings, vm = vm)",
                "ToolContextBudgetSettingsCard(settings, vm)",
                "AppLockSettingGroup(",
                "KeepAliveSettingGroup()",
                "GuardrailsSettingGroup()",
            ),
        )
        assertEquals(1, Regex("\\bGeneralInputDisplaySection\\(").findAll(host).count())
        assertEquals(1, Regex("\\bGuardrailsSettingGroup\\(").findAll(host).count())
    }

    @Test
    fun `SPEC IA-RoundA §8-1 ModelSettingsPage sections and item calls keep original order`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt")
        assertOrder(
            host,
            listOf(
                "ModelCoreSelectionSection(settings = settings, vm = vm)",
                "ModelToolAutoApprovalSection(settings = settings, vm = vm)",
                "ModelMemorySection(settings = settings, vm = vm)",
                "ModelTitleGenerationSection(settings = settings, vm = vm)",
                "SuggestionModelSettingItem(",
                "setting_model_page_translate_model",
                "setting_model_page_ocr_model",
                "OcrBackendSettingItem(",
                "setting_model_page_compress_model",
                "ContextLengthOverrideSetting(",
                "AutoCompressSetting(",
                "ContextImageLimitSetting(",
                "ModelCardScaleSetting(",
            ),
        )
        // 条件渲染标志与 reveal 局部状态未变
        assertTrue(host.contains("var ocrExpanded by rememberSaveable"))
        assertTrue(host.contains("var overrideExpanded by rememberSaveable"))
        assertTrue(host.contains("0 -> ModelSettingsPage("))
        assertTrue(host.contains("1 -> PromptSettingsPage(settings = settings, vm = vm, contentPadding = contentPadding)"))
    }
}
