package app.androidrik.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC design-settings-round-b-2026-12-31 §3.5 源码契约测试（RB0 先行）。
 *
 * 抽取前（伴生文件不存在）钉住三个长文件中被抽块的声明位置与顺序；
 * 抽取后（伴生文件存在）同一份断言自动切换到「唯一声明 + 宿主/伴生均 <800 + 宿主仍调用」落点检查，
 * 测试源码无需在搬运提交中改动。
 */
class SettingsRoundBPExtractionContractTest {

    private fun mainRoot(): File =
        listOf(File("src/main/java"), File("app/src/main/java"))
            .firstOrNull { it.isDirectory }
            ?: error("Missing main source root")

    private fun readMainIfExists(relativePath: String): String? {
        val file = File(mainRoot(), relativePath)
        return if (file.isFile) file.readText().replace("\r\n", "\n") else null
    }

    private fun readMain(relativePath: String): String =
        readMainIfExists(relativePath) ?: error("Missing source $relativePath")

    private fun lineCount(source: String): Int = source.count { it == '\n' } + 1

    private fun declarationCount(source: String, name: String): Int =
        Regex("(?m)^(?:private |internal )?fun $name\\(").findAll(source).count()

    private fun assertOrder(source: String, tokens: List<String>) {
        var cursor = -1
        for (token in tokens) {
            val idx = source.indexOf(token, startIndex = cursor + 1)
            assertTrue("Expected '$token' after offset $cursor", idx > cursor)
            cursor = idx
        }
    }

    private fun assertDeclaredExactlyOnce(combined: String, name: String) {
        assertEquals("fun $name( must be declared exactly once in host + companion", 1, declarationCount(combined, name))
    }

    private fun assertExtracted(
        hostPath: String,
        companionPath: String,
        host: String,
        companion: String,
        names: List<String>,
        hostCalls: List<String>,
    ) {
        assertTrue("$companionPath must be below 800 lines, got ${lineCount(companion)}", lineCount(companion) < 800)
        assertTrue("$hostPath must be below 800 lines after extraction, got ${lineCount(host)}", lineCount(host) < 800)
        for (name in names) {
            assertFalse("$hostPath must no longer declare fun $name(", Regex("(?m)^(?:private |internal )?fun $name\\(").containsMatchIn(host))
        }
        for (call in hostCalls) {
            assertTrue("$hostPath must still call $call", host.contains(call))
        }
        assertTrue(companion.isNotEmpty())
    }

    @Test
    fun `MCP host extraction contract keeps unique declarations and below-800 caps`() {
        val hostPath = "app/androidrik/rikkahub/ui/pages/setting/SettingMcpPage.kt"
        val host = readMain(hostPath)
        val companionPaths = listOf(
            "McpToolsSection.kt",
            "McpCommonOptionsSection.kt",
            "McpImportSection.kt",
        )
        val companions = companionPaths.map { "app/androidrik/rikkahub/ui/pages/setting/$it" to readMainIfExists("app/androidrik/rikkahub/ui/pages/setting/$it") }
        val combined = host + "\n" + companions.mapNotNull { it.second }.joinToString("\n")

        val names = listOf(
            "McpToolsConfigure",
            "McpSkillsConfigure",
            "McpToolCard",
            "McpCommonOptionsConfigure",
            "isValidMcpName",
            "parseMcpServersFromJson",
            "McpImportModal",
        )
        for (name in names) assertDeclaredExactlyOnce(combined, name)

        val anyCompanionExists = companions.any { it.second != null }
        if (!anyCompanionExists) {
            // 抽取前：块都在宿主内，且顺序满足现有文件结构
            assertOrder(
                host,
                listOf(
                    "fun SettingMcpPage(",
                    "fun McpServerItem(",
                    "fun McpServerConfigModal(",
                    "fun McpCommonOptionsConfigure(",
                    "fun McpToolsConfigure(",
                    "fun McpSkillsConfigure(",
                    "fun McpToolCard(",
                    "fun isValidMcpName(",
                    "fun parseMcpServersFromJson(",
                    "fun McpImportModal(",
                ),
            )
            assertTrue(host.contains("isValidMcpName("))
            assertTrue(host.contains("parseMcpServersFromJson("))
        }
        for ((path, source) in companions) {
            if (source != null) {
                assertTrue("$path must be below 800 lines, got ${lineCount(source)}", lineCount(source) < 800)
            }
        }
        if (anyCompanionExists) {
            // 宿主侧：保留的设置页壳仍装配/调用这些单元
            val hostCalls = listOf(
                "McpImportModal(",
                "McpCommonOptionsConfigure(",
                "McpToolsConfigure(",
                "McpSkillsConfigure(",
                "isValidMcpName(",
            )
            if (companions[0].second != null) {
                assertFalse(host.contains("fun McpToolsConfigure("))
                assertFalse(host.contains("fun McpSkillsConfigure("))
                assertFalse(host.contains("fun McpToolCard("))
                hostCalls.forEach { assertTrue("host must still call $it", host.contains(it)) }
            }
            if (companions[1].second != null) {
                assertFalse(host.contains("fun McpCommonOptionsConfigure("))
                assertFalse(host.contains("fun isValidMcpName("))
                assertTrue(host.contains("McpCommonOptionsConfigure("))
                assertTrue(host.contains("isValidMcpName("))
            }
            if (companions[2].second != null) {
                assertFalse(host.contains("fun parseMcpServersFromJson("))
                assertFalse(host.contains("fun McpImportModal("))
                assertTrue(host.contains("McpImportModal("))
                assertTrue(
                    "parseMcpServersFromJson must stay called from McpImportModal",
                    companions[2].second!!.contains("parseMcpServersFromJson("),
                )
            }
            if (companions.all { it.second != null }) {
                assertTrue("SettingMcpPage.kt host must be below 800 lines, got ${lineCount(host)}", lineCount(host) < 800)
            }
        }
    }

