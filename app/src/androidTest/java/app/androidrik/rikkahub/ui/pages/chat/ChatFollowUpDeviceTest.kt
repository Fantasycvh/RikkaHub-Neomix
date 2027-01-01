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

@RunWith(AndroidJUnit4::class)
class ChatFollowUpDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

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
            val generating = mutableStateOf(true)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                MaterialTheme {
                    CompositionLocalProvider(
                        LocalToaster provides rememberToasterState(),
                        LocalFollowUpSuggestion provides followUpSuggestionHost(thread, assistant, generating.value, false),
                    ) { FollowUpSuggestionCard(reply.id) }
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
            compose.onNodeWithText("调整").performClick()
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
        } finally {
            activity?.close()
            tasks.allTasks().filter { it.assistantId == store }.forEach { tasks.delete(it.id) }
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }
}
