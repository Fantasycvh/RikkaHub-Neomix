package app.androidrik.rikkahub.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.db.entity.ConversationEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** NMoi B4: verify the production projection and authorization in an isolated Room database. */
@RunWith(AndroidJUnit4::class)
class SubagentStatusInstrumentedTest {
    @Test fun statusIsScopedToTheExistingChatAndTurnWithoutConsumingDelivery() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val parent = ConversationEntity(
                id = "parent", assistantId = "assistant", title = "", nodes = "[]", createAt = 1,
                updateAt = 1, chatSuggestions = "[]", isPinned = false,
            )
            db.conversationDao().insert(parent)
            db.conversationDao().insert(parent.copy(id = "other"))
            val row = AgentRunEntity(
                id = "run", entryPoint = AgentRunEntity.ENTRY_POINT_CHAT, status = AgentRunEntity.STATUS_INTERRUPTED,
                profileAssistantId = "worker", profileName = "agent", modelId = null, modelName = null,
                goal = "private", toolEnvelope = "[]", transcript = "private", resultSummary = null,
                error = "private", parentConversationId = parent.id, createdAt = 1, startedAt = 2, finishedAt = 3,
                scopeToken = "turn:one", deliveryMode = AgentRunEntity.DELIVERY_MODE_NOTICE,
                deliveryState = AgentRunEntity.DELIVERY_STATE_PENDING,
            )
            val dao = db.agentRunDao()
            dao.insertRun(row)
            suspend fun status(id: String, chat: String = "parent", scope: String = "turn:one") =
                dao.backgroundRunStatus(id, chat, scope)

            repeat(2) { assertEquals("interrupted", status("run")) }
            assertEquals(row, dao.getRun("run"))
            assertNull(status("missing"))
            assertNull(status("run", chat = "other"))
            assertNull(status("run", scope = "turn:two"))
            for (invalid in listOf(
                row.copy(id = "manual", entryPoint = AgentRunEntity.ENTRY_POINT_SUBAGENT),
                row.copy(id = "scheduled", entryPoint = AgentRunEntity.ENTRY_POINT_SCHEDULED),
                row.copy(id = "blocking", deliveryMode = AgentRunEntity.DELIVERY_MODE_AWAIT),
                row.copy(id = "orphan", parentConversationId = null),
                row.copy(id = "lost", deliveryState = AgentRunEntity.DELIVERY_STATE_ORPHANED),
                row.copy(id = "nested", parentRunId = "run", depth = 1),
                row.copy(id = "legacy", scopeToken = null),
            )) {
                dao.insertRun(invalid)
                assertNull(invalid.id, status(invalid.id))
            }
            dao.insertRun(row.copy(id = "resume", deliveryMode = AgentRunEntity.DELIVERY_MODE_RESUME))
            assertEquals("interrupted", status("resume"))
            db.conversationDao().delete(parent)
            assertNull(status("run"))
            assertEquals(row, dao.getRun("run"))
        } finally {
            db.close()
        }
    }
}
