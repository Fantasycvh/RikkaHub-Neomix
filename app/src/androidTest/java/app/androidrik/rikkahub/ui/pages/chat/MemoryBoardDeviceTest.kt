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
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.pages.assistant.detail.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf

@RunWith(AndroidJUnit4::class)
class MemoryBoardDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun pump(label: String, check: suspend () -> Boolean) {
        try { withTimeout(30_000) { while (!check()) { compose.mainClock.advanceTimeBy(64); delay(20) } } }
        catch (timeout: TimeoutCancellationException) { throw AssertionError("Timed out at $label", timeout) }
    }
    private suspend fun click(tag: String) {
        waitFor(tag)
        val node = compose.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }; node.performClick(); compose.mainClock.advanceTimeBy(300)
    }

    private suspend fun waitFor(tag: String) = pump(tag) {
        runCatching { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    @Test fun switchViewsAndConfirmTaskChanges() = runBlocking {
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
        val assistant = Assistant(name = "事务看板验收", enableMemory = true, useGlobalMemory = false,
            memoryMode = MemoryMode.ENTRIES)
        val store = assistant.memoryId()
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant, assistantId = assistant.id) }
            val target = memoryRepo.addMemory(store, "准备投递简历", kind = MemoryKind.TASK,
                dueAt = System.currentTimeMillis() - 60_000L)
            val related = memoryRepo.addMemory(store, "作品集", kind = MemoryKind.TOPIC)
            val id = target.id
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            viewModels.put("board", vm)
            assertTrue(vm.relations.change(store, null, MemoryRelation(id, related.id, MemoryRelationType.RELATED)))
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
                        MemoryGarden(assistant, memories, vm)
                    } }
                }
            } }
            click("garden_board")
            click("board_lane_LATE")
            click("board_item_$id")
            pump("actual edge count") {
                compose.onAllNodesWithText("1 条关系", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            waitFor("board_follow_$id")
            click("board_drop_$id")
            assertEquals(MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(store, id)?.taskStatus)
            click("board_confirm_$id")
            pump("drop") { memoryRepo.getMemoryInStore(store, id)?.taskStatus == MemoryTaskStatus.DROPPED }
            click("board_lane_DROPPED")
            waitFor("board_item_$id")
            if (compose.onAllNodesWithTag("board_reopen_$id").fetchSemanticsNodes().isEmpty()) click("board_item_$id")
            click("board_reopen_$id")
            click("board_confirm_$id")
            pump("reopen") { memoryRepo.getMemoryInStore(store, id)?.taskStatus == MemoryTaskStatus.OPEN }
            click("garden_trail")
            click("trail_plan")
            click("trail_due:$id")
            click("board_done_$id")
            click("board_confirm_$id")
            pump("done") { memoryRepo.getMemoryInStore(store, id)?.taskStatus == MemoryTaskStatus.DONE }
            click("trail_history")
            val event = memoryRepo.listHistory(store, id).maxBy { it.event.id }.event
            assertEquals("TASK_STATUS", event.operation)
            click("trail_history:${event.id}")
            click("board_evidence_$id")
            waitFor("memory_evidence_sheet")
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }
}
