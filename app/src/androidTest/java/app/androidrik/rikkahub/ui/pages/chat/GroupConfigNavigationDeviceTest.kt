package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

class GroupConfigNavigationDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test fun eachGroupActionOpensThroughTheConfigSheet() {
        val group = GroupChatConfig(members = listOf(
            GroupChatMember(Uuid.random(), "A"), GroupChatMember(Uuid.random(), "B"),
        ))
        var selected = ""
        rule.setContent {
            GroupChatControls(
                Conversation(assistantId = group.members.first().assistantId, messageNodes = emptyList()),
                group, emptyList(), busy = false, onChange = {}, onReply = {}, onManage = {},
                onParameters = { selected = "parameters" }, onMemory = { selected = "memory" },
                onCapabilities = { selected = "capabilities" }, onWorkspace = { selected = "workspace" },
                onCompress = { selected = "compress" })
        }
        for (action in listOf("parameters", "memory", "capabilities", "workspace", "compress")) {
            rule.openGroupConfigTile("group_${action}_open")
            rule.runOnIdle { assertEquals(action, selected) }
        }
    }
}
