package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.model.ConfigValueSource
import app.androidrik.rikkahub.ui.components.ai.ExtensionTab
import app.androidrik.rikkahub.ui.components.ai.builtInSearchScopeKind
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** SPEC IA-RoundA §4.1 / §5.5：B4-4B 聊天面板作用域徽标映射、Tile 顺序与源码契约。 */
class ChatPanelScopeRound4BTest {

    private fun readMain(relativePath: String): String {
        val candidates = listOf(File("src/main/java/$relativePath"), File("app/src/main/java/$relativePath"))
        return candidates.firstOrNull { it.isFile }!!.readText().replace("\r\n", "\n")
    }

    @Test
    fun `SPEC 4-1 search scope kind maps subscription local model-builtin global and external inherited or override`() {
        assertEquals(SettingScopeKind.SESSION_LOCAL, builtInSearchScopeKind(true))
        assertEquals(SettingScopeKind.MODEL_BUILTIN_GLOBAL, builtInSearchScopeKind(false))

        assertEquals(
            SettingScopeKind.INHERITED,
            resolveSheetSearchScopeKind(builtInSearchOn = false, hasSessionBuiltInCallback = false, webSearchSource = ConfigValueSource.INHERITED),
        )
        assertEquals(
            SettingScopeKind.SESSION_OVERRIDE,
            resolveSheetSearchScopeKind(builtInSearchOn = false, hasSessionBuiltInCallback = false, webSearchSource = ConfigValueSource.OVERRIDE),
        )
        assertEquals(
            SettingScopeKind.MODEL_BUILTIN_GLOBAL,
            resolveSheetSearchScopeKind(builtInSearchOn = true, hasSessionBuiltInCallback = false, webSearchSource = ConfigValueSource.INHERITED),
        )
        assertEquals(
            SettingScopeKind.SESSION_LOCAL,
            resolveSheetSearchScopeKind(builtInSearchOn = true, hasSessionBuiltInCallback = true, webSearchSource = ConfigValueSource.OVERRIDE),
        )
    }

    @Test
    fun `SPEC 4-1 extension tab scope banner mapping covers all four tabs and both branches`() {
        assertEquals(SettingScopeKind.ASSISTANT, resolveExtensionTabScopeBadge(ExtensionTab.QUICK_MESSAGES, true, ConfigValueSource.INHERITED))
        assertEquals(SettingScopeKind.ASSISTANT, resolveExtensionTabScopeBadge(ExtensionTab.QUICK_MESSAGES, false, ConfigValueSource.INHERITED))

        assertEquals(null, resolveExtensionTabScopeBadge(ExtensionTab.MODE_INJECTIONS, true, ConfigValueSource.INHERITED))
        assertEquals(SettingScopeKind.ASSISTANT, resolveExtensionTabScopeBadge(ExtensionTab.MODE_INJECTIONS, false, ConfigValueSource.INHERITED))

        assertEquals(SettingScopeKind.SESSION_LOCAL, resolveExtensionTabScopeBadge(ExtensionTab.LOREBOOKS, true, ConfigValueSource.INHERITED))
        assertEquals(SettingScopeKind.ASSISTANT, resolveExtensionTabScopeBadge(ExtensionTab.LOREBOOKS, false, ConfigValueSource.INHERITED))

        assertEquals(SettingScopeKind.INHERITED, resolveExtensionTabScopeBadge(ExtensionTab.SKILLS, true, ConfigValueSource.INHERITED))
        assertEquals(SettingScopeKind.SESSION_OVERRIDE, resolveExtensionTabScopeBadge(ExtensionTab.SKILLS, true, ConfigValueSource.OVERRIDE))
    }

    @Test
    fun `SPEC 4-1 sheet source guards for labels tile order env hint and 48dp touch header`() {
        val sheet = readMain("app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt")
        assertFalse("Model chat label must no longer act as search scope tag", sheet.contains("R.string.setting_model_page_chat_model"))
        assertTrue(sheet.contains("builtInSearchScopeKind(") || sheet.contains("resolveSheetSearchScopeKind("))
        assertTrue(sheet.contains("SettingScopeKind.SESSION_LOCAL"))
        assertTrue(sheet.contains("R.string.chat_memory_session_only_note"))

        // Tile order: SystemPrompt -> Goal -> scheduled -> compress -> freeze -> inspect
        val gridStart = sheet.indexOf("ConfigTileGrid(")
        val gridEnd = sheet.indexOf("// ── 环境", gridStart)
        val grid = sheet.substring(gridStart, gridEnd)
        val tokens = listOf(
            "label = systemPromptLabel",
            "label = goalLabel",
            "label = scheduledLabel",
            "label = compressLabel",
            "label = freezeLabel",
            "label = inspectLabel",
        )
        var cursor = -1
        for (t in tokens) {
            val i = grid.indexOf(t, cursor + 1)
            assertTrue("Expected $t after $cursor", i > cursor)
            cursor = i
        }
        assertFalse(grid.contains("R.string.setting_model_page_chat_model"))

        // Environment header has hint & 48dp heightIn placed before clickable
        val headerFn = sheet.substring(sheet.indexOf("private fun CollapsibleHeader("))
        assertTrue(Regex("""heightIn\s*\(\s*min\s*=\s*48\.dp\s*\)\s*\.clickable\(""").containsMatchIn(headerFn))
        val envBlock = sheet.substring(sheet.indexOf("title = stringResource(R.string.chat_config_sheet_group_environment)"))
        assertTrue(envBlock.take(600).contains("hint = buildFoldHint("))

        // Session-only ledger items never appear in global search catalog ownershipKeys
        val ledgerSessions = app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipLedger.entries
            .filter { it.scope == app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipScope.SESSION_ONLY }
        val globalOwnerships = app.androidrik.rikkahub.ui.pages.setting.search.canonicalSettingPageSpecs
            .flatMap { it.ownershipKeys }.toSet()
        for (s in ledgerSessions) {
            assertFalse("Session key ${s.ownershipKey} must not be in global ownershipKeys", s.ownershipKey in globalOwnerships)
            assertFalse(s.searchableInGlobal)
        }
    }
}
