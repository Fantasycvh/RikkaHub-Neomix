package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.compression.GROUP_SUMMARY_FORMAT
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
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
import java.net.HttpURLConnection
import java.net.URL
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupChatCompressionDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun ready(): android.content.Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded()
        return context
    }
    private suspend fun pumpUntil(timeout: Long = 120000, condition: suspend () -> Boolean) = withTimeout(timeout) {
        while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(10) }
    }
    @Test fun verifyPublicSummaryAutomaticRoundAndFailureBoundaries() = runBlocking {
        val context = ready()
        val config = JsonInstant.parseToJsonElement(File(context.filesDir, "g03-config.json").readText()).jsonObject
        val providers = JsonInstant.decodeFromJsonElement<List<ProviderSetting>>(config.getValue("providers"))
        val live = config.getValue("live").jsonPrimitive.boolean
        val control = config.getValue("controlUrl").jsonPrimitive.content
        suspend fun mode(name: String) = withContext(Dispatchers.IO) {
            val connection = URL("$control/$name").openConnection() as HttpURLConnection
            try { connection.connectTimeout = 5000; connection.readTimeout = 5000; connection.inputStream.use { it.readBytes() }; Unit }
            finally { connection.disconnect() }
        }
        val store = GlobalContext.get().get<SettingsStore>()
        val repo = GlobalContext.get().get<ConversationRepository>()
        val chat = GlobalContext.get().get<ChatService>()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "group-g03-${if (live) "live" else "fixture"}").apply { mkdirs() }
        val a = Assistant(name = "G03甲", chatModelId = providers[0].models.single().id, maxTokens = 512,
            streamOutput = false, systemPrompt = "G03_PERSONA_A. Give a short public response as participant A, within 40 Chinese characters.", enableMemory = false)
        val b = a.copy(id = Uuid.random(), name = "G03乙", chatModelId = providers[1].models.single().id,
            systemPrompt = "G03_PERSONA_B. Give a short public response as participant B, within 40 Chinese characters.")
        val events = mutableListOf<String>()
        fun event(text: String) { events += text; File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString()) }
        suspend fun seeded(name: String, count: Int = 20): Uuid {
            val id = withContext(Dispatchers.Main) { chat.createGroupConversation(name, listOf(a.id, b.id)) }
            val created = chat.getConversationFlow(id).value
            val base = created.copy(upstreamConfig = created.upstreamConfig!!.copy(groupChat = created.groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER)))
            var parent: Uuid? = null
            val nodes = (0 until count).map { index ->
                val actor = if (index % 3 == 1) a else b
                val text = if (index % 3 == 0) "用户要求：比较红色与蓝色方案，保留分歧。" else "${actor.name}的公开观点：${if (actor.id == a.id) "红色" else "蓝色"}方案更好。"
                val message = if (index % 3 == 0) UIMessage.user(text.repeat(22)) else UIMessage(role = MessageRole.ASSISTANT,
                    modelId = actor.chatModelId, groupSpeakerId = actor.id, groupSpeakerName = actor.name,
                    parts = listOf(UIMessagePart.Text(text.repeat(22)), UIMessagePart.Reasoning(reasoning = "G03_SECRET_REASONING")))
                message.toMessageNode().copy(parentId = parent).also { parent = it.id }
            }
            withContext(Dispatchers.Main) { chat.saveConversation(id, base.copy(messageNodes = nodes, activeLeafNodeId = nodes.last().id)) }
            return id
        }
        suspend fun idle(id: Uuid) = pumpUntil { chat.getGenerationJobStateFlow(id).first() == null }
        var activity: ActivityScenario<RouteActivity>? = null
        try {
            store.update { it.copy(providers = providers, assistants = listOf(a, b), assistantId = a.id,
                chatModelId = requireNotNull(a.chatModelId), compressModelId = providers[0].models.single().id,
                fallbackChatModelId = null, autoCompressEnabled = false, pruneCompressedPrefix = true,
                autoCompressRetainPercent = 10, autoCompressTargetTokens = 512,
                enableAutoTitle = false, enableSuggestion = false, retrySetting = RetrySetting(enabled = false)) }
            val manual = seeded("G03_MANUAL")
            val original = chat.getConversationFlow(manual).value
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", manual.toString()))
            compose.waitUntil(30000) { compose.onAllNodesWithTag("group_compress_open").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_compress_open").performScrollTo().performClick()
            compose.onNodeWithTag("group_compress_preview").performScrollTo().performClick()
            compose.waitUntil(30000) { runCatching { compose.onNodeWithTag("group_compress_confirm").assertIsEnabled(); true }.getOrDefault(false) }
            compose.mainClock.advanceTimeBy(500); compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            File(output, "manual-preview.png").outputStream().use {
                requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compose.onNodeWithTag("group_compress_confirm").performScrollTo().performClick()
            pumpUntil { chat.getConversationFlow(manual).value.activeCompression() != null }
            pumpUntil { !chat.compressionStates.value.containsKey(manual) }
            val compressed = chat.getConversationFlow(manual).value
            assertEquals(original.messageNodes, compressed.messageNodes) // prune setting must not delete group history
            assertTrue(compressed.activeCompression()!!.content.contains(GROUP_SUMMARY_FORMAT))
            assertFalse(compressed.activeCompression()!!.content.contains("G03_SECRET"))
            withContext(Dispatchers.Main) {
                assertTrue(chat.updateCompressionSummaryContent(manual, compressed.activeCompression()!!.id, "Readable edited public positions"))
                val edited = chat.getConversationFlow(manual).value.activeCompression()!!.content
                assertTrue(edited.contains(GROUP_SUMMARY_FORMAT))
                assertEquals("Readable edited public positions", app.androidrik.rikkahub.data.ai.compression.groupSummaryBody(edited))
                assertTrue(chat.updateCompressionSummaryContent(manual, compressed.activeCompression()!!.id, compressed.activeCompression()!!.content))
            }
            val persisted = requireNotNull(repo.getConversationById(manual)!!.activeCompression())
            assertEquals(compressed.activeCompression()!!.content, persisted.content)
            assertEquals(compressed.activeCompression()!!.areaFingerprint, persisted.areaFingerprint)
            assertEquals(compressed.activeCompression()!!.createdAt.toEpochMilli(), persisted.createdAt.toEpochMilli())
            val archive = ConversationSerializer.parse(ConversationSerializer.toJson(compressed)).remapForImport(b.id)
            assertNotNull(archive.activeCompression()); assertEquals(compressed.activeCompression()!!.content, archive.activeCompression()!!.content)
            event("manual UI preview, checkpoint persisted, original tree intact despite prune=true, archive remap valid")
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(compressed))
            File(output, "conversation-id").writeText(manual.toString())
            // Exercise the real group projection for each provider after compression.
            withContext(Dispatchers.Main) { chat.updateGroupChat(manual, compressed.groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER)) }
            withContext(Dispatchers.Main) { chat.sendMessage(manual, listOf(UIMessagePart.Text("G03_AFTER 请各用一句话说明双方分歧。"))) }
            idle(manual)
            assertTrue(chat.errors.value.filter { it.conversationId == manual }.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == manual })
            assertEquals(listOf(a.id, b.id), chat.getConversationFlow(manual).value.currentMessages.takeLast(2).map { it.groupSpeakerId })
            event("both members completed real requests using shared summary")
            activity?.close(); activity = null
            if (!live) {
                val oldReply = original.currentMessages[1]
                withContext(Dispatchers.Main) { chat.regenerateAtMessage(manual, oldReply, ChatService.RegenerateScope.THIS_ONLY) }
                idle(manual)
                val regenerated = chat.getConversationFlow(manual).value
                val candidate = regenerated.getMessageNodeByMessageId(oldReply.id)!!
                assertEquals(2, candidate.messages.size)
                assertEquals(oldReply, candidate.messages.first())
                assertEquals(a.id, candidate.currentMessage.groupSpeakerId)
                assertNull(regenerated.activeCompression())
                withContext(Dispatchers.Main) { chat.saveConversation(manual, compressed) }
                withContext(Dispatchers.Main) { chat.continueMessage(manual) }
                idle(manual)
                assertEquals(a.id, chat.getConversationFlow(manual).value.currentMessages.last().groupSpeakerId)
                assertNotNull(chat.getConversationFlow(manual).value.activeCompression())
                event("THIS_ONLY preserves old candidate and speaker, invalidates covered summary; continuation retains valid boundary")
                val summary = compressed.activeCompression()!!
                withContext(Dispatchers.Main) { assertTrue(chat.deleteCompressionCheckpoint(manual, summary.id)) }
                assertNull(chat.getConversationFlow(manual).value.activeCompression())
                event("checkpoint revert restores original request history")
                mode("fail")
                val failed = seeded("G03_FAIL")
                val failure = withContext(Dispatchers.Main) { chat.compressToCheckpoint(failed, 1200, retainRatio = .1, followModel = providers[0].models.single()) }
                assertTrue(failure.isFailure); assertNull(repo.getConversationById(failed)!!.activeCompression())
                event("blank summary failure did not commit truncation fallback")
                mode("hold")
                val cancelled = seeded("G03_CANCEL")
                val beforeCancel = chat.getConversationFlow(cancelled).value
                withContext(Dispatchers.Main) {
                    chat.startManualCompression(app.androidrik.rikkahub.service.ManualCompressionParams(
                        conversationId = cancelled, windowTokens = 1200, retainRatio = .1, followModel = providers[0].models.single()))
                }
                pumpUntil { chat.compressionStates.value.containsKey(cancelled) }
                delay(1000)
                withContext(Dispatchers.Main) { chat.regenerateAtMessage(cancelled, beforeCancel.currentMessages[1], ChatService.RegenerateScope.THIS_ONLY) }
                assertEquals(beforeCancel.messageNodes, chat.getConversationFlow(cancelled).value.messageNodes)
                withContext(Dispatchers.Main) { chat.cancelManualCompression(cancelled) }
                pumpUntil { !chat.compressionStates.value.containsKey(cancelled) }; mode("release")
                assertNull(repo.getConversationById(cancelled)!!.activeCompression())
                event("manual compression rejects concurrent regeneration; cancellation did not commit checkpoint")
                mode("normal")
                store.update { it.copy(autoCompressEnabled = true) }
                val automatic = seeded("G03_AUTO")
                withContext(Dispatchers.Main) { chat.updateGroupChat(automatic, chat.getConversationFlow(automatic).value.groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER)) }
                withContext(Dispatchers.Main) { chat.sendMessage(automatic, listOf(UIMessagePart.Text("G03_AUTO 请给出下一步。"))) }
                idle(automatic)
                assertNotNull(chat.getConversationFlow(automatic).value.activeCompression())
                assertTrue(chat.errors.value.filter { it.conversationId == automatic }.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == automatic })
                assertEquals(listOf(a.id, b.id), chat.getConversationFlow(automatic).value.currentMessages.takeLast(2).map { it.groupSpeakerId })
                event("automatic compression completed before mixed-window two-member round")
                mode("fail")
                val autoFailed = seeded("G03_AUTO_FAIL")
                val oldCount = chat.getConversationFlow(autoFailed).value.currentMessages.size
                withContext(Dispatchers.Main) { chat.sendMessage(autoFailed, listOf(UIMessagePart.Text("G03_AUTO_FAIL"))) }
                idle(autoFailed)
                assertEquals(oldCount + 1, chat.getConversationFlow(autoFailed).value.currentMessages.size)
                assertNull(chat.getConversationFlow(autoFailed).value.activeCompression())
                assertTrue(chat.getMessageQueueFlow(autoFailed).value.paused)
                event("automatic failure pauses without starting any member")
                mode("normal")
                val between = seeded("G03_BETWEEN", 2)
                withContext(Dispatchers.Main) { chat.updateGroupChat(between, chat.getConversationFlow(between).value.groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER)) }
                withContext(Dispatchers.Main) { chat.sendMessage(between, listOf(UIMessagePart.Text("G03_BETWEEN"))) }
                idle(between)
                assertEquals(a.id, chat.getConversationFlow(between).value.currentMessages.last().groupSpeakerId)
                assertTrue(chat.errors.value.any { it.conversationId == between })
                assertNull(chat.getConversationFlow(between).value.activeCompression())
                event("oversized first reply stops next member without moving compression boundary mid-round")
                mode("hold")
                val stopped = seeded("G03_AUTO_STOP")
                val stopCount = chat.getConversationFlow(stopped).value.currentMessages.size
                withContext(Dispatchers.Main) { chat.sendMessage(stopped, listOf(UIMessagePart.Text("G03_AUTO_STOP"))) }
                delay(1500)
                withContext(Dispatchers.Main) { chat.stopGeneration(stopped) }
                idle(stopped); mode("release")
                assertNull(chat.getConversationFlow(stopped).value.activeCompression())
                assertEquals(stopCount + 1, chat.getConversationFlow(stopped).value.currentMessages.size)
                event("stop during pre-round compression starts no member and leaves no checkpoint")
                // Restore the saved manual checkpoint for a separate force-stop/restart method.
                withContext(Dispatchers.Main) { chat.saveConversation(manual, compressed) }
                repo.addCompressionCheckpoint(summary.copy(id = 0))
            }
            File(output, "passed").writeText("PASS")
        } finally { activity?.close(); store.update { before } }
    }

    @Test fun verifyColdStartSummaryAndWindow() = runBlocking {
        val context = ready()
        val config = JsonInstant.parseToJsonElement(File(context.filesDir, "g03-config.json").readText()).jsonObject
        val mode = if (config.getValue("live").jsonPrimitive.boolean) "live" else "fixture"
        val output = File(context.filesDir, "group-g03-$mode")
        val id = Uuid.parse(File(output, "conversation-id").readText())
        val conversation = GlobalContext.get().get<ConversationRepository>().getConversationById(id)!!
        assertNotNull(conversation.activeCompression())
        assertTrue(conversation.activeCompression()!!.content.contains(GROUP_SUMMARY_FORMAT))
        assertTrue(conversation.requestWindowMessages().size < conversation.currentMessages.size)
        assertFalse(conversation.activeCompression()!!.content.contains("G03_SECRET"))
        File(output, "restart-passed").writeText("PASS")
    }
}
