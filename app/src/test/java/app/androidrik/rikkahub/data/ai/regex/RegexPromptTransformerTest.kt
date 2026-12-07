package app.androidrik.rikkahub.data.ai.regex

import android.app.Application
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.TavernMacroTransformer
import app.androidrik.rikkahub.data.ai.transformers.TavernRegexPromptTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.ai.transformers.transformPromptRegexMessages
import app.androidrik.rikkahub.data.ai.transformers.transforms
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.uuid.Uuid

class RegexPromptTransformerTest {

    @Test
    fun `promptOnly runs only in prompt transformer and never mutates original history objects`() {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "secret",
                    replaceString = "PROMPT-ONLY",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT, RegexPlacement.REASONING),
                    promptOnly = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "display",
                    replaceString = "DISPLAY-ONLY",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT),
                    markdownOnly = true,
                    promptOnly = false,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "storage",
                    replaceString = "STORAGE-ONLY",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT),
                    markdownOnly = false,
                    promptOnly = false,
                ),
            )
        )

        val imagePart = UIMessagePart.Image("file:///photo.png")
        val docPart = UIMessagePart.Document("file:///spec.pdf", "spec.pdf", "application/pdf")
        val userMsg = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("secret display storage"), imagePart))
        val assistantMsg = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning("secret thinking"),
                UIMessagePart.Text("secret display storage"),
                docPart,
            ),
        )
        val original = listOf(UIMessage.system("secret system"), userMsg, assistantMsg)

        val transformed = transformPromptRegexMessages(original, assistant)

        // 原始对象纹丝不动（promptOnly 不落库）
        assertEquals("secret display storage", (userMsg.parts[0] as UIMessagePart.Text).text)
        assertEquals("secret thinking", (assistantMsg.parts[0] as UIMessagePart.Reasoning).reasoning)

        // SYSTEM 不参与
        assertSame(original[0], transformed[0])

        // 非 Text/Reasoning part 完整保留（Red Line 4）
        assertEquals(2, transformed[1].parts.size)
        assertEquals("PROMPT-ONLY display storage", (transformed[1].parts[0] as UIMessagePart.Text).text)
        assertSame(imagePart, transformed[1].parts[1])

        assertEquals(3, transformed[2].parts.size)
        assertEquals("PROMPT-ONLY thinking", (transformed[2].parts[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("PROMPT-ONLY display storage", (transformed[2].parts[1] as UIMessagePart.Text).text)
        assertSame(docPart, transformed[2].parts[2])
    }

    @Test
    fun `combined markdownOnly and promptOnly still runs on prompt path per ST OR condition`() {
        val assistant = Assistant(
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "foo",
                    replaceString = "bar",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    markdownOnly = true,
                    promptOnly = true,
                )
            )
        )
        val out = transformPromptRegexMessages(listOf(UIMessage.user("foo")), assistant)
        assertEquals("bar", out.single().toText())
    }

    @Test
    fun `shares request dynamic macro vars from TavernMacroTransformer into TavernRegexPromptTransformer`() = runTest {
        val assistant = Assistant(
            name = "Hero",
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "TAG",
                    replaceString = "{{char}}:{{getvar::mood}}",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    promptOnly = true,
                )
            ),
        )
        val messages = listOf(
            UIMessage.user("{{setvar::mood::happy}}status TAG")
        )
        val result = messages.transforms(
            transformers = listOf(TavernMacroTransformer, TavernRegexPromptTransformer),
            context = Application(),
            model = Model(),
            assistant = assistant,
            settings = Settings.dummy(),
        )
        assertEquals("status Hero:happy", result.single().toText())
    }
}
