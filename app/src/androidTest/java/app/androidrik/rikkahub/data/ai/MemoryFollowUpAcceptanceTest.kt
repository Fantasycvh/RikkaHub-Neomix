package app.androidrik.rikkahub.data.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.di.appModule
import app.androidrik.rikkahub.di.dataSourceModule
import app.androidrik.rikkahub.di.repositoryModule
import app.androidrik.rikkahub.di.viewModelModule
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantDetailVM
import app.androidrik.rikkahub.ui.pages.assistant.detail.MemoryGarden
import com.dokar.sonner.rememberToasterState
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ScheduledTaskRunner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import android.os.ParcelFileDescriptor
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.core.parameter.parametersOf
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections

/** Deterministic loopback provider; no credentials, external services, or production application data. */
@RunWith(AndroidJUnit4::class)
class MemoryFollowUpAcceptanceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val activityRule = ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java))
    @get:Rule val compose = AndroidComposeTestRule(
        RuleChain.outerRule(object : ExternalResource() {
            override fun before() {
                val command = "am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
                ParcelFileDescriptor.AutoCloseInputStream(
                    InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
                ).use { it.readBytes() }
            }
        }).around(activityRule),
    ) {
        var host: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { host = it }
        requireNotNull(host)
    }

    @Test fun asksThenCompletesOnReplyAndSkipsResolvedOrWrongLibrary() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        check(app.javaClass == Application::class.java && app.packageName in setOf(
            "app.androidrik.rikkahub.backupverification.debug", "app.androidrik.rikkahub.nativeverification.debug"))
        val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        database.openHelper.writableDatabase.apply {
            execSQL("CREATE TABLE IF NOT EXISTS message_fts (text TEXT, node_id TEXT, message_id TEXT, conversation_id TEXT)")
            execSQL("CREATE TABLE IF NOT EXISTS message_fts_rowid (fts_rowid INTEGER PRIMARY KEY, conversation_id TEXT)")
        }
        app.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID, CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
            KEEP_ALIVE_NOTIFICATION_CHANNEL_ID, SCHEDULED_RUN_NOTIFICATION_CHANNEL_ID).map {
                NotificationChannel(it, it, NotificationManager.IMPORTANCE_LOW)
            })
        val output = File(app.filesDir, "memory-follow-up-acceptance").apply { mkdirs() }
        val fixture = FollowUpProvider()
        val viewModels = ViewModelStore()
        val koin = startKoin {
            androidContext(app)
            modules(appModule, dataSourceModule, repositoryModule, viewModelModule, module {
                single<AppDatabase> { database }
                single { SettingsStore(app, get(), File(output, "settings-${System.nanoTime()}.preferences_pb")) }
            })
        }.koin
        try {
            val store = koin.get<SettingsStore>()
            store.awaitLoaded()
            val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL))
            val assistant = Assistant(name = "跟进验收", chatModelId = model.id, enableMemory = true,
                memoryModifyApproval = false, memoryCreateApproval = false, streamOutput = false)
            val provider = ProviderSetting.OpenAI(name = "local fixture", baseUrl = "http://127.0.0.1:${fixture.port}/v1",
                apiKey = "local-only", models = listOf(model))
            store.update { it.copy(assistants = listOf(assistant), providers = listOf(provider), chatModelId = model.id,
                fastModelId = model.id, enableAutoTitle = false, enableSuggestion = false,
                enableBackgroundSubagent = true, scheduledHeadlessEnabled = true) }
            store.settingsFlow.first { it.chatModelId == model.id }
            val memoryRepo = koin.get<MemoryRepository>()
            val taskRepo = koin.get<ScheduledTaskRepository>()
            val chat = koin.get<ChatService>()
            val runner = koin.get<ScheduledTaskRunner>()
            val memory = memoryRepo.addMemory(assistant.id.toString(), "提交方案", kind = MemoryKind.TASK)
            fixture.memoryId = memory.id
            val conversation = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(assistant.id, "跟进验收")) }
            val task = taskRepo.create(conversation.toString(), "跟进方案", "not the executed prompt", ScheduleType.ONCE,
                SchedulePayload(runAt = System.currentTimeMillis() + 60_000, memoryFollowUp = MemoryFollowUp(
                    assistant.id.toString(), assistant.id.toString(), memory.id, System.currentTimeMillis() + 3600_000, 0, 24)), idleOnly = true)
            database.scheduledTaskDao().claimOnce(task.id, task.nextRunAt, System.currentTimeMillis())
            assertEquals(TaskRunStatus.OK, withTimeout(90_000) { runner.runClaimed(task, "test") })
            val messages = chat.getConversationFlow(conversation).value.currentMessages
            val trigger = messages.single { it.annotations.any { a -> a is UIMessageAnnotation.ScheduledTrigger } }
            assertEquals(MessageRole.SYSTEM, trigger.role)
            assertEquals("方案提交了吗？", messages.last { it.role == MessageRole.ASSISTANT }.toText())
            assertEquals(MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), memory.id)!!.taskStatus)
            withTimeout(15_000) { chat.getGenerationJobStateFlow(conversation).first { it == null } }
            withContext(Dispatchers.Main) { chat.sendMessage(conversation, listOf(UIMessagePart.Text("我已经提交了"))) }
            withTimeout(30_000) {
                memoryRepo.getMemoriesOfAssistantFlow(assistant.id.toString()).first { rows -> rows.any { it.id == memory.id && it.taskStatus == MemoryTaskStatus.DONE } }
                chat.getGenerationJobStateFlow(conversation).first { it == null }
            }
            assertTrue(memoryRepo.timeline(assistant.id.toString()).first().any {
                it.event.operation == "TASK_STATUS" && it.snapshot.taskStatus == "open"
            })
            val requestsAfterReply = fixture.requests.size
            assertEquals(TaskRunStatus.FOLLOW_UP_SKIPPED, runner.runClaimed(task, "test-resolved"))
            assertEquals(requestsAfterReply, fixture.requests.size)
            val other = memoryRepo.addMemory(assistant.id.toString(), "另一个事项", kind = MemoryKind.TASK)
            val wrongStoreTask = taskRepo.create(conversation.toString(), "切库隔离", "placeholder", ScheduleType.ONCE,
                SchedulePayload(runAt = System.currentTimeMillis() + 60_000, memoryFollowUp = MemoryFollowUp(
                    assistant.id.toString(), assistant.id.toString(), other.id, System.currentTimeMillis() + 3600_000, 0, 24)))
            taskRepo.claim(wrongStoreTask)
            store.update { it.copy(assistants = listOf(assistant.copy(useGlobalMemory = true))) }
            assertEquals(TaskRunStatus.FOLLOW_UP_SKIPPED, runner.runClaimed(wrongStoreTask, "test-library-changed"))
            assertEquals(requestsAfterReply, fixture.requests.size)
            assertTrue(memoryRepo.timeline("another-library").first().isEmpty())
            store.update { it.copy(assistants = listOf(assistant)) }
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            viewModels.put("memory", vm)
            val darkMode = mutableStateOf(false)
            compose.setContent {
                val settings by store.settingsFlow.collectAsStateWithLifecycle()
                val memories by vm.memories.collectAsStateWithLifecycle()
                val navigator = remember { Navigator(mutableStateListOf()) }
                CompositionLocalProvider(LocalSettings provides settings, LocalToaster provides rememberToasterState(),
                    LocalNavController provides navigator) {
                    MaterialTheme(colorScheme = if (darkMode.value) darkColorScheme() else lightColorScheme()) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize()) { MemoryGarden(assistant, memories, vm) }
                    }
                }
            }
            compose.onNodeWithText("一点点记住你").assertIsDisplayed()
            compose.waitForIdle()
            fun screenshot(name: String) { File(output, name).outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            } }
            screenshot("cards.png")
            compose.onNodeWithText("＋ 记下一件事").performClick()
            compose.onNode(hasSetTextAction() and hasText("具体内容")).performTextInput("验收输入完整保留")
            compose.onNodeWithText("保存", useUnmergedTree = true).performScrollTo().performClick()
            withTimeout(10_000) { memoryRepo.getMemoriesOfAssistantFlow(assistant.id.toString()).first { rows ->
                rows.any { it.content == "验收输入完整保留" && it.kind == MemoryKind.TASK }
            } }
            compose.onNodeWithText("变化时间线").performClick()
            compose.onNodeWithText("最近 300 条变化", substring = true).assertIsDisplayed()
            screenshot("timeline.png")
            repeat(30) { index ->
                val kind = MemoryKind.entries[index % 3]
                val added = memoryRepo.addMemory(assistant.id.toString(), "星图验收内容 ${index + 1}",
                    description = when (kind) {
                        MemoryKind.PROFILE -> "关于你 ${index + 1}"
                        MemoryKind.TOPIC -> "主题 ${index + 1}"
                        MemoryKind.TASK -> "待办 ${index + 1}"
                    }, kind = kind)
                if (index == 0) memoryRepo.setAnchor(added.id, true, expectedRevision = added.revision)
            }
            compose.waitUntil(10_000) { vm.memories.value.size == 33 }
            compose.onNodeWithText("记忆星图").performClick()
            compose.onNodeWithTag("memory-star-canvas").assertIsDisplayed()
            compose.onNodeWithText("全景").performClick()
            compose.waitForIdle()
            screenshot("stars.png")
            compose.runOnIdle { darkMode.value = true }
            screenshot("stars-dark.png")
            compose.onNodeWithContentDescription("放大星图").performClick()
            val zoomed = compose.onNodeWithTag("memory-star-canvas").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
            compose.onNodeWithTag("memory-star-pick-${memory.id}").performClick()
            compose.onNodeWithText("查看详情").assertIsDisplayed()
            compose.onNodeWithText("记忆卡片").performClick()
            compose.onNodeWithText("记忆星图").performClick()
            assertEquals(zoomed, compose.onNodeWithTag("memory-star-canvas").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
            compose.onNodeWithText("查看详情").performClick()
            compose.onNodeWithText("记忆详情").assertIsDisplayed()
            compose.onNodeWithText("取消", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithTag("memory-star-canvas").performTouchInput {
                swipe(center, center + Offset(70f, 45f), durationMillis = 400)
            }
            compose.onNodeWithText("全景").performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("没有这个记忆")
            compose.onNodeWithText("没有匹配的记忆。").assertIsDisplayed()
            compose.onNode(hasSetTextAction()).performTextClearance()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.waitForIdle()
            compose.onNodeWithText("全景").performClick()
            screenshot("stars-dark.png")
            File(output, "requests.json").writeText(JSONArray(fixture.requests).toString(2))
            File(output, "passed").writeText("ask -> explicit reply -> complete; resolved and wrong library skip; timeline isolated; cards and timeline render; local editor preserves input; star map renders, zoom survives view switches, node opens editor, pan and search work")
        } finally {
            File(output, "requests.json").writeText(JSONArray(fixture.requests).toString(2))
            fixture.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            koin.get<AppScope>().coroutineContext[Job]!!.cancelAndJoin()
            database.close()
            stopKoin()
        }
    }
}

