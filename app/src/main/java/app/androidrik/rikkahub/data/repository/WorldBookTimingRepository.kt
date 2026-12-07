package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.db.dao.ConversationWorldBookStateDAO
import app.androidrik.rikkahub.data.db.entity.ConversationWorldBookStateEntity
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/**
 * Disposable local timing state. Bad/oversized JSON is an empty state, not a chat failure.
 * Database failures deliberately propagate: generation callers own fail-open logging/policy.
 */
class WorldBookTimingRepository(
    private val dao: ConversationWorldBookStateDAO,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val writes = Mutex()

    suspend fun read(conversationId: String): WorldBookTimingState =
        decode(dao.get(conversationId)?.stateJson) ?: WorldBookTimingState()

    suspend fun save(conversationId: String, state: WorldBookTimingState) = writes.withLock {
        if (state.version != WorldBookTimingState.CURRENT_VERSION || state.effects.isEmpty()) {
            dao.delete(conversationId)
            return@withLock
        }
        val json = JsonInstant.encodeToString(state)
        if (!withinLimit(json)) {
            // Treat oversized state as empty, including any previous persisted timer.
            dao.delete(conversationId)
            return@withLock
        }
        if (decode(dao.get(conversationId)?.stateJson) == state) return@withLock
        dao.upsert(ConversationWorldBookStateEntity(conversationId, json, nowMillis()))
    }

    suspend fun delete(conversationId: String) = writes.withLock {
        dao.delete(conversationId)
    }

    private fun decode(json: String?): WorldBookTimingState? {
        if (json == null || !withinLimit(json)) return null
        return try {
            JsonInstant.decodeFromString<WorldBookTimingState>(json)
                .takeIf { it.version == WorldBookTimingState.CURRENT_VERSION }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun withinLimit(json: String): Boolean =
        json.length <= WorldBookTimingState.MAX_SERIALIZED_BYTES &&
            json.toByteArray(Charsets.UTF_8).size <= WorldBookTimingState.MAX_SERIALIZED_BYTES

    companion object {
        const val MAX_STATE_JSON_BYTES = WorldBookTimingState.MAX_SERIALIZED_BYTES
    }
}
