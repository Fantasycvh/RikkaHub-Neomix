package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.ui.components.ai.configBoxOwnsConfig
import app.androidrik.rikkahub.ui.components.ai.resolveChatInputSlots
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchCatalog
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchPreparer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC design-settings-round-b-2026-12-31 §6.2：JVM-M1 可达矩阵穷举 + D3-1 路由映射 +
 * D3-3 搜索预备器语言缓存键的纯 JVM 验收。
 */
class SettingsRoundBAcceptanceJvmTest {

    private fun readMain(relativePath: String): String {
        val candidates = listOf(File("src/main/java/$relativePath"), File("app/src/main/java/$relativePath"))
        return candidates.firstOrNull { it.isFile }?.readText()?.replace("\r\n", "\n")
            ?: error("Missing source $relativePath")
    }

    @Test
    fun `JVM-M1 resolves all eight interaction config group combinations`() {
        var combos = 0
        for (mode in ChatInputInteractionMode.entries) {
            for (configBox in listOf(true, false)) {
                for (groupChat in listOf(true, false)) {
                    combos++
                    val hubRing = mode == ChatInputInteractionMode.HUB_RING
                    val boxOwns = configBoxOwnsConfig(configBox, groupChat)
                    val slots = resolveChatInputSlots(
                        configBox = configBox,
                        groupChat = groupChat,
                        reasoningSupported = true,
                        hasMemory = true,
                        hasContextUsage = true,
                    )
                    val pureAttachmentsOnly = (hubRing || configBox) && !groupChat

                    assertFalse("group chat never owns config box", groupChat && boxOwns)
                    assertEquals("boxEntry equals boxOwns", boxOwns, slots.boxEntry)
                    assertTrue("model always present", slots.model)
                    assertEquals("search visible only outside group chat and outside box ownership", !groupChat && !boxOwns, slots.search)
                    assertEquals("reasoning visible only when not box-owned", !boxOwns, slots.reasoning)
                    assertEquals("memory visible only when not box-owned", !boxOwns, slots.memory)
                    assertTrue("context ring follows usage", slots.contextRing)
                    assertFalse("group chat is never pure attachments only", groupChat && pureAttachmentsOnly)
                    if (!groupChat && (hubRing || configBox)) {
                        assertTrue("single chat HUB_RING or open config box is pure attachments only", pureAttachmentsOnly)
                    } else {
                        assertFalse("single chat STANDARD closed box keeps config rows", pureAttachmentsOnly)
                    }
                }
            }
        }
        assertEquals("STANDARD/HUB_RING × configBox true/false × single/group chat", 8, combos)
    }

    @Test
    fun `D3-1 production FilesPicker formula and settings quick entry route are consistent`() {
        val filesPicker = readMain("app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt")
        val formula = Regex(
            """val\s+pureAttachmentsOnly\s*=\s*\(\s*settings\.displaySetting\.chatInputInteractionMode\s*==\s*ChatInputInteractionMode\.HUB_RING\s*\|\|\s*settings\.displaySetting\.chatInputConfigBox\s*\)\s*&&\s*assistant\.groupChatContext\s*==\s*null""",
        )
        assertTrue("FilesPicker pureAttachmentsOnly formula drifted", formula.containsMatchIn(filesPicker))
        assertTrue(filesPicker.contains("if (!pureAttachmentsOnly) {"))

        for (entrySource in listOf(
            "app/androidrik/rikkahub/ui/pages/chat/DrawerChrome.kt",
            "app/androidrik/rikkahub/ui/pages/home/HomePage.kt",
            "app/androidrik/rikkahub/ui/pages/home/ProfilePage.kt",
        )) {
            val source = readMain(entrySource)
            assertTrue("$entrySource must navigate to Screen.Setting", source.contains("navController.navigate(Screen.Setting)"))
        }
        assertEquals(Screen.Setting, homePageSpec.route)
        val homeItemIds = homePageSpec.items.map { it.id }.toSet()
        for (key in listOf(
            "home.user_profile",
            "home.assistant",
            "home.models",
            "home.providers",
            "home.kb",
            "home.extensions",
            "home.backup",
        )) {
            assertTrue("home key entry missing: $key", key in homeItemIds)
        }
        assertTrue(homePageSpec.items.all { it.target.route == Screen.Setting })
        assertTrue("chat.input_interaction_mode must stay searchable", SettingSearchCatalog.entries.any { it.id == "chat.input_interaction_mode" })
    }

    @Test
    fun `D3-3 search preparer reparses titles when locale cache key changes across three locales`() {
        val entries = SettingSearchCatalog.entries
        val preparer = SettingSearchPreparer()
        var titleCalls = 0
        val titleOf: (Int) -> String = { id -> titleCalls++; "t$id" }
        val descOf: (Int) -> String = { id -> "d$id" }

        preparer.prepare("zh-CN", entries, titleOf, descOf)
        assertEquals(entries.size, titleCalls)
        preparer.prepare("zh-TW", entries, titleOf, descOf)
        assertEquals(entries.size * 2, titleCalls)
        preparer.prepare("en", entries, titleOf, descOf)
        assertEquals(entries.size * 3, titleCalls)
        // Same key stays cached.
        preparer.prepare("en", entries, titleOf, descOf)
        assertEquals(entries.size * 3, titleCalls)
    }
}
