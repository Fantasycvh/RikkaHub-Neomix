package app.androidrik.rikkahub.di

import android.util.Log
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerChainRegistry
import app.androidrik.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import app.androidrik.rikkahub.data.ai.transformers.defaultTransformerChainRegistry
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.service.AndroidChatStrings
import app.androidrik.rikkahub.service.AuxGenerationStrings
import app.androidrik.rikkahub.service.AuxJobRegistry
import app.androidrik.rikkahub.service.AuxMetadataStore
import app.androidrik.rikkahub.service.AuxTextCompleter
import app.androidrik.rikkahub.service.ChatAuxMetadataStore
import app.androidrik.rikkahub.service.ChatAuxiliaryGenerator
import app.androidrik.rikkahub.service.ChatCoordinatorFactories
import app.androidrik.rikkahub.service.ChatErrorReporter
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ChatSessionFiles
import app.androidrik.rikkahub.service.ChatSessionReadAccess
import app.androidrik.rikkahub.service.ChatSessionStore
import app.androidrik.rikkahub.service.ChatTurnTasks
import app.androidrik.rikkahub.service.CompressionCheckpointPersistence
import app.androidrik.rikkahub.service.CompressionStrings
import app.androidrik.rikkahub.service.ConversationAnchorManager
import app.androidrik.rikkahub.service.ConversationHistoryLoader
import app.androidrik.rikkahub.service.ConversationMetadataEditor
import app.androidrik.rikkahub.service.ConversationOrganizer
import app.androidrik.rikkahub.service.DefaultGenerationMemoryGateway
import app.androidrik.rikkahub.service.DefaultGenerationToolGateway
import app.androidrik.rikkahub.service.DeferredChatSessionStore
import app.androidrik.rikkahub.service.GenerationMemoryGateway
import app.androidrik.rikkahub.service.GenerationRequestStrings
import app.androidrik.rikkahub.service.GenerationToolGatewayFactory
import app.androidrik.rikkahub.service.GroupChatStrings
import app.androidrik.rikkahub.service.GroupConversationPersistence
import app.androidrik.rikkahub.service.GroupModeratorCompleter
import app.androidrik.rikkahub.service.ManualCompressionRegistry
import app.androidrik.rikkahub.service.MessageDispatcherAttachmentStore
import app.androidrik.rikkahub.service.MessageDispatcherStrings
import app.androidrik.rikkahub.service.MessageEditorPersistence
import app.androidrik.rikkahub.service.MessageTranslationController
import app.androidrik.rikkahub.service.MessageTranslationStrings
import app.androidrik.rikkahub.service.PromptInspectionController
import app.androidrik.rikkahub.service.ProviderAuxTextCompleter
import app.androidrik.rikkahub.service.ProviderGroupModeratorCompleter
import app.androidrik.rikkahub.service.RepositoryCompressionCheckpointPersistence
import app.androidrik.rikkahub.service.RepositoryConversationOrganizationStore
import app.androidrik.rikkahub.service.RepositoryGroupConversationPersistence
import app.androidrik.rikkahub.service.RepositoryMessageDispatcherAttachmentStore
import app.androidrik.rikkahub.service.RepositoryMessageEditorPersistence
import app.androidrik.rikkahub.service.WorldBookTimingCoordinator
import app.androidrik.rikkahub.service.createCompressionSummaryRunner
import kotlinx.coroutines.flow.first
import org.koin.dsl.module

/**
 * `ChatService` 协作设施与独立业务组件的 Koin 装配模块（第五轮治理）：
 * 统一绑定无环底座、注册表、文案、持久化适配器及纯会话消费组件，并显式暴露窄接口类型。
 */
