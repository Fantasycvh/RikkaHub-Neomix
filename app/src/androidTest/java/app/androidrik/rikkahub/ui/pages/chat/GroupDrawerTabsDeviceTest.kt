package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.service.ChatService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupDrawerTabsDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun switchListsRetainsGroupStateAndPrivateOwnership() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30000))
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>(); store.awaitLoaded()
        val before = store.settingsFlow.value
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        val workspace = koin.get<WorkspaceRepository>().create("GroupTabs-${Uuid.random()}")
        val model = Model(modelId = "offline-drawer")
        val a = Assistant(name = "Drawer甲", chatModelId = model.id, workspaceId = Uuid.parse(workspace.id), enableMemory = false)
        val b = Assistant(name = "Drawer乙", chatModelId = model.id, enableMemory = false)
        val prefix = "Nav-${Uuid.random().toString().take(6)}"
        var activity: ActivityScenario<RouteActivity>? = null
        suspend fun until(condition: suspend () -> Boolean) = withTimeout(30000) {
            while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(20) }
        }
        fun openDrawer() { compose.onNodeWithContentDescription("Messages").performClick() }
        fun position() = compose.onNodeWithTag("group_list").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        try {
            store.update { it.copy(providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), assistants = listOf(a,b),
                assistantId = a.id, chatModelId = model.id, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false) }
            val direct = Conversation.ofId(Uuid.random(), a.id).copy(title = "$prefix-PRIVATE")
            repo.insertConversation(direct)
            repeat(40) { index -> withContext(Dispatchers.Main) { chat.createGroupConversation("$prefix-$index", listOf(a.id,b.id)) } }
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", direct.id.toString()))
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("Messages").fetchSemanticsNodes().isNotEmpty() }
            openDrawer()
            compose.onNodeWithTag("drawer_tab_chats").assertIsSelected()
            compose.onNodeWithTag("drawer_tab_groups").performClick()
            compose.onNodeWithTag("drawer_tab_groups").assertIsSelected()
            compose.onNodeWithTag("group_search").performTextReplacement(prefix)
            until { compose.onAllNodesWithText("$prefix-39").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_list").performScrollToIndex(12)
            compose.waitForIdle()
            val oldPosition = position()
            assertTrue(oldPosition > 0)
            compose.onNodeWithTag("drawer_tab_chats").performClick()
            compose.onNodeWithTag("group_list").assertDoesNotExist()
            compose.onNodeWithTag("drawer_tab_groups").performClick()
            compose.onNodeWithTag("group_search").assertTextContains(prefix)
            until { position() >= oldPosition - .5f }
            assertTrue(kotlin.math.abs(position() - oldPosition) < 1f)
            assertEquals(a.id, store.settingsFlow.value.assistantId)
            compose.onNodeWithTag("drawer_tab_files").performClick()
            compose.onNodeWithTag("drawer_tab_files").assertIsSelected()
            compose.onNodeWithTag("group_list").assertDoesNotExist()
            compose.onNodeWithTag("drawer_tab_groups").performClick()
            compose.onNodeWithTag("group_list").performScrollToIndex(0)
            val row = compose.onAllNodes(SemanticsMatcher("group row") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("group_row_") == true
            }).onFirst()
            val target = Uuid.parse(row.fetchSemanticsNode().config[SemanticsProperties.TestTag].removePrefix("group_row_"))
            row.performClick()
            until { chat.getConversationFlow(target).value.groupChat != null }
            compose.waitUntil(30000) { compose.onAllNodesWithText("本群参数").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(a.id, store.settingsFlow.value.assistantId)
            openDrawer()
            compose.onNodeWithTag("drawer_tab_groups").assertIsSelected()
            compose.onNodeWithTag("group_search").assertTextContains(prefix)
            // Compact menus retain pin/detail actions without squeezing each group title.
            compose.onAllNodesWithText("更多").onFirst().performClick()
            compose.onNodeWithText("置顶").performClick()
            until { chat.getConversationFlow(target).value.isPinned }
            compose.onNodeWithTag("group_create").performClick()
            compose.onNodeWithTag("group_title").performTextReplacement("$prefix-NEW")
            compose.onNodeWithText("＋ ${a.name}").performClick()
            compose.onNodeWithText("＋ ${b.name}").performClick()
            compose.onNodeWithText("创建群聊").performScrollTo().performClick()
            until { repo.observeGroups().first().any { it.title == "$prefix-NEW" } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("本群参数").fetchSemanticsNodes().isNotEmpty() }
            openDrawer()
            compose.onNodeWithTag("drawer_tab_groups").assertIsSelected()
            val output = File(context.filesDir, "group-drawer-tabs").apply { mkdirs() }
            fun screenshot(name: String) {
            compose.mainClock.advanceTimeBy(500); compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            File(output, name).outputStream().use {
                requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG,100,it)
            }
            }
            screenshot("drawer-files.png")
            store.update { it.copy(assistants = it.assistants.map { assistant -> if (assistant.id == a.id) assistant.copy(workspaceId = null) else assistant }) }
            until { compose.onAllNodesWithTag("drawer_tab_files").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("drawer_tab_groups").assertIsSelected()
            screenshot("drawer.png")
            File(output, "passed").writeText("PASS: inline tabs, search/scroll retention, files, ownership, pin, create")
        } finally { activity?.close(); store.update { before } }
    }

}
