package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.paging.PagingSource
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalSharedTransitionScope
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.assistant.AssistantPage
import app.androidrik.rikkahub.ui.pages.assistant.AssistantVM
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.rikkahub.utils.JsonInstant
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.time.Instant
import kotlin.uuid.Uuid

/** Real production deletion UI and group navigation in the disposable nativeverification app. */
@RunWith(AndroidJUnit4::class)
class GroupChatLifecycleDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private suspend fun ready(): Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded()
        return context
    }

    private fun launch(context: Context, id: Uuid): ActivityScenario<RouteActivity> {
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId $id"))
            .use { it.readBytes() }
        return ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", id.toString()))
    }

    private fun screenshot(output: File, name: String) {
        compose.waitForIdle()
        File(output, name).outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun deleteCreatorPreservesGroupAndIndependentNavigation() = runBlocking {
        val context = ready()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        val db = koin.get<AppDatabase>()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "group-g01").apply { mkdirs() }
        val prefix = "G01-${Uuid.random().toString().take(8)}"
        val model = Model(modelId = "offline-g01", displayName = "G01 offline")
        val provider = ProviderSetting.OpenAI(name = "G01 offline", baseUrl = "http://127.0.0.1:9/v1", models = listOf(model))
        val a = Assistant(name = "G01创建者", chatModelId = model.id)
        val b = Assistant(name = "G01保留成员", chatModelId = model.id)
        val c = Assistant(name = "G01新增成员", chatModelId = model.id)
        val attachment = File(context.filesDir, "upload/g01-${Uuid.random()}.png").apply { parentFile!!.mkdirs() }
        attachment.outputStream().use { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val root = MessageNode(messages = listOf(UIMessage(role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("G01_SHARED_MARKER"), UIMessagePart.Image(android.net.Uri.fromFile(attachment).toString())))))
        val reply = MessageNode(parentId = root.id, selectIndex = 1, messages = listOf("旧分支", "当前分支").map {
            UIMessage(role = MessageRole.ASSISTANT, modelId = model.id, groupSpeakerId = a.id,
                groupSpeakerName = "G01创建者旧快照", parts = listOf(UIMessagePart.Text(it)))
        })
        var activity: ActivityScenario<RouteActivity>? = null
        try {
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b, c), assistantId = b.id,
                chatModelId = model.id, enableAutoTitle = false, enableSuggestion = false) }
            val id = withContext(Dispatchers.Main) { chat.createGroupConversation("${prefix}保留群", listOf(a.id, b.id)) }
            val original = requireNotNull(repo.getConversationById(id)).copy(messageNodes = listOf(root, reply), activeLeafNodeId = reply.id)
            chat.saveConversation(id, original, force = true)
            repo.addCompressionCheckpoint(CompressionSummary(conversationId = id, content = "G01检查点保留", messageCount = 1, boundaryNodeId = reply.id.toString()))
            val privateChat = Conversation(assistantId = a.id, title = "G01应删除私聊", messageNodes = listOf(root.copy(id = Uuid.random())))
            repo.insertConversation(privateChat)
            assertFalse(repo.searchMessages("G01_SHARED_MARKER").isEmpty())
            assertTrue(repo.searchMessagesForAssistant(a.id, "G01_SHARED_MARKER").none { it.conversationId == id.toString() })

            // Exercise the actual AssistantPage confirmation -> AssistantVM -> repository/file cleanup chain.
            activity = launch(context, id)
            val assistantVM = koin.get<AssistantVM>()
            withTimeout(10_000) { assistantVM.settings.first { it.assistants.any { entry -> entry.id == a.id } } }
            activity.onActivity { host -> host.setContent {
                val settings by store.settingsFlow.collectAsStateWithLifecycle()
                RikkahubTheme { SharedTransitionLayout { CompositionLocalProvider(LocalSettings provides settings,
                    LocalNavController provides Navigator(mutableListOf(Screen.Chat(id.toString()), Screen.Assistant)),
                    LocalSharedTransitionScope provides this,
                    LocalToaster provides rememberToasterState()) {
                    NavDisplay(backStack = listOf(Screen.Assistant), entryProvider = entryProvider {
                        entry<Screen.Assistant> { AssistantPage(assistantVM) }
                    })
                } } }
            } }
            compose.waitUntil(20_000) { compose.onAllNodesWithText(a.name).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription(context.getString(R.string.assistant_page_delete))[0].performClick()
            compose.onNodeWithText(context.getString(R.string.confirm)).performClick()
            withTimeout(20_000) {
                while (store.settingsFlow.value.assistants.any { it.id == a.id } || repo.existsConversationById(privateChat.id)) delay(100)
            }
            val retained = requireNotNull(repo.getConversationById(id))
            assertEquals(original.messageNodes, retained.messageNodes)
            assertEquals(original.groupChat, retained.groupChat)
            assertEquals("G01检查点保留", retained.compressionSummaries.single().content)
            assertTrue("Shared attachment was recycled by private cleanup", attachment.isFile)
            assertEquals("group", db.conversationDao().getConversationById(id.toString())!!.conversationKind)
            assertNull(repo.getConversationForAssistant(id, a.id))
            assertTrue(repo.getConversationsOfAssistant(a.id).first().isEmpty())
            assertEquals(b.id, store.settingsFlow.value.assistantId)
            screenshot(output, "assistant-deleted.png")
            activity.close(); activity = null

            // More than two pages; deliberately interleave roster memberships and private chats.
            val group = requireNotNull(original.groupChat)
            val seeded = (0..64).map { index -> original.copy(id = Uuid.random(), title = "${prefix}分页%02d".format(index),
                messageNodes = emptyList(), activeLeafNodeId = null, updateAt = Instant.ofEpochMilli(1000L + index),
                upstreamConfig = UpstreamConversationConfig(groupChat = if (index % 2 == 0) group else GroupChatConfig(
                    listOf(GroupChatMember(b.id, b.name), GroupChatMember(c.id, c.name))))) }
            seeded.forEach { repo.insertConversation(it) }
            val source = db.conversationDao().getGroupConversationsPaging("${prefix}分页", null)
            val seen = mutableListOf<String>()
            var pageKey: Int? = null
            do {
                val result = source.load(if (pageKey == null) PagingSource.LoadParams.Refresh(null, 20, false)
                    else PagingSource.LoadParams.Append(pageKey!!, 20, false)) as PagingSource.LoadResult.Page
                seen += result.data.map { it.id }
                pageKey = result.nextKey
            } while (pageKey != null)
            assertEquals(65, seen.size); assertEquals(65, seen.distinct().size)
            assertEquals(seeded.reversed().map { it.id.toString() }, seen)
            val filtered = db.conversationDao().getGroupConversationsPaging("${prefix}分页", a.id.toString())
                .load(PagingSource.LoadParams.Refresh(null, 100, false)) as PagingSource.LoadResult.Page
            assertEquals(33, filtered.data.size)

            activity = launch(context, id)
            compose.waitUntil(20_000) { compose.onAllNodesWithText("成员").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(b.id, store.settingsFlow.value.assistantId)
            compose.onNodeWithContentDescription("More").performClick()
            compose.onNodeWithText("群聊列表").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("group_search").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_search").performTextReplacement("${prefix}保留群")
            compose.waitUntil(20_000) { compose.onAllNodesWithText("详情").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithText(c.name).performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("没有匹配的群聊。可新建群聊或调整筛选。").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(b.name).performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("详情").fetchSemanticsNodes().size == 1 }
            val missingLabels = compose.onAllNodesWithText("${a.name}（已删除）", substring = true)
            missingLabels[missingLabels.fetchSemanticsNodes().lastIndex].assertIsDisplayed()
            screenshot(output, "group-list-missing-member.png")
            compose.onNodeWithText("置顶").performClick()
            withTimeout(10_000) { while (repo.getConversationById(id)?.isPinned != true) delay(100) }
            compose.onNodeWithText("详情").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_title").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_title").performTextReplacement("${prefix}修复后的群")
            compose.onNodeWithText("＋ ${c.name}").performScrollTo().performClick()
            compose.onNodeWithText("保存").performScrollTo().performClick()
            withTimeout(10_000) { while (repo.getConversationById(id)?.title != "${prefix}修复后的群") delay(100) }
            val updated = requireNotNull(repo.getConversationById(id))
            assertEquals(listOf(b.id, c.id), updated.groupChat!!.members.map { it.assistantId })
            assertEquals(original.messageNodes, updated.messageNodes)
            assertTrue(updated.isPinned)
            assertTrue(runCatching { chat.moveConversationToFolder(id, Uuid.random()) }.isFailure)
            assertEquals(0, chat.moveConversationsToAssistant(listOf(id), c.id).moved)
            assertEquals(a.id, repo.getConversationById(id)!!.assistantId)
            compose.onNodeWithTag("group_search").performTextReplacement("${prefix}修复后的群")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("详情").fetchSemanticsNodes().size == 1 }
            screenshot(output, "group-list-reconfigured.png")
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(updated))
            File(output, "passed").writeText("PASS: real assistant deletion UI preserved group, inactive branch, checkpoint and shared image; 65 groups paged in order without duplicates; missing-member filter, list entry, title/roster edits, pin and move guards passed")
        } finally {
            activity?.close()
            store.update { before }
        }
    }

    @Test fun coldRestartKeepsGroupHistoryAndIndex() = runBlocking {
        val context = ready()
        val output = File(context.filesDir, "group-g01")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val koin = GlobalContext.get()
        val repo = koin.get<ConversationRepository>()
        val stored = requireNotNull(repo.getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.messageNodes, stored.messageNodes)
        assertEquals(expected.compressionSummaries, stored.compressionSummaries)
        assertEquals("group", koin.get<AppDatabase>().conversationDao().getConversationById(expected.id.toString())!!.conversationKind)
        assertTrue(stored.files.all { File(android.net.Uri.parse(it.toString()).path!!).exists() })
        val store = koin.get<SettingsStore>()
        val before = store.settingsFlow.value
        val model = Model(id = stored.currentMessages.first { it.modelId != null }.modelId!!, modelId = "offline-g01")
        val assistants = stored.groupChat!!.members.map { Assistant(id = it.assistantId, name = it.name, chatModelId = model.id) }
        var activity: ActivityScenario<RouteActivity>? = null
        try {
            store.update { it.copy(providers = listOf(ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:9/v1", models = listOf(model))),
                assistants = assistants, assistantId = assistants.last().id, chatModelId = model.id, enableAutoTitle = false, enableSuggestion = false) }
            activity = launch(context, stored.id)
            compose.waitUntil(20_000) { compose.onAllNodesWithText("成员").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(assistants.last().id, store.settingsFlow.value.assistantId)
            compose.onNodeWithContentDescription("More").performClick()
            compose.onNodeWithText("群聊列表").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("group_search").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_search").performTextReplacement(stored.title)
            compose.waitUntil(10_000) { compose.onAllNodesWithText("详情").fetchSemanticsNodes().size == 1 }
            screenshot(output, "cold-restart.png")
        } finally {
            activity?.close()
            store.update { before }
        }
        File(output, "restart-passed").writeText("PASS: independent process restart preserved group index/config, all message candidates, checkpoint and image")
    }
}
