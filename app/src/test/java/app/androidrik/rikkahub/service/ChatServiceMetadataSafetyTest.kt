package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatServiceMetadataSafetyTest {

    private fun generatingSession(): Pair<Conversation, ConversationSession> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val base = Conversation.ofId(id = Uuid.random(), assistantId = Uuid.random())
        val node = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("streaming delta")),
        ).toMessageNode()
        val baseline = base.copy(
            title = "Keep title",
            goal = "Keep goal",
            messageNodes = base.messageNodes + node,
        )
        val session = ConversationSession(
            id = baseline.id,
            initial = baseline,
            scope = scope,
            onIdle = {},
        )
        session.setJob(scope.launch { awaitCancellation() })
        assertTrue(session.isGenerating)
        return baseline to session
    }

    @Test
    fun `customSystemPrompt primitive updates only customSystemPrompt during streaming`() = runBlocking {
        val (baseline, session) = generatingSession()
        var persisted: Conversation? = null

        updateMetadataSafely(
            session = session,
            loadCurrent = { error("Streaming session must not read DB snapshot") },
            update = { it.copy(customSystemPrompt = "Be concise") },
            persist = { persisted = it },
        )

        val expected = baseline.copy(customSystemPrompt = "Be concise")
        assertEquals(expected, session.state.value)
        assertEquals(expected, persisted)
        assertEquals(baseline.messageNodes, persisted?.messageNodes)
    }

    @Test
    fun `clearing customSystemPrompt preserves streaming nodes and normalizes blank to null`() = runBlocking {
        val (baseline, session) = generatingSession()
        var persisted: Conversation? = null
        val normalized = "   \n  ".ifBlank { null }

        updateMetadataSafely(
            session = session,
            loadCurrent = { error("Streaming session must not read DB snapshot") },
            update = { it.copy(customSystemPrompt = normalized) },
            persist = { persisted = it },
        )

        assertNull(session.state.value.customSystemPrompt)
        assertEquals(baseline.messageNodes, persisted?.messageNodes)
        assertEquals(baseline.title, persisted?.title)
        assertEquals(baseline.goal, persisted?.goal)
    }
}