private class FollowUpProvider : AutoCloseable {
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile var memoryId: String = ""
    private val thread = Thread {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: Exception) { break }
            socket.use {
                val input = it.getInputStream()
                val header = StringBuilder()
                while (!header.endsWith("\r\n\r\n")) {
                    val byte = input.read()
                    if (byte < 0) break
                    header.append(byte.toChar())
                }
                val length = header.lines().firstOrNull { line -> line.startsWith("Content-Length:", true) }
                    ?.substringAfter(':')?.trim()?.toInt() ?: 0
                val bytes = ByteArray(length)
                var read = 0
                while (read < length) { val count = input.read(bytes, read, length - read); if (count < 0) break; read += count }
                val raw = bytes.toString(Charsets.UTF_8)
                requests.add(raw)
                val messages = JSONObject(raw).getJSONArray("messages")
                val history = (0 until messages.length()).map { index -> messages.getJSONObject(index) }
                // The app may append a synthetic USER memory block after the real user message.
                val hasCompletionReply = history.any { row -> row.optString("role") == "user" && row.optString("content").contains("已经提交") }
                val completed = history.any { row -> row.optString("role") == "tool" && row.optString("tool_call_id") == "complete-memory" }
                val message = JSONObject().put("role", "assistant")
                val reason: String
                if (!completed && hasCompletionReply) {
                    val arguments = JSONObject().put("action", "complete").put("id", memoryId).put("expected_revision", 1)
                    message.put("content", JSONObject.NULL).put("tool_calls", JSONArray().put(JSONObject()
                        .put("id", "complete-memory").put("type", "function").put("function", JSONObject()
                            .put("name", "memory_tool").put("arguments", arguments.toString()))))
                    reason = "tool_calls"
                } else {
                    message.put("content", if (completed) "已记下，方案已完成。" else "方案提交了吗？")
                    reason = "stop"
                }
                val response = JSONObject().put("id", "fixture-${requests.size}").put("object", "chat.completion")
                    .put("created", 1).put("model", "fixture").put("choices", JSONArray().put(JSONObject()
                        .put("index", 0).put("message", message).put("finish_reason", reason)))
                    .put("usage", JSONObject().put("prompt_tokens", 100).put("completion_tokens", 10).put("total_tokens", 110))
                    .toString().toByteArray(Charsets.UTF_8)
                it.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(response); flush()
                }
            }
        }
    }.apply { name = "memory-follow-up-fixture"; isDaemon = true; start() }
    override fun close() { server.close(); thread.join(2_000) }
}
