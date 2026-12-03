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
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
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
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.uuid.Uuid

/**
 * G07 end-to-end device acceptance in the isolated verification host.
 * Uses a credentials-free 127.0.0.1 loopback fixture; never touches user data or external APIs.
 */
@RunWith(AndroidJUnit4::class)
class GroupDiscussionDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private suspend fun ready(): Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded()
        return context
    }

    private fun launch(context: Context, id: Uuid): ActivityScenario<RouteActivity> {
        ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId $id"),
        ).use { it.readBytes() }
        return ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", id.toString()))
    }

    private suspend fun pumpUntil(timeoutMs: Long = 45_000, condition: suspend () -> Boolean) = withTimeout(timeoutMs) {
        while (!condition()) {
            compose.mainClock.advanceTimeBy(64)
            delay(10)
        }
    }

    private suspend fun idle(chat: ChatService, id: Uuid) = pumpUntil {
        chat.getGenerationJobStateFlow(id).first() == null
    }

    private fun activate(tag: String, scroll: Boolean = true) {
        val node = compose.onNodeWithTag(tag)
        if (scroll) {
            runCatching { node.performScrollTo() }
        }
        node.assertIsEnabled()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    private fun screenshot(output: File, name: String) {
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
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
        val moderatorResponses = ConcurrentLinkedQueue<String>()
        val promptTokensPerCall = AtomicInteger(400)
        val completionTokensPerCall = AtomicInteger(100)
        private val nextSpeakerGate = AtomicReference<CountDownLatch?>(null)
        private val gates = CopyOnWriteArrayList<CountDownLatch>()
        @Volatile private var closed = false

        fun holdNextSpeaker(): CountDownLatch = CountDownLatch(1).also { gates += it; nextSpeakerGate.set(it) }

        init {
            thread(isDaemon = true, name = "group-g07-fixture") {
                while (!closed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "group-g07-response") {
                        socket.use { client ->
                            runCatching {
                                client.soTimeout = 15_000
                                val input = client.getInputStream().buffered()
                                fun line(): String = buildString {
                                    while (true) {
                                        val b = input.read()
                                        check(b >= 0)
                                        if (b == 10) break
                                        if (b != 13) append(b.toChar())
                                    }
                                }
                                var length = 0
                                while (true) {
                                    val header = line()
                                    if (header.isEmpty()) break
                                    if (header.startsWith("Content-Length:", true)) {
                                        length = header.substringAfter(':').trim().toInt()
                                    }
                                }
                                check(length > 0)
                                val body = ByteArray(length)
                                var offset = 0
                                while (offset < length) {
                                    val n = input.read(body, offset, length - offset)
                                    check(n > 0)
                                    offset += n
                                }
                                val payload = JsonInstant.parseToJsonElement(body.decodeToString()).jsonObject
                                requests += payload
                                val writer = client.getOutputStream().bufferedWriter()
                                if (payload["model"]?.jsonPrimitive?.content == "g07-fail") {
                                    writer.write("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    writer.flush()
                                    return@runCatching
                                }
                                val pTokens = promptTokensPerCall.get()
                                val cTokens = completionTokensPerCall.get()
                                val isMod = isModeratorRequest(payload)
                                val content = if (isMod) {
                                    moderatorResponses.poll() ?: """{"action":"finish","reason":"默认收束"}"""
                                } else {
                                    "Public reply ${speaker(payload)} #${requests.size}"
                                }
                                val gate = if (isMod) null else nextSpeakerGate.getAndSet(null)
                                if (payload["stream"]?.jsonPrimitive?.booleanOrNull == true) {
                                    writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                                    val chunk = buildJsonObject {
                                        put("id", "g07-${Uuid.random()}")
                                        put("model", "g07-fixture")
                                        putJsonArray("choices") {
                                            add(buildJsonObject {
                                                put("index", 0)
                                                putJsonObject("delta") {
                                                    put("role", "assistant")
                                                    put("content", content)
                                                }
                                            })
                                        }
                                    }
                                    writer.write("data: $chunk\n\n")
                                    writer.flush()
                                    gate?.await(40, TimeUnit.SECONDS)
                                    val usageChunk = buildJsonObject {
                                        put("id", "g07-u-${Uuid.random()}")
                                        put("model", "g07-fixture")
                                        putJsonArray("choices") {
                                            add(buildJsonObject {
                                                put("index", 0)
                                                putJsonObject("delta") {}
                                                put("finish_reason", "stop")
                                            })
                                        }
                                        putJsonObject("usage") {
                                            put("prompt_tokens", pTokens)
                                            put("completion_tokens", cTokens)
                                            put("total_tokens", pTokens + cTokens)
                                        }
                                    }
                                    writer.write("data: $usageChunk\n\ndata: [DONE]\n\n")
                                } else {
                                    gate?.await(40, TimeUnit.SECONDS)
                                    val response = buildJsonObject {
                                        put("id", "g07-${Uuid.random()}")
                                        put("model", "g07-fixture")
                                        putJsonArray("choices") {
                                            add(buildJsonObject {
                                                put("index", 0)
                                                put("finish_reason", "stop")
                                                putJsonObject("message") {
                                                    put("role", "assistant")
                                                    put("content", content)
                                                }
                                            })
                                        }
                                        putJsonObject("usage") {
                                            put("prompt_tokens", pTokens)
                                            put("completion_tokens", cTokens)
                                            put("total_tokens", pTokens + cTokens)
                                        }
                                    }.toString()
                                    val bytes = response.toByteArray()
                                    writer.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n$response")
                                }
                                writer.flush()
                            }
                        }
                    }
                }
            }
        }

        override fun close() {
            closed = true
            gates.forEach { it.countDown() }
            server.close()
        }

        companion object {
            fun isModeratorRequest(payload: JsonObject): Boolean {
                val system = payload.getValue("messages").jsonArray.filter {
                    it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer")
                }.toString()
                return "structured discussion moderator" in system
            }

            fun speaker(payload: JsonObject): String {
                if (isModeratorRequest(payload)) return "MOD"
                val system = payload.getValue("messages").jsonArray.filter {
                    it.jsonObject["role"]?.jsonPrimitive?.content in listOf("system", "developer")
                }.toString()
                return listOf("A", "B", "C").single { "G07_PERSONA_$it" in system }
            }
        }
    }

    @Test
    fun roundRobinModeratedBudgetsStopFailureAndArchiveWorkEndToEnd() = runBlocking {
        val context = ready()
        val store = GlobalContext.get().get<SettingsStore>()
        val repo = GlobalContext.get().get<ConversationRepository>()
        val chat = GlobalContext.get().get<ChatService>()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "group-g07").apply { mkdirs() }
        val fixture = Fixture()
        val model = Model(modelId = "g07-fixture", contextLength = 16_000)
        val failing = model.copy(id = Uuid.random(), modelId = "g07-fail")
        val provider = ProviderSetting.OpenAI(
            name = "G07 device fixture",
            apiKey = "fixture-only",
            baseUrl = "http://127.0.0.1:${fixture.port}/v1",
            models = listOf(model, failing),
        )
        val assistants = listOf("A", "B", "C").mapIndexed { index, who ->
            Assistant(
                name = "G07$who",
                chatModelId = model.id,
                systemPrompt = "G07_PERSONA_$who. Reply concisely as yourself.",
                streamOutput = index != 1, // mix streaming (A, C) and non-streaming (B)
                enableMemory = false,
            )
        }
        val (a, b, c) = assistants
        var activity: ActivityScenario<RouteActivity>? = null
        var groupId: Uuid? = null
        fun current() = chat.getConversationFlow(requireNotNull(groupId)).value
        fun discussionState() = chat.observeGroupDiscussionState(requireNotNull(groupId)).value

        suspend fun sendAndWait(text: String) {
            withContext(Dispatchers.Main) {
                chat.sendMessage(requireNotNull(groupId), listOf(UIMessagePart.Text(text)))
            }
            idle(chat, requireNotNull(groupId))
        }

        try {
            store.update {
                it.copy(
                    providers = listOf(provider),
                    assistants = assistants,
                    assistantId = a.id,
                    chatModelId = model.id,
                    fastModelId = model.id,
                    fallbackChatModelId = null,
                    autoCompressEnabled = false,
                    enableAutoTitle = false,
                    enableSuggestion = false,
                    retrySetting = RetrySetting(enabled = false),
                )
            }
            groupId = withContext(Dispatchers.Main) {
                chat.createGroupConversation("G07有界轮询与主持", assistants.map { it.id })
            }
            val id = requireNotNull(groupId)
            activity = launch(context, id)

            // 1. Configure ROUND_ROBIN via real UI sheet, verify validation & summary
            compose.waitUntil(15_000) {
                compose.onAllNodesWithTag("group_reply_round_robin").fetchSemanticsNodes().isNotEmpty()
            }
            activate("group_reply_round_robin")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("group_discussion_sheet").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("group_discussion_max_turns").performScrollTo().performTextReplacement("0")
            compose.onNodeWithTag("group_discussion_save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("group_discussion_cycles").performScrollTo().performTextReplacement("2")
            compose.onNodeWithTag("group_discussion_max_turns").performScrollTo().performTextReplacement("4")
            compose.onNodeWithTag("group_discussion_max_requests").performScrollTo().performTextReplacement("8")
            compose.onNodeWithTag("group_discussion_max_tokens").performScrollTo().performTextReplacement("20000")
            compose.onNodeWithTag("group_discussion_max_duration").performScrollTo().performTextReplacement("120")
            screenshot(output, "g07-round-robin-sheet.png")
            activate("group_discussion_save")
            pumpUntil { current().groupChat!!.replyMode == GroupReplyMode.ROUND_ROBIN }
            assertEquals(4, current().groupChat!!.discussion.budget.maxTurns)
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("group_discussion_summary").fetchSemanticsNodes().isNotEmpty()
            }

            // 2. Run bounded ROUND_ROBIN (2 cycles x 3 members capped at 4 turns -> A, B, C, A)
            val rrStart = fixture.requests.size
            sendAndWait("G07 轮询主题：请依次发表观点")
            val rrReqs = fixture.requests.drop(rrStart)
            assertEquals(listOf("A", "B", "C", "A"), rrReqs.map(Fixture::speaker))
            assertEquals(GroupDiscussionStopReason.TURN_LIMIT_REACHED, discussionState()?.stopReason)
            assertEquals(4, discussionState()?.turnsCompleted)
            assertEquals(4, discussionState()?.requestsUsed)
            assertEquals(2_000, discussionState()?.tokensUsed)
            val rrReplies = current().currentMessages.takeLast(4)
            assertEquals(listOf(a.id, b.id, c.id, a.id), rrReplies.map { it.groupSpeakerId })
            val rrDecisions = rrReplies.map { msg ->
                msg.annotations.filterIsInstance<UIMessageAnnotation.GroupTurnDecision>().single()
            }
            assertTrue(rrDecisions.all { it.mode == GROUP_DECISION_MODE_ROUND_ROBIN })
            assertEquals(listOf(1, 2, 3, 4), rrDecisions.map { it.turnIndex })
            assertEquals(listOf(1, 1, 1, 2), rrDecisions.map { it.roundIndex })
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("group_discussion_status_bar").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("group_turn_decision_badge").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot(output, "g07-round-robin-finished.png")
            activate("group_discussion_dismiss")
            pumpUntil { discussionState() == null }

            // 3. Configure MODERATED via real UI sheet (moderator = G07A, canSpeak + closingSummary)
            activate("group_reply_moderated")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("group_discussion_sheet").fetchSemanticsNodes().isNotEmpty()
            }
            activate("group_discussion_mod_${a.id}")
            compose.onNodeWithTag("group_discussion_max_turns").performScrollTo().performTextReplacement("6")
            compose.onNodeWithTag("group_discussion_max_requests").performScrollTo().performTextReplacement("12")
            compose.onNodeWithTag("group_discussion_max_tokens").performScrollTo().performTextReplacement("50000")
            screenshot(output, "g07-moderated-sheet.png")
            activate("group_discussion_save")
            pumpUntil { current().groupChat!!.replyMode == GroupReplyMode.MODERATED }
            assertEquals(a.id, current().groupChat!!.discussion.moderatorId)

            // Script moderator: 1 invalid response (retry once) -> B -> C -> finish (with closing summary by A)
            fixture.moderatorResponses.clear()
            fixture.moderatorResponses.add("not-json-let-bob-speak")
            fixture.moderatorResponses.add("""{"action":"speak","next_speaker_id":"${b.id}","reason":"请 Bob 先提出实现方案","focus":"给出接口草案"}""")
            fixture.moderatorResponses.add("""{"action":"speak","next_speaker_id":"${c.id}","reason":"请 Carol 补充风险评估","focus":"检查回退路径"}""")
            fixture.moderatorResponses.add("""{"action":"finish","reason":"方案与风险均已收敛"}""")

            val modStart = fixture.requests.size
            sendAndWait("G07 主持主题：请讨论发布方案")
            val modReqs = fixture.requests.drop(modStart)
            assertEquals(listOf("MOD", "MOD", "B", "MOD", "C", "MOD", "A"), modReqs.map(Fixture::speaker))
            // Second moderator call must include correction hint; B's request must include advisory focus; no tools anywhere
            assertTrue(modReqs[1].toString().contains("Previous output was rejected"))
            assertTrue(modReqs[2].toString().contains("给出接口草案"))
            modReqs.forEach { payload -> assertTrue(payload["tools"]?.jsonArray.isNullOrEmpty()) }

            assertEquals(GroupDiscussionStopReason.MODERATOR_FINISHED, discussionState()?.stopReason)
            assertEquals(3, discussionState()?.turnsCompleted)
            assertEquals(7, discussionState()?.requestsUsed)
            val modReplies = current().currentMessages.takeLast(3)
            assertEquals(listOf(b.id, c.id, a.id), modReplies.map { it.groupSpeakerId })
            val modDecisions = modReplies.map { msg ->
                msg.annotations.filterIsInstance<UIMessageAnnotation.GroupTurnDecision>().single()
            }
            assertEquals(
                listOf(GROUP_DECISION_MODE_MODERATED, GROUP_DECISION_MODE_MODERATED, GROUP_DECISION_MODE_MODERATED_SUMMARY),
                modDecisions.map { it.mode },
            )
            assertEquals("请 Bob 先提出实现方案", modDecisions[0].reason)
            assertEquals("请 Carol 补充风险评估", modDecisions[1].reason)
            assertEquals("方案与风险均已收敛", modDecisions[2].reason)
            assertTrue(modDecisions.all { it.decidedById == a.id && it.decidedByName == "G07A" })
            screenshot(output, "g07-moderated-finished.png")

            // 4. Token budget hard cap stops discussion cleanly
            chat.updateGroupReplySelection(
                id,
                current().groupChat!!.copy(
                    replyMode = GroupReplyMode.ROUND_ROBIN,
                    discussion = GroupDiscussionConfig(
                        roundRobinCycles = 2,
                        budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 12, maxTotalTokens = 4_000, maxDurationSeconds = 120),
                    ),
                ),
            )
            fixture.promptTokensPerCall.set(1_800)
            fixture.completionTokensPerCall.set(600) // 2400 tokens per call -> 2 calls = 4800 >= 4000
            val tokenStart = fixture.requests.size
            sendAndWait("G07 Token 预算上限测试")
            assertEquals(listOf("A", "B"), fixture.requests.drop(tokenStart).map(Fixture::speaker))
            assertEquals(GroupDiscussionStopReason.TOKEN_LIMIT_REACHED, discussionState()?.stopReason)
            assertEquals(2, discussionState()?.turnsCompleted)
            fixture.promptTokensPerCall.set(400)
            fixture.completionTokensPerCall.set(100)

            // 5. Moderator invalid JSON twice fails closed with 0 member replies
            chat.updateGroupReplySelection(
                id,
                current().groupChat!!.copy(
                    replyMode = GroupReplyMode.MODERATED,
                    discussion = GroupDiscussionConfig(
                        moderatorId = a.id,
                        budget = GroupDiscussionBudget(maxTurns = 4, maxRequests = 8, maxTotalTokens = 30_000, maxDurationSeconds = 120),
                    ),
                ),
            )
            fixture.moderatorResponses.clear()
            fixture.moderatorResponses.add("""{"action":{},"reason":"malformed field"}""")
            fixture.moderatorResponses.add("""{"action":"speak","next_speaker_id":"G07B","reason":"name guess"}""")
            val invalidStart = fixture.requests.size
            sendAndWait("G07 主持非法输出拒绝对话")
            assertEquals(listOf("MOD", "MOD"), fixture.requests.drop(invalidStart).map(Fixture::speaker))
            assertEquals(GroupDiscussionStopReason.MODERATOR_ERROR, discussionState()?.stopReason)
            assertEquals(0, discussionState()?.turnsCompleted)

            // 6. Real UI Stop button terminates active discussion immediately without waking later members
            chat.updateGroupReplySelection(
                id,
                current().groupChat!!.copy(
                    replyMode = GroupReplyMode.ROUND_ROBIN,
                    discussion = GroupDiscussionConfig(
                        roundRobinCycles = 2,
                        budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 12, maxTotalTokens = 40_000, maxDurationSeconds = 120),
                    ),
                ),
            )
            val stopStart = fixture.requests.size
            val holdGate = fixture.holdNextSpeaker()
            withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text("G07 讨论中途停止测试")))
            }
            pumpUntil {
                fixture.requests.size > stopStart &&
                    discussionState()?.active == true &&
                    compose.onAllNodesWithTag("group_discussion_stop").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot(output, "g07-active-before-stop.png")
            activate("group_discussion_stop")
            holdGate.countDown()
            idle(chat, id)
            assertEquals(listOf("A"), fixture.requests.drop(stopStart).map(Fixture::speaker))
            assertEquals(GroupDiscussionStopReason.USER_STOPPED, discussionState()?.stopReason)
            assertFalse(discussionState()?.active == true)

            // 7. Member HTTP 503 error immediately stops discussion without waking B/C
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = GroupModelOverride(failing.id)) }
            val failStart = fixture.requests.size
            sendAndWait("G07 成员报错阻断后续成员")
            assertEquals(listOf("A"), fixture.requests.drop(failStart).map(Fixture::speaker))
            assertEquals(GroupDiscussionStopReason.MEMBER_ERROR, discussionState()?.stopReason)
            chat.errors.value.filter { it.conversationId == id }.forEach { chat.dismissError(it.id) }
            chat.updateGroupMemberOverrides(id, a.id) { it.copy(model = null) }
            withContext(Dispatchers.Main) { chat.stopGeneration(id) }

            // 8. Persist final MODERATED config, verify JSON archive round-trip, Activity recreate, and save cold-restart snapshot
            val finalDiscussion = GroupDiscussionConfig(
                moderatorId = a.id,
                moderatorCanSpeak = true,
                moderatorClosingSummary = true,
                budget = GroupDiscussionBudget(maxTurns = 5, maxRequests = 12, maxTotalTokens = 50_000, maxDurationSeconds = 150),
            )
            chat.updateGroupReplySelection(
                id,
                current().groupChat!!.copy(replyMode = GroupReplyMode.MODERATED, discussion = finalDiscussion),
            )
            val stored = requireNotNull(repo.getConversationById(id))
            val imported = ConversationSerializer.parse(ConversationSerializer.toJson(stored)).remapForImport(b.id)
            repo.insertConversation(imported)
            val persistedImport = requireNotNull(repo.getConversationById(imported.id))
            assertEquals(stored.groupChat, persistedImport.groupChat)
            assertEquals(
                stored.currentMessages.flatMap { it.annotations.filterIsInstance<UIMessageAnnotation.GroupTurnDecision>() },
                persistedImport.currentMessages.flatMap { it.annotations.filterIsInstance<UIMessageAnnotation.GroupTurnDecision>() },
            )
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(stored))
            File(output, "fixture-settings.json").writeText(
                buildJsonObject {
                    put("providers", JsonInstant.encodeToJsonElement<List<ProviderSetting>>(listOf(provider)))
                    put("assistants", JsonInstant.encodeToJsonElement(assistants))
                }.toString(),
            )
            activity.recreate()
            compose.waitUntil(15_000) {
                compose.onAllNodesWithTag("group_discussion_summary").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot(output, "g07-after-recreate.png")
            assertEquals(GroupReplyMode.MODERATED, current().groupChat!!.replyMode)
            assertEquals(finalDiscussion, current().groupChat!!.discussion)
            File(output, "passed").writeText(
                "PASS: G07 round-robin UI/cap/annotations; moderated routing/retry/summary/isolation; token cap; invalid fail-closed; UI stop; member failure; archive/recreate",
            )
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

    @Test
    fun actualRetriesRespectRequestCapAndInflightStreamStopsAtActiveDeadline() = runBlocking {
        val context = ready()
        val store = GlobalContext.get().get<SettingsStore>()
        val chat = GlobalContext.get().get<ChatService>()
        val before = store.settingsFlow.value
        val fixture = Fixture()
        val model = Model(modelId = "g07-fixture", contextLength = 16_000)
        val failing = model.copy(id = Uuid.random(), modelId = "g07-fail")
        val provider = ProviderSetting.OpenAI(name = "G07 budget fixture", apiKey = "fixture-only",
            baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model, failing))
        val assistants = listOf("A", "B").map { who ->
            Assistant(name = "G07$who", chatModelId = failing.id, fallbackChatModelId = model.id,
                systemPrompt = "G07_PERSONA_$who", streamOutput = true, enableMemory = false)
        }
        var groupId: Uuid? = null
        try {
            store.update { it.copy(providers = listOf(provider), assistants = assistants, assistantId = assistants.first().id,
                chatModelId = model.id, fastModelId = model.id, fallbackChatModelId = null,
                autoCompressEnabled = false, enableAutoTitle = false, enableSuggestion = false,
                retrySetting = RetrySetting(enabled = true, delaysSeconds = listOf(0, 0))) }
            val id = withContext(Dispatchers.Main) {
                chat.createGroupConversation("G07 实际请求预算修复", assistants.map { it.id }).also { chat.ensureConversationLoaded(it) }
            }
            groupId = id
            suspend fun configure(budget: GroupDiscussionBudget) {
                chat.updateGroupReplySelection(id, chat.getConversationFlow(id).value.groupChat!!.copy(
                    replyMode = GroupReplyMode.ROUND_ROBIN,
                    discussion = GroupDiscussionConfig(roundRobinCycles = 2, budget = budget)))
            }
            suspend fun send(text: String) = withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text(text)))
            }
            configure(GroupDiscussionBudget(maxRequests = 1))
            send("G07 request cap with retry and fallback")
            idle(chat, id)
            assertEquals(1, fixture.requests.size)
            assertEquals(GroupDiscussionStopReason.REQUEST_LIMIT_REACHED, chat.observeGroupDiscussionState(id).value?.stopReason)
            assertEquals(1, chat.observeGroupDiscussionState(id).value?.requestsUsed)

            assistants.forEach { assistant -> chat.updateGroupMemberOverrides(id, assistant.id) { it.copy(model = GroupModelOverride(model.id)) } }
            configure(GroupDiscussionBudget(maxDurationSeconds = 15))
            val startedAt = android.os.SystemClock.elapsedRealtime()
            val gate = fixture.holdNextSpeaker()
            send("G07 active deadline while streaming")
            idle(chat, id)
            val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
            gate.countDown()
            assertEquals(2, fixture.requests.size) // No second member and no retry/fallback after timeout.
            assertEquals(GroupDiscussionStopReason.DURATION_LIMIT_REACHED, chat.observeGroupDiscussionState(id).value?.stopReason)
            assertFalse(chat.observeGroupDiscussionState(id).value?.active == true)
            assertTrue("deadline elapsed=$elapsed", elapsed in 14_000..25_000)
            File(context.filesDir, "group-g07/budget-fixes-passed").apply { parentFile?.mkdirs() }
                .writeText("PASS: actual retry/fallback request cap; inflight stream duration cancellation (${elapsed}ms)")
        } finally {
            fixture.close()
            groupId?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            store.update { before }
        }
    }

    @Test
    fun coldRestartPreservesDiscussionConfigAnnotationsAndDoesNotAutoResume() = runBlocking {
        val context = ready()
        val output = File(context.filesDir, "group-g07")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val repo = GlobalContext.get().get<ConversationRepository>()
        val chat = GlobalContext.get().get<ChatService>()
        val stored = requireNotNull(repo.getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.messageNodes, stored.messageNodes)
        // Cold restart must never auto-resume an in-memory discussion
        assertNull(chat.observeGroupDiscussionState(stored.id).value)

        val fixture = JsonInstant.parseToJsonElement(File(output, "fixture-settings.json").readText()).jsonObject
        val store = GlobalContext.get().get<SettingsStore>()
        val before = store.settingsFlow.value
        try {
            store.update {
                it.copy(
                    providers = JsonInstant.decodeFromJsonElement(fixture.getValue("providers")),
                    assistants = JsonInstant.decodeFromJsonElement(fixture.getValue("assistants")),
                )
            }
            launch(context, stored.id).use {
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithTag("group_discussion_summary").fetchSemanticsNodes().isNotEmpty()
                }
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithTag("group_turn_decision_badge").fetchSemanticsNodes().isNotEmpty()
                }
                assertNull(chat.observeGroupDiscussionState(stored.id).value)
                screenshot(output, "g07-cold-restart.png")
            }
            File(output, "restart-passed").writeText(
                "PASS: cold restart loaded G07 moderated config + decision badges with no auto-resume",
            )
        } finally {
            store.update { before }
        }
    }
}
