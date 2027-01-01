package app.androidrik.rikkahub.di

import android.content.ContextWrapper
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerChainRegistry
import app.androidrik.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingEffect
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.dao.ConversationWorldBookStateDAO
import app.androidrik.rikkahub.data.db.dao.WorkspaceDAO
import app.androidrik.rikkahub.data.db.entity.ConversationWorldBookStateEntity
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.service.AuxJobRegistry
import app.androidrik.rikkahub.service.ChatErrorReporter
import app.androidrik.rikkahub.service.ChatSessionReadAccess
import app.androidrik.rikkahub.service.ChatSessionStore
import app.androidrik.rikkahub.service.DeferredChatSessionStore
import app.androidrik.rikkahub.service.FakeChatSessionStore
import app.androidrik.rikkahub.service.ManualCompressionRegistry
import app.androidrik.rikkahub.service.WorldBookTimingCoordinator
import app.androidrik.workspace.WorkspaceManager
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class ChatServiceModuleTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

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
            "single { ChatErrorReporter(get<AppScope>()) }",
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
            "single<ChatSessionStore>",
            "DeferredChatSessionStore {",
            "single<ChatSessionReadAccess>",
            "ChatSessionFiles(",
            "ChatTurnTasks(",
            "ConversationHistoryLoader(",
            "ConversationMetadataEditor(",
            "MessageTranslationController(",
            "single<MessageTranslationStrings>",
            "ConversationOrganizer(",
            "ConversationAnchorManager(",
            "single<AuxMetadataStore>",
            "ChatAuxMetadataStore(",
            "ChatAuxiliaryGenerator(",
            "PromptInspectionController(",
            "single<GenerationMemoryGateway>",
            "DefaultGenerationMemoryGateway(",
            "GenerationToolGatewayFactory {",
            "DefaultGenerationToolGateway(",
            "ChatCoordinatorFactories(",
        )
        expectedBindings.forEach { binding ->
            assertTrue("ChatServiceModule 缺少显式绑定：$binding", binding in moduleSrc)
        }
        val tasks = moduleSrc.substringAfter("ChatTurnTasks(").substringBefore("single<MessageDispatcherAttachmentStore>")
        assertTrue("appScope = get<AppScope>()," in tasks)
        assertTrue("taskHandoffs = get()," in tasks)
        assertTrue("taskHandoffs = get()," in appModuleSrc.substringAfter("SubagentRunner(").substringBefore("\n        )"))
        assertTrue("single { app.androidrik.rikkahub.service.TaskHandoffRegistry() }" in appModuleSrc)
        val chatServiceBlock = appModuleSrc.substringAfter("ChatService(").substringBefore("\n        )")
        for (dependency in listOf("organizer", "anchorManager", "metadataEditor", "translationController", "historyLoader", "sessionFiles", "turnTasks")) {
            assertTrue("$dependency must use the production binding", "$dependency = get()," in chatServiceBlock)
        }
        for (repository in listOf("folderRepository", "memoryRepository", "memoryFiles", "filesManager", "chatDraftStore", "workspaceRepository", "taskHandoffs")) {
            assertFalse("ChatService should delegate access to $repository", repository in chatServiceBlock)
        }
        assertTrue("AppModule 的 ChatService 必须注入 coordinators = get()", "coordinators = get()," in chatServiceBlock)
        assertTrue("AppModule 的 ChatService 不应再直接传递被工厂收口的底层依赖", "groupWorkspaceManager" !in chatServiceBlock)
    }

    @Test
    fun `production modules resolve the registry with the registered template transformer`() {
        // Skip Android startup listeners. Keep the production transformer and repository bindings.
        val isolatedStorage = module {
            single {
                SettingsStore(
                    ContextWrapper(null),
                    AppScope().apply { cancel() },
                    File(temporaryFolder.root, "settings.preferences_pb"),
                )
            }
            // The production HTTP client requires Android's Context to derive Accept-Language.
            single { okhttp3.OkHttpClient() }
            single { WorkspaceManager(temporaryFolder.newFolder("workspaces")) }
            single<WorkspaceDAO> {
                object : WorkspaceDAO {
                    override fun listFlow() = flowOf(emptyList<WorkspaceEntity>())
                    override suspend fun getById(id: String) = null
                    override suspend fun getByRoot(root: String) = null
                    override suspend fun getAll() = emptyList<WorkspaceEntity>()
                    override suspend fun upsert(workspace: WorkspaceEntity) = Unit
                    override suspend fun updateShellStatus(id: String, shellStatus: String, updatedAt: Long) = 0
                    override suspend fun setShellCompatibilityMode(id: String, enabled: Boolean, updatedAt: Long) = 0
                    override suspend fun setFastShell(id: String, enabled: Boolean, updatedAt: Long) = 0
                    override suspend fun updateName(id: String, value: String, updatedAt: Long) = 0
                    override suspend fun updateSsh(id: String, name: String, value: String, updatedAt: Long) = 0
                    override suspend fun updateMaxReadFileBytes(id: String, value: Long, updatedAt: Long) = 0
                    override suspend fun updateToolApprovals(id: String, value: String, updatedAt: Long) = 0
                    override suspend fun updateShellBlockRules(id: String, value: String, updatedAt: Long) = 0
                    override suspend fun updatePackageMirrors(id: String, value: String, updatedAt: Long) = 0
                    override suspend fun updateStorageMounts(id: String, value: String, updatedAt: Long) = 0
                    override fun getSandboxId(id: String): String? = null
                    override fun setSandboxId(id: String, sandboxId: String?): Int = 0
                    override fun getSandboxConfig(id: String): String? = null
                    override fun updateSandbox(id: String, name: String, config: String, updatedAt: Long): Int = 0
                    override fun deleteByIdBlocking(id: String): Int = 0
                    override suspend fun deleteById(id: String) = 0
                }
            }
        }
        val app = KoinApplication.init().modules(
            appModule, viewModelModule, dataSourceModule, repositoryModule, isolatedStorage,
        )
        try {
            val registry = app.koin.get<TransformerChainRegistry>()
            val chain = registry.snapshot(emptyList()).inputTransformers
            assertSame(app.koin.get<TemplateTransformer>(), chain.filterIsInstance<TemplateTransformer>().single())
            assertEquals(1, chain.count { it is WorkspaceReminderTransformer })
        } finally {
            app.close()
        }
    }

    @Test
    fun `deferredChatSessionStore breaks cycles in both resolution orders and delegates every method`() {
        class Host(val store: FakeChatSessionStore, val consumer: Any)
        class Consumer(val store: ChatSessionStore, val readAccess: ChatSessionReadAccess)

        listOf(true, false).forEach { hostFirst ->
            val backing = FakeChatSessionStore()
            val app = koinApplication {
                modules(
                    module {
                        single<ChatSessionStore> { DeferredChatSessionStore { get<Host>().store } }
                        single<ChatSessionReadAccess> { get<ChatSessionStore>() }
                        single { Consumer(get(), get()) }
                        single { Host(backing, get<Consumer>()) }
                    },
                )
            }
            try {
                val (host, consumer) = if (hostFirst) {
                    app.koin.get<Host>() to app.koin.get<Consumer>()
                } else {
                    val c = app.koin.get<Consumer>()
                    app.koin.get<Host>() to c
                }
                assertSame(consumer.store, consumer.readAccess)
                val id = Uuid.random()
                val conv = Conversation.ofId(id, Uuid.random()).copy(title = "initial")
                backing.db[id] = conv
                assertEquals("initial", consumer.readAccess.currentConversation(id).title)

                consumer.store.putConversation(id, conv.copy(title = "updated"))
                assertEquals("updated", host.store.currentConversation(id).title)
                consumer.store.updateConversationState(id) { it.copy(title = "transformed") }
                assertEquals("transformed", backing.sessions.getValue(id).state.value.title)
                assertEquals(1, consumer.readAccess.allSessions().size)
                assertSame(backing.sessions[id], consumer.readAccess.sessionOrNull(id))

                consumer.store.removeSession(id)
                assertEquals(0, consumer.readAccess.allSessions().size)
            } finally {
                app.close()
            }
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
        val pending = ArrayDeque<Runnable>()
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                pending.addLast(block)
            }
        }
        val writes = mutableListOf<String>()
        var stored: ConversationWorldBookStateEntity? = null
        val fakeDao = object : ConversationWorldBookStateDAO {
            override suspend fun get(conversationId: String): ConversationWorldBookStateEntity? =
                stored?.takeIf { it.conversationId == conversationId }

            override suspend fun upsert(state: ConversationWorldBookStateEntity) {
                writes += state.stateJson
                stored = state
            }

            override suspend fun delete(conversationId: String) {
                if (stored?.conversationId == conversationId) stored = null
            }
        }
        val scope = CoroutineScope(dispatcher)
        val coordinator = WorldBookTimingCoordinator(
            appScope = scope,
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

        try {
            coordinator.persist(id, state1)
            coordinator.persist(id, state2)
            val loaded = async(start = CoroutineStart.UNDISPATCHED) { coordinator.load(id) }
            assertFalse("load must wait for the latest pending write", loaded.isCompleted)

            // Run the successor before the first job can acquire the repository mutex.
            pending.removeLast().run()
            assertTrue("successor overtook its predecessor", writes.isEmpty())
            pending.removeFirst().run()
            assertEquals(1, writes.size)
            assertTrue(writes.single().contains("first"))
            pending.removeFirst().run()
            assertEquals(2, writes.size)
            assertEquals(state2, loaded.await())
        } finally {
            scope.cancel()
        }
    }
}
