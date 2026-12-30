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
    fun `SPEC IA-RoundA §8-1 GeneralPage remaining sections keep order after retry and pure request move out`() {
        val host = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt")
        assertOrder(
            host,
            listOf(
                "GeneralInputDisplaySection(",
                "PhoneUseSpeedGeneralSection(settings = settings, vm = vm)",
                "ToolContextBudgetSettingsCard(settings, vm)",
                "AppLockSettingGroup(",
                "KeepAliveSettingGroup()",
                "GuardrailsSettingGroup()",
            ),
        )
        assertEquals(1, Regex("\\bGeneralInputDisplaySection\\(").findAll(host).count())
        assertEquals(1, Regex("\\bGuardrailsSettingGroup\\(").findAll(host).count())
        // 同一提交从常规页移出：失败重试、纯净请求、生成行为三段不得在常规页残留双挂
        assertFalse(host.contains("GeneralRetrySection("))
        assertFalse(host.contains("PureRequestGeneralSection("))
        assertFalse(host.contains("GenerationBehaviorGeneralSection("))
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
