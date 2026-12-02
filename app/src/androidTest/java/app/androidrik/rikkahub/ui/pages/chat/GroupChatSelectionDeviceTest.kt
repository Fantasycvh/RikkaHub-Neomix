package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.ai.compression.groupInputLimit
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

/** Credentials-free loopback requests, guarded by the isolated application ID. */
@RunWith(AndroidJUnit4::class)
class GroupChatSelectionDeviceTest {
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

    private suspend fun pumpUntil(condition: suspend () -> Boolean) = withTimeout(45_000) {
        while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(10) }
    }

    private suspend fun idle(chat: ChatService, id: Uuid) = pumpUntil { chat.getGenerationJobStateFlow(id).first() == null }

    private fun activate(tag: String) {
        val node = compose.onNodeWithTag(tag).performScrollTo().assertIsEnabled()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        // IME inset animation may move a scrolled control between pointer down/up.
        // Activate its real accessibility action, then let the composition settle.
        node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    private fun screenshot(output: File, name: String) {
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        File(output, name).outputStream().use {
            requireNotNull(instrumentation.uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private class Fixture : AutoCloseable {
        private val server = ServerSocket(0, 12, InetAddress.getByName("127.0.0.1"))
        val port get() = server.localPort
        val requests = CopyOnWriteArrayList<JsonObject>()
        private val nextGate = AtomicReference<CountDownLatch?>(null)
        private val gates = CopyOnWriteArrayList<CountDownLatch>()
        @Volatile private var closed = false
        fun holdNext(): CountDownLatch = CountDownLatch(1).also { gates += it; nextGate.set(it) }
        init {
            thread(isDaemon = true, name = "group-g04-fixture") {
                while (!closed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "group-g04-response") {
                        socket.use { client -> runCatching {
                            client.soTimeout = 15_000
                            val input = client.getInputStream().buffered()
                            fun line(): String = buildString {
                                while (true) {
                                    val b = input.read(); check(b >= 0)
                                    if (b == 10) break
                                    if (b != 13) append(b.toChar())
                                }
                            }
                            var length = 0
                            while (true) {
                                val line = line(); if (line.isEmpty()) break
                                if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                            }
                            check(length > 0)
                            val body = ByteArray(length)
                            var offset = 0
                            while (offset < length) { val n = input.read(body, offset, length - offset); check(n > 0); offset += n }
                            val payload = JsonInstant.parseToJsonElement(body.decodeToString()).jsonObject
                            requests += payload
                            val gate = nextGate.getAndSet(null)
                            val writer = client.getOutputStream().bufferedWriter()
                            if (payload["model"]?.jsonPrimitive?.content == "g04-fail") {
                                writer.write("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                writer.flush(); return@runCatching
                            }
                            val content = "Public reply ${speaker(payload)}"
                            if (payload["stream"]?.jsonPrimitive?.booleanOrNull == true) {
                                writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                                val chunk = buildJsonObject { put("id", "g04-${Uuid.random()}"); put("model", "g04-fixture")
                                    putJsonArray("choices") { add(buildJsonObject { put("index", 0)
                                        putJsonObject("delta") { put("role", "assistant"); put("content", content) } }) } }
                                writer.write("data: $chunk\n\n"); writer.flush()
                                gate?.await(40, TimeUnit.SECONDS)
                                writer.write("data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                            } else {
                                gate?.await(40, TimeUnit.SECONDS)
                                val response = buildJsonObject { put("id", "g04-${Uuid.random()}"); put("model", "g04-fixture")
                                    putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("finish_reason", "stop")
                                        putJsonObject("message") { put("role", "assistant"); put("content", content) } }) } }.toString()
                                writer.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${response.toByteArray().size}\r\nConnection: close\r\n\r\n$response")
                            }
                            writer.flush()
                        } }
                    }
                }
            }
        }
        override fun close() { closed = true; gates.forEach { it.countDown() }; server.close() }
        companion object {
            fun speaker(payload: JsonObject): String {
                val system = payload.getValue("messages").jsonArray.filter {
                    it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer")
                }.toString()
                return listOf("A", "B", "C").single { "G04_PERSONA_$it" in system }
            }
        }
    }

    @Test fun generationParametersAndCustomRecipientsRemainScopedAndFrozen() = runBlocking {
        val context = ready()
        val store = GlobalContext.get().get<SettingsStore>()
        val repo = GlobalContext.get().get<ConversationRepository>()
        val chat = GlobalContext.get().get<ChatService>()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "group-g02-g04").apply { mkdirs() }
        val fixture = Fixture()
        val model = Model(modelId = "g04-fixture", contextLength = 16000, tools = setOf(BuiltInTools.Search))
        val failing = model.copy(id = Uuid.random(), modelId = "g04-fail")
        val provider = ProviderSetting.OpenAI(name = "G04 device fixture", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model, failing))
        val assistants = listOf("A", "B", "C").mapIndexed { index, who -> Assistant(name = "G04$who", chatModelId = model.id,
            systemPrompt = "G04_PERSONA_$who. Reply as yourself.", temperature = 0.6f, topP = 0.9f, maxTokens = 512,
            streamOutput = index != 1, enableMemory = true) }
        val (a, b, c) = assistants
        var activity: ActivityScenario<RouteActivity>? = null
        var groupId: Uuid? = null
        fun current() = chat.getConversationFlow(requireNotNull(groupId)).value
        suspend fun select(order: List<Uuid>) {
            chat.updateGroupReplySelection(requireNotNull(groupId), current().groupChat!!.copy(replyMode = GroupReplyMode.CUSTOM, replyOrder = order))
        }
        suspend fun send(text: String) {
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(groupId), listOf(UIMessagePart.Text(text))) }
            idle(chat, requireNotNull(groupId))
            assertTrue(chat.errors.value.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == groupId })
        }
        fun assertWire(payload: JsonObject, temperature: Float?, topP: Float?, cap: Int?) {
            assertEquals(temperature, payload["temperature"]?.jsonPrimitive?.floatOrNull)
            assertEquals(topP, payload["top_p"]?.jsonPrimitive?.floatOrNull)
            assertEquals(cap, (payload["max_tokens"] ?: payload["max_completion_tokens"])?.jsonPrimitive?.intOrNull)
            if (temperature == null) assertFalse(payload.containsKey("temperature"))
            if (topP == null) assertFalse(payload.containsKey("top_p"))
            if (cap == null) assertFalse(payload.containsKey("max_tokens") || payload.containsKey("max_completion_tokens"))
        }
        try {
            store.update { it.copy(providers = listOf(provider), assistants = assistants, assistantId = b.id,
                chatModelId = model.id, fastModelId = model.id, fallbackChatModelId = null,
                autoCompressEnabled = false, enableAutoTitle = false, enableSuggestion = false, retrySetting = RetrySetting(enabled = false)) }
            groupId = withContext(Dispatchers.Main) { chat.createGroupConversation("G02参数与G04点名", assistants.map { it.id }) }
            val id = requireNotNull(groupId)
            val other = withContext(Dispatchers.Main) { chat.createGroupConversation("G02隔离对照", assistants.map { it.id }) }
            val original = current().groupChat!!
            activity = launch(context, id)
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_parameters_open").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_parameters_open").performScrollTo().performClick()
            compose.onNodeWithTag("group_temperature_value").performScrollTo().assertIsNotEnabled()
            activate("group_temperature_value_mode")
            compose.onNodeWithTag("group_temperature_value_mode").assertIsSelected()
            compose.onNodeWithTag("group_temperature_value").performScrollTo().performTextReplacement("0.35")
            activate("group_top_p_default_mode")
            compose.onNodeWithTag("group_top_p_default_mode").assertIsSelected()
            activate("group_max_tokens_value_mode")
            compose.onNodeWithTag("group_max_tokens_value_mode").assertIsSelected()
            compose.onNodeWithTag("group_max_tokens_value").performScrollTo().performTextReplacement("0")
            compose.onNodeWithTag("group_parameters_save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("group_max_tokens_value").performScrollTo().performTextReplacement("1024")
            screenshot(output, "generation-parameters.png")
            compose.onNodeWithTag("group_parameters_save").performScrollTo().performClick()
            val scoped = GroupMemberOverrides(temperature = GroupFloatOverride(0.35f), topP = GroupFloatOverride(), maxTokens = GroupTokenLimitOverride(1024))
            pumpUntil { current().groupChat!!.members.first().overrides == scoped }
            assertEquals(a, store.settingsFlow.value.assistants.first())
            assertEquals(GroupMemberOverrides(), repo.getConversationById(other)!!.groupChat!!.members.first().overrides)
            assertEquals(14976, current().resolveGroupMember(store.settingsFlow.value).groupInputLimit(store.settingsFlow.value))
            assertNotNull(chat.inspectPromptAssembly(id, PromptInspectionLabels("system", "checkpoint", "injection", "history"), caller = "g02-g04"))
            send("G02 scoped parameters")
            assertWire(fixture.requests.last(), 0.35f, null, 1024)
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(temperature = GroupFloatOverride(), maxTokens = GroupTokenLimitOverride()) }
            send("G02 provider defaults")
            assertWire(fixture.requests.last(), null, null, null)
            chat.updateGroupMemberOverrides(id, a.id) { scoped }

            // Build C -> A in the real UI, keeping B in the roster and A selected for parameter editing.
            compose.onNodeWithTag("group_reply_custom").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_add_${c.id}").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_up_${c.id}").performScrollTo().performClick()
            screenshot(output, "custom-order.png")
            compose.onNodeWithTag("group_order_save").performScrollTo().performClick()
            pumpUntil { current().groupChat!!.replyMode == GroupReplyMode.CUSTOM }
            assertEquals(listOf(c.id, a.id), current().groupChat!!.replyPlan())
            assertEquals(original.members.map { it.assistantId }, current().groupChat!!.members.map { it.assistantId })
            val start = fixture.requests.size
            send("G04 C then A only")
            assertEquals(listOf("C", "A"), fixture.requests.drop(start).map(Fixture::speaker))

            val queueStart = fixture.requests.size
            val held = fixture.holdNext()
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("G04 hold active C-A round"))) }
            pumpUntil { fixture.requests.size > queueStart && current().currentMessages.lastOrNull()?.toText()?.contains("Public reply C") == true }
            select(listOf(b.id, a.id))
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("G04 queued B-A round"))) }
            val queued = chat.getMessageQueueFlow(id).value.messages.single()
            assertEquals(listOf(b.id, a.id), queued.groupSpeakers)
            assertEquals(listOf(512, 1024), queued.groupParameters.map { it.maxTokens })
            // Real selection edits during generation cannot change either existing round.
            compose.onNodeWithTag("group_reply_custom").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_remove_${b.id}").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_remove_${a.id}").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("group_order_add_${c.id}").performScrollTo().performClick()
            compose.onNodeWithTag("group_order_save").performScrollTo().performClick()
            pumpUntil { current().groupChat!!.replyPlan() == listOf(c.id) }
            chat.updateGroupMemberOverrides(id, b.id) { it.copy(temperature = GroupFloatOverride(1.5f), maxTokens = GroupTokenLimitOverride(3072)) }
            store.update { it.copy(assistants = assistants.map { member -> member.copy(temperature = 0.1f, maxTokens = 4096) }) }
            held.countDown()
            pumpUntil { fixture.requests.size >= queueStart + 4 }
            idle(chat, id)
            assertEquals(listOf("C", "A", "B", "A"), fixture.requests.drop(queueStart).map(Fixture::speaker))
            assertWire(fixture.requests[queueStart + 2], 0.6f, 0.9f, 512)
            assertWire(fixture.requests[queueStart + 3], 0.35f, null, 1024)
            val onlyC = fixture.requests.size
            send("G04 next round uses C only")
            assertEquals(listOf("C"), fixture.requests.drop(onlyC).map(Fixture::speaker))

            chat.updateGroupReplySelection(id, original.copy(selectedSpeakerId = c.id))
            assertEquals(3072, current().groupChat!!.members[1].overrides.maxTokens!!.value)
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(temperature = GroupFloatOverride(0.2f), topP = GroupFloatOverride(1f), maxTokens = GroupTokenLimitOverride(768)) }
            withContext(Dispatchers.Main) { chat.requestGroupReply(id, a.id) }
            idle(chat, id)
            val oldA = current().currentMessages.last()
            assertEquals(a.id, oldA.groupSpeakerId)
            withContext(Dispatchers.Main) { chat.regenerateAtMessage(id, oldA, ChatService.RegenerateScope.THIS_ONLY) }
            idle(chat, id)
            assertEquals(a.id, current().currentMessages.last().groupSpeakerId)
            assertWire(fixture.requests.last(), 0.2f, 1f, 768)
            withContext(Dispatchers.Main) { chat.continueMessage(id) }
            idle(chat, id)
            assertWire(fixture.requests.last(), 0.2f, 1f, 768)
            store.update { it.copy(fallbackChatModelId = model.id) }
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = GroupModelOverride(failing.id)) }
            val fallbackStart = fixture.requests.size
            withContext(Dispatchers.Main) { chat.requestGroupReply(id, a.id) }
            idle(chat, id)
            assertEquals(2, fixture.requests.size - fallbackStart)
            fixture.requests.drop(fallbackStart).forEach { assertWire(it, 0.2f, 1f, 768) }
            assertEquals(a.id, current().currentMessages.last().groupSpeakerId)

            store.update { it.copy(fallbackChatModelId = null) }
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = null) }
            select(listOf(a.id, c.id))
            val stopStart = fixture.requests.size
            val stoppedGate = fixture.holdNext()
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("G04 stop first speaker"))) }
            pumpUntil { fixture.requests.size == stopStart + 1 && current().currentMessages.lastOrNull()?.toText()?.contains("Public reply A") == true }
            withContext(Dispatchers.Main) { chat.stopGeneration(id) }
            stoppedGate.countDown()
            idle(chat, id)
            assertEquals(listOf("A"), fixture.requests.drop(stopStart).map(Fixture::speaker))
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = GroupModelOverride(failing.id)) }
            val failureStart = fixture.requests.size
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("G04 failure stops round"))) }
            idle(chat, id)
            assertEquals(listOf("A"), fixture.requests.drop(failureStart).map(Fixture::speaker))
            assertTrue(chat.errors.value.any { it.conversationId == id })
            chat.errors.value.filter { it.conversationId == id }.forEach { chat.dismissError(it.id) }
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = null) }
            // Flush failure-path request metadata before taking the exact cold-restart snapshot.
            // The final stop persists memoryContext=off even when the failed reply emitted no text.
            withContext(Dispatchers.Main) { chat.stopGeneration(id) }
            select(listOf(c.id, a.id))
            val stored = requireNotNull(repo.getConversationById(id))
            val imported = ConversationSerializer.parse(ConversationSerializer.toJson(stored)).remapForImport(b.id)
            repo.insertConversation(imported)
            assertEquals(stored.groupChat, repo.getConversationById(imported.id)!!.groupChat)
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(stored))
            File(output, "fixture-settings.json").writeText(buildJsonObject {
                put("providers", JsonInstant.encodeToJsonElement<List<ProviderSetting>>(listOf(provider)))
                put("assistants", JsonInstant.encodeToJsonElement(assistants))
            }.toString())
            fixture.requests.forEach { payload -> assertTrue(payload["tools"]?.jsonArray.isNullOrEmpty()) }
            activity.recreate()
            screenshot(output, "group-after-recreate.png")
            assertEquals(listOf(c.id, a.id), current().groupChat!!.replyPlan())
            File(output, "passed").writeText("PASS: G02 UI/omission/validation/budget/isolation/queue/retry/continue/fallback; G04 subset/order/queue/stop/failure/archive/recreate")
        } catch (failure: Throwable) {
            runCatching { screenshot(output, "failure.png") }
            throw failure
        } finally {
            fixture.close()
            groupId?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            activity?.close()
            store.update { before }
            File(output, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
        }
    }

    @Test fun coldRestartPreservesParametersAndRecipientOrder() = runBlocking {
        val context = ready()
        val output = File(context.filesDir, "group-g02-g04")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val stored = requireNotNull(GlobalContext.get().get<ConversationRepository>().getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.messageNodes, stored.messageNodes)
        val fixture = JsonInstant.parseToJsonElement(File(output, "fixture-settings.json").readText()).jsonObject
        val store = GlobalContext.get().get<SettingsStore>()
        val before = store.settingsFlow.value
        try {
            store.update { it.copy(providers = JsonInstant.decodeFromJsonElement(fixture.getValue("providers")),
                assistants = JsonInstant.decodeFromJsonElement(fixture.getValue("assistants"))) }
            launch(context, stored.id).use {
                compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_reply_order_summary").fetchSemanticsNodes().isNotEmpty() }
                screenshot(output, "cold-restart.png")
            }
            File(output, "restart-passed").writeText("PASS: cold process loaded exact scoped parameters, custom recipients and history")
        } finally { store.update { before } }
    }
}
