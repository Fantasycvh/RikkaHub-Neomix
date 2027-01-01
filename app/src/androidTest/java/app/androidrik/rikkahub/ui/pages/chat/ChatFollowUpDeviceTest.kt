package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.context.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import app.androidrik.ai.ui.UIMessage
import androidx.lifecycle.ViewModelStore
import androidx.navigation3.runtime.NavKey
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.ui.pages.setting.scheduled.*
import kotlinx.coroutines.flow.first

@RunWith(AndroidJUnit4::class)
class ChatFollowUpDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun deliveredQuestionSharesReadStateAndExactReplyAcrossBothModes() = runBlocking {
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
        val assistant = Assistant(name = "中心验收", enableMemory = true, useGlobalMemory = false)
        val store = assistant.memoryId()
        val models = ViewModelStore()
        val vm = koin.get<ScheduledTasksVM>().also { models.put("tasks", it) }
        val receiver = Conversation(assistantId = assistant.id, title = "中心私聊", messageNodes = emptyList())
        val stack = mutableStateListOf<NavKey>(Screen.Chat(id = receiver.id.toString()))
        val nav = Navigator(stack)
        val at = System.currentTimeMillis() + 3_600_000L
        val grant = MemoryFollowUp(assistant.id.toString(), store, "fixture", at + 86_400_000L, 0, 24,
            FollowUpPolicy(3, 6))
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant, assistantId = assistant.id) }
            val task = tasks.create(receiver.id.toString(), "验收", "p", ScheduleType.ONCE,
                SchedulePayload(runAt = at, memoryFollowUp = grant), assistantId = assistant.id.toString(), idleOnly = true)
            assertTrue(tasks.claim(task, at))
            val run = tasks.startRun(task.id, "test", task.conversationId, startedAt = at)
            val trigger = UIMessage.user("询问").copy(role = MessageRole.SYSTEM, isSynthetic = true,
                annotations = listOf(UIMessageAnnotation.ScheduledTrigger(run, proactive = true)))
            val answer = MessageNode.of(UIMessage.assistant("面试顺利吗？").copy(finishedAt = trigger.createdAt))
            chats.insertConversation(receiver.copy(messageNodes = listOf(MessageNode.of(trigger), answer)))
            tasks.finishPolicyRun(task, run, "OK", RunEvidence("no_candidate", "", "[]"), false)
            assertEquals(1, tasks.byId(task.id)!!.memoryFollowUp()!!.policy!!.attempts)
            assertTrue(tasks.flowFollowUpRuns().first().any { it.id == run })
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                MaterialTheme {
                    val current by settings.settingsFlow.collectAsState()
                    CompositionLocalProvider(LocalSettings provides current, LocalNavController provides nav,
                        LocalToaster provides rememberToasterState()) {
                        if (stack.lastOrNull() == Screen.ProactiveCenter) ProactiveCenterPage(vm)
                        else ProactiveCenterBell()
                    }
                }
            } }
            fun click(tag: String) {
                compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
                if (tag.startsWith("proactive_filter")) compose.onNodeWithTag(tag).performScrollTo()
                compose.onNodeWithTag(tag).performClick()
            }
            for (im in listOf(false, true)) {
                compose.runOnIdle { nav.applyImMode(im) }
                click("proactive_bell")
                click("proactive_filter_RECEIVED")
                if (!im) click("proactive_read_all")
                withTimeout(10_000) { CenterReadState(context).changes.first { run in it } }
                click("proactive_open_$run")
                compose.waitUntil(10_000) { nav.currentChat?.nodeId == answer.id.toString() }
                assertEquals(receiver.id.toString(), nav.currentChat?.id)
                assertEquals(im, nav.isImMode)
            }
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { models.clear() }
            tasks.delete(grant.taskId())
            chats.deleteConversation(receiver)
            settings.update { original }
        }
    }

    @Test fun dismissAndAdjustBeforeOneAtomicGrant() = runBlocking {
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
        val assistant = Assistant(name = "建议验收", suggestFollowUps = true, enableMemory = true, useGlobalMemory = false, memoryMode = MemoryMode.ENTRIES, chatModelId = model.id)
        val store = assistant.memoryId()
        val models = ViewModelStore()
        val vm = koin.get<ScheduledTasksVM>().also { models.put("tasks", it) }
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant,
                providers = original.providers + provider, assistantId = assistant.id) }
            val id = withContext(Dispatchers.Main) { checkNotNull(chat.createTaskConversation(assistant.id, "建议验收")) }
            chat.setConversationHidden(id, false)
            val user = UIMessage.user("下周三我要参加面试，希望这次能顺利一点。")
            val reply = UIMessage.assistant("祝你顺利").copy(finishedAt = user.createdAt)
            withContext(Dispatchers.Main) {
                chat.updateConversationState(id) { it.copy(messageNodes = listOf(MessageNode.of(user), MessageNode.of(reply))) }
            }
            val thread = chat.getConversationFlow(id).value
            koin.get<ConversationRepository>().updateConversation(thread)
            val center = mutableStateOf(false)
            val nav = Navigator(mutableStateListOf<NavKey>(Screen.Home, Screen.ProactiveCenter))
            val generating = mutableStateOf(true)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                MaterialTheme {
                    CompositionLocalProvider(
                        LocalToaster provides rememberToasterState(),
                        LocalSettings provides settings.settingsFlow.collectAsState().value,
                        LocalNavController provides nav,
                    ) {
                        if (center.value) ProactiveCenterPage(vm)
                        else CompositionLocalProvider(LocalFollowUpSuggestion provides
                            followUpSuggestionHost(thread, assistant, generating.value, false)) {
                            FollowUpSuggestionCard(reply.id)
                        }
                    }
                }
            } }
            fun finish() {
                compose.waitForIdle()
                compose.runOnIdle { generating.value = false }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("follow_up_suggestion").fetchSemanticsNodes().isNotEmpty()
                }
            }
            finish()
            compose.onNodeWithText("忽略").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("follow_up_suggestion").fetchSemanticsNodes().isEmpty() }
            assertTrue(memoryRepo.getMemoriesOfAssistant(store).isEmpty())
            compose.runOnIdle { generating.value = true }
            finish()
            val inbox = koin.get<FollowUpInbox>()
            withTimeout(10_000) { inbox.pending.first { rows -> rows.any { it.replyId == reply.id } } }
            compose.runOnIdle { center.value = true }
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("follow_up_suggestion").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("调整").performScrollTo().performClick()
            compose.onNodeWithTag("follow_up_topic").performTextReplacement("面试复盘")
            assertTrue(memoryRepo.getMemoriesOfAssistant(store).isEmpty())
            assertTrue(tasks.allTasks().none { it.assistantId == store })
            compose.onNodeWithTag("confirm_chat_follow_up").performScrollTo().performClick()
            withTimeout(10_000) { while (tasks.allTasks().none { it.assistantId == store }) delay(100) }
            val task = tasks.allTasks().single { it.assistantId == store }
            val memory = memoryRepo.getMemoriesOfAssistant(store).single()
            assertEquals("面试复盘", memory.content)
            assertEquals(memory.id, task.memoryFollowUp()?.memoryId)
            assertEquals(id.toString(), task.conversationId)
            val history = memoryRepo.listHistory(store, memory.id)
            assertEquals(user.id, history.single().chatSource?.messageId)
            val duplicate = checkNotNull(thread.followUpDraft(assistant, user)).copy(topic = memory.content)
            assertTrue(runCatching { koin.get<ChatFollowUpScheduler>().confirm(duplicate) }.isFailure)
            assertEquals(task, tasks.byId(task.id))
            withTimeout(10_000) { inbox.pending.first { rows -> rows.none { it.replyId == reply.id } } }
            Unit
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { models.clear() }
            tasks.allTasks().filter { it.assistantId == store }.forEach { tasks.delete(it.id) }
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }
}
