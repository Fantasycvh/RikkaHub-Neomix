package app.androidrik.rikkahub.data.ai

import android.content.ContextWrapper
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.toMetadata
import app.androidrik.rikkahub.data.ai.transformers.evictOldImages
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** NMoi B0: verify the actual provider boundary, not a snapshot of a prompt or a rendered card. */
class NmoiRequestBaselineTest {
    @Test fun approvalResumePreservesSignedCallsInOrderAndDoesNotReplayCompletedWork() = runBlocking {
        val seen = mutableListOf<List<UIMessage>>()
        val provider = object : Provider<ProviderSetting.OpenAI> {
            override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

            override suspend fun generateText(
                providerSetting: ProviderSetting.OpenAI,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ): TextGenerationResult = error("expected streaming")

            override suspend fun streamText(
                providerSetting: ProviderSetting.OpenAI,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ) = flowOf(
                StreamChunk.TextStart("text"), StreamChunk.TextDelta("text", "done"),
                StreamChunk.TextEnd("text"), StreamChunk.Finish(finishReason = "stop"),
            ).also { seen += messages }
        }
        val context = ContextWrapper(null)
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("unexpected") })
        manager.registerProvider("openai", provider)
        val model = Model(
            modelId = "baseline", displayName = "Baseline", abilities = listOf(ModelAbility.TOOL),
            id = Uuid.parse("bc0c26d6-c896-49df-b693-2a32b260fdcd"),
        )
        val settings = Settings(
            chatModelId = model.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(model), apiKey = "fixture")),
        )
        val signature = GoogleThoughtMetadata(thoughtSignature = "opaque-signed-call").toMetadata()
        val done = UIMessagePart.Tool(
            "already-done", "first", "{}", output = listOf(UIMessagePart.Text("kept")), metadata = signature,
        )
        val approved = UIMessagePart.Tool("new", "second", "{}", approvalState = ToolApprovalState.Approved)
        val created = LocalDateTime(2026, 12, 31, 23, 55)
        val history = listOf(
            UIMessage.user("continue").copy(createdAt = created),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(done, approved), createdAt = created),
        )
        val ran = mutableListOf<String>()
        val tools = listOf("first", "second").map { name ->
            Tool(name = name, description = "", execute = {
                ran += name
                listOf(UIMessagePart.Text("actual result"))
            })
        }
        GenerationHandler(context = context, providerManager = manager, json = JsonInstant, usageRecorder = noopUsageRecorder())
            .generateText(
                settings = settings, model = model, messages = history, tools = tools,
                assistant = Assistant(chatModelId = model.id, systemPrompt = "fixed"),
            ).collect {}

        assertEquals(listOf("second"), ran)
        val sent = seen.single()
        assertEquals(listOf(MessageRole.SYSTEM, MessageRole.USER, MessageRole.ASSISTANT), sent.map { it.role })
        assertEquals(history.first().parts, sent[1].parts)
        val calls = sent.last().getTools()
        assertEquals(listOf("already-done", "new"), calls.map { it.toolCallId })
        assertEquals(listOf("first", "second"), calls.map { it.toolName })
        assertEquals(signature, calls.first().metadata)
        assertEquals(done.output, calls.first().output)
        assertEquals(listOf(UIMessagePart.Text("actual result")), calls.last().output)
        assertTrue(approved.output.isEmpty())
    }

    @Test fun mixedMediaEvictionChangesOnlyHistoricalImageInTheRequestCopy() {
        val preserved = listOf(
            UIMessagePart.Video("file:///clip.mp4"), UIMessagePart.Audio("file:///audio.wav"),
            UIMessagePart.Document("file:///sample.pdf", "sample.pdf", "application/pdf"),
            UIMessagePart.Text("already converted PDF"), UIMessagePart.Image("file:///new.png"),
        )
        val old = UIMessagePart.Image("file:///old.png")
        val original = listOf(UIMessage(role = MessageRole.USER, parts = listOf(old) + preserved))
        assertEquals(original, evictOldImages(original, limit = 0))
        val projected = evictOldImages(original, limit = 1, canRetrieve = false)
        assertEquals(listOf(UIMessagePart.Text("[Image omitted]")) + preserved, projected.single().parts)
        assertEquals(projected, evictOldImages(projected, limit = 1, canRetrieve = false))
        assertEquals(listOf(old) + preserved, original.single().parts)
    }
}
