package app.androidrik.rikkahub.data.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import app.androidrik.rikkahub.di.appModule
import app.androidrik.rikkahub.di.dataSourceModule
import app.androidrik.rikkahub.di.repositoryModule
import app.androidrik.rikkahub.service.ChatService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

/** Production chat pipeline with a device-local provider. No account, network fixture or user database. */
class SharedMemoryChatTest {
    private class LocalModel : AutoCloseable {
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}/v1"
        val requests = CopyOnWriteArrayList<String>()
        @Volatile var allowedId = ""
        @Volatile var privateId = ""
        @Volatile var beforeResponse: ((Int) -> Unit)? = null
        @Volatile var scriptedCalls: ((Int) -> List<JSONObject>)? = null

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    client.use {
                        it.soTimeout = 15_000
                        val input = it.getInputStream().buffered()
                        fun line(): String = buildString {
                            while (true) {
                                val b = input.read()
                                check(b >= 0)
                                if (b == 10) break
                                if (b != 13) append(b.toChar())
                            }
                        }
                        val headers = generateSequence { line().takeIf(String::isNotEmpty) }.toList()
                        val size = headers.first { h -> h.startsWith("Content-Length:", true) }.substringAfter(':').trim().toInt()
                        val bytes = ByteArray(size)
                        java.io.DataInputStream(input).readFully(bytes)
                        requests.add(String(bytes, Charsets.UTF_8))
                        val step = requests.size
                        beforeResponse?.invoke(step)
                        val streaming = JSONObject(requests.last()).optBoolean("stream")
                        val message = JSONObject().put("role", "assistant")
                        val calls = scriptedCalls?.invoke(step) ?: when (step) {
                            1 -> if (streaming) listOf(allowedId, allowedId, privateId).map { id ->
                                JSONObject().put("action", "read").put("id", id)
                            } else listOf(JSONObject().put("action", "search").put("query", "fixture"))
                            2 -> listOf(JSONObject().put("action", "create").put("content", "TRY_TO_SAVE"))
                            3 -> listOf(JSONObject().put("action", "create").put("content", "TRY_AFTER_REVOKE"))
                            else -> emptyList()
                        }
                        if (calls.isEmpty()) message.put("content", "FINISHED_$step") else {
                            val tools = JSONArray()
                            calls.forEachIndexed { index, call ->
                                val name = if (index == 0) "call$step" else "extra$index"
                                val function = JSONObject().put("name", "memory_tool").put("arguments", call.toString())
                                tools.put(JSONObject().put("type", "function").put("index", index)
                                    .put("id", name).put("function", function))
                            }
                            message.put("content", JSONObject.NULL).put("tool_calls", tools)
                        }
                        val response = JSONObject().put("id", "reply-$step")
                            .put("object", if (streaming) "chat.completion.chunk" else "chat.completion")
                            .put("model", "fixture").put("created", 1).put("choices", JSONArray().put(
                                JSONObject().put("index", 0).put(if (streaming) "delta" else "message", message)
                                    .put("finish_reason", if (calls.isEmpty()) "stop" else "tool_calls"),
                            ))
                        val type = if (streaming) "text/event-stream" else "application/json"
                        val body = (if (streaming) "data: $response\n\ndata: [DONE]\n\n" else response.toString()).toByteArray()
                        val output = it.getOutputStream()
                        output.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        output.write(body)
                        output.flush()
                    }
                }
            }
        }
        override fun close() = socket.close()
    }

    @Test fun chatPreviewToolApprovalAndRevocation() = exerciseChat(Scenario.SEARCH)

    @Test fun streamDuplicateReadsAndResumeApprovalInOriginalStore() = exerciseChat(Scenario.DUPLICATE_READS)

    @Test fun revokeDuringStreamingStopsToolAccessAndFollowUpRequest() =
        exerciseChat(Scenario.REVOKE_IN_FLIGHT)

    @Test fun eachAssistantSeesItsOwnSubsetOfOverlappingLibraries() = exerciseChat(Scenario.FOUR_ASSISTANTS)

    private enum class Scenario(val streaming: Boolean) {
        SEARCH(false), DUPLICATE_READS(true), REVOKE_IN_FLIGHT(true), FOUR_ASSISTANTS(false),
    }

    private fun exerciseChat(scenario: Scenario) = runBlocking {
        val streaming = scenario.streaming
        val revokeInFlight = scenario == Scenario.REVOKE_IN_FLIGHT
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        assumeTrue(app.javaClass == Application::class.java && app.packageName == "app.androidrik.rikkahub.backupverification.debug")
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        db.openHelper.writableDatabase.apply {
            execSQL("CREATE TABLE IF NOT EXISTS message_fts (text TEXT, node_id TEXT, message_id TEXT, conversation_id TEXT)")
            execSQL("CREATE TABLE IF NOT EXISTS message_fts_rowid (fts_rowid INTEGER PRIMARY KEY, conversation_id TEXT)")
        }
        app.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID, CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID, KEEP_ALIVE_NOTIFICATION_CHANNEL_ID)
                .map { NotificationChannel(it, it, NotificationManager.IMPORTANCE_LOW) },
        )
        val settingsFile = File(app.cacheDir, "shared-${Uuid.random()}.preferences_pb")
        val koin = startKoin {
            androidContext(app)
            modules(appModule, dataSourceModule, repositoryModule, module {
                single<AppDatabase> { db }
                single { SettingsStore(app, get(), settingsFile) }
            })
        }.koin

        try {
            LocalModel().use { local ->
                val settings = koin.get<SettingsStore>()
                settings.awaitLoaded()
                val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL))
                val provider = ProviderSetting.OpenAI(baseUrl = local.url, apiKey = "test-only", models = listOf(model))
                val owner = Assistant(name = "Owner", enableMemory = true, chatModelId = model.id, streamOutput = streaming)
                val reader = Assistant(name = "Reader", enableMemory = true, chatModelId = model.id,
                    streamOutput = streaming, memoryCreateApproval = false, memoryModifyApproval = false)
                val assistants = if (scenario == Scenario.FOUR_ASSISTANTS) listOf(
                    owner, reader, reader.copy(id = Uuid.random(), name = "Developer"),
                    reader.copy(id = Uuid.random(), name = "Translator"),
                ) else listOf(owner, reader)
                settings.update { it.copy(assistants = assistants, assistantId = reader.id,
                    providers = listOf(provider), chatModelId = model.id, fastModelId = model.id,
                    enableAutoTitle = false, enableSuggestion = false) }
                withTimeout(10_000) { settings.settingsFlow.first { it.assistantId == reader.id } }
                val memories = koin.get<MemoryRepository>()
                val shared = koin.get<SharedMemoryRepository>()
                if (scenario == Scenario.FOUR_ASSISTANTS) {
                    checkOverlappingLibraries(assistants, local, memories, shared, koin.get())
                    return@use
                }
                val granted = memories.addMemory(owner.memoryId(), "fixture ALLOWED_SHARED")
                local.allowedId = granted.id
                local.privateId = memories.addMemory(owner.memoryId(), "fixture NOT_SELECTED").id
                memories.addMemory(reader.memoryId(), "fixture OWN_ENTRY")
                shared.create("LIBRARY_NAME_PRIVATE")
                val before = shared.observeCatalog().first()
                val library = before.libraries.single().withMember(reader.memoryId(), true)
                    .withEntries(listOf(before.entries.getValue(granted.sortKey)), true)
                check(shared.applyChanges(before, before.replace(library)))
                val chat = koin.get<ChatService>()
                val id = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(reader.id, "chat")) }
                val state = withContext(Dispatchers.Main) {
                    chat.setConversationHidden(id, false)
                    chat.getConversationFlow(id)
                }
                suspend fun preview() = withContext(Dispatchers.Main) {
                    requireNotNull(chat.inspectPromptAssembly(id, PromptInspectionLabels("system", "summary", "injection", "history")))
                        .segments.joinToString { it.content }
                }
                val inspection = preview()
                assertTrue(inspection.contains("ALLOWED_SHARED"))
                assertFalse(inspection.contains("NOT_SELECTED"))
                if (revokeInFlight) {
                    local.beforeResponse = { step ->
                        if (step == 1) runBlocking {
                            val current = shared.observeCatalog().first()
                            check(shared.applyChanges(current, current.copy(libraries = emptyList())))
                        }
                    }
                }
                withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("Check the fixture"))) }
                if (revokeInFlight) {
                    val errors = withTimeout(25_000) { chat.errors.first { list -> list.any { it.conversationId == id } } }
                    assertTrue(errors.toString(), errors.any { it.error is SharedMemoryChanged })
                    assertEquals(1, local.requests.size)
                    assertTrue("ALLOWED_SHARED" in local.requests.single())
                    assertTrue(state.value.currentMessages.flatMap { it.getTools() }.none {
                        it.output.toString().contains("ALLOWED_SHARED")
                    })
                    assertFalse(preview().contains("ALLOWED_SHARED"))
                    return@use
                }
                val pending = withTimeout(45_000) {
                    state.first { it.currentMessages.lastOrNull()?.getTools()?.any { tool -> tool.isPending } == true }
                }
                assertEquals(2, local.requests.size)
                assertTrue(local.requests.all { JSONObject(it).optBoolean("stream") == streaming })
                assertTrue(local.requests.all { "ALLOWED_SHARED" in it && "OWN_ENTRY" in it && "NOT_SELECTED" !in it })
                assertTrue(local.requests.all { "LIBRARY_NAME_PRIVATE" !in it })
                val response = pending.currentMessages.last()
                assertTrue(response.sharedMemoryUsed)
                val search = pending.currentMessages.flatMap { it.getTools() }.first { it.toolCallId == "call1" }
                assertEquals(setOf(granted.id), search.sharedMemoryAccess.keys)
                if (streaming) {
                    val tools = pending.currentMessages.flatMap { it.getTools() }.associateBy { it.toolCallId }
                    val duplicate = tools.getValue("extra1")
                    assertEquals(search.sharedMemoryAccess, duplicate.sharedMemoryAccess)
                    assertEquals(search.output, duplicate.output)
                    assertTrue(tools.getValue("extra2").sharedMemoryAccess.isEmpty())
                    assertFalse(tools.getValue("extra2").output.toString().contains("NOT_SELECTED"))
                    assertEquals(0, memories.getMemoryInStore(owner.memoryId(), granted.id)?.chatReadCount)
                }
                assertTrue(local.requests.last().contains("shared_read_only"))
                val current = shared.observeCatalog().first()
                assertTrue(shared.applyChanges(current, current.copy(libraries = emptyList())))
                withContext(Dispatchers.Main) { chat.handleToolApproval(id, "call2", approved = false) }
                withTimeout(30_000) {
                    state.first { snapshot ->
                        snapshot.currentMessages.last().getTools().any { it.toolCallId == "call3" && it.isPending }
                    }
                }
                assertEquals(3, local.requests.size)
                assertFalse(local.requests.last().contains("ALLOWED_SHARED"))
                assertFalse(local.requests.last().contains("call1"))
                assertFalse(local.requests.last().contains("extra1"))
                assertTrue(local.requests.last().contains("OWN_ENTRY"))
                assertFalse(preview().contains("ALLOWED_SHARED"))
                assertEquals(listOf("fixture OWN_ENTRY"), memories.getMemoriesOfAssistant(reader.memoryId()).map { it.content })
                if (streaming) {
                    settings.update { current -> current.copy(assistants = current.assistants.map {
                        if (it.id == reader.id) it.copy(useGlobalMemory = true) else it
                    }) }
                }
                withContext(Dispatchers.Main) { chat.handleToolApproval(id, "call3", approved = streaming) }
                val done = withTimeout(30_000) { state.first { it.currentMessages.last().toText().contains("FINISHED_4") } }
                assertTrue(done.currentMessages.last().sharedMemoryUsed)
                assertTrue(local.requests.drop(2).all { "ALLOWED_SHARED" !in it && "NOT_SELECTED" !in it })
                assertTrue(memories.getGlobalMemories().isEmpty())
                val expected = if (streaming) setOf("fixture OWN_ENTRY", "TRY_AFTER_REVOKE") else setOf("fixture OWN_ENTRY")
                assertEquals(expected, memories.getMemoriesOfAssistant(reader.memoryId()).map { it.content }.toSet())
            }
        } finally {
            koin.get<AppScope>().coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            stopKoin()
            settingsFile.delete()
        }
    }

    /** The two libraries in design-selective-memory-sharing, including a source that is also a member. */
    private suspend fun checkOverlappingLibraries(
        assistants: List<Assistant>,
        local: LocalModel,
        memories: MemoryRepository,
        shared: SharedMemoryRepository,
        chat: ChatService,
    ) {
        val (owner, writer, developer, translator) = assistants
        val language = memories.addMemory(owner.memoryId(), "fixture LANGUAGE_PREF")
        val style = memories.addMemory(owner.memoryId(), "fixture STYLE_PREF")
        val stack = memories.addMemory(developer.memoryId(), "fixture PROJECT_STACK")
        val secret = memories.addMemory(owner.memoryId(), "fixture ONLY_OWNER")
        val all = listOf(language, style, stack, secret)
        val general = shared.create("GENERAL_LIBRARY")
        shared.create("PROJECT_LIBRARY")
        val before = shared.observeCatalog().first()
        val libraries = before.libraries.map { library ->
            val common = library.id == general.id
            val members = if (common) listOf(writer, developer, translator) else listOf(writer, developer)
            val entries = if (common) listOf(language, style) else listOf(style, stack)
            library.copy(members = members.mapTo(linkedSetOf()) { it.memoryId() })
                .withEntries(entries.map { before.entries.getValue(it.sortKey) }, true)
        }
        assertTrue(shared.applyChanges(before, before.copy(libraries = libraries)))
        local.scriptedCalls = { step ->
            if (step % 2 == 0) emptyList() else listOf(
                JSONObject().put("action", "search").put("query", "fixture"),
                JSONObject().put("action", "read").put("id", stack.id),
                JSONObject().put("action", "read").put("id", secret.id),
            )
        }
        for (person in assistants) {
            val expected = when (person.id) {
                owner.id -> listOf(language, style, secret)
                translator.id -> listOf(language, style)
                else -> listOf(language, style, stack)
            }
            val ownIds = memories.getMemoriesOfAssistant(person.memoryId()).map { it.id }.toSet()
            val expectedShared = expected.filterNot { it.id in ownIds }
            val id = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(person.id, "chat")) }
            val state = withContext(Dispatchers.Main) {
                chat.setConversationHidden(id, false)
                chat.getConversationFlow(id)
            }
            val preview = withContext(Dispatchers.Main) {
                requireNotNull(chat.inspectPromptAssembly(id, PromptInspectionLabels("system", "summary", "injection", "history")))
                    .segments.joinToString { it.content }
            }
            val start = local.requests.size
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("Check the fixture"))) }
            val response = withTimeout(30_000) {
                state.first { it.currentMessages.lastOrNull()?.toText()?.contains("FINISHED_") == true }
            }
            assertEquals(start + 2, local.requests.size)
            val results = response.currentMessages.flatMap { it.getTools() }.associateBy { it.toolCallId }
            val search = results.getValue("call${start + 1}")
            assertEquals(expectedShared.map { it.id }.toSet(), search.sharedMemoryAccess.keys)
            val searchText = (search.output.single() as UIMessagePart.Text).text
            assertEquals(expected.size, JSONObject(searchText).getJSONArray("records").length())
            for (text in listOf(preview, local.requests[start], local.requests[start + 1], searchText)) {
                for (entry in all) assertEquals(person.name + " / " + entry.content, entry in expected, entry.content in text)
                assertFalse("GENERAL_LIBRARY" in text || "PROJECT_LIBRARY" in text)
            }
            assertEquals(stack in expected, stack.content in results.getValue("extra1").output.toString())
            assertEquals(secret in expected, secret.content in results.getValue("extra2").output.toString())
            val paths = when (person.id) {
                owner.id -> 0
                translator.id -> 1
                else -> 2
            }
            assertEquals(paths, search.sharedMemoryAccess[style.id].orEmpty().size)
        }
    }
}
