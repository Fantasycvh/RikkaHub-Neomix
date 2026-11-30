package app.androidrik.rikkahub.data.rag

import android.app.Application
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseDocumentEntity
import app.androidrik.rikkahub.utils.JsonInstant
import io.pebbletemplates.pebble.PebbleEngine
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** Dedicated database and settings file in an isolated application; no network requests. */
@RunWith(AndroidJUnit4::class)
class KnowledgeBaseBudgetTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val scope = AppScope()
    private lateinit var database: AppDatabase
    private lateinit var directory: File
    private lateinit var store: SettingsStore
    private lateinit var repository: RagRepository
    private val calls = mutableListOf<List<String>>()
    private var beforeResponse: suspend () -> Unit = {}
    private var ownsKoin = false
    private var partialResponse = false

    @Before fun setup() = runBlocking {
        check(app.javaClass == Application::class.java && app.packageName == "app.androidrik.rikkahub.backupverification.debug")
        directory = File(app.filesDir,"budget-config-${UUID.randomUUID()}").apply { mkdirs() }
        database = Room.inMemoryDatabaseBuilder(app,AppDatabase::class.java).build()
        startKoin { modules(module {
            single { database }
            single { PebbleEngine.Builder().build() }
        }) }
        ownsKoin = true
        store = SettingsStore(app,scope,File(directory,"settings.preferences_pb"))
        withTimeout(10000) { store.awaitLoaded() }
        val model = Model(modelId = "fake-embedding")
        store.update { it.copy(providers = listOf(ProviderSetting.OpenAI(models = listOf(model)))) }
        withTimeout(5000) { store.settingsFlow.first { it.providers.any { provider -> provider.models.any { it.id == model.id } } } }
        val manager = ProviderManager(OkHttpClient(), app, accountCredentials = { _,_ -> error("unused") })
        manager.registerProvider("openai",object : Provider<ProviderSetting.OpenAI> {
            override suspend fun generateText(providerSetting: ProviderSetting.OpenAI,messages: List<UIMessage>,params: TextGenerationParams): TextGenerationResult = error("unused")
            override suspend fun streamText(providerSetting: ProviderSetting.OpenAI,messages: List<UIMessage>,params: TextGenerationParams): Flow<StreamChunk> = error("unused")
            override suspend fun generateEmbedding(providerSetting: ProviderSetting.OpenAI,params: EmbeddingGenerationParams): EmbeddingGenerationResult {
                calls += params.input
                beforeResponse()
                val vectors = params.input.map { listOf(1f,0f) }
                return EmbeddingGenerationResult("fake", if (partialResponse) vectors.dropLast(1) else vectors)
            }
        })
        repository = RagRepository(app,database.knowledgeBaseDao(),store,manager,JsonInstant)
        val kb = repository.createKnowledgeBase("fixture")
        repository.updateKnowledgeBase(kb.id) { it.copy(embeddingModelId = model.id.toString(),chunkSize = 128,chunkOverlap = 32,embeddingBatchSize = 2) }
    }

    @After fun cleanup() = runBlocking {
        scope.coroutineContext[Job]?.cancelAndJoin()
        if (::database.isInitialized) database.close()
        if (ownsKoin) stopKoin()
    }

    @Test fun changedChunkSettingsInvalidateAndRebuildWithTheCurrentSavedParameters() = runBlocking {
        val dao = database.knowledgeBaseDao()
        val kb = dao.getAllKnowledgeBases().single()
        dao.insertDocument(KnowledgeBaseDocumentEntity("doc",kb.id,"notes",content = "x".repeat(600)))
        repository.embedDocument(kb,"doc")
        assertTrue(dao.getDocument("doc")!!.indexed)
        assertEquals(7,dao.getDocument("doc")!!.chunkCount)
        assertTrue(calls.all { it.size <= 2 })
        repository.updateKnowledgeBase(kb.id) { it.copy(chunkSize = 256,chunkOverlap = 0,embeddingBatchSize = 1) }
        assertFalse(dao.getDocument("doc")!!.indexed)
        assertTrue(dao.getEmbeddingsOfKnowledgeBases(listOf(kb.id)).isEmpty())
        calls.clear()
        repository.embedDocument(kb,"doc") // Stale UI snapshot must not restore the old chunk settings.
        assertEquals(3,dao.getDocument("doc")!!.chunkCount)
        assertTrue(calls.all { it.size == 1 })
        assertEquals(256,calls.first().single().length)
        repository.updateKnowledgeBase(kb.id) { it.copy(importMaxChars = 1000,embeddingBatchSize = 2) }
        assertTrue(dao.getDocument("doc")!!.indexed)
        assertEquals(3,dao.getEmbeddingsOfKnowledgeBases(listOf(kb.id)).size)
    }

    @Test fun inFlightResultsAreDiscardedWhenChunkSettingsChange() = runBlocking {
        val dao = database.knowledgeBaseDao()
        val kb = dao.getAllKnowledgeBases().single()
        dao.insertDocument(KnowledgeBaseDocumentEntity("doc",kb.id,"notes",content = "x".repeat(200)))
        beforeResponse = {
            beforeResponse = {}
            repository.updateKnowledgeBase(kb.id) { it.copy(chunkSize = 256) }
        }
        repository.embedDocument(kb,"doc")
        assertFalse(dao.getDocument("doc")!!.indexed)
        assertTrue(dao.getEmbeddingsOfKnowledgeBases(listOf(kb.id)).isEmpty())
    }

    @Test fun partialEmbeddingResponsesNeverMarkTheDocumentFullyIndexed() = runBlocking {
        val dao = database.knowledgeBaseDao()
        val kb = dao.getAllKnowledgeBases().single()
        dao.insertDocument(KnowledgeBaseDocumentEntity("doc",kb.id,"notes",content = "x".repeat(200)))
        partialResponse = true
        repository.embedDocument(kb,"doc")
        val document = requireNotNull(dao.getDocument("doc"))
        assertFalse(document.indexed)
        assertNotNull(document.error)
        assertTrue(dao.getEmbeddingsOfKnowledgeBases(listOf(kb.id)).isEmpty())
    }
}
