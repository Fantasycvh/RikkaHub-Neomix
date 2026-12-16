package app.androidrik.rikkahub.service

import android.util.Log
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.UsageRecorder
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val ADAPTER_TAG = "ChatService"

/**
 * 冷启动等设置落盘的兜底上限。正常 DataStore 首读是百毫秒级；
 * 超时说明读链异常，此时退回当前流值并让下游以可见错误收尾，而不是挂死。
 */
internal val CHAT_SETTINGS_AWAIT_TIMEOUT = 15.seconds

internal suspend fun SettingsStore.awaitSettingsOrCurrent(): Settings =
    withTimeoutOrNull(CHAT_SETTINGS_AWAIT_TIMEOUT) { awaitLoaded() } ?: settingsFlow.value

/**
 * 世界书时序状态的 App-scope FIFO 读写协调器：
 * 写操作在轮次取消后仍保底落盘，下一轮发送/预览读取前先等同会话在途写完成。
 */
internal class WorldBookTimingCoordinator(
    private val appScope: CoroutineScope,
    private val repository: WorldBookTimingRepository?,
    private val logWarn: (String, Throwable) -> Unit = { message, error -> Log.w(ADAPTER_TAG, message, error) },
) {
    private val writes = ConcurrentHashMap<Uuid, Job>()

    suspend fun load(id: Uuid): WorldBookTimingState {
        writes[id]?.join()
        return try {
            repository?.read(id.toString()) ?: WorldBookTimingState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn("worldbook timing read failed; starting empty", error)
            WorldBookTimingState()
        }
    }

    fun persist(id: Uuid, state: WorldBookTimingState?) {
        val repo = repository ?: return
        val job = writes.compute(id) { _, previous ->
            appScope.launch(start = CoroutineStart.LAZY) {
                previous?.join()
                try {
                    if (state == null) repo.delete(id.toString()) else repo.save(id.toString(), state)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Includes deletion while queued: never stop generation.
                    logWarn("worldbook timing write failed; continuing generation", error)
                }
            }
        }!!
        job.invokeOnCompletion { writes.remove(id, job) }
        job.start()
    }
}

internal fun createCompressionSummaryRunner(
    providerManager: ProviderManager,
    usageRecorder: UsageRecorder,
): CompressionSummaryRunner = CompressionSummaryRunner(
    logInfo = { Log.i(ADAPTER_TAG, it) },
    logWarn = { Log.w(ADAPTER_TAG, it) },
    handlerFactory = CompressionHandlerFactory { provider, conversationId, onRequestFinished, requestObserver ->
        val wrapped = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            UsageTag(UsageSource.COMPRESSION, conversationId = conversationId),
            onRequestFinished = onRequestFinished,
            requestObserver = requestObserver,
        )
        CompressionTextHandler { p, messages, params ->
            wrapped.generateText(providerSetting = p, messages = messages, params = params)
        }
    },
)

internal class ProviderAuxTextCompleter(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
) : AuxTextCompleter {
    override suspend fun generateText(
        provider: ProviderSetting,
        messages: List<UIMessage>,
        params: app.androidrik.ai.provider.TextGenerationParams,
        tag: UsageTag,
    ): TextGenerationResult {
        val providerHandler = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            tag,
        )
        return providerHandler.generateText(
            providerSetting = provider,
            messages = messages,
            params = params,
        )
    }
}

internal class ProviderGroupModeratorCompleter(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
) : GroupModeratorCompleter {
    override suspend fun complete(
        conversationId: Uuid,
        assistantId: Uuid,
        provider: ProviderSetting,
        model: Model,
        reasoningLevel: ReasoningLevel,
        messages: List<UIMessage>,
        requestObserver: ProviderRequestObserver,
    ): TextGenerationResult {
        val providerHandler = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            UsageTag(UsageSource.CHAT, assistantId = assistantId, conversationId = conversationId),
            requestObserver = requestObserver,
        )
        return providerHandler.generateText(
            providerSetting = provider,
            messages = messages,
            params = backgroundTextGenerationParams(
                model = model,
                reasoningLevel = reasoningLevel,
            ).copy(sessionId = conversationId.toString()),
        )
    }
}

