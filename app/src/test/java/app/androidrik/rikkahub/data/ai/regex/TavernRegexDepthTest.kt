package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.transformPromptRegexMessages
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.ui.components.message.messageMarkdownText
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class TavernRegexDepthTest {

    @Test
    fun `computeRegexDepths counts only regular non-system non-tool non-checkpoint non-synthetic messages`() {
        val messages = listOf(
            UIMessage.system("sys"),
            UIMessage.user("u0"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("checkpoint")), isContextCheckpoint = true),
            UIMessage.assistant("a1"),
            UIMessage(role = MessageRole.TOOL, parts = listOf(UIMessagePart.Text("tool"))),
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("injected")), isSynthetic = true),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text("notice")),
                annotations = listOf(
                    UIMessageAnnotation.ExternalNotice(
                        eventIds = listOf("evt-1"),
                        source = "subagent",
                        sourceIds = listOf("src-1"),
                    )
                ),
            ),
            UIMessage.user("u2-latest"),
        )

        val depths = computeRegexDepths(messages)
        assertEquals(listOf(null, 2, null, 1, null, null, null, 0), depths)
    }

    @Test
    fun `depth window behaves consistently on both prompt and display paths`() {
        val promptAndDisplayAssistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "msg",
                    replaceString = "HIT",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT),
                    markdownOnly = true,
                    promptOnly = true,
                    minDepth = 0,
                    maxDepth = 1,
                )
            )
        )

        val history = listOf(
            UIMessage.user("msg-old"),
            UIMessage.assistant("msg-mid"),
            UIMessage.user("msg-latest"),
        )
        val depths = computeRegexDepths(history)

        // 请求侧（promptOnly）
        val prompted = transformPromptRegexMessages(history, promptAndDisplayAssistant)
        assertEquals("msg-old", prompted[0].toText()) // depth 2 > maxDepth 1
        assertEquals("HIT-mid", prompted[1].toText()) // depth 1
        assertEquals("HIT-latest", prompted[2].toText()) // depth 0

        // 显示侧（markdownOnly）
        val rendered = history.mapIndexed { idx, msg ->
            messageMarkdownText(msg.toText(), "[truncated]", promptAndDisplayAssistant, msg.role, depth = depths[idx])
        }
        assertEquals(listOf("msg-old", "HIT-mid", "HIT-latest"), rendered)
    }
}
