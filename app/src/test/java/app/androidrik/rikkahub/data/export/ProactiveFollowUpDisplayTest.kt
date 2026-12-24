package app.androidrik.rikkahub.data.export

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

class ProactiveFollowUpDisplayTest {
    @Test fun `readable export skips blank thoughts without changing archived messages`() {
        val answer = UIMessagePart.Text("answer")
        val thought = UIMessagePart.Reasoning("a thought")
        val parts = listOf(UIMessagePart.Reasoning(" \n"), thought, answer)
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = parts)
        assertEquals(listOf(thought, answer), message.readableExportParts())
        assertSame(parts, message.parts)
    }

    @Test fun `readable exports show the origin while archive content stays untouched`() {
        val original = UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("private orchestration instructions")),
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger("run", true, "提交方案")))
        val readable = original.readableExportParts().filterIsInstance<UIMessagePart.Text>().single().text
        assertTrue(readable.contains("提交方案"))
        assertTrue(readable.contains("来源"))
        assertFalse(readable.contains("orchestration"))
        assertEquals("private orchestration instructions", original.toText())
        val user = UIMessage.user("my words")
        assertEquals(user.parts, user.readableExportParts())
    }
}
