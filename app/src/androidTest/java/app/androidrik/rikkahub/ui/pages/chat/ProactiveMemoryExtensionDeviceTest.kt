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
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryChatSource
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.R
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
import java.io.File
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ProactiveMemoryExtensionDeviceTest {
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

    @Test fun editRelationsAndLocateOriginFromBothNavigationModes() = runBlocking {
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
        val chats = koin.get<ConversationRepository>()
        val assistant = Assistant(name = "关系网验收", enableMemory = true)
        val store = assistant.memoryId()
        val user = UIMessage.user("下周参加面试")
        val node = MessageNode.of(user)
        val chat = Conversation(assistantId = assistant.id, messageNodes = listOf(node))
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant, assistantId = assistant.id) }
            chats.insertConversation(chat)
            val source = checkNotNull(MemoryChatSource.capture(chat, user.id))
            val first = memoryRepo.createMemoryInStore(store, "周三面试", chatSource = source)
            val other = memoryRepo.createMemoryInStore(store, "准备作品集")
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            viewModels.put("relations", vm)
            val stack = mutableStateListOf<NavKey>(Screen.SettingScheduledTasks)
            val nav = Navigator(stack)
            var evidence by mutableIntStateOf(0)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                val currentSettings by settings.settingsFlow.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalSettings provides currentSettings,
                    LocalToaster provides rememberToasterState(), LocalNavController provides nav) {
                    MaterialTheme { Surface(Modifier.fillMaxSize()) {
                        MemoryGarden(assistant, listOf(first, other), vm)
                        if (evidence != 0) key(evidence) {
                            MemoryEvidenceSheet(store, first, { evidence = 0 }) { vm.memoryEvidence(store, first.id) }
                        }
                    } }
                }
            } }
            compose.waitForIdle()
            clickText("关系网")
            clickTag("memory_relation_add")
            clickText("终点：选择记忆")
            clickText("准备作品集")
            clickText("依赖")
            clickTag("memory_relation_save")
            pump("relation graph") { compose.onAllNodesWithText("1 条关联").fetchSemanticsNodes().isNotEmpty() }
            val dao = koin.get<AppDatabase>().memoryRelationDao()
            assertEquals(MemoryRelation(first.id, other.id, MemoryRelationType.DEPENDS_ON),
                dao.list(store).single().relation())
            compose.onNodeWithContentDescription("编辑关系").performScrollTo().performClick()
            clickText("相互矛盾")
            clickTag("memory_relation_save")
            pump("edit relation") { dao.list(store).singleOrNull()?.type == MemoryRelationType.CONTRADICTS }
            compose.onNodeWithContentDescription("删除关系").performScrollTo().performClick()
            clickText("删除关系")
            pump("delete relation") { dao.list(store).isEmpty() }
            assertEquals(2, memoryRepo.getMemoriesOfAssistant(store).size)
            for (im in listOf(false, true)) {
                compose.runOnIdle {
                    stack.clear()
                    if (im) stack.add(Screen.Home)
                    stack.add(Screen.SettingScheduledTasks)
                    evidence = if (im) 2 else 1
                }
                val tag = "memory_source_${user.id}"
                pump("source link") { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
                clickTag(tag)
                pump("source destination") { nav.currentChat?.id == chat.id.toString() }
                assertEquals(node.id.toString(), nav.currentChat?.nodeId)
                assertEquals(im, nav.isImMode)
            }
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            chats.deleteConversation(chat)
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }

    @Test fun sqlClaimsUiNavigationTimeAndReadOnlyEvidence() = runBlocking {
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
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:9/v1", apiKey = "unused-fixture", models = listOf(model))
        val assistant = Assistant(name = "跟进扩展验收", enableMemory = true, useGlobalMemory = false, memoryMode = MemoryMode.ENTRIES, chatModelId = model.id)
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        var taskId: String? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant, providers = original.providers + provider,
                assistantId = assistant.id, enableAutoTitle = false, enableSuggestion = false) }
            val memory = memoryRepo.addMemory(assistant.memoryId(), "仅用于隔离验收的公开待办", description = "扩展验收事项", kind = MemoryKind.TASK)
            val conversation = requireNotNull(withContext(Dispatchers.Main) { chat.createTaskConversation(assistant.id, "扩展接收会话") })
            chat.setConversationHidden(conversation, false)
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            val tasksVm = koin.get<ScheduledTasksVM>()
            viewModels.put("memory", vm); viewModels.put("tasks", tasksVm)
            val at = System.currentTimeMillis() + 24 * 60 * 60_000L
            vm.scheduleMemoryFollowUp(assistant.memoryId(), memory, conversation, at, 9, 21)
            val grant = MemoryFollowUp(assistant.id.toString(), assistant.memoryId(), memory.id, at + 48 * 60 * 60_000L)
            taskId = grant.taskId()
            val old = requireNotNull(tasks.byId(grant.taskId()))
            assertTrue(tasks.postponeFollowUp(old.id, 60_000))
            assertFalse(tasks.claim(old, old.nextRunAt + 1))
            val postponed = requireNotNull(tasks.byId(old.id))
            assertEquals(old.nextRunAt + 60_000, postponed.nextRunAt)
            tasks.setEnabled(old.id, false)
            assertTrue(runCatching { tasks.postponeFollowUp(old.id, 60_000) }.isFailure)
            tasks.setEnabled(old.id, true)
            assertEquals(1, followUpAgenda(listOf(postponed)).values.flatten().size)

            val navStack = mutableStateListOf<NavKey>(Screen.SettingScheduledTasks)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                val currentSettings by settings.settingsFlow.collectAsStateWithLifecycle()
                val memories by vm.memories.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalSettings provides currentSettings, LocalToaster provides rememberToasterState(),
                    LocalNavController provides remember { Navigator(navStack) }) {
                    MaterialTheme { Surface(Modifier.fillMaxSize()) {
                        when (val route = navStack.last()) {
                            is Screen.AssistantMemory -> MemoryGarden(assistant, memories, vm, route.memoryId, route.storeId)
                            else -> ScheduledTasksPage(tasksVm)
                        }
                    } }
                }
            } }
            pump("tasks filter") { runCatching { compose.onAllNodesWithText("记忆跟进", substring = true).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            compose.onNodeWithText("记忆跟进", substring = true).performClick()
            val initialPause = original.followUpLimits.paused
            clickText("统一暂停")
            pump("global follow-up pause") { settings.settingsFlow.value.followUpLimits.paused != initialPause }
            assertTrue(tasks.byId(old.id)!!.enabled)
            clickText("统一暂停")
            pump("restore follow-up pause") { settings.settingsFlow.value.followUpLimits.paused == initialPause }
            clickText("按日期查看")
            clickTag("follow_up_postpone_${old.id}")
            pump("postpone") { tasks.byId(old.id)!!.nextRunAt > postponed.nextRunAt }
            clickTag("follow_up_source_${old.id}")
            pump("source navigation") { navStack.last() is Screen.AssistantMemory }
            assertEquals(assistant.memoryId(), (navStack.last() as Screen.AssistantMemory).storeId)
            pump("source editor") { runCatching { compose.onAllNodesWithText("安排 / 调整跟进").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            clickText("安排 / 调整跟进")
            clickTag("follow_up_custom_time")
            clickText(context.getString(R.string.confirm))
            clickTag("follow_up_window_开始"); clickText("21:00")
            clickTag("follow_up_window_结束"); clickText("07:00")
            compose.onNodeWithTag("follow_up_save").assertIsEnabled()
            clickTag("follow_up_save")
            pump("save overnight window") { tasks.byId(old.id)?.memoryFollowUp()?.let { it.startHour == 21 && it.endHour == 7 } == true }
            assertEquals(0L, tasks.byId(old.id)!!.nextRunAt % 60_000)
            val beforeRead = vm.memoryLink(assistant.memoryId(), memory.id)
            val history = vm.memoryEvidence(assistant.memoryId(), memory.id)
            assertTrue(history.isNotEmpty())
            assertTrue(runCatching { vm.memoryEvidence("wrong-library", memory.id) }.isFailure)
            clickTag("memory_evidence_${memory.id}")
            pump("evidence sheet") { compose.onAllNodesWithTag("memory_evidence_sheet").fetchSemanticsNodes().isNotEmpty() }
            pump("legacy evidence without fabricated source") {
                compose.onAllNodesWithText(context.getString(R.string.memory_evidence_origin_unknown))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val afterRead = vm.memoryLink(assistant.memoryId(), memory.id)
            assertEquals(beforeRead.revision, afterRead.revision)
            assertEquals(beforeRead.readCount, afterRead.readCount)
            assertEquals(beforeRead.chatReadCount, afterRead.chatReadCount)
            val pending = requireNotNull(tasks.byId(old.id))
            val legacy = tasks.startRun(pending.id, "legacy-busy", pending.conversationId)
            assertEquals(1, tasks.retainedSources(pending.id))
            tasks.finishRun(legacy, TaskRunStatus.FOLLOW_UP_DEFERRED)
            assertEquals(0, tasks.retainedSources(pending.id))
            assertTrue(tasks.claim(pending, pending.nextRunAt))
            val busy = tasks.startRun(pending.id, "busy", pending.conversationId, pending.nextRunAt)
            assertTrue(tasks.deferFollowUp(pending, busy, pending.nextRunAt + 60_000))
            assertEquals(0, tasks.retainedSources(pending.id))
            assertEquals(TaskRunStatus.FOLLOW_UP_DEFERRED, tasks.runById(busy)?.status)
            val active = requireNotNull(tasks.byId(old.id))
            assertTrue(active.enabled)
            assertNull(active.lastRunAt)
            assertTrue(tasks.claim(active, active.nextRunAt + 1))
            val runId = tasks.startRun(active.id, "manual-pause-race", conversationId = active.conversationId, startedAt = active.nextRunAt + 1)
            tasks.setEnabled(active.id, false)
            assertFalse(tasks.deferFollowUp(active, runId, active.nextRunAt + 60_000))
            tasks.recordFollowUpStatus(active.id, runId, TaskRunStatus.FOLLOW_UP_DEFERRED)
            assertFalse(tasks.byId(active.id)!!.enabled)
            assertNotEquals(TaskRunStatus.FOLLOW_UP_DEFERRED, tasks.byId(active.id)!!.lastStatus)
            File(context.filesDir, "proactive-memory-extension-passed").writeText("PASS real Room stale claim rejection; paused grant stays paused; global agenda/postpone/source navigation; custom time/overnight save; scoped read-only evidence")
        } catch (failure: Throwable) {
            File(context.filesDir, "proactive-memory-extension-failure.txt").writeText(failure.stackTraceToString() + "\n" +
                runCatching {
                    val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true)
                    (0 until roots.fetchSemanticsNodes().size).joinToString("\n") { roots[it].printToString() }
                }.getOrElse { it.toString() })
            throw failure
        } finally {
            taskId?.let { tasks.delete(it) }
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            settings.update { original }
        }
    }
}
