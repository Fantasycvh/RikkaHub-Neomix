package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipLedger
import app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** SPEC IA-RoundA §3 / §7.1：B4-4A 助手子树台账锚点/折叠与作用域边界门禁。 */
class AssistantOwnershipSliceTest {

    private fun readMain(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/$relativePath"),
            File("app/src/main/java/$relativePath"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("Missing source $relativePath")
        return file.readText().replace("\r\n", "\n")
    }

    private fun sourcesFor(route: String): List<String> = when (route) {
        "AssistantBasic" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicSections.kt",
        )
        "AssistantPrompt" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptPage.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptContentSection.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptCardSections.kt",
        )
        "AssistantMemory" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemoryPage.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemorySettingsItems.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantFileMemoryContent.kt",
        )
        "AssistantLocalTool" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolPage.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolSections.kt",
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolFoldSections.kt",
        )
        "AssistantRequest" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantRequestPage.kt",
        )
        "AssistantImage" -> listOf(
            "app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantImagePage.kt",
        )
        else -> error("Unexpected route $route")
    }

    @Test
    fun `SPEC 7-1 every assistant route ledger anchor and fold is mounted in its host sources`() {
        val routes = listOf(
            "AssistantBasic", "AssistantPrompt", "AssistantMemory",
            "AssistantLocalTool", "AssistantRequest", "AssistantImage",
        )
        for (route in routes) {
            val src = sourcesFor(route).joinToString("\n") { readMain(it) }
            val entries = SettingOwnershipLedger.entries.filter { it.canonicalRoute == route }
            assertTrue("Expected non-empty ledger for $route", entries.isNotEmpty())
            for (entry in entries) {
                assertEquals(entry.ownershipKey, entry.anchorId)
                assertTrue(
                    "Missing anchor literal \"${entry.anchorId}\" for ${entry.ownershipKey} in $route",
                    src.contains("\"${entry.anchorId}\""),
                )
                if (entry.foldId != null) {
                    assertTrue(
                        "Missing foldId literal \"${entry.foldId}\" for ${entry.ownershipKey} in $route",
                        src.contains("foldId = \"${entry.foldId}\""),
                    )
                }
                // 助手子页（除已声明的设备级共享 PhoneUse 设置）绝不修改全局 Settings
                if (entry.scope == SettingOwnershipScope.ASSISTANT) {
                    assertFalse("Assistant-owned row must not be searchable in global search", entry.searchableInGlobal)
                }
            }
            if (route != "AssistantLocalTool") {
                assertFalse("Assistant subpage must not write global Settings root", src.contains("updateSettings("))
            } else {
                // 本页写全局 SettingsStore 仅限 DisplaySetting（设备级 PhoneUse），不写 Settings 顶层字段
                assertFalse(src.contains("vm.updateSettings("))
            }
        }

        // 11 个 LocalToolOption 在本页全部有对应锚点行
        val localToolEntries = SettingOwnershipLedger.entries.filter {
            it.canonicalRoute == "AssistantLocalTool" && it.localTool != null
        }
        assertEquals(11, localToolEntries.size)
        assertEquals(LocalToolOption.entriesOf11(), localToolEntries.mapNotNull { it.localTool }.toSet())
    }

    private fun LocalToolOption.Companion.entriesOf11(): Set<LocalToolOption> = setOf(
        LocalToolOption.JavascriptEngine, LocalToolOption.TimeInfo, LocalToolOption.Clipboard,
        LocalToolOption.Tts, LocalToolOption.AskUser, LocalToolOption.ScreenTime,
        LocalToolOption.Calendar, LocalToolOption.ChartDisplay, LocalToolOption.TodoPlan,
        LocalToolOption.Goal, LocalToolOption.PhoneUse,
    )

    @Test
    fun `SPEC 3-1 detail hub shows nine visible routes in three groups without advanced fold`() {
        val detail = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt")
        assertFalse(detail.contains("advancedGroup("))
        assertFalse(detail.contains("assistant_detail_group_advanced"))
        val expectedRoutes = listOf(
            "Screen.AssistantBasic(id)",
            "Screen.AssistantPrompt(id)",
            "Screen.AssistantRequest(id)",
            "Screen.AssistantMemory(id)",
            "Screen.AssistantInjections(id)",
            "Screen.AssistantKnowledgeBase(id)",
            "Screen.AssistantLocalTool(id)",
            "Screen.AssistantMcp(id)",
            "Screen.AssistantImage(id)",
        )
        var cursor = -1
        for (r in expectedRoutes) {
            val token = "navigate($r)"
            assertEquals("Route $token should appear once", 1, detail.split(token).size - 1)
            val idx = detail.indexOf(token)
            assertTrue("Route $token out of order", idx > cursor)
            cursor = idx
        }

        // 摘要纯函数：enabledLocalToolCount 只数本地工具（不含工作区与联网搜索），imageGenApproval 透传
        val a = Assistant(
            localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.Clipboard),
            enableWebSearch = true,
            imageGenApproval = true,
            enableMemory = false,
        )
        val s = resolveAssistantDetailSummaries(a, app.androidrik.rikkahub.data.datastore.Settings(), emptyList())
        assertEquals(2, s.enabledLocalToolCount)
        assertTrue(s.imageGenApproval)
        assertFalse(s.memoryEnabled)
    }

    @Test
    fun `SPEC 3-2 and 5-1 ScopeBadge and ExtensionSelector optional scope params are non-intrusive`() {
        val badge = Regex("/\\*[\\s\\S]*?\\*/").replace(
            readMain("app/androidrik/rikkahub/ui/components/ui/SettingScopeBadge.kt"),
            "",
        )
        assertFalse(badge.contains("FilterChip"))
        assertFalse(badge.contains("clickable"))

        val ext = readMain("app/androidrik/rikkahub/ui/components/ui/ExtensionSelector.kt")
        assertTrue(ext.contains("scopeContext: ExtensionScopeContext? = null"))
        assertTrue(ext.contains("scopeBanner: (@Composable (ExtensionTab) -> Unit)? = null"))

        val extPage = readMain("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantExtensionsPage.kt")
        assertTrue(extPage.contains("scopeContext = ExtensionScopeContext.ASSISTANT_TEMPLATE"))
        assertTrue(extPage.contains("ExtensionSelector("))
    }
}
