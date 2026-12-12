package app.androidrik.ai.ui

import app.androidrik.ai.core.MessageRole
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ProactiveFollowUpTest {
    // Same persistence contract as NoticeProtocolTest. Omitting createdAt can read the clock again on decode.
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test fun `check in keeps system identity and is excluded from auxiliary user intent`() {
        val user = UIMessage.user("my actual request")
        val checkIn = UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("internal instruction")),
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger("run", true, "Submit proposal")))
        val restored = json.decodeFromString<UIMessage>(json.encodeToString(checkIn))
        assertEquals(MessageRole.SYSTEM, restored.semanticRole)
        assertTrue(restored.isExternalNotice)
        assertEquals(listOf(user), listOf(user, restored).messagesForAuxGeneration())
        assertEquals(checkIn, restored)
    }

    @Test fun `legacy scheduled trigger keeps its original semantics`() {
        val annotation = Json.decodeFromString<UIMessageAnnotation>("{\"type\":\"scheduled_trigger\",\"runId\":\"old\"}")
        assertFalse((annotation as UIMessageAnnotation.ScheduledTrigger).proactive)
        val ordinary = UIMessage.user("scheduled instruction").copy(annotations = listOf(annotation))
        assertFalse(ordinary.isExternalNotice)
        assertEquals(MessageRole.USER, ordinary.semanticRole)
    }
}
