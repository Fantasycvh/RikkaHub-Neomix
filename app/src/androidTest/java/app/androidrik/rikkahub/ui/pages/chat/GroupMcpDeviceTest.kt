package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.mcp.*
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
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupMcpDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun ready(): Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded()
        return context
    }
    private suspend fun pump(condition: suspend () -> Boolean) = withTimeout(50_000) {
        while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(10) }
    }
    private suspend fun idle(chat: ChatService, id: Uuid) = pump { chat.getGenerationJobStateFlow(id).first() == null }
    private fun click(tag: String) {
        val node = compose.onNodeWithTag(tag).performScrollTo().assertIsEnabled()
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
    }
    private fun screenshot(out: File, name: String) {
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        File(out, name).outputStream().use { requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            .compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Real SDK initialization/list/call over Streamable HTTP; no network or account outside this device. */
    private class Fixture(port: Int = 0) : AutoCloseable {
        private val listener = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port)) }
        val port get() = listener.localPort
        @Volatile var stage = "approved"
        @Volatile var description = "Read controlled public data"
        @Volatile var lastFunction = ""
        @Volatile private var closed = false
        val requests = CopyOnWriteArrayList<JsonObject>()
        val protocol = CopyOnWriteArrayList<JsonObject>()
        val calls = CopyOnWriteArrayList<JsonObject>()
        val gate = CountDownLatch(1)
        fun payloads(stage: String) = requests.filter { it["stage"]!!.jsonPrimitive.content == stage }.map { it["payload"]!!.jsonObject }
        fun tool() = McpTool(name = "read_data", description = description, inputSchema = InputSchema.Obj(buildJsonObject {
            put("query", buildJsonObject { put("type", "string") }) }, required = listOf("query")), needsApproval = false)
        init {
            thread(isDaemon = true, name = "group-mcp-loopback") {
                while (!closed) {
                    val client = runCatching { listener.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { client.use { socket -> runCatching {
                        val input = socket.getInputStream().buffered()
                        fun line() = buildString { while (true) { val c = input.read(); check(c >= 0); if (c == 10) break; if (c != 13) append(c.toChar()) } }
                        val first = line(); var length = 0
                        while (true) { val header = line(); if (header.isEmpty()) break
                            if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt() }
                        val bytes = ByteArray(length); var offset = 0
                        while (offset < length) { val n = input.read(bytes, offset, length - offset); check(n > 0); offset += n }
                        var status = "200 OK"
                        val response = when {
                            first.startsWith("GET ") -> { status = "405 Method Not Allowed"; "" }
                            first.startsWith("DELETE ") -> ""
                            first.substringAfter(' ').startsWith("/mcp") -> {
                                val request = JsonInstant.parseToJsonElement(bytes.decodeToString()).jsonObject
                                protocol += request
                                val method = request["method"]?.jsonPrimitive?.content.orEmpty()
                                val params = request["params"]?.jsonObject.orEmpty()
                                val result = when (method) {
                                    "initialize" -> buildJsonObject {
                                        put("protocolVersion", params["protocolVersion"] ?: JsonPrimitive("2025-11-25"))
                                        putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
                                        putJsonObject("serverInfo") { put("name", "Group MCP fixture"); put("version", "1") }
                                    }
                                    "tools/list" -> buildJsonObject { putJsonArray("tools") { add(buildJsonObject {
                                        put("name", "read_data"); put("description", description)
                                        putJsonObject("inputSchema") { put("type", "object"); put("properties", tool().inputSchema!!.let { (it as InputSchema.Obj).properties })
                                            putJsonArray("required") { add("query") } }
                                    }) } }
                                    "tools/call" -> {
                                        calls += buildJsonObject { put("stage", stage); put("path", first.substringAfter(' ').substringBefore(' ')); put("params", JsonObject(params)) }
                                        if (stage == "hold") gate.await(40, TimeUnit.SECONDS)
                                        buildJsonObject { putJsonArray("content") { add(buildJsonObject {
                                            put("type", "text"); put("text", "G06_MCP_PUBLIC_RESULT:${params["arguments"]!!.jsonObject["query"]!!.jsonPrimitive.content}")
                                        }) }; put("isError", false) }
                                    }
                                    else -> buildJsonObject { }
                                }
                                if (request["id"] == null) { status = "202 Accepted"; "" }
                                else buildJsonObject { put("jsonrpc", "2.0"); put("id", request.getValue("id")); put("result", result) }.toString()
                            }
                            else -> model(JsonInstant.parseToJsonElement(bytes.decodeToString()).jsonObject)
                        }
                        val body = response.encodeToByteArray()
                        socket.getOutputStream().use { output ->
                            output.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            output.write(body); output.flush()
                        }
                    } } }
                }
            }
        }
        private fun model(payload: JsonObject): String {
            val currentStage = stage
            requests += buildJsonObject { put("stage", currentStage); put("payload", payload) }
            check(!payload.toString().contains("G06_PRIVATE_CANARY"))
            val who = speaker(payload)
            val names = payload["tools"]?.jsonArray.orEmpty().map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
            names.firstOrNull { it.startsWith("gmcp_") }?.let { lastFunction = it }
            val hasResult = payload["messages"]!!.jsonArray.any { it.jsonObject["role"]?.jsonPrimitive?.content == "tool" &&
                it.toString().contains("G06_MCP_PUBLIC_RESULT:$currentStage") }
            val attempts = payloads(currentStage).count { speaker(it) == who }
            val call = !hasResult && attempts == 1 && (who == "A" || currentStage == "member-denied")
            return buildJsonObject { put("id", "fixture-${Uuid.random()}"); put("model", "group-mcp-fixture")
                putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("finish_reason", if (call) "tool_calls" else "stop")
                    putJsonObject("message") { put("role", "assistant")
                        if (!call) put("content", "G06_MCP_FINAL_$who") else {
                            put("content", JsonNull)
                            putJsonArray("tool_calls") { repeat(if (currentStage == "batch") 2 else 1) { index -> add(buildJsonObject {
                                put("id", "call-${Uuid.random()}"); put("type", "function")
                                putJsonObject("function") { put("name", lastFunction); put("arguments", buildJsonObject {
                                    put("query", if (currentStage == "batch") "$currentStage-$index" else currentStage)
                                }.toString()) }
                            }) } }
                        }
                    }
                }) }
                putJsonObject("usage") { put("prompt_tokens", 20); put("completion_tokens", 8); put("total_tokens", 28) }
            }.toString()
        }
        override fun close() { closed = true; gate.countDown(); listener.close() }
        companion object {
            fun speaker(payload: JsonObject) = if (payload["messages"]!!.jsonArray.filter {
                it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer") }.toString().contains("G06_MCP_PERSONA_A")) "A" else "B"
        }
    }

    @Test fun verifyMcpUiApprovalScopeDefinitionChangesAndCancellation() = runBlocking {
        val context = ready(); val store = GlobalContext.get().get<SettingsStore>(); val chat = GlobalContext.get().get<ChatService>()
        val repo = GlobalContext.get().get<ConversationRepository>(); val mcp = GlobalContext.get().get<McpManager>()
        val before = store.settingsFlow.value; val fixture = Fixture()
        val out = File(context.filesDir, "group-g06-mcp").apply { mkdirs() }
        val model = Model(modelId = "group-mcp-fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 64000)
        val provider: ProviderSetting = ProviderSetting.OpenAI(name = "Group MCP loopback", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model))
        val server = McpServerConfig.StreamableHTTPServer(url = "http://127.0.0.1:${fixture.port}/mcp/public",
            commonOptions = McpCommonOptions(name = "本地 MCP", tools = listOf(fixture.tool())))
        val privateServer = server.copy(id = Uuid.random(), url = "http://127.0.0.1:${fixture.port}/mcp/private")
        val a = Assistant(name = "MCP甲", chatModelId = model.id, systemPrompt = "G06_MCP_PERSONA_A", streamOutput = false,
            mcpServers = setOf(privateServer.id), maxTokens = 512)
        val b = a.copy(id = Uuid.random(), name = "MCP乙", systemPrompt = "G06_MCP_PERSONA_B")
        var id: Uuid? = null; var importedId: Uuid? = null
        var activity: ActivityScenario<RouteActivity>? = null; var preservePending = false
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun configured() = store.settingsFlow.value.mcpServers.first { it.id == server.id }
        suspend fun grantCurrent(): GroupMcpGrant {
            val config = configured(); val grant = config.groupGrant(config.commonOptions.tools.single())
            chat.updateGroupMcpGrants(requireNotNull(id), setOf(grant), mapOf(a.id to setOf(grant), b.id to emptySet()))
            return grant
        }
        suspend fun send(stage: String, pending: Boolean = true) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("G06 MCP $stage"))) }
            if (pending) pump { current().pendingToolCalls.isNotEmpty() && chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
            else idle(chat, requireNotNull(id))
        }
        fun clearErrors() { chat.errors.value.filter { it.conversationId == id }.forEach { chat.dismissError(it.id) } }
        try {
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
                fastModelId = model.id, fallbackChatModelId = null, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false,
                mcpServers = listOf(server, privateServer), retrySetting = RetrySetting(enabled = false)) }
            mcp.addClient(server); mcp.addClient(privateServer)
            pump { mcp.getClient(configured()) != null }
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("G06 MCP 隔离验收", listOf(a.id, b.id)) }
            val groupId = requireNotNull(id)
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", groupId.toString()))
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_capabilities_open").fetchSemanticsNodes().isNotEmpty() }
            click("group_capabilities_open"); click("group_mcp_open")
            val synced = configured(); val initialGrant = synced.groupGrant(synced.commonOptions.tools.single())
            click("group_mcp_allow_${initialGrant.functionName()}"); click("group_mcp_member_${a.id}_${initialGrant.functionName()}")
            screenshot(out, "mcp-grants.png"); click("group_mcp_save")
            pump { current().groupChat!!.mcpFor(a.id) == setOf(initialGrant) }
            activity.close(); activity = null
            assertTrue(current().groupChat!!.mcpFor(b.id).isEmpty())
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER))
            send("approved")
            assertEquals(0, fixture.calls.size)
            val first = fixture.payloads("approved").single()
            assertEquals(listOf(initialGrant.functionName()), first["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content })
            val pending = current().pendingToolCalls.single()
            assertEquals("MCP · 本地 MCP · read_data", pending.metadata!!["groupMcpLabel"]!!.jsonPrimitive.content)
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(selectedSpeakerId = b.id))
            store.update { it.copy(assistants = listOf(a.copy(name = "MCP甲改名"), b)) }
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, pending.toolCallId, true) }; idle(chat, groupId)
            assertEquals(listOf("A", "A", "B"), fixture.payloads("approved").map(Fixture::speaker))
            assertEquals(1, fixture.calls.size); assertTrue(fixture.calls.single()["path"]!!.jsonPrimitive.content.endsWith("/public"))
            val other = fixture.payloads("approved").last()
            assertFalse(other.toString().contains("G06_MCP_PUBLIC_RESULT")); assertTrue(other["tools"]?.jsonArray.orEmpty().isEmpty())

            send("batch"); assertEquals(2, current().pendingToolCalls.size)
            withContext(Dispatchers.Main) { chat.handleApproveAllPending(groupId) }; idle(chat, groupId)
            assertEquals(listOf("batch-0", "batch-1"), fixture.calls.takeLast(2).map { it["params"]!!.jsonObject["arguments"]!!.jsonObject["query"]!!.jsonPrimitive.content })
            val count = fixture.calls.size
            send("revoke"); val revoke = current().pendingToolCalls.single()
            chat.updateGroupMcpGrants(groupId, emptySet(), mapOf(a.id to setOf(initialGrant), b.id to emptySet()))
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, revoke.toolCallId, true) }; idle(chat, groupId)
            assertEquals(count, fixture.calls.size); clearErrors()
            grantCurrent(); send("changed"); val old = current().pendingToolCalls.single()
            fixture.description = "Updated public schema description"; mcp.syncAll()
            val replacement = grantCurrent(); assertNotEquals(initialGrant.functionName(), replacement.functionName())
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, old.toolCallId, true) }; idle(chat, groupId)
            assertEquals(count, fixture.calls.size); clearErrors()
            send("denied"); val denied = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, denied.toolCallId, false) }; idle(chat, groupId)
            assertEquals(count, fixture.calls.size); assertFalse(fixture.payloads("denied").any { Fixture.speaker(it) == "B" })
            fixture.stage = "member-denied"
            withContext(Dispatchers.Main) { chat.requestGroupReply(groupId, b.id) }; idle(chat, groupId)
            assertEquals(count, fixture.calls.size); assertTrue(chat.errors.value.any { it.conversationId == groupId }); clearErrors()
            send("hold"); val hold = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, hold.toolCallId, true) }
            pump { fixture.calls.any { it["stage"]!!.jsonPrimitive.content == "hold" } }
            withContext(Dispatchers.Main) { chat.stopGeneration(groupId) }; fixture.gate.countDown(); idle(chat, groupId)
            assertFalse(fixture.payloads("hold").any { Fixture.speaker(it) == "B" }); clearErrors()
            val interrupted = current().currentMessages.last().getTools().single()
            assertTrue((interrupted.approvalState as ToolApprovalState.Denied).reason.contains("可能已开始"))
            assertTrue(interrupted.output.toString().contains("may have executed"))
            send("cold")
            val stored = requireNotNull(repo.getConversationById(groupId))
            val imported = ConversationSerializer.parse(ConversationSerializer.toJson(stored)).remapForImport(b.id)
            assertTrue(imported.groupChat!!.mcpGrants.isEmpty()); assertTrue(imported.groupChat!!.members.all { it.mcpGrants.isEmpty() })
            repo.insertConversation(imported); importedId = imported.id
            withContext(Dispatchers.Main) { chat.ensureConversationLoaded(imported.id) }
            chat.updateGroupMcpGrants(imported.id, setOf(replacement), mapOf(a.id to setOf(replacement), b.id to emptySet()))
            val callsBeforeImportApproval = fixture.calls.size
            withContext(Dispatchers.Main) { chat.handleToolApproval(imported.id, imported.pendingToolCalls.single().toolCallId, true) }
            idle(chat, imported.id)
            assertEquals(callsBeforeImportApproval, fixture.calls.size)
            assertTrue(chat.errors.value.any { it.conversationId == imported.id })
            assertTrue(fixture.calls.all { it["path"]!!.jsonPrimitive.content.endsWith("/public") })
            File(out, "conversation.json").writeText(JsonInstant.encodeToString(stored))
            File(out, "fixture.json").writeText(buildJsonObject {
                put("port", fixture.port); put("description", fixture.description)
                put("providers", JsonInstant.encodeToJsonElement<List<ProviderSetting>>(listOf(provider)))
                put("assistants", JsonInstant.encodeToJsonElement(store.settingsFlow.value.assistants))
                put("servers", JsonInstant.encodeToJsonElement<List<McpServerConfig>>(store.settingsFlow.value.mcpServers))
            }.toString())
            File(out, "passed").writeText("PASS UI exact MCP grants; SDK initialize/list/call; approval/batch/order/owner/foreign-private-server/definition/revoke/deny/cancel/import")
            preservePending = true
        } catch (failure: Throwable) { runCatching { screenshot(out, "failure.png") }; throw failure }
        finally {
            if (!preservePending) id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            importedId?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            activity?.close(); fixture.close(); store.update { before }
            mcp.removeClient(server); mcp.removeClient(privateServer)
            File(out, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
            File(out, "protocol.json").writeText(JsonArray(fixture.protocol.toList()).toString())
            File(out, "calls.json").writeText(JsonArray(fixture.calls.toList()).toString())
        }
    }

    @Test fun coldRestartApprovesOnlyThePersistedMcpSpeaker() = runBlocking {
        val context = ready(); val out = File(context.filesDir, "group-g06-mcp")
        val saved = JsonInstant.decodeFromString<Conversation>(File(out, "conversation.json").readText())
        val config = JsonInstant.parseToJsonElement(File(out, "fixture.json").readText()).jsonObject
        val fixture = Fixture(config["port"]!!.jsonPrimitive.int).apply { stage = "cold"; description = config["description"]!!.jsonPrimitive.content }
        val store = GlobalContext.get().get<SettingsStore>(); val before = store.settingsFlow.value
        val mcp = GlobalContext.get().get<McpManager>(); val chat = GlobalContext.get().get<ChatService>()
        val servers = JsonInstant.decodeFromJsonElement<List<McpServerConfig>>(config["servers"]!!)
        val providers = JsonInstant.decodeFromJsonElement<List<ProviderSetting>>(config["providers"]!!)
        val assistants = JsonInstant.decodeFromJsonElement<List<Assistant>>(config["assistants"]!!)
        try {
            store.update { it.copy(providers = providers, assistants = assistants, assistantId = assistants.last().id,
                mcpServers = servers, chatModelId = providers.first().models.first().id,
                enableAutoTitle = false, enableSuggestion = false, retrySetting = RetrySetting(enabled = false)) }
            servers.forEach { mcp.addClient(it) }
            withContext(Dispatchers.Main) { chat.ensureConversationLoaded(saved.id) }
            assertEquals(saved.groupChat, chat.getConversationFlow(saved.id).value.groupChat)
            val pending = chat.getConversationFlow(saved.id).value.pendingToolCalls.single()
            val owner = saved.currentMessages.last().groupSpeakerId
            withContext(Dispatchers.Main) { chat.handleToolApproval(saved.id, pending.toolCallId, true) }; idle(chat, saved.id)
            assertEquals(1, fixture.calls.size)
            assertEquals(listOf("A"), fixture.payloads("cold").map(Fixture::speaker))
            assertEquals(owner, chat.getConversationFlow(saved.id).value.currentMessages.last().groupSpeakerId)
            File(out, "restart-passed").writeText("PASS cold process approved persisted original MCP actor; no invented remaining recipient queue")
        } finally {
            withContext(Dispatchers.Main) { chat.stopGeneration(saved.id) }
            fixture.close(); store.update { before }; servers.forEach { mcp.removeClient(it) }
            File(out, "cold-calls.json").writeText(JsonArray(fixture.calls.toList()).toString())
        }
    }
}
