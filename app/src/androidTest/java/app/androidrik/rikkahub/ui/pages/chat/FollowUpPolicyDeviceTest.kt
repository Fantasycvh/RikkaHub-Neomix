package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.db.entity.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.*
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.pages.assistant.detail.*
import app.androidrik.rikkahub.ui.pages.setting.scheduled.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf

@RunWith(AndroidJUnit4::class)
class FollowUpPolicyDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun pump(label: String, check: suspend () -> Boolean) {
        try { withTimeout(30_000) { while (!check()) { compose.mainClock.advanceTimeBy(64); delay(20) } } }
        catch (timeout: TimeoutCancellationException) { throw AssertionError("Timed out at $label", timeout) }
    }
    private fun clickText(text: String) {
        val node = compose.onNodeWithText(text)
        runCatching { node.performScrollTo() }; node.performClick(); compose.mainClock.advanceTimeBy(300)
    }
    private fun clickTag(tag: String) {
        val node = compose.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }; node.performClick(); compose.mainClock.advanceTimeBy(300)
    }

    private suspend fun waitFor(tag: String) = pump(tag) {
        runCatching { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    @Test fun grantPauseResumeStopReauthorizeAndFinish() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        // Only this isolated verification package: a failed prior run may leave the crash-recovery gate set.
        val app = context.applicationContext as RikkaHubApp
        withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
        check(app.awaitBootReady(30_000))
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsStore>().also { it.awaitLoaded() }
        val original = settings.settingsFlow.value
        val memoryRepo = koin.get<MemoryRepository>()
        val tasks = koin.get<ScheduledTaskRepository>()
        val chat = koin.get<ChatService>()
        val model = Model(modelId = "no-network-fixture", abilities = listOf(ModelAbility.TOOL))
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:9/v1",
            apiKey = "unused-fixture", models = listOf(model))
        val assistant = Assistant(name = "跟进扩展验收", enableMemory = true, useGlobalMemory = false,
            memoryMode = MemoryMode.ENTRIES, chatModelId = model.id)
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        var taskId: String? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant,
                providers = original.providers + provider,
                assistantId = assistant.id, enableAutoTitle = false, enableSuggestion = false) }
            val memory = memoryRepo.addMemory(assistant.memoryId(), "仅用于隔离验收的公开待办",
                description = "扩展验收事项", kind = MemoryKind.TASK)
            val conversation = requireNotNull(withContext(Dispatchers.Main) {
                chat.createTaskConversation(assistant.id, "扩展接收会话")
            })
            chat.setConversationHidden(conversation, false)
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            val tasksVm = koin.get<ScheduledTasksVM>()
            viewModels.put("memory", vm); viewModels.put("tasks", tasksVm)
            val store = assistant.memoryId()
            val id = MemoryFollowUp(assistant.id.toString(), store, memory.id, 1L).taskId()
            taskId = id
            val showTasks = mutableStateOf(false)
            val navStack = mutableStateListOf<NavKey>(Screen.SettingScheduledTasks)
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val component = "${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
            android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(
                "am start -W -n $component",
            )).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                val currentSettings by settings.settingsFlow.collectAsStateWithLifecycle()
                val memories by vm.memories.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalSettings provides currentSettings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides remember { Navigator(navStack) }) {
                    MaterialTheme { Surface(Modifier.fillMaxSize()) {
                        if (showTasks.value) ScheduledTasksPage(tasksVm)
                        else MemoryGarden(assistant, memories, vm)
                    } }
                }
            } }
            val open = "memory_follow_up_${memory.id}"
            waitFor(open)
            clickTag(open)
            waitFor("follow_up_once")
            compose.onNodeWithTag("follow_up_once").assertIsSelected()
            compose.onNodeWithTag("follow_up_count").assertDoesNotExist()
            clickTag("follow_up_recurring")
            clickTag("follow_up_count_plus")
            clickTag("follow_up_interval_minus")
            clickTag("follow_up_days_plus")
            pump("conversation picker") {
                compose.onAllNodesWithText("扩展接收会话").fetchSemanticsNodes().isNotEmpty()
            }
            clickText("扩展接收会话")
            assertNull(tasks.byId(id))
            clickTag("follow_up_save")
            pump("first grant") { vm.memoryFollowUps.value.any { it.id == id && it.enabled } }
            val first = checkNotNull(tasks.byId(id))
            val binding = checkNotNull(first.memoryFollowUp())
            assertEquals(FollowUpPolicy(4, 23), binding.policy)
            assertEquals(first.nextRunAt + 8 * 86_400_000L, binding.expiresAt)
            clickTag(open)
            waitFor("follow_up_progress_$id")
            compose.onNodeWithTag("follow_up_save").assertDoesNotExist()
            clickTag("follow_up_pause_$id")
            pump("paused") { tasks.byId(id)?.let(::followUpStatus) == FollowUpStatus.PAUSED }
            compose.runOnIdle { showTasks.value = true }
            waitFor("follow_up_resume_$id")
            clickTag("follow_up_resume_$id")
            waitFor("follow_up_postpone_$id")
            clickTag("follow_up_postpone_$id")
            pump("postponed") { tasks.byId(id)?.nextRunAt == first.nextRunAt + 3_600_000L }
            assertEquals(binding, tasks.byId(id)?.memoryFollowUp())
            clickTag("follow_up_stop_$id")
            assertTrue(checkNotNull(tasks.byId(id)).enabled)
            clickTag("follow_up_stop_confirm_$id")
            pump("stopped") { tasks.byId(id)?.let(::followUpStatus) == FollowUpStatus.STOPPED }
            compose.onNodeWithTag("follow_up_resume_$id").assertDoesNotExist()
            compose.runOnIdle { showTasks.value = false }
            waitFor(open)
            pump("renewal source") {
                vm.memoryFollowUps.value.any { it.id == id && followUpStatus(it) == FollowUpStatus.STOPPED }
            }
            clickTag(open)
            waitFor("follow_up_reauthorize")
            clickTag("follow_up_reauthorize")
            clickTag("follow_up_count_minus")
            clickTag("follow_up_save")
            assertEquals(FollowUpStatus.STOPPED, followUpStatus(checkNotNull(tasks.byId(id))))
            clickTag("follow_up_replace_confirm")
            pump("renewed") { tasks.byId(id)?.enabled == true }
            assertEquals(FollowUpPolicy(3, 23), tasks.byId(id)?.memoryFollowUp()?.policy)
            clickTag("memory_done_${memory.id}")
            pump("complete and stop without a worker") {
                memoryRepo.getMemoryInStore(store, memory.id)?.taskStatus == MemoryTaskStatus.DONE &&
                    tasks.byId(id)?.let(::followUpStatus) == FollowUpStatus.STOPPED
            }
            assertFalse(checkNotNull(tasks.byId(id)).enabled)

            // Closing and later reopening a task must never restore the earlier grant.
            val done = checkNotNull(memoryRepo.getMemoryInStore(store, memory.id))
            val reopened = memoryRepo.setTaskStatusInStore(store, done.id, MemoryTaskStatus.OPEN, done.revision)
            val at = System.currentTimeMillis() + 86_400_000L
            suspend fun authorize(row: AssistantMemory) {
                val plan = checkNotNull(FollowUpPolicyPlan.recurring(tasks.byId(id), at, 3, 6, 3))
                vm.scheduleMemoryFollowUp(store, row, conversation, at, 0, 24, plan)
            }
            assertEquals(FollowUpStatus.STOPPED, followUpStatus(checkNotNull(tasks.byId(id))))
            assertTrue(runCatching { authorize(memory) }.isFailure)
            authorize(reopened)
            tasks.setEnabled(id, false)
            val dropped = memoryRepo.setTaskStatusInStore(store, done.id, MemoryTaskStatus.DROPPED, reopened.revision)
            tasks.setEnabled(id, true)
            assertEquals(FollowUpStatus.STOPPED, followUpStatus(checkNotNull(tasks.byId(id))))
            authorize(memoryRepo.setTaskStatusInStore(store, done.id, MemoryTaskStatus.OPEN, dropped.revision))
            assertTrue(memoryRepo.deleteMemoryInStore(store, done.id))
            assertEquals(FollowUpStatus.STOPPED, followUpStatus(checkNotNull(tasks.byId(id))))
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            taskId?.let { tasks.delete(it) }
            koin.get<ConversationRepository>().deleteConversationOfAssistant(assistant.id)
            memoryRepo.deleteMemoriesOfAssistant(assistant.memoryId())
            settings.update { original }
        }
    }
}
