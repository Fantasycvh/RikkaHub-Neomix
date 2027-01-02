package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.*
import app.androidrik.rikkahub.ui.context.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import androidx.lifecycle.ViewModelStore
import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.ui.pages.setting.scheduled.*

@RunWith(AndroidJUnit4::class)
class NaturalContactDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun pump(label: String, check: suspend () -> Boolean) {
        try { withTimeout(30_000) { while (!check()) { compose.mainClock.advanceTimeBy(64); delay(20) } } }
        catch (timeout: TimeoutCancellationException) { throw AssertionError("Timed out at $label", timeout) }
    }

    private suspend fun click(tag: String) {
        pump(tag) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        val node = compose.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.mainClock.advanceTimeBy(300)
    }

    @Test fun reviewBeforeGrantAndExplicitReplacementNeverCreateMemory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        // Only this isolated verification package: a failed prior run may leave the crash-recovery gate set.
        val app = context.applicationContext as RikkaHubApp
        withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
        check(app.awaitBootReady(30_000))
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsStore>().also { it.awaitLoaded() }
        val original = settings.settingsFlow.value
        val tasks = koin.get<ScheduledTaskRepository>()
        val chats = koin.get<ConversationRepository>()
        val memoryRepo = koin.get<MemoryRepository>()
        val model = Model(modelId = "no-network-fixture", abilities = emptyList())
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:9/v1",
            apiKey = "unused-fixture", models = listOf(model))
        val assistant = Assistant(name = "跟进扩展验收", enableMemory = true, useGlobalMemory = false,
            memoryMode = MemoryMode.ENTRIES, chatModelId = model.id)
        val store = assistant.memoryId()
        val models = ViewModelStore()
        val vm = koin.get<ScheduledTasksVM>().also { models.put("tasks", it) }
        val receiver = Conversation(assistantId = assistant.id, title = "中心私聊", messageNodes = emptyList())
        val nav = Navigator(mutableStateListOf<NavKey>(Screen.ProactiveCenter))
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        suspend fun grants() = tasks.allTasks().filter { it.assistantId == assistant.id.toString() }
        try {
            settings.update { original.copy(assistants = listOf(assistant) + original.assistants,
                providers = original.providers + provider, pureRequestEnabled = false,
                assistantId = assistant.id, enableAutoTitle = false, enableSuggestion = false) }
            chats.insertConversation(receiver)
            val hostClass = "app.androidrik.rikkahub.SketchTestHostActivity"
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val command = "am start -W -n ${context.packageName}/$hostClass"
            android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
                .use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                MaterialTheme {
                    val current by settings.settingsFlow.collectAsState()
                    CompositionLocalProvider(LocalSettings provides current, LocalNavController provides nav,
                        LocalToaster provides rememberToasterState()) {
                        ProactiveCenterPage(vm)
                    }
                }
            } }
            click("natural_new")
            click("natural_owner_${assistant.id}")
            click("natural_chat_${receiver.id}")
            pump("topic") { compose.onAllNodesWithTag("natural_topic").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("natural_topic").performTextReplacement("周末散步")
            click("natural_style_ENCOURAGEMENT")
            click("natural_review")
            compose.onNodeWithTag("natural_confirm").assertExists()
            assertTrue(grants().isEmpty())
            assertTrue(memoryRepo.getMemoriesOfAssistant(store).isEmpty())
            click("natural_confirm")
            pump("first grant") { grants().size == 1 }
            val first = grants().single()
            val id = first.id
            val single = checkNotNull(first.memoryFollowUp())
            assertEquals(receiver.id.toString(), first.conversationId)
            assertEquals(NaturalContact("周末散步", NaturalStyle.ENCOURAGEMENT), single.natural)
            assertNull(single.policy)
            assertEquals(first.nextRunAt + 48 * 3_600_000L, single.expiresAt)
            click("follow_up_pause_$id")
            pump("paused") { tasks.byId(id)?.let(::followUpStatus) == FollowUpStatus.PAUSED }
            compose.onNodeWithTag("follow_up_source_$id").assertDoesNotExist()
            click("follow_up_resume_$id")
            pump("resumed") { tasks.byId(id)?.enabled == true }
            click("follow_up_stop_$id")
            click("follow_up_stop_confirm_$id")
            pump("stopped") { tasks.byId(id)?.let(::followUpStatus) == FollowUpStatus.STOPPED }
            val stopped = grants().single()
            click("natural_adjust_$id")
            pump("edit topic") { compose.onAllNodesWithTag("natural_topic").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("natural_topic").performTextReplacement("周末骑行")
            click("follow_up_recurring")
            click("natural_review")
            compose.onNodeWithTag("natural_replace").assertExists()
            assertEquals(stopped, grants().single())
            click("natural_replace")
            pump("replaced") { tasks.byId(id)?.enabled == true }
            val replacement = checkNotNull(grants().single().memoryFollowUp())
            assertEquals(NaturalContact("周末骑行", NaturalStyle.ENCOURAGEMENT), replacement.natural)
            assertEquals(FollowUpPolicy(3, 24), replacement.policy)
            assertTrue(memoryRepo.getMemoriesOfAssistant(store).isEmpty())
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { models.clear() }
            grants().forEach { tasks.delete(it.id) }
            chats.deleteConversation(receiver)
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }
}
