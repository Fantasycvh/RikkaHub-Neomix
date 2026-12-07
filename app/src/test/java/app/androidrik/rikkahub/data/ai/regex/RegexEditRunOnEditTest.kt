package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.buildActionRegexMacroResolver
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.service.applyEditReasoningRegex
import app.androidrik.rikkahub.service.preprocessEditedMessageParts
import app.androidrik.rikkahub.service.preprocessUserInputParts
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class RegexEditRunOnEditTest {

    @Test
    fun `runOnEdit false skips edited messages while runOnEdit true applies only to matching placement`() {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "user",
                    replaceString = "USER_NO_EDIT",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    runOnEdit = false,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "editme",
                    replaceString = "EDITED_USER",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    runOnEdit = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "ai",
                    replaceString = "EDITED_AI",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    runOnEdit = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "think",
                    replaceString = "EDITED_THINK",
                    placement = setOf(RegexPlacement.REASONING),
                    runOnEdit = true,
                ),
            )
        )

        val editedUser = preprocessEditedMessageParts(
            parts = listOf(UIMessagePart.Text("user editme ai think")),
            role = MessageRole.USER,
            assistant = assistant,
        )
        assertEquals("user EDITED_USER ai think", (editedUser.single() as UIMessagePart.Text).text)

        val editedAssistant = preprocessEditedMessageParts(
            parts = listOf(
                UIMessagePart.Reasoning("think ai"),
                UIMessagePart.Text("ai think editme"),
            ),
            role = MessageRole.ASSISTANT,
            assistant = assistant,
        )
        assertEquals("EDITED_THINK ai", (editedAssistant[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("EDITED_AI think editme", (editedAssistant[1] as UIMessagePart.Text).text)

        assertEquals(
            "EDITED_THINK ai",
            applyEditReasoningRegex("think ai", assistant),
        )
    }

    @Test
    fun `empty content guard protects assistant text and reasoning on runOnEdit`() {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "(?s).*",
                    replaceString = "   ",
                    placement = setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.REASONING),
                    runOnEdit = true,
                )
            )
        )

        val parts = preprocessEditedMessageParts(
            parts = listOf(UIMessagePart.Reasoning("keep-r"), UIMessagePart.Text("keep-t")),
            role = MessageRole.ASSISTANT,
            assistant = assistant,
        )
        assertEquals("keep-r", (parts[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("keep-t", (parts[1] as UIMessagePart.Text).text)
        assertEquals("keep-r", applyEditReasoningRegex("keep-r", assistant))
    }

    @Test
    fun `submission and edit hooks expand static and dynamic macros in regex rules`() {
        val assistant = Assistant(
            name = "Aria",
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "/^{{user}}:\\s*/i",
                    replaceString = "{{setvar::tag::sent}}[{{getvar::tag}}-{{char}}] ",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    substituteRegex = RegexSubstitute.ESCAPED,
                    runOnEdit = true,
                ),
            ),
        )
        val sendResolver = buildActionRegexMacroResolver(assistant, userNickname = "Dr. Who")
        val sent = preprocessUserInputParts(
            parts = listOf(UIMessagePart.Text("dr. who: hello")),
            assistant = assistant,
            macroResolver = sendResolver,
        )
        assertEquals("[sent-Aria] hello", (sent.single() as UIMessagePart.Text).text)

        val editResolver = buildActionRegexMacroResolver(assistant, userNickname = "Dr. Who")
        val edited = preprocessEditedMessageParts(
            parts = listOf(UIMessagePart.Text("DR. WHO: updated")),
            role = MessageRole.USER,
            assistant = assistant,
            macroResolver = editResolver,
        )
        assertEquals("[sent-Aria] updated", (edited.single() as UIMessagePart.Text).text)
    }
}