internal class RepositoryCompressionCheckpointPersistence(
    private val conversationRepo: ConversationRepository,
) : CompressionCheckpointPersistence {
    override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary) =
        conversationRepo.addCompressionCheckpoint(checkpoint)

    override suspend fun trimCompressionCheckpoints(conversationId: Uuid) =
        conversationRepo.trimCompressionCheckpoints(conversationId)

    override suspend fun pruneCompressedPrefix(
        conversationId: Uuid,
        boundaryNodeId: Uuid,
        activeLeafNodeId: Uuid?,
        nodeBodies: List<MessageNode>,
    ) = conversationRepo.pruneCompressedPrefix(
        conversationId = conversationId,
        boundaryNodeId = boundaryNodeId,
        activeLeafNodeId = activeLeafNodeId,
        nodeBodies = nodeBodies,
    )

    override suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String) =
        conversationRepo.updateCompressionCheckpointContent(summaryId, content)

    override suspend fun deleteCompressionCheckpoint(summaryId: Long) =
        conversationRepo.deleteCompressionCheckpoint(summaryId)
}

internal class RepositoryGroupConversationPersistence(
    private val database: AppDatabase,
    private val conversationRepo: ConversationRepository,
) : GroupConversationPersistence {
    override suspend fun insertConversation(conversation: Conversation) =
        conversationRepo.insertConversation(conversation)

    override suspend fun getConversationById(conversationId: Uuid): Conversation? =
        conversationRepo.getConversationById(conversationId)

    override suspend fun existsConversationById(conversationId: Uuid): Boolean =
        conversationRepo.existsConversationById(conversationId)

    override suspend fun updateUpstreamConfig(
        conversationId: Uuid,
        upstreamConfig: UpstreamConversationConfig?,
    ) = conversationRepo.updateConversationUpstreamConfig(conversationId, upstreamConfig)

    override suspend fun updateUpstreamConfigAndTitle(
        conversationId: Uuid,
        upstreamConfig: UpstreamConversationConfig?,
        titleToPersist: String?,
    ) = database.withTransaction {
        conversationRepo.updateConversationUpstreamConfig(conversationId, upstreamConfig)
        if (titleToPersist != null) conversationRepo.updateTitle(conversationId, titleToPersist)
    }

    override suspend fun updateUpstreamConfigAndMemoryDisabled(
        conversationId: Uuid,
        upstreamConfig: UpstreamConversationConfig?,
        memoryDisabled: Boolean,
    ) = database.withTransaction {
        conversationRepo.updateConversationUpstreamConfig(conversationId, upstreamConfig)
        conversationRepo.updateConversationMemoryDisabled(conversationId, memoryDisabled)
    }

    override suspend fun deleteConversation(conversation: Conversation, deleteFiles: Boolean) =
        conversationRepo.deleteConversation(conversation, deleteFiles = deleteFiles)
}

internal class RepositoryMessageEditorPersistence(
    private val conversationRepo: ConversationRepository,
    private val filesManager: FilesManager,
) : MessageEditorPersistence {
    override suspend fun getTitlesOfAssistant(assistantId: Uuid): Set<String> =
        conversationRepo.getTitlesOfAssistant(assistantId)

    override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary =
        conversationRepo.addCompressionCheckpoint(checkpoint)

    override fun copyLocalFile(url: String): String? =
        filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()?.toString()
}

internal class RepositoryMessageDispatcherAttachmentStore(
    private val chatDraftStore: ChatDraftStore?,
    private val conversationRepo: ConversationRepository,
    private val filesManager: FilesManager,
) : MessageDispatcherAttachmentStore {
    override suspend fun hasDraft(conversationId: Uuid): Boolean =
        chatDraftStore?.get(conversationId)?.isEmpty == false

    override fun hasDraftImmediate(conversationId: Uuid): Boolean =
        chatDraftStore?.getImmediate(conversationId)?.isEmpty == false

    override suspend fun hasPersistedFileReference(url: String): Boolean =
        conversationRepo.hasFileReference(url)

    override fun allDraftReferencedLocalFileUrls(): Set<String> =
        chatDraftStore?.allReferencedLocalFileUrls().orEmpty()

    override fun deleteChatFileUrls(urls: List<String>) =
        filesManager.deleteChatFiles(urls.map { it.toUri() })
}
