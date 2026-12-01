package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.content.Context
import android.os.ParcelFileDescriptor
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import app.androidrik.rikkahub.R
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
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
import kotlin.uuid.Uuid

/** Full production ChatPage/DI on a guarded disposable app; live credentials stay in the host proxy. */
@RunWith(AndroidJUnit4::class)
class GroupChatDeviceAcceptanceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun launchChat(context: Context, id: Uuid): ActivityScenario<RouteActivity> {
        // Some OEMs deny a test process's background Activity start. Use an explicit shell
        // foreground launch before ActivityScenario takes ownership, without changing ROM policy.
        val command = "am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId $id"
        ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
        ).use { it.readBytes() }
        return ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", id.toString()))
    }

    @Test fun verifyColdRestartAndMemberOrder() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val mode = InstrumentationRegistry.getArguments().getString("mode") ?: "live"
        require(mode in listOf("live", "fixture"))
        val output = File(context.filesDir, "group-chat-$mode")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val koin = GlobalContext.get()
        val repo = koin.get<ConversationRepository>()
        val stored = requireNotNull(repo.getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.currentMessages, stored.currentMessages)
        val group = requireNotNull(stored.groupChat)
        val store = koin.get<SettingsStore>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        // Render the persisted synthetic chat offline. No real credentials or network are needed.
        val model = Model(id = requireNotNull(stored.currentMessages.first { it.groupSpeakerId != null }.modelId), modelId = "deepseek-flash")
        val provider = ProviderSetting.OpenAI(name = "Offline persisted chat", baseUrl = "http://127.0.0.1:9", models = listOf(model))
        val members = group.members.map { Assistant(id = it.assistantId, name = it.name, chatModelId = model.id) }
        val chat = koin.get<ChatService>()
        var activity: ActivityScenario<RouteActivity>? = null
        fun screenshot(name: String) {
            compose.mainClock.advanceTimeBy(300)
            compose.waitForIdle()
            File(output, name).outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        try {
            store.update { it.copy(providers = listOf(provider), assistants = members, assistantId = members.first().id,
                chatModelId = model.id, enableAutoTitle = false, enableSuggestion = false) }
            activity = launchChat(context, stored.id)
            compose.waitUntil(30_000) { compose.onAllNodesWithText("依次回复").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("依次回复").assertIsDisplayed()
            screenshot("cold-restart.png")
            compose.onNodeWithText("成员").performScrollTo().performClick()
            compose.onAllNodesWithText("上移")[1].performClick()
            screenshot("members.png")
            compose.onNodeWithText("保存").performScrollTo().performClick()
            withTimeout(10_000) { chat.getConversationFlow(stored.id).first { it.groupChat?.members?.map { member -> member.assistantId } == members.map { it.id }.reversed() } }
            assertEquals(group.selectedSpeakerId, chat.getConversationFlow(stored.id).value.groupChat!!.selectedSpeakerId)
            assertEquals(stored.currentMessages, requireNotNull(repo.getConversationById(stored.id)).currentMessages)
            File(output, "restart-passed").writeText("PASS: process cold restart preserved complete group config and transcript; member sheet reordered roster without changing speaker or history")
        } finally {
            chat.updateGroupChat(stored.id, group)
            activity?.close()
            store.update { before }
        }
    }

    @Test fun createPointOrderStopRetryAndExport() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val config = JsonInstant.parseToJsonElement(File(context.filesDir, "group-model-provider.json").readText()).jsonObject
        val provider = JsonInstant.decodeFromJsonElement<ProviderSetting>(config.getValue("provider"))
        val model = provider.models.single()
        val live = config["live"]?.jsonPrimitive?.boolean == true
        val prefix = if (live) "live" else "fixture"
        val output = File(context.filesDir, "group-chat-$prefix").apply { mkdirs() }
        val events = mutableListOf<String>()
        fun event(text: String) { events += text; File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString()) }
        fun screenshot(name: String) { compose.waitForIdle(); File(output, name).outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        } }
        val a = Assistant(name = "验收甲", chatModelId = model.id, streamOutput = true, enableMemory = true,
            reasoningLevel = ReasoningLevel.OFF, maxTokens = 768,
            systemPrompt = "ACCEPTANCE_A. You are Alice, a reading-club planner. Begin every reply with ALPHA. Speak only as Alice, never impersonate another participant. For STOP_PROBE, follow the user's counting task, one number per line until your output budget is exhausted.",
            presetMessages = listOf(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("GROUP_PRIVATE_PRESET_A")))))
        val b = Assistant(name = "验收乙", chatModelId = model.id, streamOutput = false, enableMemory = true,
            reasoningLevel = ReasoningLevel.OFF, maxTokens = 768,
            systemPrompt = "ACCEPTANCE_B. You are Bob, a concise reading-club reviewer. Begin every reply with BETA. Speak only as Bob, never impersonate another participant.")
        val chat = koin.get<ChatService>()
        val repo = koin.get<ConversationRepository>()
        var activity: ActivityScenario<RouteActivity>? = null
        var id: Uuid? = null
        suspend fun idle(group: Uuid) = withTimeout(120_000) { chat.getGenerationJobStateFlow(group).first { it == null } }
        suspend fun replyAfter(group: Uuid, oldCount: Int) {
            withTimeout(120_000) { chat.getConversationFlow(group).first { it.currentMessages.count { m -> m.role == MessageRole.ASSISTANT } > oldCount } }
            idle(group)
            assertTrue(chat.errors.value.filter { it.conversationId == group }.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == group })
        }
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun sendUi(text: String, expectedAdditional: Int) {
            val count = current().currentMessages.count { it.role == MessageRole.ASSISTANT }
            compose.onNodeWithTag("chat_input").performTextInput(text)
            compose.onNodeWithTag("chat_send_button").performClick()
            replyAfter(requireNotNull(id), count)
            assertEquals(count + expectedAdditional, current().currentMessages.count { it.role == MessageRole.ASSISTANT })
        }
        try {
            event("settings loaded; preparing isolated profile")
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = a.id,
                chatModelId = model.id, fastModelId = model.id, fallbackChatModelId = null,
                enableAutoTitle = false, enableSuggestion = false) }
            withTimeout(10_000) { store.settingsFlow.first { it.assistantId == a.id } }
            event("isolated profile ready")
            koin.get<MemoryRepository>().addMemory(a.id.toString(), "GROUP_PRIVATE_MEMORY_A")
            koin.get<MemoryRepository>().addMemory(b.id.toString(), "GROUP_PRIVATE_MEMORY_B")
            val privateChat = Conversation.ofId(Uuid.random(), b.id).mergeGenerationMessages(listOf(
                UIMessage.user("GROUP_PRIVATE_HISTORY_B"), UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("private")))))
            repo.insertConversation(privateChat)
            event("private synthetic canaries seeded")
            val entry = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(a.id, "验收入口")) }
            event("launching full RouteActivity")
            activity = launchChat(context, entry)
            compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("More").performClick()
            compose.onNodeWithText("新建多助手群聊").performClick()
            val title = "群聊验收-$prefix-${System.currentTimeMillis()}"
            compose.onNode(hasSetTextAction() and hasText("群聊名称（可选）")).performTextInput(title)
            compose.onNodeWithText("＋ 验收甲").performClick()
            compose.onNodeWithText("＋ 验收乙").performClick()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.onNodeWithText("创建群聊").performScrollTo().performClick()
            id = withTimeout(15_000) { repo.getConversationsOfAssistant(a.id).first { rows -> rows.any { it.title == title } }.first { it.title == title }.id }
            withTimeout(15_000) { chat.getConversationFlow(requireNotNull(id)).first { it.groupChat != null } }
            assertTrue(current().currentMessages.isEmpty())
            compose.onNodeWithText("点名回复").assertIsDisplayed()
            event("UI created fresh group without preset/private history")
            sendUi("请给周末读书活动提一个具体建议，限40字。", 1)
            assertEquals(a.id, current().currentMessages.last().groupSpeakerId)
            assertTrue(current().currentMessages.last().toText().contains("ALPHA"))
            event("streaming Alice replied under her own identity")
            compose.onNodeWithText("验收乙").performClick()
            withTimeout(10_000) { chat.getConversationFlow(requireNotNull(id)).first { it.groupChat?.selectedSpeakerId == b.id } }
            sendUi("评价前一位ALPHA的建议，并提一句改进；必须引用ALPHA，限60字。", 1)
            assertEquals(b.id, current().currentMessages.last().groupSpeakerId)
            assertTrue(current().currentMessages.last().toText().contains("BETA"))
            assertTrue(current().currentMessages.last().toText().contains("ALPHA"))
            event("nonstreaming Bob read Alice's public answer and replied separately")
            compose.onNodeWithText("依次回复").performClick()
            withTimeout(10_000) { chat.getConversationFlow(requireNotNull(id)).first { it.groupChat?.replyMode == GroupReplyMode.IN_ORDER } }
            sendUi("请各说一句如何分工。每位限40字，不要代写其他成员的回复。", 2)
            assertEquals(listOf(a.id, b.id), current().currentMessages.takeLast(2).map { it.groupSpeakerId })
            screenshot("ordered.png")
            event("one ordered round produced two separate same-model speaker messages")
            val users = current().currentMessages.count { it.role == MessageRole.USER }
            val replies = current().currentMessages.count { it.role == MessageRole.ASSISTANT }
            compose.onNodeWithText("让 TA 发言").performClick()
            replyAfter(requireNotNull(id), replies)
            assertEquals(b.id, current().currentMessages.last().groupSpeakerId)
            assertEquals(users, current().currentMessages.count { it.role == MessageRole.USER })
            val firstA = current().currentMessages.first { it.groupSpeakerId == a.id }
            val nodeId = current().messageNodes.first { node -> node.messages.any { it.id == firstA.id } }.id
            withContext(Dispatchers.Main) { chat.regenerateAtMessage(requireNotNull(id), firstA, ChatService.RegenerateScope.THIS_ONLY) }
            withTimeout(120_000) { chat.getConversationFlow(requireNotNull(id)).first { conv -> conv.messageNodes.first { it.id == nodeId }.messages.size > 1 } }
            idle(requireNotNull(id))
            assertEquals(a.id, current().messageNodes.first { it.id == nodeId }.currentMessage.groupSpeakerId)
            assertEquals(b.id, current().groupChat!!.selectedSpeakerId)
            event("retry targeted Alice although Bob remained selected; following branch preserved")
            val beforeBoundary = current().currentMessages.last().id
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("BOUNDARY_PROBE：每位只说一句读书活动安排。"))) }
            val completedBeforeStop = withTimeout(60_000) {
                while (true) {
                    val last = current().currentMessages.lastOrNull()
                    val generating = chat.getReplyMessageIdFlow(requireNotNull(id)).value
                    if (last?.groupSpeakerId == a.id && last.id != beforeBoundary && generating != null && generating != last.id && !last.finishIncomplete)
                        return@withTimeout last
                    delay(10)
                }
                error("unreachable")
            }
            withContext(Dispatchers.Main) { chat.stopGeneration(requireNotNull(id)) }
            idle(requireNotNull(id))
            assertEquals("Stopping the next member before output must preserve the completed previous reply", completedBeforeStop, current().currentMessages.last())
            assertTrue(chat.errors.value.none { it.conversationId == id })
            event("stopping between members did not mislabel or modify the preceding completed reply")
            val previousB = current().currentMessages.count { it.groupSpeakerId == b.id }
            val previousId = current().currentMessages.last().id
            compose.onNodeWithTag("chat_input").performTextInput("STOP_PROBE：从1一直数到10000，每个数字换行，立即开始，不要解释。")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            val sendBounds = compose.onNodeWithTag("chat_send_button").fetchSemanticsNode().boundsInWindow
            // Compose's synchronized click may wait until a continuously streaming UI is idle.
            // Capture the stable location before the request, then use real Android touch events.
            fun tapSend(x: Float = sendBounds.center.x, y: Float = sendBounds.center.y) {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0).let { motion ->
                        instrumentation.uiAutomation.injectInputEvent(motion, true)
                        motion.recycle()
                    }
                }
            }
            tapSend()
            withTimeout(60_000) { chat.getConversationFlow(requireNotNull(id)).first { conv -> conv.currentMessages.lastOrNull()?.let { it.id != previousId && it.groupSpeakerId == a.id && it.toText().isNotBlank() } == true } }
            // Advance the controlled Compose clock so loading/stop is actually rendered without
            // synchronizing against the entire ongoing network stream.
            compose.mainClock.advanceTimeBy(400)
            instrumentation.waitForIdleSync()
            assertTrue("Stop must be tapped during active streaming", chat.getGenerationJobStateFlow(requireNotNull(id)).first()?.isActive == true)
            assertEquals("Stop probe must still target Alice", current().currentMessages.last().id, chat.getReplyMessageIdFlow(requireNotNull(id)).value)
            fun stopBounds(node: AccessibilityNodeInfo?): Rect? {
                if (node == null) return null
                if (node.contentDescription?.toString()?.contains(context.getString(R.string.stop)) == true)
                    return Rect().also { node.getBoundsInScreen(it) }
                for (index in 0 until node.childCount) stopBounds(node.getChild(index))?.let { return it }
                return null
            }
            val stop = requireNotNull(stopBounds(instrumentation.uiAutomation.rootInActiveWindow)) { "Rendered stop button must exist" }
            event("tapping visible stop during live stream at ${stop.centerX()},${stop.centerY()}")
            tapSend(stop.exactCenterX(), stop.exactCenterY())
            idle(requireNotNull(id))
            delay(1200)
            assertEquals(previousB, current().currentMessages.count { it.groupSpeakerId == b.id })
            val stopped = current().currentMessages.last()
            assertEquals(a.id, stopped.groupSpeakerId)
            assertTrue(stopped.toText().isNotBlank())
            withContext(Dispatchers.Main) { chat.continueMessage(requireNotNull(id)) }
            withTimeout(10_000) { chat.getGenerationJobStateFlow(requireNotNull(id)).first { it != null } }
            idle(requireNotNull(id))
            assertEquals(stopped.id, current().currentMessages.last().id)
            assertEquals(a.id, current().currentMessages.last().groupSpeakerId)
            assertTrue("Continue must append actual text", current().currentMessages.last().toText().length > stopped.toText().length)
            assertTrue(chat.errors.value.none { it.conversationId == id })
            event("stop retained Alice partial and did not start Bob; continue retained message identity")
            val stored = requireNotNull(repo.getConversationById(requireNotNull(id)))
            assertEquals(current().groupChat, stored.groupChat)
            assertEquals(current().currentMessages.map { it.groupSpeakerId }, stored.currentMessages.map { it.groupSpeakerId })
            activity.recreate()
            compose.onNodeWithText("依次回复").assertIsDisplayed()
            screenshot("recreated.png")
            val md = exportToMarkdown(context, current(), current().currentMessages, store.settingsFlow.value).file
            val html = exportToHtml(context, current(), current().currentMessages, store.settingsFlow.value).file
            for (file in listOf(md, html)) {
                assertTrue(file.readText().contains("验收甲")); assertTrue(file.readText().contains("验收乙"))
                file.copyTo(File(output, file.extension.let { "export.$it" }), overwrite = true)
            }
            store.update { it.copy(assistants = listOf(a.copy(name = "甲已改名"))) }
            withContext(Dispatchers.Main) { chat.requestGroupReply(requireNotNull(id), b.id) }
            withTimeout(15_000) { chat.errors.first { rows -> rows.any { it.conversationId == id && "已删除" in it.error.message.orEmpty() } } }
            idle(requireNotNull(id))
            assertEquals("验收甲", current().currentMessages.first { it.groupSpeakerId == a.id }.groupSpeakerName)
            assertEquals(stopped.id, current().currentMessages.last().id)
            event("deleted member rejected without fallback; old speaker name snapshot survived rename")
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(current()))
            File(output, "passed").writeText("PASS: full ChatPage, create, point, serial, explicit turn, retry, stop, continue, persistence, recreate, export, deletion")
        } finally {
            if (activity != null) screenshot("final.png")
            id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            activity?.close()
            store.update { before }
        }
    }
}