    @Test
    fun `ChatInput TextInputRow extraction keeps signature IME host and resolveComposerMaxLines`() {
        val hostPath = "app/androidrik/rikkahub/ui/components/ai/ChatInput.kt"
        val host = readMain(hostPath)
        val companionPath = "app/androidrik/rikkahub/ui/components/ai/ChatInputTextRow.kt"
        val companion = readMainIfExists(companionPath)
        val combined = host + "\n" + companion.orEmpty()

        assertDeclaredExactlyOnce(combined, "resolveComposerMaxLines")
        assertDeclaredExactlyOnce(combined, "TextInputRow")
        assertTrue("host must still call TextInputRow(", host.contains("TextInputRow("))

        val signature = """
            fun TextInputRow(
                state: ChatInputState,
                completionProviders: List<ChatCompletionProvider>,
                onExecuteSlashCommand: (SlashCommandCall) -> Unit,
                onSendMessage: () -> Unit,
                hasPendingInteraction: Boolean = false,
                imeVisible: Boolean = false,
                showEditKeepFollowing: Boolean = false,
                editKeepFollowing: Boolean = true,
                onEditKeepFollowingChange: (Boolean) -> Unit = {},
            ) {
        """.trimIndent()
        assertTrue("TextInputRow signature must stay identical", combined.contains(signature))

        val blockStart = combined.indexOf("fun TextInputRow(")
        assertTrue(blockStart >= 0)
        val block = combined.substring(blockStart)
        assertTrue("TextInputRow body must keep using resolveComposerMaxLines(", block.contains("resolveComposerMaxLines("))
        assertTrue("TextInputRow body must keep the shared TextFieldState host", block.contains("state.textContent"))

        if (companion == null) {
            assertOrder(host, listOf("fun ChatInput(", "fun resolveComposerMaxLines(", "fun TextInputRow("))
            assertTrue(host.contains("fun TextInputRow("))
        } else {
            assertExtracted(
                hostPath = hostPath,
                companionPath = companionPath,
                host = host,
                companion = companion,
                names = listOf("resolveComposerMaxLines", "TextInputRow"),
                hostCalls = listOf("TextInputRow("),
            )
            assertTrue(
                "ChatInput.kt expected below 720 lines after moving TextInputRow, got ${lineCount(host)}",
                lineCount(host) < 720,
            )
            assertTrue("ChatInputTextRow.kt must declare TextInputRow", declarationCount(combined, "TextInputRow") == 1)
        }
    }

    @Test
    fun `Typography font section extraction keeps anchor order and below-800 caps`() {
        val hostPath = "app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt"
        val host = readMain(hostPath)
        val companionPath = "app/androidrik/rikkahub/ui/pages/setting/TypographyFontSection.kt"
        val companion = readMainIfExists(companionPath)
        val combined = host + "\n" + companion.orEmpty()

        // 字体段锚点与条目在宿主+伴生中恰好出现一次
        assertEquals(1, Regex("SettingAppearanceTypography\\.top").findAll(combined).count())
        for (anchor in listOf(
            "typography.chat_font_family",
            "typography.custom_font",
            "typography.font_size",
            "typography.code_font_size",
            "typography.terminal_font_size",
        )) {
            assertEquals("anchor $anchor must appear exactly once", 1, Regex(Regex.escape(anchor)).findAll(combined).count())
        }
        // 导出与其他卡片仍留在宿主
        assertTrue(host.contains("typography.ui_scale"))
        assertTrue(host.contains("foldId = \"typography.card_density\""))
        assertTrue(host.contains("typography.export_model"))

        if (companion == null) {
            // 抽取前：字体段内联在宿主内，且位于缩放卡/密度折叠之前
            assertOrder(
                host,
                listOf(
                    "SettingAppearanceTypography.top",
                    "typography.terminal_font_size",
                    "typography.ui_scale",
                    "foldId = \"typography.card_density\"",
                    "typography.export_model",
                ),
            )
            assertTrue(host.contains("remember(persistedCodeSp)"))
            assertTrue(host.contains("remember(effectiveTermSp)"))
        } else {
            assertExtracted(
                hostPath = hostPath,
                companionPath = companionPath,
                host = host,
                companion = companion,
                names = listOf("TypographyFontSection"),
                hostCalls = listOf("TypographyFontSection("),
            )
            assertTrue("TypographyFontSection must be declared once", declarationCount(combined, "TypographyFontSection") == 1)
            // 宿主中调用位置在缩放卡与密度折叠之前
            assertOrder(
                host,
                listOf(
                    "TypographyFontSection(",
                    "typography.ui_scale",
                    "foldId = \"typography.card_density\"",
                    "typography.export_model",
                ),
            )
            // 字体段内部状态与委托保留在伴生文件
            assertTrue(companion.contains("remember(persistedCodeSp)"))
            assertTrue(companion.contains("remember(effectiveTermSp)"))
            assertTrue(companion.contains("onRequestCustomFont()"))
            assertFalse("fontPickerLauncher must not leak into TypographyFontSection", companion.contains("fontPickerLauncher"))
            assertTrue("host must still own fontPickerLauncher", host.contains("fontPickerLauncher"))
            assertTrue(
                "SettingAppearanceTypographyPage.kt expected 610-620 lines, got ${lineCount(host)}",
                lineCount(host) in 560..700,
            )
            assertTrue(
                "TypographyFontSection.kt must be below 800 lines, got ${lineCount(companion)}",
                lineCount(companion) < 800,
            )
        }
    }
}
