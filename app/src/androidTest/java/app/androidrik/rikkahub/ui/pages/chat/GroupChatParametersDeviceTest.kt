package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.effectiveContextLength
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
class GroupChatParametersDeviceTest {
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

    private fun screenshot(directory: File, name: String) {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(200)
        File(directory, name).outputStream().use {
            requireNotNull(instrumentation.uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun verifyOverridesUiRequestsQueueAndRetry() = runBlocking {
        val context = ready()
        val config = JsonInstant.parseToJsonElement(File(context.filesDir, "g02-config.json").readText()).jsonObject
        val live = config.getValue("live").jsonPrimitive.boolean
        val providers = JsonInstant.decodeFromJsonElement<List<ProviderSetting>>(config.getValue("providers"))
        val modelA = providers[0].models.single()
        val modelB = providers[1].models.single()
        val failingModel = providers[2].models.single()
        val control = config.getValue("controlUrl").jsonPrimitive.content
        suspend fun release() = withContext(Dispatchers.IO) {
            (URL("$control/release").openConnection() as HttpURLConnection).let { connection ->
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                try { connection.inputStream.use { it.readBytes() }; Unit } finally { connection.disconnect() }
            }
        }
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "group-g02-${if (live) "live" else "fixture"}").apply { mkdirs() }
        val events = mutableListOf<String>()
        fun event(message: String) { events += message; File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString()) }
        val a = Assistant(name = "G02甲", chatModelId = modelA.id, reasoningLevel = if (live) ReasoningLevel.OFF else ReasoningLevel.LOW,
            systemPrompt = "G02_PERSONA_A. Begin your answer with ALPHA. Reply only as yourself. Give one short reading-club suggestion in at most 20 Chinese characters.",
            maxTokens = 512, streamOutput = true, enableMemory = false, localTools = emptyList())
        val b = Assistant(name = "G02乙", chatModelId = modelA.id, reasoningLevel = ReasoningLevel.OFF,
            systemPrompt = "G02_PERSONA_B. Begin your answer with BETA. Give one short reading-club suggestion.",
            maxTokens = 512, streamOutput = false, enableMemory = false, localTools = emptyList())
        var activity: ActivityScenario<RouteActivity>? = null
        var activeGroup: Uuid? = null
        // v2 UI effects use a controlled dispatcher. Drive it while awaiting real network IO,
        // including disposal of page collectors; otherwise SharedFlow delivery can wait on the test clock.
        suspend fun pumpUntil(timeoutMs: Long = 30_000, condition: () -> Boolean) = withTimeout(timeoutMs) {
            while (!condition()) { compose.mainClock.advanceTimeBy(64); delay(10) }
        }
        suspend fun idle(id: Uuid) = withTimeout(120_000) {
            while (chat.getGenerationJobStateFlow(id).first() != null) { compose.mainClock.advanceTimeBy(64); delay(10) }
        }
        suspend fun send(id: Uuid, marker: String, expectedModel: Uuid) {
            val previous = chat.getConversationFlow(id).value.currentMessages.lastOrNull()?.id
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text("$marker 请给一句读书会建议，只答一句。"))) }
            idle(id)
            val last = requireNotNull(chat.getConversationFlow(id).value.currentMessages.lastOrNull())
            assertEquals(chat.errors.value.filter { it.conversationId == id }.joinToString { it.error.toString() }, MessageRole.ASSISTANT, last.role)
            assertNotEquals(previous, last.id)
            assertTrue("Expected visible reply, got ${last.parts}", last.toText().isNotBlank())
            assertEquals(expectedModel, chat.getConversationFlow(id).value.currentMessages.last().modelId)
            assertEquals(a.id, chat.getConversationFlow(id).value.currentMessages.last().groupSpeakerId)
            assertTrue(chat.errors.value.filter { it.conversationId == id }.joinToString { it.error.toString() }, chat.errors.value.none { it.conversationId == id })
            event("completed $marker with expected model and speaker")
        }
        try {
            store.update { it.copy(providers = providers, assistants = listOf(a, b), assistantId = b.id,
                chatModelId = modelB.id, fastModelId = modelA.id, fallbackChatModelId = null,
                enableAutoTitle = false, enableSuggestion = false, retrySetting = RetrySetting(enabled = false)) }
            val groupA = withContext(Dispatchers.Main) { chat.createGroupConversation("G02群A-${Uuid.random().toString().take(8)}", listOf(a.id, b.id)) }
            activeGroup = groupA
            val groupB = withContext(Dispatchers.Main) { chat.createGroupConversation("G02群B", listOf(a.id, b.id)) }
            val original = requireNotNull(repo.getConversationById(groupA)).groupChat!!
            activity = launch(context, groupA)
            compose.waitUntil(30_000) { compose.onAllNodesWithText("本群参数").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("本群参数").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_model_global").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_model_global").performScrollTo().performClick()
            compose.onNodeWithTag("group_reasoning_OFF").performScrollTo().performClick()
            screenshot(output, "parameter-editor.png")
            compose.onNodeWithTag("group_parameters_save").performScrollTo().performClick()
            withTimeout(10_000) { chat.getConversationFlow(groupA).first { it.groupChat?.members?.first()?.overrides?.model == GroupModelOverride() } }
            assertEquals(a, store.settingsFlow.value.assistants.first { it.id == a.id })
            assertEquals(GroupMemberOverrides(), repo.getConversationById(groupB)!!.groupChat!!.members.first().overrides)
            val resolved = repo.getConversationById(groupA)!!.groupChat!!.resolveMember(store.settingsFlow.value)
            assertEquals(modelB.id, resolved.model.id)
            assertEquals(ReasoningLevel.OFF, resolved.assistant.reasoningLevel)
            assertEquals(modelB.effectiveContextLength(store.settingsFlow.value), resolved.model.effectiveContextLength(store.settingsFlow.value))
            event("UI saved explicit global model and OFF only to group A; same assistant and group B unchanged")
            if (!live) {
                fun openParameters() {
                    compose.onNodeWithText("本群参数").performScrollTo().performClick()
                    compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_model_global").fetchSemanticsNodes().isNotEmpty() }
                }
                suspend fun saveParameters(expected: GroupMemberOverrides) {
                    compose.onNodeWithTag("group_parameters_save").performScrollTo().performClick()
                    pumpUntil { chat.getConversationFlow(groupA).value.groupChat!!.members.first().overrides == expected }
                    compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_model_global").fetchSemanticsNodes().isEmpty() }
                }
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_model_global").fetchSemanticsNodes().isEmpty() }
                openParameters()
                compose.onNodeWithText(modelB.displayName).performScrollTo().performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText(modelA.displayName).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(modelA.displayName).performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("G02专注").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("G02专注").performScrollTo().performClick()
                val named = GroupMemberOverrides(GroupModelOverride(modelA.id), GroupReasoningOverride(ReasoningLevel.HIGH, "g02-focus"))
                saveParameters(named)
                send(groupA, "G02_PRESET_CHECK", modelA.id)
                assertEquals(a, store.settingsFlow.value.assistants.first { it.id == a.id })
                openParameters()
                compose.onNodeWithText("全部恢复沿用助手").performScrollTo().performClick()
                saveParameters(GroupMemberOverrides())
                openParameters()
                compose.onNodeWithTag("group_model_global").performScrollTo().performClick()
                compose.onNodeWithTag("group_reasoning_OFF").performScrollTo().performClick()
                saveParameters(GroupMemberOverrides(GroupModelOverride(), GroupReasoningOverride(ReasoningLevel.OFF)))
                event("nested model picker, named preset wire mapping, and UI reset/inherit round-trip passed")
            }
            activity.close(); activity = null

            // A stale roster edit must preserve the parameters saved after it was rendered.
            chat.updateGroupChat(groupA, original.copy(selectedSpeakerId = b.id))
            assertEquals(GroupModelOverride(), repo.getConversationById(groupA)!!.groupChat!!.members.first().overrides.model)
            chat.updateGroupChat(groupA, repo.getConversationById(groupA)!!.groupChat!!.copy(selectedSpeakerId = a.id))
            val preview = chat.inspectPromptAssembly(groupA, PromptInspectionLabels("system", "checkpoint", "injection", "history"), caller = "g02-acceptance")
            assertNotNull(preview)
            event("shared preview prepared")
            send(groupA, "G02_GLOBAL_CHECK", modelB.id)
            send(groupB, "G02_INHERIT_CHECK", modelA.id)
            chat.updateGroupMemberOverrides(groupB, b.id) { GroupMemberOverrides(GroupModelOverride(modelB.id), GroupReasoningOverride(ReasoningLevel.OFF)) }
            withContext(Dispatchers.Main) { chat.requestGroupReply(groupB, b.id) }
            idle(groupB)
            assertEquals(b.id, chat.getConversationFlow(groupB).value.currentMessages.last().groupSpeakerId)
            assertEquals(modelB.id, chat.getConversationFlow(groupB).value.currentMessages.last().modelId)
            event("nonstreaming second member used own group override even while another member remained selected")
            event("shared preview succeeded and real request routing matched group overrides / inherited member models")

            if (!live) {
                val privateChat = Conversation.ofId(Uuid.random(), a.id)
                repo.insertConversation(privateChat)
                withContext(Dispatchers.Main) { chat.ensureConversationLoaded(privateChat.id); chat.sendMessage(privateChat.id,
                    listOf(UIMessagePart.Text("G02_PRIVATE_CANARY G02_PRIVATE_CHECK"))) }
                idle(privateChat.id)
                val privateReply = chat.getConversationFlow(privateChat.id).value.currentMessages.last()
                assertEquals(modelA.id, privateReply.modelId)
                assertNull(privateReply.groupSpeakerId)
                event("private chat still sent with original assistant model and no group identity")
                // Keep A's response on the wire while enqueueing a second turn with B/HIGH.
                withContext(Dispatchers.Main) { chat.sendMessage(groupA, listOf(UIMessagePart.Text("G02_HOLD"))) }
                pumpUntil { chat.getConversationFlow(groupA).value.currentMessages.lastOrNull()?.toText()?.contains("holding") == true }
                chat.updateGroupMemberOverrides(groupA, a.id) { GroupMemberOverrides(GroupModelOverride(modelA.id), GroupReasoningOverride(ReasoningLevel.HIGH)) }
                withContext(Dispatchers.Main) { chat.sendMessage(groupA, listOf(UIMessagePart.Text("G02_QUEUED"))) }
                val queued = chat.getMessageQueueFlow(groupA).value.messages.single()
                assertEquals(modelA.id, queued.groupParameters.single().modelId)
                assertEquals(ReasoningLevel.HIGH, queued.groupParameters.single().reasoningLevel)
                chat.updateGroupMemberOverrides(groupA, a.id) { it.copy(model = GroupModelOverride(modelB.id), reasoning = GroupReasoningOverride(ReasoningLevel.OFF)) }
                store.update { settings -> settings.copy(assistants = settings.assistants.map { if (it.id == a.id) it.copy(chatModelId = modelB.id, reasoningLevel = ReasoningLevel.OFF) else it }) }
                release()
                pumpUntil { chat.getConversationFlow(groupA).value.currentMessages.lastOrNull()?.toText()?.contains("queued-done") == true }
                idle(groupA)
                assertEquals(modelA.id, chat.getConversationFlow(groupA).value.currentMessages.last().modelId)
                event("queued turn retained A/HIGH after group and global controls changed to B/OFF")

                val oldReply = chat.getConversationFlow(groupA).value.currentMessages.last()
                withContext(Dispatchers.Main) { chat.regenerateAtMessage(groupA, oldReply, ChatService.RegenerateScope.THIS_ONLY) }
                idle(groupA)
                assertEquals(a.id, chat.getConversationFlow(groupA).value.currentMessages.last().groupSpeakerId)
                val retried = requireNotNull(chat.getConversationFlow(groupA).value.getMessageNodeByMessageId(oldReply.id))
                assertTrue(retried.messages.any { it.id == oldReply.id && it.modelId == modelA.id })
                assertEquals(modelB.id, retried.currentMessage.modelId)
                withContext(Dispatchers.Main) { chat.continueMessage(groupA) }
                idle(groupA)
                assertEquals(modelB.id, chat.getConversationFlow(groupA).value.currentMessages.last().modelId)
                event("old reply retry and continue kept original speaker and used that member's current group parameters")

                store.update { it.copy(assistants = listOf(a, b), fallbackChatModelId = modelA.id) }
                chat.updateGroupMemberOverrides(groupA, a.id) { GroupMemberOverrides(GroupModelOverride(failingModel.id), GroupReasoningOverride(ReasoningLevel.OFF)) }
                send(groupA, "G02_FALLBACK", modelA.id)
                event("injected 503 used configured fallback with original group identity and isolation")

                store.update { it.copy(fallbackChatModelId = null) }
                chat.updateGroupMemberOverrides(groupA, a.id) { GroupMemberOverrides(GroupModelOverride(modelB.id), GroupReasoningOverride(ReasoningLevel.OFF)) }
                withContext(Dispatchers.Main) { chat.sendMessage(groupA, listOf(UIMessagePart.Text("G02_HOLD"))) }
                pumpUntil { chat.getConversationFlow(groupA).value.currentMessages.lastOrNull()?.toText()?.contains("holding") == true }
                withContext(Dispatchers.Main) { chat.sendMessage(groupA, listOf(UIMessagePart.Text("G02_MISSING_MODEL"))) }
                store.update { it.copy(providers = providers.filterIndexed { index, _ -> index != 1 }) }
                release()
                pumpUntil { chat.errors.value.any { it.conversationId == groupA && it.error.message.orEmpty().contains("模型已删除") } }
                idle(groupA)
                assertTrue(chat.getMessageQueueFlow(groupA).value.paused)
                chat.errors.value.filter { it.conversationId == groupA }.forEach { chat.dismissError(it.id) }
                store.update { it.copy(providers = providers) }
                event("deleting queued model produced a visible error and paused dispatch instead of silently rebinding")
            }
            store.update { it.copy(assistants = listOf(a, b), providers = providers, fallbackChatModelId = null) }
            chat.updateGroupMemberOverrides(groupA, a.id) { GroupMemberOverrides() }
            assertEquals(modelA.id, repo.getConversationById(groupA)!!.groupChat!!.resolveMember(store.settingsFlow.value).model.id)
            chat.updateGroupMemberOverrides(groupA, a.id) { GroupMemberOverrides(GroupModelOverride(), GroupReasoningOverride(ReasoningLevel.OFF)) }
            val expected = requireNotNull(repo.getConversationById(groupA))
            File(output, "conversation.json").writeText(JsonInstant.encodeToString(expected))
            File(output, "passed").writeText("PASS G02 ${if (live) "live" else "fixture"}: scoped model/reasoning UI, request routing, preview, inheritance, reset, metadata ownership${if (!live) ", queue snapshot, retry/continue, fallback and deleted model" else ""}")
            event("reset and explicit-global selection persisted; ready for independent cold restart")
        } catch (failure: Throwable) {
            activeGroup?.let { id -> runCatching {
                File(output, "failure-conversation.json").writeText(JsonInstant.encodeToString(chat.getConversationFlow(id).value))
            } }
            runCatching { screenshot(output, "failure.png") }
            throw failure
        } finally {
            activity?.close()
            store.update { before }
        }
    }

    @Test fun coldRestartPreservesScopedConfiguration() = runBlocking {
        val context = ready()
        val config = JsonInstant.parseToJsonElement(File(context.filesDir, "g02-config.json").readText()).jsonObject
        val live = config.getValue("live").jsonPrimitive.boolean
        val output = File(context.filesDir, "group-g02-${if (live) "live" else "fixture"}")
        val expected = JsonInstant.decodeFromString<Conversation>(File(output, "conversation.json").readText())
        val koin = GlobalContext.get()
        val repo = koin.get<ConversationRepository>()
        val stored = requireNotNull(repo.getConversationById(expected.id))
        assertEquals(expected.groupChat, stored.groupChat)
        assertEquals(expected.messageNodes, stored.messageNodes)
        val providers = JsonInstant.decodeFromJsonElement<List<ProviderSetting>>(config.getValue("providers"))
        val store = koin.get<SettingsStore>()
        val before = store.settingsFlow.value
        var activity: ActivityScenario<RouteActivity>? = null
        try {
            val assistants = stored.groupChat!!.members.map { Assistant(id = it.assistantId, name = it.name, chatModelId = providers[0].models.single().id) }
            store.update { it.copy(providers = providers, assistants = assistants, assistantId = assistants.last().id,
                chatModelId = providers[1].models.single().id, fallbackChatModelId = null, enableAutoTitle = false, enableSuggestion = false) }
            val resolved = stored.groupChat!!.resolveMember(store.settingsFlow.value)
            assertEquals(providers[1].models.single().id, resolved.model.id)
            assertEquals(ReasoningLevel.OFF, resolved.assistant.reasoningLevel)
            activity = launch(context, stored.id)
            compose.waitUntil(20_000) { compose.onAllNodesWithText("本群参数").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("本群参数").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("group_model_global").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("group_model_global").assertIsSelected()
            compose.onNodeWithTag("group_reasoning_OFF").assertIsSelected()
            screenshot(output, "cold-restart.png")
            File(output, "restart-passed").writeText("PASS: process restart preserved member overrides, explicit global-default selection, reasoning OFF and complete history")
        } finally {
            activity?.close()
            store.update { before }
        }
    }
}
