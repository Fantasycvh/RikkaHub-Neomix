package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class NaturalDeliveryDeviceTest {
    @Test fun authorizedChatGetsOneToolFreeTurnAndRevocationBlocksDelivery() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        val app = context.applicationContext as RikkaHubApp
        withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
        check(app.awaitBootReady(30_000))
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val chats = koin.get<ConversationRepository>()
        val tasks = koin.get<ScheduledTaskRepository>()
        val scheduler = koin.get<NaturalContactScheduler>()
        val runner = koin.get<ScheduledTaskRunner>()
        val memories = koin.get<MemoryRepository>()
        val model = Model(modelId = "fixture", abilities = emptyList())
        val owner = Assistant(name = "自然消息测试", enableMemory = true, chatModelId = model.id, streamOutput = false)
        val user = UIMessage.user("我在学水彩").toMessageNode()
        val reply = UIMessage.assistant("好呀").toMessageNode().copy(parentId = user.id)
        val chat = Conversation(assistantId = owner.id, title = "练习", updateAt = Instant.now().minusSeconds(7200),
            messageNodes = listOf(user, reply), activeLeafNodeId = reply.id)
        val note = memories.addMemory(owner.id.toString(), "UNRELATED_PRIVATE_NOTE")
        NaturalProvider().use { fixture ->
            try {
                val provider = ProviderSetting.OpenAI(name = "local", baseUrl = "http://127.0.0.1:${fixture.port}/v1",
                    apiKey = "local-only", models = listOf(model))
                store.update { it.copy(assistants = listOf(owner), providers = listOf(provider), chatModelId = model.id,
                    fastModelId = model.id, enableAutoTitle = false, enableSuggestion = false,
                    pureRequestEnabled = false,
                    fallbackChatModelId = null, followUpLimits = FollowUpLimits(cooldownMinutes = 0, dailyMax = 50)) }
                store.settingsFlow.first { it.chatModelId == model.id }
                chats.insertConversation(chat)
                suspend fun scheduleAndClaim(): ScheduledTaskEntity {
                    val previous = tasks.allTasks().singleOrNull { it.assistantId == owner.id.toString() }
                    scheduler.schedule(owner.id, chat.id, NaturalContact("春日风景", NaturalStyle.GREETING),
                        System.currentTimeMillis() + 3_600_000L, 0, 24, null, null, previous)
                    val task = tasks.allTasks().single { it.assistantId == owner.id.toString() }
                    assertTrue(tasks.claim(task))
                    return task
                }
                val first = scheduleAndClaim()
                assertEquals(TaskRunStatus.OK, withTimeout(90_000) { runner.runClaimed(first, "test") })
                val messages = koin.get<ChatService>().getConversationFlow(chat.id).value.currentMessages
                val trigger = messages.single { it.isSynthetic }
                assertEquals(MessageRole.SYSTEM, trigger.role)
                val annotation = trigger.annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>().single()
                assertTrue(annotation.naturalContact)
                assertEquals("今天也愿你心情轻松。", messages.last().toText())
                val request = fixture.requests.single()
                assertTrue("模型请求缺少授权主题", request.contains("春日风景"))
                assertTrue("原私聊未构成连续消息路径", messages.any { it.toText() == "我在学水彩" })
                assertTrue("模型请求缺少私聊上下文", request.contains("我在学水彩"))
                assertFalse(request.contains("UNRELATED_PRIVATE_NOTE"))
                assertFalse(JSONObject(request).has("tools"))
                val next = scheduleAndClaim()
                store.update { it.copy(assistants = listOf(owner.copy(useGlobalMemory = true))) }
                store.settingsFlow.first { it.assistants.single().useGlobalMemory }
                assertEquals(TaskRunStatus.FOLLOW_UP_SKIPPED, runner.runClaimed(next, "test-revoked"))
                assertEquals(1, fixture.requests.size)
            } finally {
                store.update { before }
                tasks.allTasks().filter { it.assistantId == owner.id.toString() }.forEach { tasks.delete(it.id) }
                chats.deleteConversation(chat)
                memories.deleteMemory(note.id)
            }
        }
    }
}

private class NaturalProvider : AutoCloseable {
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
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
                while (read < length) {
                    val count = input.read(bytes, read, length - read)
                    if (count < 0) break
                    read += count
                }
                requests.add(bytes.toString(Charsets.UTF_8))
                val message = JSONObject().put("role", "assistant").put("content", "今天也愿你心情轻松。")
                val reason = "stop"
                val response = JSONObject().put("id", "fixture-${requests.size}").put("object", "chat.completion")
                    .put("created", 1).put("model", "fixture").put("choices", JSONArray().put(JSONObject()
                        .put("index", 0).put("message", message).put("finish_reason", reason)))
                    .put("usage", JSONObject().put("prompt_tokens", 100).put("completion_tokens", 10)
                        .put("total_tokens", 110))
                    .toString().toByteArray(Charsets.UTF_8)
                val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
                    "Content-Length: ${response.size}\r\nConnection: close\r\n\r\n"
                it.getOutputStream().apply {
                    write(headers.toByteArray())
                    write(response); flush()
                }
            }
        }
    }.apply { name = "natural-contact-fixture"; isDaemon = true; start() }
    override fun close() { server.close(); thread.join(2_000) }
}
