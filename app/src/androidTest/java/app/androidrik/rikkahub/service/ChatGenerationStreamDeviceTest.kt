package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.ConversationRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** P21b · design-chatservice-business-boundaries-2026-12-16. Real generation, event bus and Room, local provider only. */
@RunWith(AndroidJUnit4::class)
class ChatGenerationStreamDeviceTest {
    private class PausedProvider(private val failWithImage: Boolean) : Provider<ProviderSetting.OpenAI> {
        val resume = CompletableDeferred<Unit>()
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): TextGenerationResult = error("stream only")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): Flow<StreamChunk> = flow {
            emit(StreamChunk.TextStart("part"))
            emit(StreamChunk.TextDelta("part", "First half"))
            resume.await()
            if (failWithImage) {
                // 超过保留半截回复的默认 50 字符门槛，再送一个 1×1 PNG 后断流。
                emit(StreamChunk.TextDelta("part", " more".repeat(12)))
                emit(StreamChunk.TextEnd("part"))
                emit(StreamChunk.ImageStart("pixel"))
                emit(StreamChunk.ImageSnapshot("pixel",
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
                emit(StreamChunk.ImageEnd("pixel"))
                error("fixture interrupted after image")
            }
            emit(StreamChunk.TextDelta("part", " and last half"))
            emit(StreamChunk.TextEnd("part"))
            emit(StreamChunk.Finish("stop"))
        }
    }

    @Test fun completionPersistsFinalSnapshotAndEmitsPreview() = exercise(stop = false)
    @Test fun stopPersistsVisibleTailAndPausesQueue() = exercise(stop = true)

    /** design-chatservice-session-stop-2026-12-17 P23 · 半截失败保留文本并先将内嵌图片转为文件。 */
    @Test fun partialFailurePersistsImageAsLocalFile() = exercise(stop = false, failWithImage = true)

    private fun exercise(stop: Boolean, failWithImage: Boolean = false) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        val koin = org.koin.core.context.GlobalContext.get()
        val settings = koin.get<SettingsStore>()
        val original = withTimeout(30_000) { settings.awaitLoaded() }
        val manager = koin.get<ProviderManager>()
        val previous = manager.getProvider("openai")
        val fixture = PausedProvider(failWithImage)
        val model = Model(modelId = "p21b-local")
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:1/v1", apiKey = "fixture", models = listOf(model))
        val assistant = Assistant(name = "Stream fixture", enableMemory = false, chatModelId = model.id, streamOutput = true)
        val row = Conversation(assistantId = assistant.id, messageNodes = emptyList())
        val chat = koin.get<ChatService>()
        val store = koin.get<ChatSessionStore>()
        val repo = koin.get<ConversationRepository>()
        val bus = koin.get<AppEventBus>()
        val first = CompletableDeferred<Unit>()
        val preview = CompletableDeferred<String?>()
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            bus.events.collect { event ->
                when (event) {
                    is AppEvent.ChatGenerationUpdate -> if (event.conversationId == row.id && event.lastMessage.toText() == "First half") {
                        first.complete(Unit)
                    }
                    is AppEvent.ChatGenerationEnded -> if (event.conversationId == row.id) preview.complete(event.contentPreview)
                    else -> Unit
                }
            }
        }
        manager.registerProvider("openai", fixture)
        try {
            withTimeout(45_000) {
                settings.update {
                    it.copy(
                        assistants = it.assistants + assistant, providers = it.providers + provider,
                        enableAutoTitle = false, enableSuggestion = false,
                    )
                }
                settings.settingsFlow.first { it.assistants.any { item -> item.id == assistant.id } }
                repo.insertConversation(row)
                val session = withContext(Dispatchers.Main) {
                    check(chat.ensureConversationLoaded(row.id))
                    chat.sendMessage(row.id, listOf(UIMessagePart.Text("prompt")))
                    checkNotNull(store.sessionOrNull(row.id))
                }
                withTimeout(25_000) { first.await() }
                assertEquals("First half", session.state.value.currentMessages.last().toText())
                val job = checkNotNull(session.getJob())
                if (stop) withContext(Dispatchers.Main) { chat.stopGeneration(row.id) }
                else fixture.resume.complete(Unit)
                job.join()
                val saved = checkNotNull(repo.getConversationById(row.id)).currentMessages.last()
                if (failWithImage) {
                    assertTrue(UIMessageAnnotation.PartialFailure in saved.annotations)
                    assertTrue(saved.toText().startsWith("First half" + " more".repeat(12)))
                    val url = saved.parts.filterIsInstance<UIMessagePart.Image>().single().url
                    assertTrue(url.startsWith("file:"))
                    assertTrue(java.io.File(java.net.URI(url)).length() > 0)
                    assertTrue(chat.errors.value.none { it.conversationId == row.id })
                    return@withTimeout
                }
                val expected = if (stop) "First half" else "First half and last half"
                assertEquals(expected, preview.await())
                assertEquals(stop, session.messageQueue.state.value.paused)
                assertEquals(saved.id, session.state.value.currentMessages.last().id)
                if (stop) {
                    assertTrue(saved.toText().startsWith(expected))
                    assertTrue("and last half" !in saved.toText())
                } else {
                    assertEquals(expected, saved.toText())
                }
                assertTrue(chat.errors.value.none { it.conversationId == row.id })
            }
        } finally {
            try {
                listener.cancelAndJoin()
                withContext(Dispatchers.Main) {
                    if (store.sessionOrNull(row.id)?.isGenerating == true) chat.stopGeneration(row.id)
                }
                store.removeSession(row.id)
                koin.get<ChatErrorReporter>().dismissByConversation(row.id)
                repo.deleteConversation(row)
            } finally {
                manager.registerProvider("openai", previous)
                settings.update {
                    it.copy(
                        assistants = it.assistants.filterNot { item -> item.id == assistant.id },
                        providers = it.providers.filterNot { item -> item.id == provider.id },
                        enableAutoTitle = original.enableAutoTitle, enableSuggestion = original.enableSuggestion,
                    )
                }
                withTimeout(10_000) {
                    settings.settingsFlow.first { state -> state.assistants.none { it.id == assistant.id } }
                }
            }
        }
    }
}
