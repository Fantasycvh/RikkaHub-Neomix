package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.compression.TRACE_SECTION_HEADER
import app.androidrik.rikkahub.data.ai.compression.groupSummaryBody
import app.androidrik.rikkahub.data.ai.prompts.MID_TURN_COMPRESS_INSTRUCTION
import app.androidrik.rikkahub.data.datastore.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** design-chatservice-responsibility-refactoring-2026-12-13 P10a · service/ChatService.kt */
class CompressionSummaryRunnerTest {

    private val primaryModel = Model(modelId = "primary-model", displayName = "Primary", contextLength = 32_000)
    private val fastModel = Model(modelId = "fast-model", displayName = "Fast", contextLength = 32_000)
    private val provider = ProviderSetting.OpenAI(
        models = listOf(primaryModel, fastModel),
        apiKey = "sk-secret-key-9876543210",
    )

    private fun summaryWithKey(body: String): String = "$body\n\n$TRACE_SECTION_HEADER\n工具: prior_only_tool"

    @Test
    fun `strips prior trace, redacts secrets across prior and chunks, appends midTurn after template, and attaches trace after ladder`() = runBlocking {
        val prompts = mutableListOf<String>()
        var handlerCreations = 0
        val runner = CompressionSummaryRunner { _, _, _, _ ->
            handlerCreations++
            CompressionTextHandler { _, messages, _ ->
                val prompt = messages.single().toText()
                prompts += prompt
                // Return a summary echoing the exact fact tokens so coverage gate passes on ROLLING tier
                TextGenerationResult(
                    message = UIMessage.assistant(
                        "Summary covers secret check for config.yaml and alpha-token-value.\n" +
                            "Current task step completed cleanly."
                    ),
                )
            }
        }
        val messages = listOf(
            UIMessage.user("Please inspect /workspace/config.yaml with key sk-secret-key-9876543210"),
            UIMessage(
                role = app.androidrik.ai.core.MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Text("Checked alpha-token-value in /workspace/config.yaml using sk-secret-key-9876543210"),
                    UIMessagePart.Image(url = "file:///workspace/diagram.png"),
                ),
            ),
        )
        val result = runner.summarize(
            CompressionSummaryRequest(
                conversationId = Uuid.random(),
                settings = Settings(
                    compressModelId = primaryModel.id,
                    fastModelId = null, // triggers reuse of primary handler for refine pass
                    compressPrompt = "TEMPLATE_START\n{additional_context}\n{content}\nTEMPLATE_END",
                    providers = listOf(provider),
                ),
                model = primaryModel,
                provider = provider,
                followModel = null,
                messagesToCompress = messages,
                priorSummary = summaryWithKey("Prior summary leaked sk-secret-key-9876543210"),
                additionalPrompt = "",
                targetTokens = 512,
                midTurn = true,
                groupCompression = false,
            ),
        )

