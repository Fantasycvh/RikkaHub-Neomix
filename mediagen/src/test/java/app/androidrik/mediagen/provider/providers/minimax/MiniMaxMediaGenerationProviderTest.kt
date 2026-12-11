package app.androidrik.mediagen.provider.providers.minimax

import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.CustomHeader
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationStatus
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationManager
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.providers.bodyAsString
import app.androidrik.mediagen.provider.providers.fakeClient
import app.androidrik.mediagen.provider.providers.jsonResponse
import app.androidrik.mediagen.provider.providers.mediaGenerationJson
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

class MiniMaxMediaGenerationProviderTest {
    private val client = OkHttpClient()

    @Test
    fun minimaxParsesSucceededTask() {
        val root = mediaGenerationJson.parseToJsonElement(
            """
            {
              "task": {
                "id": "424010985738629",
                "model": "MiniMax-H3",
                "status": "succeeded",
                "created_at": 1785125529,
                "updated_at": 1785125946,
                "content": {"url": "https://example.com/video.mp4"},
                "resolution": "2K",
                "duration": 5,
                "ratio": "16:9",
                "usage": {"total_seconds": 5, "output_seconds": 5, "total_tokens": 273890}
              }
            }
            """.trimIndent()
        ).jsonObject

        val task = MiniMaxMediaGenerationProvider(client).parseTask(root)
        assertEquals(MediaGenerationStatus.SUCCEEDED, task.status)
        assertTrue(task.isTerminal)
        assertEquals("https://example.com/video.mp4", task.outputs.single().url)
        assertEquals(273890L, task.usage?.totalTokens)
        assertFalse(task.outputs.isEmpty())
    }

    @Test
    fun generatePollsAsyncProviderUntilTerminal() = runBlocking {
        var queries = 0
        val manager = MediaGenerationManager(fakeClient { request ->
            if (request.method == "POST") {
                jsonResponse(request, """{"task_id":"t1"}""")
            } else {
                val status = if (++queries < 2) "running" else "succeeded"
                jsonResponse(request, """{"task":{"id":"t1","status":"$status"}}""")
            }
        })
        val setting = MediaGenerationProviderSetting.MiniMax(apiKey = "key")
        val model = setting.models.single()

        val statuses = manager
            .generate(setting, model, MediaGenerationRequest(prompt = "跑车"), interval = 1.milliseconds)
            .toList()
            .map { it.status }

        assertEquals(MediaKind.VIDEO, model.kind)
        assertEquals(
            listOf(MediaGenerationStatus.QUEUED, MediaGenerationStatus.RUNNING, MediaGenerationStatus.SUCCEEDED),
            statuses,
        )
    }

    @Test
    fun downloadHeadersCarryTheKeyOnlyToTheApiHost() {
        val relay = MediaGenerationProviderSetting.MiniMax(apiKey = "key", baseUrl = "https://relay.example.com/v2")

        assertEquals(
            mapOf("Authorization" to "Bearer key"),
            relay.downloadHeaders("https://relay.example.com/v2/video_generation/task_1/content"),
        )
        // 官方结果是带签名的 CDN 直链，不能把密钥带过去
        assertTrue(relay.downloadHeaders("https://cdn.example.com/video.mp4?sign=abc").isEmpty())
        assertTrue(relay.downloadHeaders("http://relay.example.com/v2/video_generation/task_1/content").isEmpty())
    }

    @Test
    fun minimaxAppliesModelLevelHeadersCustomBodyAndFirstKey() = runBlocking {
        val requests = mutableListOf<okhttp3.Request>()
        val bodies = mutableListOf<String>()
        val manager = MediaGenerationManager(fakeClient(requests) {
            bodies += it.bodyAsString()
            jsonResponse(it, """{"task_id":"t1"}""")
        })
        val customized = MediaGenerationModel(
            modelId = "MiniMax-H3",
            kind = MediaKind.VIDEO,
            customHeaders = listOf(CustomHeader("X-Trace", "trace-1")),
            customBodies = listOf(CustomBody("aigc_watermark", JsonPrimitive(false))),
        )
        val setting = MediaGenerationProviderSetting.MiniMax(
            apiKey = "legacy",
            apiKeys = listOf("key-2", "key-1"),
            models = listOf(customized),
        )

        manager.create(setting, customized, MediaGenerationRequest(prompt = "跑车")).getOrThrow()

        // 多 key 列表顺序即优先级
        assertEquals("Bearer key-2", requests.single().header("Authorization"))
        assertEquals("trace-1", requests.single().header("X-Trace"))
        val body = mediaGenerationJson.parseToJsonElement(bodies.single()).jsonObject
        assertEquals(JsonPrimitive(false), body["aigc_watermark"])
    }
}
