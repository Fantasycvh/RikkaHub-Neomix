package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.search.SearchServiceOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupMemoryToolsDeviceTest {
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
    private fun activate(tag: String) {
        val node = compose.onNodeWithTag(tag).performScrollTo().assertIsEnabled()
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
    }
    private suspend fun pump(condition: suspend () -> Boolean) = withTimeout(50_000) {
        while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(10) }
    }
    private suspend fun idle(chat: ChatService, id: Uuid) = pump { chat.getGenerationJobStateFlow(id).first() == null }
    private fun screenshot(output: File, name: String) {
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        File(output, name).outputStream().use { requireNotNull(instrumentation.uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private class Fixture : AutoCloseable {
        private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val port get() = socket.localPort
        @Volatile var stage = "time"
        @Volatile var crossReadId: String = ""
        val requests = CopyOnWriteArrayList<JsonObject>()
        val searches = CopyOnWriteArrayList<String>()
        val failures = CopyOnWriteArrayList<String>()
        val searchGate = CountDownLatch(1)
        private val counts = ConcurrentHashMap<String, Int>()
        @Volatile private var closed = false
        fun payloads(stage: String) = requests.filter { it.getValue("stage").jsonPrimitive.content == stage }.map { it.getValue("payload").jsonObject }
        init {
            thread(isDaemon = true, name = "g05-g06-loopback") {
                while (!closed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "g05-g06-response") {
                        client.use { connection -> runCatching {
                            val input = connection.getInputStream().buffered()
                            fun line(): String = buildString {
                                while (true) { val byte = input.read(); check(byte >= 0)
                                    if (byte == 10) break
                                    if (byte != 13) append(byte.toChar()) }
                            }
                            val requestLine = line()
                            var length = 0
                            while (true) { val header = line(); if (header.isEmpty()) break
                                if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt() }
                            val active = stage
                            var stream = false
                            val body = if (requestLine.startsWith("GET ")) {
                                searches += active
                                if (active == "search-hold") searchGate.await(40, TimeUnit.SECONDS)
                                """{"results":[{"title":"G06 local result","url":"https://example.invalid/group-evidence","content":"G06_PUBLIC_SEARCH_RESULT"}]}"""
                            } else {
                                val bytes = ByteArray(length); var offset = 0
                                while (offset < length) { val n = input.read(bytes, offset, length - offset); check(n > 0); offset += n }
                                val payload = JsonInstant.parseToJsonElement(bytes.decodeToString()).jsonObject
                                stream = payload["stream"]?.jsonPrimitive?.booleanOrNull == true
                                requests += buildJsonObject { put("stage", active); put("payload", payload) }
                                check(!payload.toString().contains("G05_PRIVATE")) { "Private memory reached a group request" }
                                val speaker = speaker(payload)
                                val count = counts.merge("$active:$speaker", 1) { left, right -> left + right }!!
                                val tool = if (active == "member-denied" && speaker == "B" && count == 1) "search_web"
                                else if (speaker == "A" && count == 1) when (active) {
                                    "time" -> "get_time_info"
                                    "remember", "source-changed", "batch", "denied", "revoke", "stop-pending" -> "group_memory"
                                    "search", "search-hold" -> "search_web"
                                    "cross-read" -> "group_memory"
                                    else -> null
                                } else null
                                val args = when {
                                    active == "cross-read" -> buildJsonObject { put("action", "read"); put("id", crossReadId); put("store_id", "global") }
                                    tool == "group_memory" -> {
                                        val index = payload.getValue("messages").jsonArray.map { text(it.jsonObject["content"]) }
                                            .last { it.startsWith("Public source IDs for group_memory") }.substringAfter('\n')
                                        val sources = JsonInstant.parseToJsonElement(index).jsonArray
                                        val user = sources.last { it.jsonObject.getValue("speaker_name").jsonPrimitive.content == "用户" }.jsonObject
                                        buildJsonObject { put("action", "create"); put("content", "G05_EXTRACTED：用户表示本群周五讨论红色方案")
                                            putJsonArray("source_message_ids") { add(user.getValue("message_id")) } }
                                    }
                                    tool == "search_web" -> buildJsonObject { put("query", "G06 controlled search") }
                                    else -> buildJsonObject { }
                                }
                                val message = buildJsonObject {
                                    put("role", "assistant")
                                    if (tool == null) put("content", "G06_FINAL_$speaker") else {
                                        put("content", JsonNull)
                                        putJsonArray("tool_calls") { repeat(if (active == "batch") 2 else 1) { index -> add(buildJsonObject {
                                            put("id", "g06-${Uuid.random()}"); put("type", "function")
                                            val arguments = if (active != "batch") args else JsonObject(args + ("content" to JsonPrimitive(
                                                if (index == 0) "G05_BATCH_ONE：讨论日期周五" else "G05_BATCH_TWO：讨论方案红色")))
                                            putJsonObject("function") { put("name", tool); put("arguments", arguments.toString()) }
                                        }) } }
                                    }
                                }
                                buildJsonObject { put("id", "g06-${Uuid.random()}"); put("model", "group-tools-fixture")
                                    putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("message", message)
                                        put("finish_reason", if (tool == null) "stop" else "tool_calls") }) }
                                    putJsonObject("usage") { put("prompt_tokens", 20); put("completion_tokens", 8); put("total_tokens", 28) }
                                }.toString()
                            }
                            val bytes = (if (stream) sse(body) else body).encodeToByteArray()
                            connection.getOutputStream().use { output ->
                                output.write("HTTP/1.1 200 OK\r\nContent-Type: ${if (stream) "text/event-stream" else "application/json"}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                                output.write(bytes); output.flush()
                            }
                        }.onFailure { if (!closed && it !is java.net.SocketException) failures += it.toString() } }
                    }
                }
            }
        }
        override fun close() { closed = true; searchGate.countDown(); socket.close() }
        companion object {
            fun sse(body: String): String {
                val response = JsonInstant.parseToJsonElement(body).jsonObject
                val choice = response.getValue("choices").jsonArray.single().jsonObject
                val message = choice.getValue("message").jsonObject
                val deltas = mutableListOf<JsonObject>()
                val calls = message["tool_calls"]?.jsonArray.orEmpty()
                if (calls.isEmpty()) deltas += buildJsonObject { put("role", "assistant"); put("content", message.getValue("content")) }
                else calls.forEachIndexed { callIndex, element ->
                    val call = element.jsonObject
                    val function = call.getValue("function").jsonObject
                    val args = function.getValue("arguments").jsonPrimitive.content
                    listOf("", args.take(args.length / 2), args.drop(args.length / 2)).forEachIndexed { index, part ->
                        deltas += buildJsonObject { putJsonArray("tool_calls") { add(buildJsonObject {
                            put("index", callIndex)
                            if (index == 0) { put("id", call.getValue("id")); put("type", "function") }
                            putJsonObject("function") { if (index == 0) put("name", function.getValue("name")); put("arguments", part) }
                        }) } }
                    }
                }
                fun chunk(delta: JsonObject, finished: Boolean) = buildJsonObject {
                    put("id", response.getValue("id")); put("model", response.getValue("model"))
                    putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("delta", delta)
                        if (finished) put("finish_reason", choice.getValue("finish_reason")) }) }
                    if (finished) put("usage", response.getValue("usage"))
                }
                return deltas.joinToString("") { "data: ${chunk(it, false)}\n\n" } +
                    "data: ${chunk(buildJsonObject { }, true)}\n\ndata: [DONE]\n\n"
            }
            fun text(content: JsonElement?): String = when (content) {
                is JsonPrimitive -> content.contentOrNull.orEmpty()
                is JsonArray -> content.joinToString("\n") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
                else -> ""
            }
            fun speaker(payload: JsonObject): String {
                val system = payload.getValue("messages").jsonArray.filter { it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer") }.toString()
                return listOf("A", "B").single { "G05_PERSONA_$it" in system }
            }
        }
    }

    @Test fun verifyPublicMemoryScopedToolsApprovalRevocationAndCancellation() = runBlocking {
        val context = ready()
        val store = GlobalContext.get().get<SettingsStore>()
        val repo = GlobalContext.get().get<ConversationRepository>()
        val memory = GlobalContext.get().get<MemoryRepository>()
        val chat = GlobalContext.get().get<ChatService>()
        val before = store.settingsFlow.value
        val fixture = Fixture()
        val output = File(context.filesDir, "group-g05-g06").apply { mkdirs() }
        val model = Model(modelId = "group-tools-fixture", displayName = "Group Tools Fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 32000)
        val provider: ProviderSetting = ProviderSetting.OpenAI(name = "G05/G06 loopback", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model))
        val a = Assistant(name = "G05甲", chatModelId = model.id, systemPrompt = "G05_PERSONA_A", streamOutput = true,
            enableMemory = true, useGlobalMemory = true, enableWebSearch = true, enableRecentChatsReference = true, enabledSkills = setOf("private-skill"), maxTokens = 512)
        val b = a.copy(id = Uuid.random(), name = "G05乙", systemPrompt = "G05_PERSONA_B")
        val grants = GroupToolCapability.entries.toSet()
        val memberGrants = mapOf(a.id to grants, b.id to setOf(GroupToolCapability.TIME))
        var id: Uuid? = null
        var secondId: Uuid? = null
        var activity: ActivityScenario<RouteActivity>? = null
        val senders = CopyOnWriteArrayList<String>()
        val notificationEvents = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            GlobalContext.get().get<AppEventBus>().events.collect { event ->
                when (event) {
                    is AppEvent.ChatGenerationUpdate -> if (event.conversationId == id) senders += event.senderName
                    is AppEvent.ChatGenerationEnded -> if (event.conversationId == id) senders += event.senderName
                    else -> Unit
                }
            }
        }
        val events = mutableListOf<String>()
        fun event(text: String) { events += text; File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString()) }
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun send(stage: String, pending: Boolean = false) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("G05_$stage 用户说明：本群周五讨论红色方案。"))) }
            if (pending) pump { current().pendingToolCalls.isNotEmpty() && chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
            else { idle(chat, requireNotNull(id)); assertTrue(chat.errors.value.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == id }) }
        }
        try {
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
                fastModelId = model.id, fallbackChatModelId = null, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false,
                searchServices = listOf(SearchServiceOptions.SearXNGOptions(url = "http://127.0.0.1:${fixture.port}")), searchServiceSelected = 0,
                retrySetting = RetrySetting(enabled = false)) }
            memory.addMemory(a.id.toString(), "G05_PRIVATE_ASSISTANT", description = "private fixture")
            memory.addMemory(MemoryRepository.GLOBAL_MEMORY_ID, "G05_PRIVATE_GLOBAL", description = "private fixture")
            val privateBefore = memory.getMemoriesOfAssistant(a.id.toString()) to memory.getGlobalMemories()
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("G05公开记忆与G06工具", listOf(a.id, b.id)) }
            val groupId = requireNotNull(id)
            secondId = withContext(Dispatchers.Main) { chat.createGroupConversation("G05另一个群", listOf(a.id, b.id)) }
            activity = launch(context, groupId)
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_capabilities_open").fetchSemanticsNodes().isNotEmpty() }
            activate("group_capabilities_open")
            activate("group_memory_enabled")
            grants.forEach { capability -> activate("group_allow_${capability.name}"); activate("group_member_${a.id}_${capability.name}") }
            activate("group_member_${b.id}_TIME")
            screenshot(output, "capabilities.png")
            activate("group_capabilities_save")
            pump { current().groupChat!!.memory.enabled && !current().memoryDisabled }
            activate("group_memory_open"); activate("group_memory_add")
            compose.onNodeWithTag("group_memory_content").performScrollTo().performTextReplacement("G05_GROUP_CANARY：本群公开规则")
            activate("group_memory_save")
            pump { current().groupChat!!.memory.entries.size == 1 }
            screenshot(output, "public-memory.png")
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 111").close()
            activity.close(); activity = null
            event("UI enabled separate group/member permissions and saved a manual public memory")
            assertNotNull(chat.inspectPromptAssembly(groupId, PromptInspectionLabels("system", "checkpoint", "injection", "history"), caller = "g05-g06"))
            send("time")
            assertEquals(2, fixture.payloads("time").size)
            assertTrue(fixture.payloads("time").last().toString().contains("timestamp_ms"))
            val names = fixture.payloads("time").first()["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
            assertEquals(setOf("get_time_info", "search_web", "group_memory"), names)
            assertTrue(current().currentMessages.last().getTools().all { it.isExecuted })
            event("Time tool executed with the exact group allowlist; no private tools were assembled")

            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER))
            send("remember", pending = true)
            val pendingReply = current().currentMessages.last()
            val pending = current().pendingToolCalls.single()
            assertEquals(a.id, pendingReply.groupSpeakerId)
            assertEquals(1, current().groupChat!!.memory.entries.size)
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(selectedSpeakerId = b.id))
            store.update { it.copy(assistants = listOf(a.copy(name = "G05甲改名"), b)) }
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, pending.toolCallId, true) }
            idle(chat, groupId)
            assertEquals(listOf("A", "A", "B"), fixture.payloads("remember").map(Fixture::speaker))
            assertEquals(2, current().groupChat!!.memory.entries.size)
            val created = current().groupChat!!.memory.entries.last()
            assertTrue(created.sources.isNotEmpty())
            assertEquals(a.id, current().groupChat!!.memory.history.last().actorId)
            assertEquals(a.name, current().groupChat!!.memory.history.last().actorName)
            assertEquals(a.name, current().currentMessages.first { it.id == pendingReply.id }.groupSpeakerName)
            val bRequest = fixture.payloads("remember").last()
            assertTrue(bRequest.toString().contains("G05_EXTRACTED"))
            assertTrue(bRequest.getValue("messages").jsonArray.none { it.jsonObject["role"]?.jsonPrimitive?.content == "tool" })
            event("Approval kept A and its name snapshot after selecting B/renaming; only then B read the new public memory")

            send("source-changed", pending = true)
            val oldSourceCall = current().pendingToolCalls.single()
            val beforeSourceChange = current().groupChat!!.memory.revision
            val sourceMessage = current().currentMessages.last { it.role == MessageRole.USER }
            val modified = current().copy(messageNodes = current().messageNodes.map { node -> node.copy(messages = node.messages.map {
                if (it.id == sourceMessage.id) it.copy(parts = listOf(UIMessagePart.Text("Updated public source: now blue"))) else it
            }) })
            withContext(Dispatchers.Main) { chat.saveConversation(groupId, modified); chat.handleToolApproval(groupId, oldSourceCall.toolCallId, true) }
            idle(chat, groupId)
            assertEquals(beforeSourceChange, current().groupChat!!.memory.revision)
            event("A public source changed under the same message ID while pending; the old approved extraction was rejected")

            send("batch", pending = true)
            assertEquals(2, current().pendingToolCalls.size)
            val beforeBatch = current().groupChat!!.memory.revision
            withContext(Dispatchers.Main) { chat.handleApproveAllPending(groupId) }
            idle(chat, groupId)
            assertEquals(beforeBatch + 2, current().groupChat!!.memory.revision)
            assertEquals(listOf("G05_BATCH_ONE：讨论日期周五", "G05_BATCH_TWO：讨论方案红色"), current().groupChat!!.memory.entries.takeLast(2).map { it.content })
            assertEquals(listOf("A", "A", "B"), fixture.payloads("batch").map(Fixture::speaker))
            send("denied", pending = true)
            val beforeDenial = current().groupChat!!.memory.revision
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, current().pendingToolCalls.single().toolCallId, false, "拒绝此次写入") }
            idle(chat, groupId)
            assertEquals(beforeDenial, current().groupChat!!.memory.revision)
            assertEquals(listOf("A", "A"), fixture.payloads("denied").map(Fixture::speaker))
            event("Two streamed writes committed in order after batch approval; denying a later write left B unstarted")

            send("revoke", pending = true)
            val revisionBeforeRevoke = current().groupChat!!.memory.revision
            val revokedCall = current().pendingToolCalls.single()
            chat.updateGroupCapabilities(groupId, true, grants - GroupToolCapability.MEMORY_WRITE, memberGrants)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, revokedCall.toolCallId, true) }
            idle(chat, groupId)
            assertEquals(revisionBeforeRevoke, current().groupChat!!.memory.revision)
            chat.updateGroupCapabilities(groupId, true, grants, memberGrants)
            send("stop-pending", pending = true)
            val late = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.stopGeneration(groupId); chat.handleToolApproval(groupId, late.toolCallId, true) }
            idle(chat, groupId)
            assertEquals(listOf("A"), fixture.payloads("stop-pending").map(Fixture::speaker))
            assertEquals(revisionBeforeRevoke, current().groupChat!!.memory.revision)
            event("Revoked pending write made no change; stopping rejected late approval and did not start B")

            fixture.stage = "search"
            withContext(Dispatchers.Main) { chat.requestGroupReply(groupId, a.id) }
            idle(chat, groupId)
            assertTrue(fixture.searches.contains("search"))
            assertTrue(fixture.payloads("search").last().toString().contains("G06_PUBLIC_SEARCH_RESULT"))
            fixture.stage = "search-hold"
            withContext(Dispatchers.Main) { chat.sendMessage(groupId, listOf(UIMessagePart.Text("G06 stop during search execution"))) }
            pump { fixture.searches.contains("search-hold") }
            withContext(Dispatchers.Main) { chat.stopGeneration(groupId) }
            fixture.searchGate.countDown(); idle(chat, groupId)
            assertEquals(listOf("A"), fixture.payloads("search-hold").map(Fixture::speaker))
            event("Real search adapter reached the controlled HTTP service; cancellation during tool IO left B unstarted")

            fixture.stage = "member-denied"
            withContext(Dispatchers.Main) { chat.requestGroupReply(groupId, b.id) }
            idle(chat, groupId)
            assertEquals(listOf("B"), fixture.payloads("member-denied").map(Fixture::speaker))
            assertFalse(fixture.searches.contains("member-denied"))
            assertTrue(chat.errors.value.any { it.conversationId == groupId })
            chat.errors.value.filter { it.conversationId == groupId }.forEach { chat.dismissError(it.id) }
            event("B attempted A's search capability; the engine rejected it without any search HTTP request")

            val other = requireNotNull(secondId)
            chat.updateGroupCapabilities(other, true, emptySet(), emptyMap())
            fixture.stage = "cross-read"
            fixture.crossReadId = current().groupChat!!.memory.entries.first().id.toString()
            withContext(Dispatchers.Main) { chat.requestGroupReply(other, a.id) }
            idle(chat, other)
            assertTrue(fixture.payloads("cross-read").none { it.toString().contains("G05_GROUP_CANARY") || it.toString().contains("G05_EXTRACTED") })
            assertTrue(fixture.payloads("cross-read").last().toString().contains("null"))
            assertTrue(chat.getConversationFlow(other).value.groupChat!!.memory.entries.isEmpty())
            assertEquals(privateBefore, memory.getMemoriesOfAssistant(a.id.toString()) to memory.getGlobalMemories())
            event("Another group could not read the record even with its exact ID; private/global stores stayed identical")

            val bank = current().groupChat!!.memory
            val entry = bank.entries.first()
            chat.changeGroupMemory(groupId, GroupMemoryChange(entry.id, expectedRevision = entry.revision))
            val deleted = current().groupChat!!.memory
            chat.restoreGroupMemory(groupId, deleted.history.last().id, null)
            assertEquals(entry.content, current().groupChat!!.memory.entries.first { it.id == entry.id }.content)
            val staleRoster = current().groupChat!!
            chat.changeGroupMemory(groupId, GroupMemoryChange(content = "USER_MANUAL_ADDITION"))
            chat.updateGroupChat(groupId, staleRoster)
            assertTrue(current().groupChat!!.memory.entries.any { it.content == "USER_MANUAL_ADDITION" })
            withContext(Dispatchers.Main) { chat.stopGeneration(groupId) }
            val stored = requireNotNull(repo.getConversationById(groupId))
            val imported = ConversationSerializer.parse(ConversationSerializer.toJson(stored)).remapForImport(b.id)
            repo.insertConversation(imported)
            assertEquals(stored.groupChat!!.memory.entries.map { it.content }, repo.getConversationById(imported.id)!!.groupChat!!.memory.entries.map { it.content })
            assertTrue(imported.groupChat!!.allowedTools.isEmpty())
            assertTrue(imported.groupChat!!.members.all { it.allowedTools.isEmpty() })
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(stored))
            File(output, "fixture-settings.json").writeText(buildJsonObject {
                put("providers", JsonInstant.encodeToJsonElement<List<ProviderSetting>>(listOf(provider)))
                put("assistants", JsonInstant.encodeToJsonElement(listOf(a, b)))
            }.toString())
            assertTrue(fixture.failures.joinToString(), fixture.failures.isEmpty())
            assertTrue(fixture.requests.none { it.toString().contains("G05_PRIVATE") })
            assertTrue(fixture.requests.none { request -> request.getValue("payload").jsonObject.getValue("messages").jsonArray
                .filter { it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer") }
                .toString().let { it.contains("G05_GROUP_CANARY") || it.contains("G05_EXTRACTED") } })
            assertTrue(senders.any { it == "G05公开记忆与G06工具 · ${a.name}" })
            assertTrue(senders.any { it == "G05公开记忆与G06工具 · ${b.name}" })
            File(output, "passed").writeText("PASS: public memory UI/source/CAS/restore/import/isolation; group tools exact scope/approval/ownership/revoke/cancel/search")
            event("History restore, stale roster protection and imported capability reset passed")
        } catch (failure: Throwable) {
            runCatching { screenshot(output, "failure.png") }
            throw failure
        } finally {
            fixture.close()
            listOfNotNull(id, secondId).forEach { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            activity?.close(); store.update { before }
            notificationEvents.cancelAndJoin()
            File(output, "notification-senders.json").writeText(JsonArray(senders.distinct().map(::JsonPrimitive)).toString())
            File(output, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
            File(output, "searches.json").writeText(JsonArray(fixture.searches.map(::JsonPrimitive)).toString())
        }
    }

    @Test fun coldRestartPreservesPublicMemorySourcesAuditAndPermissions() = runBlocking {
        val context = ready()
        val output = File(context.filesDir, "group-g05-g06")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val stored = requireNotNull(GlobalContext.get().get<ConversationRepository>().getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.messageNodes, stored.messageNodes)
        val config = JsonInstant.parseToJsonElement(File(output, "fixture-settings.json").readText()).jsonObject
        val store = GlobalContext.get().get<SettingsStore>(); val before = store.settingsFlow.value
        try {
            store.update { it.copy(providers = JsonInstant.decodeFromJsonElement(config.getValue("providers")),
                assistants = JsonInstant.decodeFromJsonElement(config.getValue("assistants"))) }
            launch(context, stored.id).use {
                compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_memory_open").fetchSemanticsNodes().isNotEmpty() }
                activate("group_memory_open"); screenshot(output, "cold-memory.png")
            }
            File(output, "restart-passed").writeText("PASS: cold process retained group-owned records, public evidence, audit and permissions")
        } finally { store.update { before } }
    }
}
