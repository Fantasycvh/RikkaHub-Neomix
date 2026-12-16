package app.androidrik.rikkahub.di

import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.transformers.TransformerChainRegistry
import app.androidrik.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import app.androidrik.rikkahub.data.ai.transformers.defaultTransformerChainRegistry
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.service.AndroidChatStrings
import app.androidrik.rikkahub.service.AuxGenerationStrings
import app.androidrik.rikkahub.service.AuxJobRegistry
import app.androidrik.rikkahub.service.AuxTextCompleter
import app.androidrik.rikkahub.service.ChatErrorReporter
import app.androidrik.rikkahub.service.CompressionCheckpointPersistence
import app.androidrik.rikkahub.service.CompressionStrings
import app.androidrik.rikkahub.service.GenerationRequestStrings
import app.androidrik.rikkahub.service.GroupChatStrings
import app.androidrik.rikkahub.service.GroupConversationPersistence
import app.androidrik.rikkahub.service.GroupModeratorCompleter
import app.androidrik.rikkahub.service.ManualCompressionRegistry
import app.androidrik.rikkahub.service.MessageDispatcherAttachmentStore
import app.androidrik.rikkahub.service.MessageDispatcherStrings
import app.androidrik.rikkahub.service.MessageEditorPersistence
import app.androidrik.rikkahub.service.ProviderAuxTextCompleter
import app.androidrik.rikkahub.service.ProviderGroupModeratorCompleter
import app.androidrik.rikkahub.service.RepositoryCompressionCheckpointPersistence
import app.androidrik.rikkahub.service.RepositoryGroupConversationPersistence
import app.androidrik.rikkahub.service.RepositoryMessageDispatcherAttachmentStore
import app.androidrik.rikkahub.service.RepositoryMessageEditorPersistence
import app.androidrik.rikkahub.service.WorldBookTimingCoordinator
import app.androidrik.rikkahub.service.createCompressionSummaryRunner
import org.koin.dsl.module

/**
 * `ChatService` 协作设施与独立业务组件的 Koin 装配模块（第五轮治理）：
 * 统一绑定无环底座、注册表、文案及持久化适配器，并显式暴露窄接口类型。
 */
internal val chatServiceModule = module {
    single { ChatErrorReporter() }
    single { AuxJobRegistry() }
    single { ManualCompressionRegistry() }

    single<TransformerChainRegistry> {
        defaultTransformerChainRegistry(get(), WorkspaceReminderTransformer(get()))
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
    single<MessageDispatcherAttachmentStore> {
        RepositoryMessageDispatcherAttachmentStore(
            chatDraftStore = getOrNull<ChatDraftStore>(),
            conversationRepo = get(),
            filesManager = get(),
        )
    }
}
