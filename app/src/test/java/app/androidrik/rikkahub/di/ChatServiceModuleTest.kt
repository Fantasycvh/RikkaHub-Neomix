package app.androidrik.rikkahub.di

import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingEffect
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.db.dao.ConversationWorldBookStateDAO
import app.androidrik.rikkahub.data.db.entity.ConversationWorldBookStateEntity
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.service.AuxJobRegistry
import app.androidrik.rikkahub.service.ChatErrorReporter
import app.androidrik.rikkahub.service.ManualCompressionRegistry
import app.androidrik.rikkahub.service.WorldBookTimingCoordinator
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class ChatServiceModuleTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun mainSource(relative: String): String = listOf(
        File("src/main/java/$relative"),
        File("app/src/main/java/$relative"),
    ).first { it.exists() }.readText().replace("\r\n", "\n")

    @Test
    fun `chatServiceModule is included in appModule and explicitly binds every Layer 1 interface`() {
        val appModuleSrc = mainSource("app/androidrik/rikkahub/di/AppModule.kt")
        assertTrue(
            "appModule 必须挂载 chatServiceModule",
            "includes(chatServiceModule)" in appModuleSrc,
        )

        val moduleSrc = mainSource("app/androidrik/rikkahub/di/ChatServiceModule.kt")
        val expectedBindings = listOf(
            "single { ChatErrorReporter() }",
            "single { AuxJobRegistry() }",
            "single { ManualCompressionRegistry() }",
            "single<TransformerChainRegistry>",
            "single { AndroidChatStrings(",
            "single<CompressionStrings>",
            "single<GroupChatStrings>",
            "single<GenerationRequestStrings>",
            "single<MessageDispatcherStrings>",
            "single<AuxGenerationStrings>",
            "single<AuxTextCompleter>",
            "single<GroupModeratorCompleter>",
            "single<CompressionCheckpointPersistence>",
            "single<GroupConversationPersistence>",
            "single<MessageEditorPersistence>",
            "single<MessageDispatcherAttachmentStore>",
        )
        expectedBindings.forEach { binding ->
            assertTrue("ChatServiceModule 缺少显式绑定：$binding", binding in moduleSrc)
        }
    }

    @Test
    fun `koin resolves zero-Android Layer 1 registries and coordinator as singletons`() {
        val app = koinApplication {
            modules(
                module { single { AppScope() } },
                chatServiceModule,
            )
        }
        try {
            val koin = app.koin
            assertSame(koin.get<ChatErrorReporter>(), koin.get<ChatErrorReporter>())
            assertSame(koin.get<AuxJobRegistry>(), koin.get<AuxJobRegistry>())
            assertSame(koin.get<ManualCompressionRegistry>(), koin.get<ManualCompressionRegistry>())
            assertSame(koin.get<WorldBookTimingCoordinator>(), koin.get<WorldBookTimingCoordinator>())
        } finally {
            app.close()
        }
    }

    @Test
    fun `errorReporter dismissByConversation removes only errors of that conversation`() {
        val reporter = ChatErrorReporter()
        val target = Uuid.random()
        val other = Uuid.random()
        reporter.addError(IllegalStateException("a"), conversationId = target)
        reporter.addError(IllegalStateException("b"), conversationId = other)
        reporter.addError(IllegalStateException("global"), conversationId = null)

        reporter.dismissByConversation(target)

        assertEquals(listOf(other, null), reporter.errors.value.map { it.conversationId })
    }

    @Test
    fun `worldBookTimingCoordinator serializes writes FIFO per conversation and load awaits in-flight write`() = runTest {
        val id = Uuid.random()
        val firstGate = CompletableDeferred<Unit>()
        var stored: ConversationWorldBookStateEntity? = null
        val fakeDao = object : ConversationWorldBookStateDAO {
            override suspend fun get(conversationId: String): ConversationWorldBookStateEntity? =
                stored?.takeIf { it.conversationId == conversationId }

            override suspend fun upsert(state: ConversationWorldBookStateEntity) {
                if (state.stateJson.contains("first")) {
                    firstGate.await()
                }
                stored = state
            }

            override suspend fun delete(conversationId: String) {
                if (stored?.conversationId == conversationId) stored = null
            }
        }
        val coordinator = WorldBookTimingCoordinator(
            appScope = backgroundScope,
            repository = WorldBookTimingRepository(fakeDao),
            logWarn = { _, _ -> },
        )

        val state1 = WorldBookTimingState(
            messageCount = 1,
            effects = mapOf("first" to WorldBookTimingEffect("sig1", 1)),
        )
        val state2 = WorldBookTimingState(
            messageCount = 2,
            effects = mapOf("second" to WorldBookTimingEffect("sig2", 2)),
        )

        coordinator.persist(id, state1)
        coordinator.persist(id, state2)
        firstGate.complete(Unit)

        val loaded = coordinator.load(id)
        assertEquals(state2, loaded)
    }
}
