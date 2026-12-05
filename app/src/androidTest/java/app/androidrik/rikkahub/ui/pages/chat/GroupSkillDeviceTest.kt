package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.system.Os
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.files.*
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
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupSkillDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun pump(check: suspend () -> Boolean) = withTimeout(40_000) { while (!check()) { compose.mainClock.advanceTimeBy(64); delay(10) } }
    internal class Fixture : AutoCloseable {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port get() = server.localPort
        @Volatile var stage = "read"
        @Volatile var gate: CountDownLatch? = null
        @Volatile var customCall: ((String) -> Pair<String, JsonObject>)? = null
        private var closed = false
        val requests = CopyOnWriteArrayList<JsonObject>()
        init { thread(isDaemon = true) { while (!closed) {
            val client = runCatching { server.accept() }.getOrNull() ?: break
            thread(isDaemon = true) { client.use { socket -> runCatching {
                val input = socket.getInputStream().buffered()
                fun line() = buildString { while (true) { val c = input.read(); check(c >= 0); if (c == 10) break; if (c != 13) append(c.toChar()) } }
                line(); var length = 0
                while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toInt() }
                val bytes = ByteArray(length); var count = 0
                while (count < length) { val n = input.read(bytes, count, length - count); check(n > 0); count += n }
                val payload = JsonInstant.parseToJsonElement(bytes.decodeToString()).jsonObject; val active = stage
                requests += buildJsonObject { put("stage", active); put("payload", payload) }
                val who = if (payload["messages"]!!.toString().contains("GROUP_SKILL_PERSONA_A")) "A" else "B"
                val attempt = requests.count { it["stage"]!!.jsonPrimitive.content == active &&
                    it["payload"]!!.jsonObject["messages"]!!.toString().contains("GROUP_SKILL_PERSONA_$who") }
                if (who == "A" && attempt == 1) gate?.await(30, TimeUnit.SECONDS)
                val tool = (who == "A" || active == "foreign") && attempt == 1
                val body = buildJsonObject {
                    put("id", "fixture-${Uuid.random()}"); put("model", "group-skill-fixture")
                    putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("finish_reason", if (tool) "tool_calls" else "stop")
                        putJsonObject("message") { put("role", "assistant")
                            if (!tool) put("content", "GROUP_SKILL_FINAL_$who") else { put("content", JsonNull)
                                putJsonArray("tool_calls") { add(buildJsonObject { put("id", "skill-${Uuid.random()}"); put("type", "function")
                                    val override = customCall?.invoke(active)
                                    putJsonObject("function") { put("name", override?.first ?: "group_use_skill"); put("arguments", (override?.second ?: buildJsonObject {
                                        put("name", if (active == "foreign") "g06-private-skill" else "g06-public-skill"); put("path", "reference.txt")
                                    }).toString()) }
                                }) }
                            }
                        }
                    }) }
                    putJsonObject("usage") { put("prompt_tokens", 20); put("completion_tokens", 8); put("total_tokens", 28) }
                }.toString().encodeToByteArray()
                socket.getOutputStream().use { it.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); it.write(body) }
            } } }
        } } }
        override fun close() { closed = true; gate?.countDown(); server.close() }
    }

    @Test fun groupSkillPermissionsReferencesUpdatesAndPrivateIsolation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val store = GlobalContext.get().get<SettingsStore>(); store.awaitLoaded(); val before = store.settingsFlow.value
        val manager = GlobalContext.get().get<SkillManager>(); val chat = GlobalContext.get().get<ChatService>()
        val repo = GlobalContext.get().get<ConversationRepository>(); val fixture = Fixture()
        val out = File(context.filesDir, "group-g06-skills").apply { mkdirs() }
        val model = Model(modelId = "group-skill-fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 64000)
        val provider: ProviderSetting = ProviderSetting.OpenAI(name = "Group skill loopback", baseUrl = "http://127.0.0.1:${fixture.port}/v1", apiKey = "fixture-only", models = listOf(model))
        val a = Assistant(name = "技能甲", chatModelId = model.id, streamOutput = false, systemPrompt = "GROUP_SKILL_PERSONA_A", enabledSkills = setOf("g06-private-skill"))
        val b = a.copy(id = Uuid.random(), name = "技能乙", systemPrompt = "GROUP_SKILL_PERSONA_B")
        var id: Uuid? = null; var activity: ActivityScenario<RouteActivity>? = null
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun send(stage: String) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("群技能 $stage"))) }
        }
        suspend fun idle() = pump { chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        fun click(tag: String) {
            val node = compose.onNodeWithTag(tag).performScrollTo().assertIsEnabled()
            compose.mainClock.advanceTimeBy(400); compose.waitForIdle(); node.performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        }
        try {
            check(manager.saveSkill("g06-public-skill", "---\nname: g06-public-skill\ndescription: public group guidance\n---\nRead [reference](reference.txt). Skills do not grant tools.") != null)
            check(manager.saveSkillFile("g06-public-skill", "reference.txt", "GROUP_SKILL_PUBLIC_REFERENCE"))
            check(manager.saveSkill("g06-private-skill", "---\nname: g06-private-skill\ndescription: private\n---\nGROUP_SKILL_PRIVATE_CANARY") != null)
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
                fastModelId = model.id, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false, fallbackChatModelId = null,
                retrySetting = RetrySetting(enabled = false)) }
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("群技能验收", listOf(a.id, b.id)) }
            val groupId = requireNotNull(id)
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", groupId.toString()))
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_capabilities_open").fetchSemanticsNodes().isNotEmpty() }
            click("group_capabilities_open"); click("group_skills_open")
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_skill_allow_g06-public-skill").fetchSemanticsNodes().isNotEmpty() }
            click("group_skill_allow_g06-public-skill"); click("group_skill_member_${a.id}_g06-public-skill"); click("group_skills_save")
            pump { current().groupChat!!.skillsFor(a.id).isNotEmpty() }; activity.close(); activity = null
            val grant = current().groupChat!!.skillGrants.single()
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER))
            send("read"); idle()
            val requests = fixture.requests.filter { it["stage"]!!.jsonPrimitive.content == "read" }
            assertEquals(3, requests.size)
            assertTrue(requests[1].toString().contains("GROUP_SKILL_PUBLIC_REFERENCE"))
            assertFalse(requests[2].toString().contains("GROUP_SKILL_PUBLIC_REFERENCE"))
            assertTrue(requests[2]["payload"]!!.jsonObject["tools"]?.jsonArray.orEmpty().isEmpty())
            assertTrue(fixture.requests.none { it.toString().contains("GROUP_SKILL_PRIVATE_CANARY") })
            fixture.gate = CountDownLatch(1); send("revoke")
            pump { fixture.requests.any { it["stage"]!!.jsonPrimitive.content == "revoke" } }
            chat.updateGroupSkillGrants(groupId, emptySet(), mapOf(a.id to setOf(grant), b.id to emptySet()))
            fixture.gate!!.countDown(); idle(); fixture.gate = null
            val revokedOutput = current().currentMessages.last { it.groupSpeakerId == a.id && it.getTools().isNotEmpty() }.getTools().single().output.toString()
            assertTrue(revokedOutput.contains("已撤销")); assertFalse(revokedOutput.contains("GROUP_SKILL_PUBLIC_REFERENCE"))
            chat.updateGroupSkillGrants(groupId, setOf(grant), mapOf(a.id to setOf(grant), b.id to emptySet()))
            fixture.gate = CountDownLatch(1); send("changed")
            pump { fixture.requests.any { it["stage"]!!.jsonPrimitive.content == "changed" } }
            check(manager.saveSkillFile("g06-public-skill", "reference.txt", "GROUP_SKILL_NEW_VERSION"))
            fixture.gate!!.countDown(); idle(); fixture.gate = null
            assertFalse(fixture.requests.filter { it["stage"]!!.jsonPrimitive.content == "changed" }.toString().contains("GROUP_SKILL_NEW_VERSION"))
            val refreshed = manager.groupPackage("g06-public-skill")!!.grant
            chat.updateGroupSkillGrants(groupId, setOf(refreshed), mapOf(a.id to setOf(refreshed), b.id to emptySet()))
            fixture.stage = "foreign"; withContext(Dispatchers.Main) { chat.requestGroupReply(groupId, b.id) }; idle()
            assertTrue(chat.errors.value.any { it.conversationId == groupId })
            val public = manager.findSkill("g06-public-skill")!!
            val link = public.skillDir.resolve("outside-link")
            Os.symlink(manager.findSkill("g06-private-skill")!!.skillFile.absolutePath, link.absolutePath)
            try { public.groupPackage(); fail("Symlink must not be authorized") } catch (_: IllegalArgumentException) { } finally { link.delete() }
            val stored = repo.getConversationById(groupId)!!
            assertTrue(stored.remapForImport(b.id).groupChat!!.skillGrants.isEmpty())
            File(out, "conversation.json").writeText(JsonInstant.encodeToString(stored))
            File(out, "passed").writeText("PASS UI dual skill grants; real file reads; member/private isolation; live revoke/content change; symlink rejection; import reset")
        } finally {
            fixture.close(); id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }; activity?.close()
            listOf("g06-public-skill", "g06-private-skill").forEach { name ->
                manager.findSkill(name)?.let { manager.deleteSkill(it) }
            }
            store.update { before }
            File(out, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
        }
    }
}
