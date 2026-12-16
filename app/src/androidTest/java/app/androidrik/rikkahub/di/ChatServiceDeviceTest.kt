package app.androidrik.rikkahub.di

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerChainRegistry
import app.androidrik.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingEffect
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.service.AuxJobRegistry
import app.androidrik.rikkahub.service.ChatErrorReporter
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ChatSessionReadAccess
import app.androidrik.rikkahub.service.ChatSessionStore
import app.androidrik.rikkahub.service.ManualCompressionParams
import app.androidrik.rikkahub.service.ManualCompressionRegistry
import app.androidrik.rikkahub.service.WorldBookTimingCoordinator
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the production Koin graph and Room with -PnativeIsolatedTests=true. */
@RunWith(AndroidJUnit4::class)
class ChatServiceDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()
    private val repo get() = koin.get<ConversationRepository>()

    @Before
    fun requireIsolatedProfile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug") {
            "Run only with -PnativeIsolatedTests=true"
        }
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
    }

    private suspend fun withConversation(block: suspend (Uuid) -> Unit) {
        val assistant = koin.get<SettingsStore>().settingsFlow.first().getCurrentAssistant()
        val conversation = Conversation(assistantId = assistant.id, messageNodes = emptyList())
        repo.insertConversation(conversation)
        try {
            withTimeout(30_000) { block(conversation.id) }
        } finally {
            repo.deleteConversation(conversation)
        }
    }

    @Test
    fun productionGraphResolvesChatAndItsTransformerChain() {
        val service = koin.get<ChatService>()
        assertSame(service, koin.get<ChatService>())
        assertSame(koin.get<ChatErrorReporter>().errors, service.errors)
        assertSame(koin.get<ChatSessionStore>(), koin.get<ChatSessionReadAccess>())
        val inputs = koin.get<TransformerChainRegistry>().snapshot(emptyList()).inputTransformers
        assertSame(koin.get<TemplateTransformer>(), inputs.filterIsInstance<TemplateTransformer>().single())
        assertEquals(1, inputs.count { it is WorkspaceReminderTransformer })
    }

    @Test
    fun serviceCancelsSharedJobsAndPersistsLocalMessage() = runBlocking {
        val service = koin.get<ChatService>()
        val sessions = koin.get<ChatSessionStore>()
        val compression = koin.get<ManualCompressionRegistry>()
        assertSame(compression.states, service.compressionStates)
        withConversation { id ->
            val summary = Job()
            val title = Job()
            val content = listOf(UIMessagePart.Text("local dispatch"))
            try {
                withContext(Dispatchers.Main) {
                    assertTrue(service.ensureConversationLoaded(id))
                    compression.replace(id, summary, ManualCompressionParams(id, 1_000))
                    service.cancelManualCompression(id)
                    assertTrue(summary.isCancelled)
                    koin.get<AuxJobRegistry>().replace(id, AuxJobRegistry.Kind.TITLE, title)
                    service.sendMessage(id, content, answer = false)
                    assertTrue(title.isCancelled)
                }
                sessions.sessionOrNull(id)?.getJob()?.join()
                assertEquals(content, repo.getConversationById(id)?.currentMessages?.single()?.parts)
            } finally {
                summary.cancel()
                title.cancel()
                sessions.removeSession(id)
            }
        }
    }

    @Test
    fun worldBookLoadSeesLatestWriteAndDeletionInRoom() = runBlocking {
        val timing = koin.get<WorldBookTimingCoordinator>()
        val repository = koin.get<WorldBookTimingRepository>()
        withConversation { id ->
            val first = WorldBookTimingState(
                messageCount = 1,
                effects = mapOf("entry" to WorldBookTimingEffect("signature", 1)),
            )
            val latest = first.copy(messageCount = 2)
            timing.persist(id, first)
            timing.persist(id, latest)
            assertEquals(latest, timing.load(id))
            assertEquals(latest, repository.read(id.toString()))
            timing.persist(id, null)
            assertEquals(WorldBookTimingState(), timing.load(id))
            assertEquals(WorldBookTimingState(), repository.read(id.toString()))
        }
    }
}
