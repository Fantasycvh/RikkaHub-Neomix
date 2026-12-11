package app.androidrik.mediagen.provider.providers.openrouter

import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.CustomHeader
import app.androidrik.mediagen.model.ImageRole
import app.androidrik.mediagen.model.MediaGenerationInput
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

/**
 * OpenRouter 图片适配器（M3a-3 parity）：生成/编辑同走 `/images/generations`，
 * 参考图以 `input_references`（base64 data URL）随 JSON 传入（上游 #1993 同款）。
 */
class OpenRouterMediaGenerationProviderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val setting = MediaGenerationProviderSetting.OpenRouter(apiKey = "sk-or-test")
    private val model = MediaGenerationModel(modelId = "openai/gpt-image-2", kind = MediaKind.IMAGE)
    private val videoModel = MediaGenerationModel(modelId = "google/veo-3.1", kind = MediaKind.VIDEO)

    @Test
    fun editInputsGoThroughInputReferencesOnTheGenerationEndpoint() = runBlocking {
        val image = tempFolder.newFile("ref.png").apply { writeBytes(ByteArray(4)) }
        val requests = mutableListOf<Request>()
        val manager = MediaGenerationManager(fakeClient(requests) {
            jsonResponse(request = it, body = """{"data":[{"b64_json":"aGVsbG8="}]}""")
        })

        val tasks = manager.generate(
            setting,
            model,
            MediaGenerationRequest(prompt = "make it red", inputs = listOf(MediaGenerationInput.Image(image.absolutePath))),
        ).toList()

        val request = requests.single()
        assertEquals("https://openrouter.ai/api/v1/images/generations", request.url.toString())
        assertEquals("Bearer sk-or-test", request.header("Authorization"))
        val body = mediaGenerationJson.parseToJsonElement(request.bodyAsString()).jsonObject
        assertEquals(JsonPrimitive("make it red"), body["prompt"])
        val references = body["input_references"]!!.jsonArray
        val entry = references.single().jsonObject
        assertEquals(JsonPrimitive("image_url"), entry["type"])
        assertTrue(entry.toString().contains("data:image/png;base64,"))
        assertEquals(MediaGenerationStatus.SUCCEEDED, tasks.single().status)
        assertEquals("openai/gpt-image-2", tasks.single().model)
    }

    @Test
    fun generationBodyOmitsAutoSizeAndAppliesModelCustomBodiesLast() {
        val provider = OpenRouterMediaGenerationProvider(
            okhttp3.OkHttpClient(),
        )
        val customized = model.copy(customBodies = listOf(CustomBody("n", JsonPrimitive(3))))
        val body = provider.buildGenerationBody(
            model = customized,
            request = MediaGenerationRequest(prompt = "cat", count = 1, resolution = "auto"),
        ).jsonObject
        assertEquals(JsonPrimitive(3), body["n"])
        assertTrue("size" !in body)

        val explicit = provider.buildGenerationBody(
            model = customized,
            request = MediaGenerationRequest(prompt = "cat", count = 1, resolution = "1024x1024"),
        ).jsonObject
        assertEquals(JsonPrimitive("1024x1024"), explicit["size"])
    }

    @Test
    fun modelCustomHeadersAreSentWithTheRequest() = runBlocking {
        val requests = mutableListOf<Request>()
        val customized = model.copy(customHeaders = listOf(CustomHeader("X-OR-Test", "yes")))
        val manager = MediaGenerationManager(fakeClient(requests) {
            jsonResponse(request = it, body = """{"data":[{"b64_json":"aGVsbG8="}]}""")
        })

        manager.generate(setting, customized, MediaGenerationRequest(prompt = "cat")).toList()

        assertEquals("yes", requests.single().header("X-OR-Test"))
    }

    @Test
    fun videoSplitsFramesAndReferences() {
        val body = OpenRouterVideoGeneration(okhttp3.OkHttpClient()).buildCreateBody(
            model = videoModel,
            request = MediaGenerationRequest(
                prompt = "镜头缓慢推进",
                inputs = listOf(
                    MediaGenerationInput.Image("https://example.com/first.png", ImageRole.FIRST_FRAME),
                    MediaGenerationInput.Image("https://example.com/last.png", ImageRole.LAST_FRAME),
                    MediaGenerationInput.Image("https://example.com/ref.png"),
                    MediaGenerationInput.Video("https://example.com/ref.mp4"),
                    MediaGenerationInput.Audio("https://example.com/ref.mp3"),
                ),
                resolution = "1080p",
                aspectRatio = "16:9",
                durationSeconds = 8,
                generateAudio = false,
                seed = 3,
                callbackUrl = "https://example.com/hook",
            ),
        )

        assertEquals(JsonPrimitive("google/veo-3.1"), body["model"])
        assertEquals(JsonPrimitive("1080p"), body["resolution"])
        assertEquals(JsonPrimitive("16:9"), body["aspect_ratio"])
        assertEquals(JsonPrimitive(8), body["duration"])
        assertEquals(JsonPrimitive(false), body["generate_audio"])
        assertEquals(JsonPrimitive(3), body["seed"])
        assertEquals(JsonPrimitive("https://example.com/hook"), body["callback_url"])

        val frames = body["frame_images"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("first_frame", "last_frame"), frames.map { it["frame_type"]!!.jsonPrimitive.content })
        assertEquals(
            "https://example.com/first.png",
            frames.first()["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
        )
        val references = body["input_references"]!!.jsonArray.map { it.jsonObject }
        assertEquals(
            listOf("image_url", "video_url", "audio_url"),
            references.map { it["type"]!!.jsonPrimitive.content },
        )
        assertFalse(references.any { "frame_type" in it })

        // 只有图片也能提交；像素尺寸走 size
        val imageOnly = OpenRouterVideoGeneration(okhttp3.OkHttpClient()).buildCreateBody(
            videoModel,
            MediaGenerationRequest(
                inputs = listOf(MediaGenerationInput.Image("https://example.com/first.png", ImageRole.FIRST_FRAME)),
                resolution = "1280x720",
            ),
        )
        assertNull(imageOnly["prompt"])
        assertNull(imageOnly["input_references"])
        assertEquals(JsonPrimitive("1280x720"), imageOnly["size"])
    }

    @Test
    fun videoTaskStatusesAndUrlsAreParsed() {
        val generation = OpenRouterVideoGeneration(okhttp3.OkHttpClient())

        val pending = generation.parseTask(
            setting,
            mediaGenerationJson.parseToJsonElement(
                """{"id":"gen-vid-1","polling_url":"/api/v1/videos/gen-vid-1","status":"pending"}"""
            ).jsonObject,
            fallbackModel = "google/veo-3.1",
        )
        assertEquals("gen-vid-1", pending.id)
        assertEquals(MediaGenerationStatus.QUEUED, pending.status)
        assertEquals("google/veo-3.1", pending.model)
        assertFalse(pending.isTerminal)

        val completed = generation.parseTask(
            setting,
            mediaGenerationJson.parseToJsonElement(
                """
                {
                  "id": "gen-vid-1",
                  "status": "completed",
                  "unsigned_urls": [
                    "https://openrouter.ai/api/v1/videos/gen-vid-1/content?index=0",
                    "/api/v1/videos/gen-vid-1/content?index=1"
                  ]
                }
                """.trimIndent()
            ).jsonObject,
        )
        assertEquals(MediaGenerationStatus.SUCCEEDED, completed.status)
        assertEquals(
            listOf(
                "https://openrouter.ai/api/v1/videos/gen-vid-1/content?index=0",
                "https://openrouter.ai/api/v1/videos/gen-vid-1/content?index=1",
            ),
            completed.outputs.map { it.url },
        )
        assertTrue(completed.outputs.all { it.mimeType == "video/mp4" })

        val failed = generation.parseTask(
            setting,
            mediaGenerationJson.parseToJsonElement("""{"id":"j","status":"failed","error":"Content policy violation"}""")
                .jsonObject,
        )
        assertEquals(MediaGenerationStatus.FAILED, failed.status)
        assertEquals("Content policy violation", failed.error?.message)

        val expired = generation.parseTask(
            setting,
            mediaGenerationJson.parseToJsonElement("""{"id":"j","status":"expired","error":{"message":"too late"}}""")
                .jsonObject,
        )
        assertEquals(MediaGenerationStatus.EXPIRED, expired.status)
        assertEquals("too late", expired.error?.message)
        assertEquals(
            MediaGenerationStatus.RUNNING,
            generation.parseTask(
                setting,
                mediaGenerationJson.parseToJsonElement("""{"id":"j","status":"in_progress"}""").jsonObject,
            ).status,
        )
    }

    @Test
    fun videoJobsSubmitAndPollWithModelLevelCustomizations() = runBlocking {
        val requests = mutableListOf<Request>()
        var queries = 0
        val manager = MediaGenerationManager(fakeClient(requests) { request ->
            when {
                request.header("X-OR-Test") != "yes" -> jsonResponse(
                    request, """{"error":{"message":"missing gateway header"}}""", 401,
                )

                request.method == "POST" -> jsonResponse(
                    request,
                    """{"id":"job-1","polling_url":"/api/v1/videos/job-1","status":"pending"}""",
                )

                ++queries < 2 -> jsonResponse(request, """{"id":"job-1","status":"in_progress"}""")

                else -> jsonResponse(
                    request,
                    """{"id":"job-1","status":"completed","unsigned_urls":["https://or.example.com/api/v1/videos/job-1/content?index=0"]}""",
                )
            }
        })
        val videoSetting = setting.copy(
            apiKeys = listOf("key-2", "key-1"),
            baseUrl = "https://or.example.com/api/v1/",
        )
        val customized = videoModel.copy(
            customHeaders = listOf(CustomHeader("X-OR-Test", "yes")),
            customBodies = listOf(CustomBody("duration", JsonPrimitive(6))),
        )

        val tasks = manager
            .generate(
                videoSetting,
                customized,
                MediaGenerationRequest(prompt = "cat", durationSeconds = 8),
                interval = 1.milliseconds,
            )
            .toList()

        assertEquals(
            listOf(MediaGenerationStatus.QUEUED, MediaGenerationStatus.RUNNING, MediaGenerationStatus.SUCCEEDED),
            tasks.map { it.status },
        )
        assertEquals(
            listOf(
                "POST https://or.example.com/api/v1/videos",
                "GET https://or.example.com/api/v1/videos/job-1",
                "GET https://or.example.com/api/v1/videos/job-1",
            ),
            requests.map { "${it.method} ${it.url}" },
        )
        // 多 key 列表顺序即优先级；模型级请求头随提交和每次轮询下发
        assertTrue(requests.all { it.header("Authorization") == "Bearer key-2" })
        assertTrue(requests.all { it.header("X-OR-Test") == "yes" })
        // custom body 按键覆盖公共字段
        assertEquals(
            JsonPrimitive(6),
            mediaGenerationJson.parseToJsonElement(requests.first().bodyAsString()).jsonObject["duration"],
        )
        // 图片仍然是同步接口，没有任务可查
        assertFalse(
            manager.supportsQuery(setting, model)
        )
        assertTrue(manager.supportsQuery(setting, videoModel))
    }
}
