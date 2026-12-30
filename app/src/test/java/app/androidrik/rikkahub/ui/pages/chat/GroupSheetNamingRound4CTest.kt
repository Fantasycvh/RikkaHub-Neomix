package app.androidrik.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** SPEC IA-RoundA §4.2：B4-4C 群聊两个 Sheet 命名消歧与入口回调不变门禁。 */
class GroupSheetNamingRound4CTest {

    private fun readMain(rel: String): String {
        val c = listOf(File("src/main/java/$rel"), File("app/src/main/java/$rel"))
        return c.first { it.isFile }.readText().replace("\r\n", "\n").replace(Regex("\\s+"), " ")
    }

    @Test
    fun `SPEC 4-2 group sheets have distinct titles contentDescription and cross notes without callback changes`() {
        val config = readMain("app/androidrik/rikkahub/ui/pages/chat/GroupConfigSheet.kt")
        val caps = readMain("app/androidrik/rikkahub/ui/pages/chat/GroupCapabilitiesSheet.kt")
        val controls = readMain("app/androidrik/rikkahub/ui/pages/chat/GroupChatControls.kt")
        val ring = readMain("app/androidrik/rikkahub/ui/components/ai/ChatHubRingBar.kt")
        val page = readMain("app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt")

        assertTrue(config.contains("R.string.group_config_sheet_title"))
        assertTrue(config.contains("R.string.group_config_sheet_other_entry_note"))
        // 不把其它子页内容偷塞进 GroupConfigSheet（保持 B0 守护）
        assertFalse(config.contains("SettingScheduledTaskCreate"))
        assertFalse(config.contains("workspaceCwd"))

        assertTrue(caps.contains("R.string.grp_cap_title"))
        assertTrue(caps.contains("R.string.group_capabilities_other_entry_note"))

        // 滑杆入口 contentDescription 与 GroupConfigSheet 同名（群聊发言与规则）
        assertTrue(controls.contains("contentDescription = stringResource(R.string.group_config_sheet_title)"))
        assertTrue(controls.contains("onClick = { showGroupConfigSheet = true }"))

        // 圆环群聊自定义无障碍配置动作标签指向群聊能力与扩展
        assertTrue(ring.contains("if (bindings.groupChat) R.string.grp_cap_title else R.string.hub_ring_a11y_config"))
        assertTrue(ring.contains("CustomAccessibilityAction(a11yConfig) { bindings.onOpenConfig(); true }"))

        // ChatPage 分支回调不变：圆环 onOpenConfig 群聊开 showGroupCapabilities，GroupChatControls onCapabilities 亦同
        assertTrue(page.contains("onOpenConfig = { if (conversation.groupChat != null) showGroupCapabilities = true else showConfigSheet = true }"))
        assertTrue(page.contains("GroupChatControls("))
    }
}
