package app.androidrik.rikkahub.data.ai

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.common.http.CustomBody
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.ai.tools.pureToolSegments
import app.androidrik.rikkahub.data.ai.transformers.QuoteTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerUse
import app.androidrik.rikkahub.data.ai.transformers.defaultTransformerChainRegistry
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.sync.BackupCategory
import app.androidrik.rikkahub.data.sync.BackupContentFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PureRequestTest {
    private val settings = Settings(pureRequestEnabled = true)
    private val custom = listOf(CustomBody("tools", JsonPrimitive("override")), CustomBody("seed", JsonPrimitive(42)))
    private val model = Model(
        modelId = "test", displayName = "Test", abilities = listOf(ModelAbility.TOOL),
        tools = setOf(BuiltInTools.Search, BuiltInTools.ImageGeneration), customBodies = custom,
    )
    private val original = Assistant(
        systemPrompt = "persona", enableMemory = true, enableWebSearch = true, customBodies = custom,
        localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.JavascriptEngine, LocalToolOption.PhoneUse),
    )

    @Test
    fun defaultsAndIndependentPersistence() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        suspend fun read() = flowOf(preferences).decodeSettings().first()
        assertFalse(read().pureRequestEnabled)
        assertFalse(read().pureRequestKeepTools)
        for (enabled in listOf(true, false)) {
            writeSettingsToPreferences(preferences, settings.copy(pureRequestEnabled = enabled, pureRequestKeepTools = true))
            val restored = read()
            assertEquals(enabled, restored.pureRequestEnabled)
            assertTrue(restored.pureRequestKeepTools)
        }
        for (key in listOf("pureRequestEnabled", "pureRequestKeepTools")) {
            assertEquals(BackupCategory.TOOLS, BackupContentFilter.categoryOfSettingKey(key))
        }
    }

    @Test
    fun defaultAndScheduledRequestsAreUnchanged() {
        assertSame(original, original.forChatRequest(settings, scheduled = true))
        assertSame(original, original.forChatRequest(Settings(pureRequestKeepTools = true), scheduled = false))
        assertSame(model, model.forChatRequest(original, settings))
    }

    @Test
    fun cleanTurnDropsAppAndProviderToolsAndIgnoresCustomToolOverrides() {
        val assistant = original.forChatRequest(settings, false)
        val target = model.forChatRequest(assistant, settings)
        assertFalse(assistant.enableMemory)
        assertFalse(assistant.enableWebSearch)
        assertTrue(target.tools.isEmpty())
        assertTrue(pureToolSegments(settings, assistant, target).isEmpty())
        assertEquals(custom.drop(1), assistant.customBodies)
        assertEquals(custom.drop(1), target.customBodies)
        assertEquals(2, model.tools.size)
        assertTrue(original.enableMemory)
    }

    @Test
    fun keepToolsRespectsCapabilitiesAndDoesNotDuplicateNativeSearch() {
        val enabled = settings.copy(pureRequestKeepTools = true)
        val assistant = original.forChatRequest(enabled, false)
        val target = model.forChatRequest(assistant, enabled)
        assertEquals(setOf(BuiltInTools.Search), target.tools)
        val tools = pureToolSegments(enabled, assistant, target).flatMap { it.tools }
        assertEquals(setOf("get_time_info", "eval_javascript"), tools.map { it.name }.toSet())
        assertTrue(pureToolSegments(enabled, assistant, target.copy(abilities = emptyList())).isEmpty())
        assertTrue(pureToolSegments(enabled, assistant.copy(localTools = emptyList()), target).isEmpty())
        val call = UIMessagePart.Tool("1", "get_time_info", "{}", listOf(UIMessagePart.Text("result")))
        val message = UIMessage.assistant("").copy(parts = listOf(call, call.copy(toolName = "workspace_shell")))
        assertEquals(listOf(call), listOf(message).pureHistory(target, tools, null, 0).single().parts)
        val native = UIMessagePart.ServerTool("2", "web_search")
        val mixed = message.copy(parts = listOf(native, native.copy(toolName = "mcp_call")))
        assertEquals(listOf(native), listOf(mixed).pureHistory(target, tools, null, 0).single().parts)
        val external = pureToolSegments(enabled, assistant, target.copy(tools = emptySet())).flatMap { it.tools }
        assertEquals("Search the web for information.", external.single { it.name == "search_web" }.description)
    }

    @Test
    fun assemblyKeepsOnlyPersonaAndDialogueWithoutChangingStoredHistory() {
        val assistant = original.forChatRequest(settings, false)
        val tool = Tool("example", "test", systemPrompt = { _, _ -> error("unexpected tool prompt") }, execute = { emptyList() })
        val call = UIMessagePart.Tool("1", "old_tool", "{}", listOf(UIMessagePart.Text("secret")))
        val history = listOf(
            UIMessage.user("old summary").copy(isContextCheckpoint = true),
            UIMessage.user("question"),
            UIMessage.assistant("").copy(parts = listOf(call)),
            UIMessage.assistant("").copy(parts = listOf(call, UIMessagePart.Text("answer"),
                UIMessagePart.Notice("job", "notice"), UIMessagePart.ServerTool("2", "search"))),
            UIMessage.user("next"),
        )
        val result = buildInternalMessages(
            assistant, settings, model.forChatRequest(assistant, settings), history,
            listOf(AssistantMemory(content = "private")), listOf(tool), null,
            Conversation.CompressionWindow(UIMessage.user("summary").copy(isSynthetic = true), 0),
            ruleReminder = "reminder",
        )
        assertEquals(listOf("persona", "question", "answer", "next"),
            result.map { (it.parts.single() as UIMessagePart.Text).text })
        assertEquals(4, history[3].parts.size)
        assertEquals(history[3].id, result[2].id)
        val window = Conversation.CompressionWindow(UIMessage.user("summary").copy(isSynthetic = true), 3)
        val full = history.pureHistory(model, emptyList(), window, 0)
        val sparse = history.takeLast(1).pureHistory(model, emptyList(), window.copy(boundaryIndex = -1), 0)
        assertEquals(listOf(history.last()), full)
        assertEquals(full, sparse)
    }

    @Test
    fun requestPreviewAndWarmupHaveTheSameInputs() {
        val registry = defaultTransformerChainRegistry(QuoteTransformer, QuoteTransformer)
        val assistant = original.forChatRequest(settings, false)
        for (use in TransformerUse.entries) {
            val chains = registry.snapshot(emptyList(), use).forChatRequest(assistant)
            assertEquals(listOf(
                "builtin.prompt_injection", "builtin.tavern_macro", "builtin.placeholder", "builtin.tavern_regex_prompt",
                "builtin.document_prompt", "builtin.context_image_eviction", "builtin.quote", "builtin.tool_result_balancing",
            ), chains.inputs.map { it.id })
            assertTrue(chains.omittedInputs.isEmpty())
        }
    }
}