        // Same model + provider -> primary handler reused for refine (created once!)
        assertEquals(1, handlerCreations)
        val chunkPrompt = prompts.first()
        assertFalse("prior trace appendix must be stripped before prompt", "prior_only_tool" in chunkPrompt)
        assertFalse("provider secret must be redacted in prompt", "sk-secret-key-9876543210" in chunkPrompt)
        assertTrue("mid-turn instruction must follow expanded user template", chunkPrompt.indexOf("TEMPLATE_END") < chunkPrompt.indexOf(MID_TURN_COMPRESS_INSTRUCTION))
        // Trace appendix attached deterministically after ladder (carrying prior tool + current media + redaction count)
        assertTrue(TRACE_SECTION_HEADER in result)
        assertTrue("prior_only_tool" in result)
        assertTrue("diagram.png" in result)
    }

    @Test
    fun `distinct refine model creates a separate refine handler`() = runBlocking {
        val createdForModels = mutableListOf<String>()
        val runner = CompressionSummaryRunner { _, _, _, _ ->
            CompressionTextHandler { _, messages, params ->
                createdForModels += params.model.modelId
                val text = if (params.model.modelId == fastModel.modelId) {
                    // Return a clean refined summary preserving hard facts
                    "Refined summary for config.yaml with alpha-token-value."
                } else {
                    "Rolling summary for config.yaml with alpha-token-value."
                }
                TextGenerationResult(message = UIMessage.assistant(text))
            }
        }
        val messages = listOf(
            UIMessage.user("Edit /workspace/config.yaml"),
            UIMessage.assistant("Updated alpha-token-value in /workspace/config.yaml"),
        )
        val body = runner.summarize(
            CompressionSummaryRequest(
                conversationId = Uuid.random(),
                settings = Settings(
                    compressModelId = primaryModel.id,
                    fastModelId = fastModel.id,
                    providers = listOf(provider),
                ),
                model = primaryModel,
                provider = provider,
                followModel = null,
                messagesToCompress = messages,
                priorSummary = "",
                additionalPrompt = "",
                targetTokens = 512,
                midTurn = false,
                groupCompression = false,
            ),
        )

        assertTrue(createdForModels.contains(primaryModel.modelId))
        assertTrue(createdForModels.contains(fastModel.modelId))
        assertTrue(body.contains("config.yaml"))
    }

    @Test
    fun `group compression wraps envelope, skips refine, and rejects truncated fallback`() = runBlocking {
        var handlerCreations = 0
        val okRunner = CompressionSummaryRunner { _, _, _, _ ->
            handlerCreations++
            CompressionTextHandler { _, _, _ ->
                TextGenerationResult(message = UIMessage.assistant("Group consensus on /workspace/plan.md item-42."))
            }
        }
        val messages = listOf(
            UIMessage(role = app.androidrik.ai.core.MessageRole.USER, parts = listOf(UIMessagePart.Text("Discuss /workspace/plan.md item-42"))),
        )
        val groupBody = okRunner.summarize(
            CompressionSummaryRequest(
                conversationId = Uuid.random(),
                settings = Settings(
                    compressModelId = primaryModel.id,
                    fastModelId = fastModel.id, // must be ignored when groupCompression=true
                    providers = listOf(provider),
                ),
                model = primaryModel,
                provider = provider,
                followModel = null,
                messagesToCompress = messages,
                priorSummary = "",
                additionalPrompt = "",
                targetTokens = 256,
                midTurn = false,
                groupCompression = true,
            ),
        )
        assertEquals(1, handlerCreations)
        assertNotNull(groupSummaryBody(groupBody))

        val failingRunner = CompressionSummaryRunner { _, _, _, _ ->
            CompressionTextHandler { _, _, _ -> throw IllegalStateException("upstream down") }
        }
        val err = runCatching {
            failingRunner.summarize(
                CompressionSummaryRequest(
                    conversationId = Uuid.random(),
                    settings = Settings(compressModelId = primaryModel.id, providers = listOf(provider)),
                    model = primaryModel,
                    provider = provider,
                    followModel = null,
                    messagesToCompress = messages,
                    priorSummary = "",
                    additionalPrompt = "",
                    targetTokens = 256,
                    midTurn = false,
                    groupCompression = true,
                ),
            )
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun `cancellation propagates out of summarize without fallback`() = runBlocking {
        val runner = CompressionSummaryRunner { _, _, _, _ ->
            CompressionTextHandler { _, _, _ -> throw CancellationException("user stopped") }
        }
        val err = runCatching {
            runner.summarize(
                CompressionSummaryRequest(
                    conversationId = Uuid.random(),
                    settings = Settings(compressModelId = primaryModel.id, providers = listOf(provider)),
                    model = primaryModel,
                    provider = provider,
                    followModel = null,
                    messagesToCompress = listOf(UIMessage.user("hello world")),
                    priorSummary = "",
                    additionalPrompt = "",
                    targetTokens = 256,
                    midTurn = false,
                    groupCompression = false,
                ),
            )
        }.exceptionOrNull()
        assertTrue(err is CancellationException)
    }
}
