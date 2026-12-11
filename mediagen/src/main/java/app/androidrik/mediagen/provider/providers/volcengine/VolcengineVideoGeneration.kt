package app.androidrik.mediagen.provider.providers.volcengine

import app.androidrik.common.http.KeyRoulette
import app.androidrik.common.http.configureClientWithProxy
import app.androidrik.common.http.mergeCustomBody
import app.androidrik.mediagen.model.ImageRole
import app.androidrik.mediagen.model.MediaGenerationError
import app.androidrik.mediagen.model.MediaGenerationInput
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationOutput
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationStatus
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.model.MediaGenerationUsage
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.effectiveMediaApiKeys
import app.androidrik.mediagen.provider.providers.bearerRequest
import app.androidrik.mediagen.provider.providers.double
import app.androidrik.mediagen.provider.providers.executeJson
import app.androidrik.mediagen.provider.providers.long
import app.androidrik.mediagen.provider.providers.obj
import app.androidrik.mediagen.provider.providers.postJson
import app.androidrik.mediagen.provider.providers.string
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

internal class VolcengineVideoGeneration(
    private val client: OkHttpClient,
) {
    private val id = VolcengineMediaGenerationProvider.PROVIDER_ID

    // 顺序模式（列表顺序即优先级），与 OpenAI / SiliconFlow 适配器口径一致
    private val keyRoulette = KeyRoulette.default()

    suspend fun create(
        setting: MediaGenerationProviderSetting.Volcengine,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): MediaGenerationTask {
        val httpRequest = authorizedRequest(
            setting,
            "${setting.baseUrl.trimEnd('/')}/contents/generations/tasks",
        ).modelHeaders(model)
            .postJson(buildCreateBody(model, request))
            .build()
        return parseTask(
            client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id),
            model.modelId,
        )
    }

    suspend fun query(
        setting: MediaGenerationProviderSetting.Volcengine,
        model: MediaGenerationModel,
        taskId: String,
    ): MediaGenerationTask {
        val httpRequest = authorizedRequest(
            setting,
            "${setting.baseUrl.trimEnd('/')}/contents/generations/tasks/$taskId",
        ).modelHeaders(model)
            .get()
            .build()
        return parseTask(
            client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id),
            model.modelId,
        )
    }

    internal fun buildCreateBody(
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = buildJsonObject {
        request.extraParameters.forEach { (key, value) -> put(key, value) }
        put("model", model.modelId)
        put("content", buildJsonArray {
            request.prompt?.takeIf(String::isNotBlank)?.let { prompt ->
                add(buildJsonObject {
                    put("type", "text")
                    put("text", prompt)
                })
            }
            request.inputs.forEach { input ->
                add(buildJsonObject {
                    input.extra.forEach { (key, value) -> put(key, value) }
                    when (input) {
                        is MediaGenerationInput.Image -> {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", input.url) })
                            put(
                                "role",
                                when (input.role) {
                                    ImageRole.FIRST_FRAME -> "first_frame"
                                    ImageRole.LAST_FRAME -> "last_frame"
                                    ImageRole.REFERENCE -> "reference_image"
                                }
                            )
                        }

                        is MediaGenerationInput.Video -> {
                            put("type", "video_url")
                            put("video_url", buildJsonObject { put("url", input.url) })
                            put("role", "reference_video")
                        }

                        is MediaGenerationInput.Audio -> {
                            put("type", "audio_url")
                            put("audio_url", buildJsonObject { put("url", input.url) })
                            put("role", "reference_audio")
                        }

                        is MediaGenerationInput.Document,
                        is MediaGenerationInput.WebPage ->
                            error("Volcengine does not support document or web page inputs")

                        is MediaGenerationInput.Raw ->
                            input.value.forEach { (key, value) -> put(key, value) }
                    }
                })
            }
        })
        request.resolution?.let { put("resolution", it) }
        request.aspectRatio?.let { put("ratio", it) }
        request.durationSeconds?.let { put("duration", it) }
        request.generateAudio?.let { put("generate_audio", it) }
        request.watermark?.let { put("watermark", it) }
        request.seed?.let { put("seed", it) }
        require(request.count == null || request.count == 1) { "Volcengine generates one video per task" }
        require(request.promptEnhancement == null) {
            "Volcengine does not expose prompt enhancement in the video generation API"
        }
        request.callbackUrl?.let { put("callback_url", it) }
    }
        // 模型级 customBodies 最后合并：custom 值可覆盖公共字段（与 OpenAI / SiliconFlow 适配器同语义）
        .mergeCustomBody(model.customBodies)

    internal fun parseTask(root: JsonObject, fallbackModel: String? = null): MediaGenerationTask {
        val content = root.obj("content")
        val usageObject = root.obj("usage")
        val errorObject = root.obj("error")
        val videoUrl = content?.string("video_url")
        return MediaGenerationTask(
            id = root.string("id") ?: error("Volcengine response does not contain id"),
            provider = id,
            model = root.string("model") ?: fallbackModel,
            status = mapStatus(root.string("status")),
            outputs = videoUrl?.let {
                listOf(
                    MediaGenerationOutput(
                        url = it,
                        mimeType = "video/mp4",
                        durationSeconds = root.double("duration"),
                        resolution = root.string("resolution"),
                        aspectRatio = root.string("ratio"),
                        lastFrameUrl = content.string("last_frame_url"),
                    )
                )
            }.orEmpty(),
            error = errorObject?.string("message")?.let {
                MediaGenerationError(errorObject.string("code"), it)
            },
            createdAtEpochSeconds = root.long("created_at"),
            updatedAtEpochSeconds = root.long("updated_at"),
            usage = usageObject?.let {
                MediaGenerationUsage(totalTokens = it.long("total_tokens"))
            },
            metadata = root,
        )
    }

    private fun authorizedRequest(
        setting: MediaGenerationProviderSetting.Volcengine,
        url: String,
    ): Request.Builder = bearerRequest(
        url,
        keyRoulette.next(setting.effectiveMediaApiKeys, setting.id.toString()),
    ).addHeader("Content-Type", "application/json")

    private fun mapStatus(status: String?): MediaGenerationStatus = when (status?.lowercase()) {
        "queued" -> MediaGenerationStatus.QUEUED
        "running" -> MediaGenerationStatus.RUNNING
        "succeeded" -> MediaGenerationStatus.SUCCEEDED
        "failed" -> MediaGenerationStatus.FAILED
        "cancelled", "canceled" -> MediaGenerationStatus.CANCELLED
        "expired" -> MediaGenerationStatus.EXPIRED
        else -> MediaGenerationStatus.UNKNOWN
    }
}
