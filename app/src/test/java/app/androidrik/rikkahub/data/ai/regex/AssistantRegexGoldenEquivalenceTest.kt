package app.androidrik.rikkahub.data.ai.regex

import android.app.Application
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.RegexOutputTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantAffectScope
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.service.preprocessUserInputParts
import app.androidrik.rikkahub.ui.components.message.messageMarkdownText
import app.androidrik.rikkahub.ui.pages.assistant.detail.decodeTrimStringsFromEditor
import app.androidrik.rikkahub.ui.pages.assistant.detail.encodeTrimStringsForEditor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class AssistantRegexGoldenEquivalenceTest {

    @Suppress("DEPRECATION")
    @Test
    fun `legacy non-visual ASSISTANT rule transforms both text and reasoning equivalently including legacy named groups`() = runTest {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = """(?<tag>\[note:[^\]]+\])""",
                    replaceString = """**${'$'}{tag}**""",
                    affectingScope = setOf(AssistantAffectScope.ASSISTANT),
                    visualOnly = false,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "secret",
                    replaceString = "DISPLAY-ONLY",
                    affectingScope = setOf(AssistantAffectScope.ASSISTANT),
                    visualOnly = true,
                ),
            ),
        )
        val ctx = TransformerContext(
            context = Application(),
            model = Model(),
            assistant = assistant,
            settings = Settings.dummy(),
        )
        val input = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning("thinking [note:1] secret"),
                    UIMessagePart.Text("answer [note:2] secret"),
                ),
            )
        )

        val output = RegexOutputTransformer.visualTransform(ctx, input).single()
        val reasoning = output.parts[0] as UIMessagePart.Reasoning
        val text = output.parts[1] as UIMessagePart.Text

        // 非视觉规则写回，visualOnly=true 的规则不改存储文本
        assertEquals("thinking **[note:1]** secret", reasoning.reasoning)
        assertEquals("answer **[note:2]** secret", text.text)

        // 渲染侧仅视觉规则生效
        val rendered = messageMarkdownText(text.text, "[truncated]", assistant, MessageRole.ASSISTANT)
        assertEquals("answer **[note:2]** DISPLAY-ONLY", rendered)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `legacy USER rule and markdownOnly separation behave equivalently`() {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "bad",
                    replaceString = "good",
                    affectingScope = setOf(AssistantAffectScope.USER),
                    visualOnly = false,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "good",
                    replaceString = "visual",
                    affectingScope = setOf(AssistantAffectScope.USER),
                    visualOnly = true,
                ),
            ),
        )

        val stored = preprocessUserInputParts(listOf(UIMessagePart.Text("bad bad")), assistant)
        val storedText = (stored.single() as UIMessagePart.Text).text
        assertEquals("good good", storedText)

        val rendered = messageMarkdownText(storedText, "[truncated]", assistant, MessageRole.USER)
        assertEquals("visual visual", rendered)
    }

    @Test
    fun `empty content guard keeps non-blank assistant message when regex blanks everything`() = runTest {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "(?s).*",
                    replaceString = "   ",
                    placement = setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.REASONING),
                    markdownOnly = false,
                )
            )
        )
        val ctx = TransformerContext(
            context = Application(),
            model = Model(),
            assistant = assistant,
            settings = Settings.dummy(),
        )
        val input = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning("keep reasoning"),
                    UIMessagePart.Text("keep answer"),
                ),
            )
        )
        val output = RegexOutputTransformer.visualTransform(ctx, input).single()
        assertEquals("keep reasoning", (output.parts[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("keep answer", (output.parts[1] as UIMessagePart.Text).text)
    }

    @Test
    fun `unmigrated legacy bare slash rules preserve golden equivalence with V6 Regex`() {
        @Suppress("DEPRECATION")
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "/api/users",
                    replaceString = "/v2/users",
                    affectingScope = setOf(AssistantAffectScope.USER),
                    visualOnly = false,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "/cmd/",
                    replaceString = "[CMD]",
                    affectingScope = setOf(AssistantAffectScope.USER),
                    visualOnly = false,
                ),
            ),
        )
        val stored = preprocessUserInputParts(
            listOf(UIMessagePart.Text("GET /api/users and /cmd/ /cmd/")),
            assistant,
        )
        assertEquals(
            "GET /v2/users and [CMD] [CMD]",
            (stored.single() as UIMessagePart.Text).text,
        )
    }

    @Test
    fun `trimStrings editor encoding preserves newline and backslash items losslessly`() {
        val original = listOf("\n", "\r\n", "\\n", "<think>", "</think>", "C:\\Users\\new")
        val encoded = encodeTrimStringsForEditor(original)
        val decoded = decodeTrimStringsFromEditor(encoded)
        assertEquals(original, decoded)
    }
}
