package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** design-chatservice-responsibility-refactoring-2026-12-13 P9 · service/ChatService.kt */
class ChatAuxiliaryGeneratorTest {

    private val model = Model(modelId = "aux-model", displayName = "Aux")
    private val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "k")
    private val strings = object : AuxGenerationStrings {
        override val modelUnconfiguredTitle = "unconfigured"
        override val modelUnconfiguredDesc = "configure title model"
        override val generateTitleFailedTitle = "title failed"
    }

    private fun baseConversation(title: String = "", suggestions: List<String> = emptyList()): Conversation {
        val assistantId = Uuid.random()
        return Conversation.ofId(id = Uuid.random(), assistantId = assistantId).copy(
            title = title,
            chatSuggestions = suggestions,
            messageNodes = listOf(
                UIMessage.user("hello").toMessageNode(),
                UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("hi there"))).toMessageNode(),
            ),
        )
    }

    @Test
    fun `generateTitle respects auto switch, force flag, and settings load fallback`() = runBlocking {
        var completionCalls = 0
        val titles = mutableListOf<String>()
        val errors = ChatErrorReporter()
        var settingsResult: Result<Settings> = Result.success(
            Settings(enableAutoTitle = false, titleModelId = model.id, providers = listOf(provider))
        )
        val generator = ChatAuxiliaryGenerator(
            loadSettings = { settingsResult.getOrThrow() },
            completeText = { _, _, _, _ ->
                completionCalls++
                TextGenerationResult(message = UIMessage.assistant("  Generated Title  "))
            },
            errorReporter = errors,
            strings = strings,
            metadataStore = object : AuxMetadataStore {
                override suspend fun clearSuggestionsInMemory(conversationId: Uuid) = Unit
                override suspend fun updateTitle(conversationId: Uuid, title: String) {
                    titles += title
                }
                override suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>) = Unit
            },
        )
        val blankTitleChat = baseConversation(title = "")
        val namedChat = baseConversation(title = "Existing")

        // Auto disabled + force=false -> skips and returns true
        assertTrue(generator.generateTitle(blankTitleChat.id, blankTitleChat, force = false))
        assertEquals(0, completionCalls)

        // Existing title + force=false -> skips and returns true
        settingsResult = Result.success(
            Settings(enableAutoTitle = true, titleModelId = model.id, providers = listOf(provider))
        )
        assertTrue(generator.generateTitle(namedChat.id, namedChat, force = false))
        assertEquals(0, completionCalls)

        // Force=true ignores non-blank title and trims generated title
        assertTrue(generator.generateTitle(namedChat.id, namedChat, force = true))
        assertEquals(1, completionCalls)
        assertEquals(listOf("Generated Title"), titles)

        // First loadSettings fails (defaults autoTitleEnabled=true), second succeeds
        var loads = 0
        val fallbackGenerator = ChatAuxiliaryGenerator(
            loadSettings = {
                loads++
                if (loads == 1) error("transient datastore error")
                Settings(enableAutoTitle = true, titleModelId = model.id, providers = listOf(provider))
            },
            completeText = { _, _, _, tag ->
                assertEquals(UsageSource.TITLE, tag.source)
                TextGenerationResult(message = UIMessage.assistant("Recovered Title"))
            },
            errorReporter = errors,
            strings = strings,
            metadataStore = object : AuxMetadataStore {
                override suspend fun clearSuggestionsInMemory(conversationId: Uuid) = Unit
                override suspend fun updateTitle(conversationId: Uuid, title: String) {
                    titles += title
                }
                override suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>) = Unit
            },
        )
        assertTrue(fallbackGenerator.generateTitle(blankTitleChat.id, blankTitleChat, force = false))
        assertEquals(listOf("Generated Title", "Recovered Title"), titles)
    }

    @Test
    fun `missing model deduplicates config errors across title and suggestion and title failure reports error`() = runBlocking {
        val errors = ChatErrorReporter()
        val generator = ChatAuxiliaryGenerator(
            loadSettings = { Settings(enableAutoTitle = true, enableSuggestion = true, providers = emptyList()) },
            completeText = { _, _, _, _ -> error("must not call model") },
            errorReporter = errors,
            strings = strings,
            metadataStore = object : AuxMetadataStore {
                override suspend fun clearSuggestionsInMemory(conversationId: Uuid) = Unit
                override suspend fun updateTitle(conversationId: Uuid, title: String) = Unit
                override suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>) = Unit
            },
        )
        val conv = baseConversation()

        assertFalse(generator.generateTitle(conv.id, conv))
        generator.generateSuggestion(conv.id, conv)
        assertEquals(1, errors.errors.value.size)
        assertEquals(ChatErrorSolution.CheckTitleModelSettings, errors.errors.value.single().solution)

        val failingGenerator = ChatAuxiliaryGenerator(
            loadSettings = { Settings(enableAutoTitle = true, enableSuggestion = true, titleModelId = model.id, suggestionModelId = model.id, providers = listOf(provider)) },
            completeText = { _, _, _, _ -> throw IllegalStateException("network down") },
            errorReporter = errors,
            strings = strings,
            metadataStore = object : AuxMetadataStore {
                override suspend fun clearSuggestionsInMemory(conversationId: Uuid) = Unit
                override suspend fun updateTitle(conversationId: Uuid, title: String) = Unit
                override suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>) = Unit
            },
        )
        val otherConv = baseConversation()
        assertTrue(failingGenerator.generateTitle(otherConv.id, otherConv))
        assertEquals(2, errors.errors.value.size)
        assertEquals("title failed", errors.errors.value.last().title)

        // Suggestion failures are silent (no error card added)
        failingGenerator.generateSuggestion(otherConv.id, otherConv)
        assertEquals(2, errors.errors.value.size)
    }

    @Test
    fun `suggestion clears memory before request, caps at 10, and both preserve concurrent streaming nodes`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val initial = baseConversation(suggestions = listOf("stale-1", "stale-2"))
        val session = ConversationSession(id = initial.id, initial = initial, scope = scope, onIdle = {})
        val seenTags = mutableListOf<UsageTag>()
        var clearedBeforeRequest = false
        val persistedTitles = mutableListOf<String>()
        val persistedSuggestions = mutableListOf<List<String>>()

        val generator = ChatAuxiliaryGenerator(
            loadSettings = {
                Settings(
                    enableAutoTitle = true,
                    enableSuggestion = true,
                    titleModelId = model.id,
                    suggestionModelId = model.id,
                    providers = listOf(provider),
                )
            },
            completeText = { _, _, _, tag ->
                seenTags += tag
                if (tag.source == UsageSource.SUGGESTION) {
                    clearedBeforeRequest = session.state.value.chatSuggestions.isEmpty()
                    // Simulate streaming message arriving while network call is in flight
                    val streamedNode = UIMessage.assistant("streaming reply").toMessageNode()
                    session.state.value = session.state.value.copy(
                        messageNodes = session.state.value.messageNodes + streamedNode
                    )
                    TextGenerationResult(
                        message = UIMessage.assistant((1..12).joinToString("\n") { "  option $it  " } + "\n\n   "),
                    )
                } else {
                    val streamedNode = UIMessage.assistant("another streamed reply").toMessageNode()
                    session.state.value = session.state.value.copy(
                        messageNodes = session.state.value.messageNodes + streamedNode
                    )
                    TextGenerationResult(message = UIMessage.assistant("Final Title"))
                }
            },
            errorReporter = ChatErrorReporter(),
            strings = strings,
            metadataStore = object : AuxMetadataStore {
                override suspend fun clearSuggestionsInMemory(conversationId: Uuid) {
                    session.updateMetadata(update = { it.copy(chatSuggestions = emptyList()) }, persist = {})
                }
                override suspend fun updateTitle(conversationId: Uuid, title: String) {
                    updateMetadataSafely(
                        session = session,
                        loadCurrent = { error("must not read DB while session active") },
                        update = { it.copy(title = title) },
                        persist = { persistedTitles += it.title },
                    )
                }
                override suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>) {
                    updateMetadataSafely(
                        session = session,
                        loadCurrent = { error("must not read DB while session active") },
                        update = { it.copy(chatSuggestions = suggestions) },
                        persist = { persistedSuggestions += suggestions },
                    )
                }
            },
        )

        generator.generateSuggestion(initial.id, initial)
        assertTrue("suggestions must be cleared in memory before network request", clearedBeforeRequest)
        assertEquals(10, persistedSuggestions.single().size)
        assertEquals("option 1", persistedSuggestions.single().first())
        assertEquals("option 10", persistedSuggestions.single().last())
        assertEquals(3, session.state.value.messageNodes.size)

        assertTrue(generator.generateTitle(initial.id, session.state.value))
        assertEquals(listOf("Final Title"), persistedTitles)
        assertEquals(4, session.state.value.messageNodes.size)
        assertEquals(listOf(UsageSource.SUGGESTION, UsageSource.TITLE), seenTags.map { it.source })
    }
}
