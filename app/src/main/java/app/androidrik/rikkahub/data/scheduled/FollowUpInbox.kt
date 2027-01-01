package app.androidrik.rikkahub.data.scheduled

import android.content.Context
import android.util.AtomicFile
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryChatSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** A bounded, device-only index. No text, draft edits, grants, or executable payloads. */
@Serializable
internal data class PendingFollowUpRef(
    val source: MemoryChatSource,
    val reply: MemoryChatSource,
    val storeId: String,
    val runAt: Long,
) {
    fun allowed(assistant: Assistant?, now: Long): Boolean =
        assistant != null && assistant.id == source.assistantId && assistant.canSuggestFollowUps() &&
            assistant.memoryId() == storeId && runAt > now

    fun resolve(chat: Conversation?, assistant: Assistant?, now: Long): FollowUpSuggestion? {
        if (chat == null || assistant == null || !allowed(assistant, now)) return null
        val message = chat.suggestionTurn(reply.messageId) ?: return null
        val draft = ChatFollowUpDraft(source, storeId, message.followUpText(), runAt, suggestedBy = reply)
        if (!draft.stillValid(chat, assistant)) return null
        return FollowUpSuggestion(reply.messageId, draft)
    }

    fun prependTo(previous: List<PendingFollowUpRef>): List<PendingFollowUpRef> =
        (listOf(this) + previous.filterNot { it.source.sameTurn(source) }).take(32)
}

private fun MemoryChatSource.sameTurn(other: MemoryChatSource) =
    conversationId == other.conversationId && nodeId == other.nodeId

internal fun FollowUpSuggestion.reference() = PendingFollowUpRef(
    draft.source, requireNotNull(draft.suggestedBy), draft.storeId, draft.runAt,
)

internal class FollowUpInbox(
    context: Context,
    private val settings: SettingsStore,
    private val chats: ConversationRepository,
    private val scheduler: ChatFollowUpScheduler,
    private val scope: AppScope,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "pending-follow-ups-v1.json"))
    private val mutex = Mutex()
    private val index = MutableStateFlow<List<PendingFollowUpRef>?>(null)
    private val ready = index.filterNotNull()

    init {
        scope.launch(Dispatchers.IO) {
            settings.awaitLoaded()
            val saved = runCatching {
                Json.decodeFromString<List<PendingFollowUpRef>>(file.readFully().decodeToString())
            }.getOrDefault(emptyList())
            val visible = saved.filter { it.allowedNow() }.take(32)
            if (visible == saved) index.value = visible else write(visible)
            // Only the small index is watched in the background, never the conversations.
            combine(ready, settings.settingsFlow) { rows, prefs ->
                rows to rows.filterNot {
                    it.allowed(prefs.getAssistantById(it.source.assistantId), System.currentTimeMillis())
                }
            }.distinctUntilChanged().collectLatest { (rows, disabled) ->
                val first = rows.minOfOrNull { it.runAt } ?: return@collectLatest
                if (disabled.isEmpty()) {
                    // Check the wall clock after device sleep/time changes without reloading any messages.
                    while (true) {
                        val remaining = first - System.currentTimeMillis()
                        if (remaining <= 0L) break
                        delay(remaining.coerceAtMost(60_000L))
                    }
                }
                mutex.withLock { write(ready.first().filter { it !in disabled && it.allowedNow() }) }
            }
        }
    }

    private fun PendingFollowUpRef.owner() = settings.settingsFlow.value.getAssistantById(source.assistantId)
    private fun PendingFollowUpRef.allowedNow() = allowed(owner(), System.currentTimeMillis())

    private fun write(rows: List<PendingFollowUpRef>) {
        if (index.value == rows) return
        try {
            if (rows.isEmpty()) {
                file.delete()
            } else {
                val bytes = Json.encodeToString(rows).encodeToByteArray()
                val stream = file.startWrite()
                try {
                    stream.write(bytes)
                    file.finishWrite(stream)
                } catch (e: IOException) {
                    file.failWrite(stream)
                    throw e
                }
            }
        } catch (_: IOException) {
            // Keep the live index on a full disk; never restore a stale confirmation from the old file.
            file.delete()
        }
        index.value = rows
    }

    suspend fun offer(suggestion: FollowUpSuggestion): Boolean = scope.async(Dispatchers.IO) {
        val ref = suggestion.reference()
        mutex.withLock {
            val current = ready.first()
            if (!ref.allowedNow()) return@withLock false
            write(ref.prependTo(current))
            true
        }
    }.await()

    fun contains(suggestion: FollowUpSuggestion) = ready.map { suggestion.reference() in it }.distinctUntilChanged()

    fun ignore(suggestion: FollowUpSuggestion) {
        scope.launch(Dispatchers.IO) {
            mutex.withLock { write(ready.first() - suggestion.reference()) }
        }
    }

    /** Serialize both UI paths, including manual acceptance. Scheduler rechecks the live branch in its transaction. */
    suspend fun confirm(draft: ChatFollowUpDraft, suggestion: FollowUpSuggestion?, fromCenter: Boolean) =
        scope.async(Dispatchers.IO) {
            mutex.withLock {
                val current = ready.first()
                if (suggestion != null) {
                    val ref = suggestion.reference()
                    require(ref in current && ref.allowedNow() && draft.source == ref.source &&
                        draft.suggestedBy == ref.reply && draft.storeId == ref.storeId
                    ) { "建议已失效，请重新查看原消息" }
                    if (fromCenter) {
                        val chat = chats.getConversationForAssistant(ref.source.conversationId, ref.source.assistantId)
                        require(ref.resolve(chat, ref.owner(), System.currentTimeMillis()) == suggestion) {
                            "原会话或消息已变化，请重新查看"
                        }
                    }
                }
                scheduler.confirm(draft)
                write(current.filterNot { it.source.sameTurn(draft.source) })
            }
        }.await()

    // Room observations exist only while the center is collecting. Coalesce multiple turns in one chat.
    val pending: Flow<List<FollowUpSuggestion>> = ready.flatMapLatest { rows ->
        if (rows.isEmpty()) return@flatMapLatest flowOf(emptyList<FollowUpSuggestion>())
        val observations = rows.groupBy { it.source.conversationId }.map { (id, refs) ->
            // Do not dedupe the light projection: branch selection and memoryDisabled are not columns in it.
            chats.observeConversationSummary(id).mapLatest { summary ->
                if (summary == null) return@mapLatest emptyList<FollowUpSuggestion>()
                val allowed = refs.filter { it.source.assistantId == summary.assistantId && it.allowedNow() }
                if (allowed.isEmpty()) return@mapLatest emptyList()
                val chat = chats.getConversationForAssistant(id, summary.assistantId)
                allowed.mapNotNull { it.resolve(chat, it.owner(), System.currentTimeMillis()) }
            }.catch { cause ->
                if (cause is CancellationException) throw cause
                emit(emptyList())
            }
        }
        combine(observations) { groups ->
            val valid = groups.flatMap { it }.associateBy { it.reference() }
            rows.mapNotNull { if (it.allowedNow()) valid[it] else null }
        }
    }.combine(ready) { suggestions, current ->
        // Hide removed/expired rows immediately, even while another conversation is still loading.
        suggestions.filter { it.reference() in current }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
}