internal val chatServiceModule = module {
    single { ChatErrorReporter(get<AppScope>()) }
    single { AuxJobRegistry() }
    single { ManualCompressionRegistry() }

    single<TransformerChainRegistry> {
        defaultTransformerChainRegistry(
            template = get<TemplateTransformer>(),
            workspaceReminder = WorkspaceReminderTransformer(get()),
        )
    }

    single {
        WorldBookTimingCoordinator(
            appScope = get<AppScope>(),
            repository = getOrNull<WorldBookTimingRepository>(),
        )
    }

    single { AndroidChatStrings(context = get()) }
    single<CompressionStrings> { get<AndroidChatStrings>() }
    single<GroupChatStrings> { get<AndroidChatStrings>() }
    single<GenerationRequestStrings> { get<AndroidChatStrings>() }
    single<MessageDispatcherStrings> { get<AndroidChatStrings>() }
    single<AuxGenerationStrings> { get<AndroidChatStrings>() }
    single<MessageTranslationStrings> { get<AndroidChatStrings>() }

    single { createCompressionSummaryRunner(providerManager = get(), usageRecorder = get()) }
    single<AuxTextCompleter> { ProviderAuxTextCompleter(providerManager = get(), usageRecorder = get()) }
    single<GroupModeratorCompleter> { ProviderGroupModeratorCompleter(providerManager = get(), usageRecorder = get()) }

    single<CompressionCheckpointPersistence> {
        RepositoryCompressionCheckpointPersistence(conversationRepo = get())
    }
    single<GroupConversationPersistence> {
        RepositoryGroupConversationPersistence(database = get(), conversationRepo = get())
    }
    single<MessageEditorPersistence> {
        RepositoryMessageEditorPersistence(conversationRepo = get(), filesManager = get())
    }
    single {
        ChatSessionFiles(
            filesManager = get(),
            chatDraftStore = getOrNull<ChatDraftStore>(),
        )
    }
    single {
        ChatTurnTasks(
            appScope = get<AppScope>(),
            database = get(),
            workspaceRepository = get(),
            taskHandoffs = get(),
        )
    }
    single<MessageDispatcherAttachmentStore> {
        RepositoryMessageDispatcherAttachmentStore(
            chatDraftStore = getOrNull<ChatDraftStore>(),
            conversationRepo = get(),
            filesManager = get(),
        )
    }

    // 延迟解析 ChatService.sessionStore 切断 Layer 2a 单例与 ChatService 之间的构造期环路
    single<ChatSessionStore> {
        DeferredChatSessionStore { get<ChatService>().sessionStore }
    }
    single<ChatSessionReadAccess> { get<ChatSessionStore>() }

    single {
        ConversationHistoryLoader(
            sessions = get(),
            conversationRepo = get(),
            settingsStore = get(),
            logInfo = { Log.i("ChatService", it) },
        )
    }

    single { ConversationMetadataEditor(sessions = get(), conversationRepo = get()) }

    single {
        ConversationOrganizer(
            sessions = get(),
            store = RepositoryConversationOrganizationStore(
                settingsStore = get(),
                conversations = get(),
                folders = get(),
            ),
        )
    }

    single {
        ConversationAnchorManager(
            sessions = get(),
            settingsStore = get(),
            conversationRepo = get(),
            memoryRepository = get(),
            memoryFiles = get(),
        )
    }

    single {
        val settingsStore = get<SettingsStore>()
        val generation = get<GenerationHandler>()
        MessageTranslationController(
            appScope = get<AppScope>(),
            sessions = get(),
            loadSettings = { settingsStore.settingsFlow.first() },
            translateText = generation::translateText,
            strings = get(),
            errorReporter = get(),
        )
    }

    single<AuxMetadataStore> {
        ChatAuxMetadataStore(
            sessions = get(),
            conversationRepo = get(),
        )
    }

    single {
        val settingsStore = get<SettingsStore>()
        ChatAuxiliaryGenerator(
            loadSettings = { settingsStore.settingsFlow.first() },
            completeText = get(),
            errorReporter = get(),
            strings = get(),
            metadataStore = get(),
            logWarn = { Log.w("ChatService", it) },
        )
    }

    single {
        val sessionRead = get<ChatSessionReadAccess>()
        val worldBookTiming = get<WorldBookTimingCoordinator>()
        PromptInspectionController(
            context = get(),
            appScope = get(),
            settingsStore = get(),
            pluginManager = get(),
            mcpManager = get(),
            transformerRegistry = get(),
            chatToolFactory = get(),
            memoryRepository = get(),
            sharedMemories = get(),
            isScheduled = { id ->
                sessionRead.sessionOrNull(id)?.backgroundTaskOwner?.startsWith("sched:") == true
            },
            memoryFiles = get(),
            conversationFlow = { id -> sessionRead.getOrCreateSession(id).state },
            loadWorldBookTimingState = { id -> worldBookTiming.load(id) },
        )
    }

    single<GenerationMemoryGateway> {
        DefaultGenerationMemoryGateway(
            sessions = get(),
            conversationRepo = get(),
            memoryRepository = get(),
            sharedMemories = get(),
            memoryFiles = get(),
            worldBookTiming = get(),
        )
    }

    single {
        GenerationToolGatewayFactory { collectAwaitableTasks, onChangeGroupMemory ->
            DefaultGenerationToolGateway(
                sessions = get(),
                conversationRepo = get(),
                mcpManager = get(),
                transformerRegistry = get(),
                pluginManager = get(),
                chatToolFactory = get(),
                collectAwaitableTasks = collectAwaitableTasks,
                onChangeGroupMemory = onChangeGroupMemory,
            )
        }
    }

    single {
        ChatCoordinatorFactories(
            appScope = get(),
            settingsStore = get(),
            compressionCheckpoints = get(),
            compressionSummaryRunner = get(),
            manualCompressRegistry = get(),
            auxJobs = get(),
            errorReporter = get(),
            chatStrings = get(),
            groupPersistence = get(),
            groupWorkspaceManager = get(),
            groupModeratorCompleter = get(),
            messageEditorPersistence = get(),
            chatMediaGeneration = get(),
            generationMemoryGateway = get(),
            generationToolGatewayFactory = get(),
            attachmentStore = get(),
        )
    }
}
