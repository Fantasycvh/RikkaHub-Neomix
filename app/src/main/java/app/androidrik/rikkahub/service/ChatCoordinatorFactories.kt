package app.androidrik.rikkahub.service

import android.os.SystemClock
import android.util.Log
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.files.GroupWorkspaceManager
import app.androidrik.rikkahub.data.media.ChatMediaGeneration
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.GroupMemoryEntry
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first

private const val FACTORY_TAG = "ChatService"

/**
 * 生命周期耦合协调器的 Koin 统一装配工厂（第五轮治理）：
 * 由 DI 层注入无状态底座、注册表与网关依赖，[ChatService] 仅提供 `sessionStore`
 * 与生成/停止/恢复等核心生命周期回调；本工厂仅由 [ChatService] 持有，绝不下传给任何子组件。
 */
internal class ChatCoordinatorFactories(
    private val appScope: AppScope,
    private val settingsStore: SettingsStore,
    private val compressionCheckpoints: CompressionCheckpointPersistence,
    private val compressionSummaryRunner: CompressionSummaryRunner,
    private val manualCompressRegistry: ManualCompressionRegistry,
    private val auxJobs: AuxJobRegistry,
    private val errorReporter: ChatErrorReporter,
    private val chatStrings: AndroidChatStrings,
    private val groupPersistence: GroupConversationPersistence,
    private val groupWorkspaceManager: GroupWorkspaceManager,
    private val groupModeratorCompleter: GroupModeratorCompleter,
    private val messageEditorPersistence: MessageEditorPersistence,
    private val chatMediaGeneration: ChatMediaGeneration,
    private val generationMemoryGateway: GenerationMemoryGateway,
    private val generationToolGatewayFactory: GenerationToolGatewayFactory,
    private val attachmentStore: MessageDispatcherAttachmentStore,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
) {
    fun createCompressionController(
        sessions: ChatSessionStore,
        notifyNoticeDelivery: () -> Unit,
        forkFromCompressionWindow: suspend (Uuid) -> Conversation?,
        onManualCompressionFinished: (Uuid) -> Unit,
    ): ChatCompressionController = ChatCompressionController(
        appScope = appScope,
        awaitSettings = { settingsStore.awaitSettingsOrCurrent() },
        latestSettings = { settingsStore.settingsFlow.first() },
        conversations = sessions,
        checkpoints = compressionCheckpoints,
        summaryRunner = compressionSummaryRunner,
        errorReporter = errorReporter,
        strings = chatStrings,
        notifyNoticeDelivery = notifyNoticeDelivery,
        forkFromCompressionWindow = forkFromCompressionWindow,
        onManualCompressionFinished = onManualCompressionFinished,
        manualCompressRegistry = manualCompressRegistry,
        logInfo = { Log.i(FACTORY_TAG, it) },
        logWarn = { message, error -> if (error != null) Log.w(FACTORY_TAG, message, error) else Log.w(FACTORY_TAG, message) },
        logError = { message, error -> Log.e(FACTORY_TAG, message, error) },
    )

    fun createGroupChatManager(
        sessions: ChatSessionStore,
        deletionHooks: GroupDeletionHooks,
    ): GroupChatManager = GroupChatManager(
        awaitSettings = { settingsStore.awaitSettingsOrCurrent() },
        currentSettings = { settingsStore.settingsFlow.value },
        conversations = sessions,
        persistence = groupPersistence,
        deletionHooks = deletionHooks,
        workspaceManager = groupWorkspaceManager,
        strings = chatStrings,
        manualCompressRegistry = manualCompressRegistry,
        auxJobs = auxJobs,
        errorReporter = errorReporter,
    )

    fun createGroupDiscussionCoordinator(
        sessions: ChatSessionReadAccess,
        compressForGroupRound: GroupRoundCompressor,
        completeMemberTurn: GroupMemberTurnExecutor,
        onGenerationDone: suspend (Uuid) -> Unit,
    ): GroupDiscussionCoordinator = GroupDiscussionCoordinator(
        appScope = appScope,
        awaitSettings = { settingsStore.awaitSettingsOrCurrent() },
        currentSettings = { settingsStore.settingsFlow.value },
        sessions = sessions,
        compressForGroupRound = compressForGroupRound,
        completeModerator = groupModeratorCompleter,
        completeMemberTurn = completeMemberTurn,
        errorReporter = errorReporter,
        onGenerationDone = onGenerationDone,
        manualCompressRegistry = manualCompressRegistry,
        clockMs = elapsedRealtimeMs,
        logWarn = { message, error -> Log.w(FACTORY_TAG, message, error) },
    )

    fun createMessageEditor(
        sessions: ChatSessionStore,
        onBranchStructureChanged: () -> Unit,
    ): ChatMessageEditor = ChatMessageEditor(
        latestSettings = { settingsStore.settingsFlow.first() },
        conversations = sessions,
        persistence = messageEditorPersistence,
        onBranchStructureChanged = onBranchStructureChanged,
    )

    fun createGenerationRequestFactory(
        sessions: ChatSessionStore,
        collectAwaitableBackgroundTasks: suspend (Uuid, ConversationSession) -> List<String>,
        changeGroupMemory: suspend (Uuid, GroupMemoryChange, GroupChatContext) -> GroupMemoryEntry?,
    ): ChatGenerationRequestFactory = ChatGenerationRequestFactory(
        awaitSettings = { settingsStore.awaitSettingsOrCurrent() },
        currentSettings = { settingsStore.settingsFlow.value },
        sessions = sessions,
        memories = generationMemoryGateway,
        tools = generationToolGatewayFactory.create(
            collectAwaitableTasks = collectAwaitableBackgroundTasks,
            onChangeGroupMemory = changeGroupMemory,
        ),
        errorReporter = errorReporter,
        strings = chatStrings,
        manualCompressRegistry = manualCompressRegistry,
        snapshotMedia = chatMediaGeneration::snapshot,
        elapsedRealtimeMs = elapsedRealtimeMs,
        logInfo = { Log.i(FACTORY_TAG, it) },
        logWarn = { Log.w(FACTORY_TAG, it) },
    )

    fun createMessageDispatcher(
        sessions: ChatSessionStore,
        turnHooks: MessageDispatcherTurnHooks,
    ): ChatMessageDispatcher = ChatMessageDispatcher(
        appScope = appScope,
        awaitSettings = { settingsStore.awaitSettingsOrCurrent() },
        currentSettings = { settingsStore.settingsFlow.value },
        sessions = sessions,
        attachments = attachmentStore,
        turnHooks = turnHooks,
        errorReporter = errorReporter,
        strings = chatStrings,
        manualCompressRegistry = manualCompressRegistry,
        auxJobs = auxJobs,
        logWarn = { message, error -> Log.w(FACTORY_TAG, message, error) },
    )
}
