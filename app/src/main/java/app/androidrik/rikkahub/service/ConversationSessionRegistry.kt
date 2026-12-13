package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.ai.ui.UIMessagePart
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private const val TAG = "ChatService"

internal class ConversationSessionRegistry(
    private val createSession: (Uuid) -> ConversationSession,
) {
    private val sessions = ConcurrentHashMap<Uuid, ConversationSession>()
    private val _sessionsVersion = MutableStateFlow(0L)

    val current: Map<Uuid, ConversationSession> get() = sessions

    // ChatService.getOrCreateSession keeps the original service monitor around lookup and publication.
    fun getOrCreate(conversationId: Uuid): ConversationSession {
        sessions[conversationId]?.let { return it }
        val session = sessions.computeIfAbsent(conversationId) { id -> createSession(id) }
        // Publish only after computeIfAbsent inserted it: background flow collectors need the new session.
        _sessionsVersion.value++
        Log.i(TAG, "createSession: $conversationId (total: ${sessions.size})")
        return session
    }

    fun removeSession(conversationId: Uuid) {
        val session = sessions[conversationId] ?: return
        if (session.isInUse) {
            Log.d(TAG, "removeSession: skipped $conversationId (still in use)")
            return
        }
        if (sessions.remove(conversationId, session)) {
            session.cleanup()
            _sessionsVersion.value++
            Log.i(TAG, "removeSession: $conversationId (remaining: ${sessions.size})")
        }
    }

    fun cleanup() = runCatching {
        sessions.values.forEach { it.cleanup() }
        sessions.clear()
    }

    fun isAnyTurnProcessing(): Boolean = sessions.values.any { session ->
        session.getJob()?.isActive == true || session.processingStatus.value != null
    }

    /** 待审批时可能已经没有 Job，仍须允许切后台后继续审批。 */
    fun getFloatingConversationIds(): Flow<Map<Uuid, Long>> = _sessionsVersion.flatMapLatest {
        val current = sessions.values.toList()
        if (current.isEmpty()) flowOf(emptyMap()) else combine(current.map { session ->
            combine(session.generationJob, session.state, session.turnRevision) { job, conversation, turn ->
                (session.id to turn).takeIf {
                    job != null || conversation.currentMessages.any { message ->
                        message.parts.any { it is UIMessagePart.Tool && it.isPending }
                    }
                }
            }
        }) { ids -> ids.filterNotNull().toMap() }
    }

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> {
        return _sessionsVersion.flatMapLatest {
            val currentSessions = sessions.values.toList()
            if (currentSessions.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(currentSessions.map { s ->
                    s.generationJob.map { job -> s.id to job }
                }) { pairs ->
                    pairs.filter { it.second != null }.toMap()
                }
            }
        }
    }
}
