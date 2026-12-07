package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingEffect
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.db.dao.ConversationWorldBookStateDAO
import app.androidrik.rikkahub.data.db.entity.ConversationWorldBookStateEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldBookTimingRepositoryTest {
    private val dao = FakeDAO()
    private val repository = WorldBookTimingRepository(dao) { 1234L }

    private val state = WorldBookTimingState(
        messageCount = 7,
        historyHash = "hash",
        effects = mapOf("book:entry" to WorldBookTimingEffect("signature", 3)),
    )

    @Test
    fun `save and read round trip through JsonInstant`() = runTest {
        repository.save("conversation", state)
        assertEquals(state, repository.read("conversation"))
        assertEquals(1234L, dao.rows.getValue("conversation").updatedAt)
    }

    @Test
    fun `malformed JSON reads as empty state`() = runTest {
        dao.rows["conversation"] = ConversationWorldBookStateEntity("conversation", "not-json", 1L)
        assertEquals(WorldBookTimingState(), repository.read("conversation"))
    }

    @Test
    fun `oversized JSON reads as empty state`() = runTest {
        dao.rows["conversation"] = ConversationWorldBookStateEntity("conversation", "x".repeat(WorldBookTimingRepository.MAX_STATE_JSON_BYTES + 1), 1L)
        assertEquals(WorldBookTimingState(), repository.read("conversation"))
    }

    @Test
    fun `oversized save deletes an existing row`() = runTest {
        repository.save("conversation", state)
        val oversized = state.copy(historyHash = "x".repeat(WorldBookTimingState.MAX_SERIALIZED_BYTES))
        repository.save("conversation", oversized)
        assertEquals(WorldBookTimingState(), repository.read("conversation"))
    }

    @Test
    fun `equal save does not rewrite row`() = runTest {
        repository.save("conversation", state)
        repository.save("conversation", state)
        assertEquals(1, dao.upserts)
    }

    @Test
    fun `empty state deletes persisted row`() = runTest {
        repository.save("conversation", state)
        repository.save("conversation", WorldBookTimingState())
        assertEquals(WorldBookTimingState(), repository.read("conversation"))
        assertEquals(1, dao.deletes)
    }

    @Test
    fun `explicit delete removes persisted row`() = runTest {
        repository.save("conversation", state)
        repository.delete("conversation")
        assertTrue(dao.rows.isEmpty())
        assertEquals(WorldBookTimingState(), repository.read("conversation"))
    }

    private class FakeDAO : ConversationWorldBookStateDAO {
        val rows = mutableMapOf<String, ConversationWorldBookStateEntity>()
        var upserts = 0
        var deletes = 0

        override suspend fun get(conversationId: String) = rows[conversationId]
        override suspend fun upsert(state: ConversationWorldBookStateEntity) {
            upserts++
            rows[state.conversationId] = state
        }
        override suspend fun delete(conversationId: String) {
            deletes++
            rows.remove(conversationId)
        }
    }
}

