package app.androidrik.rikkahub.data.ai.regex

import android.app.Application
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.data.ai.transformers.RegexOutputTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.ai.transformers.transformPromptRegexMessages
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RegexSignedReasoningTest {
    @Test fun `prompt and storage regex preserve every signed reasoning format but transform unsigned parts`() = runTest {
        val protected = listOf(
            ClaudeReasoningMetadata(signature = "signature").toMetadata(),
            ClaudeReasoningMetadata(redactedData = "encrypted").toMetadata(),
            GoogleThoughtMetadata(thoughtSignature = "signature").toMetadata(),
            GoogleInteractionsMetadata(signature = "signature").toMetadata(),
            OpenAIReasoningMetadata(encryptedContent = "encrypted").toMetadata(),
        ).map { UIMessagePart.Reasoning("secret thinking", metadata = it) }
        val unsigned = UIMessagePart.Reasoning("secret thinking")
        val original = UIMessage.assistant("secret answer").copy(
            parts = protected + unsigned + UIMessagePart.Text("secret answer"),
        )
        for (promptOnly in listOf(true, false)) {
            val assistant = Assistant(regexes = listOf(AssistantRegex(
                findRegex = "secret", replaceString = "changed",
                placement = setOf(RegexPlacement.REASONING, RegexPlacement.AI_OUTPUT),
                promptOnly = promptOnly,
            )))
            val result = if (promptOnly) {
                transformPromptRegexMessages(listOf(original), assistant).single()
            } else {
                RegexOutputTransformer.visualTransform(
                    TransformerContext(Application(), Model(), assistant, Settings.dummy()), listOf(original),
                ).single()
            }
            protected.forEachIndexed { index, part -> assertSame(part, result.parts[index]) }
            assertEquals("changed thinking", (result.parts[protected.size] as UIMessagePart.Reasoning).reasoning)
            assertEquals("changed answer", (result.parts.last() as UIMessagePart.Text).text)
            assertEquals("secret thinking", unsigned.reasoning)
        }
    }
}
