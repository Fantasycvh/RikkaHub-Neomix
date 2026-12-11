package app.androidrik.mediagen.provider.providers.minimax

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
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationProvider
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.effectiveMediaApiKeys
import app.androidrik.mediagen.provider.providers.bearerRequest
import app.androidrik.mediagen.provider.providers.double
import app.androidrik.mediagen.provider.providers.executeJson
import app.androidrik.mediagen.provider.providers.int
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

/**
 * MiniMax 视频生成：`POST /video_generation` 提交，`GET /query/video_generation/{id}` 轮询。
 * 结果地址与接口同源时要带 bearer 拿到视频（官方给的是带签名的 CDN 直链，
 * 下载鉴权由 [MediaGenerationProviderSetting.downloadHeaders] 负责）。
 */
class MiniMaxMediaGenerationProvider(
    private val client: OkHttpClient,
) : MediaGenerationProvider<MediaGenerationProviderSetting.MiniMax> {
    override val id: String = PROVIDER_ID

    // 顺序模式（列表顺序即优先级），与 OpenAI / SiliconFlow 适配器口径一致
    private val keyRoulette = KeyRoulette.default()

    override suspend fun create(
        setting: MediaGenerationProviderSetting.MiniMax,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> = runCatching {
        require(!request.prompt.isNullOrBlank()) { "MiniMax H3 requires a non-empty prompt" }
        val httpRequest = authorizedRequest(
            setting,
            "${setting.baseUrl.trimEnd('/')}/video_generation",
        ).modelHeaders(model)
            .postJson(buildCreateBody(model, request))
            .build()
        val root = client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id)
        MediaGenerationTask(
            id = root.string("task_id") ?: error("MiniMax response does not contain task_id"),
            provider = id,
            model = model.modelId,
            status = MediaGenerationStatus.QUEUED,
            metadata = root,
        )
    }

    override suspend fun query(
        setting: MediaGenerationProviderSetting.MiniMax,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> = runCatching {
        val httpRequest = authorizedRequest(
            setting,
            "${setting.baseUrl.trimEnd('/')}/query/video_generation/$taskId",
        ).modelHeaders(model)
            .get()
            .build()
        parseTask(client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id))
    }

    // 提交后可以按 task_id 轮询；接口不接受请求级对账键
    override fun supportsQuery(
        setting: MediaGenerationProviderSetting.MiniMax,
        kind: MediaKind,
    ): Boolean = kind == MediaKind.VIDEO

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
                            error("MiniMax H3 does not support ${input::class.simpleName} input")

                        is MediaGenerationInput.Raw ->
                            input.value.forEach { (key, value) -> put(key, value) }
                    }
                })
            }
        })
        request.resolution?.let { put("resolution", it) }
        request.durationSeconds?.let { put("duration", it) }
        request.aspectRatio?.let { put("ratio", it) }
        request.callbackUrl?.let { put("callback_url", it) }
        request.watermark?.let { put("aigc_watermark", it) }
        require(request.count == null || request.count == 1) { "MiniMax H3 generates one video per task" }
        require(request.generateAudio == null) { "MiniMax H3 does not expose generateAudio as an output option" }
        require(request.seed == null) { "MiniMax H3 does not expose seed" }
        require(request.promptEnhancement == null) { "MiniMax H3 does not expose prompt enhancement" }
    }
        // 模型级 customBodies 最后合并：custom 值可覆盖公共字段（与 OpenAI / SiliconFlow 适配器同语义）
        .mergeCustomBody(model.customBodies)

    internal fun parseTask(root: JsonObject): MediaGenerationTask {
        val task = root.obj("task") ?: error("MiniMax response does not contain task")
        val content = task.obj("content")
        val usageObject = task.obj("usage")
        val errorObject = task.obj("error")
        val videoUrl = content?.string("url")
        return MediaGenerationTask(
            id = task.string("id") ?: error("MiniMax task does not contain id"),
            provider = id,
            model = task.string("model"),
            status = mapStatus(task.string("status")),
            outputs = videoUrl?.let {
                listOf(
                    MediaGenerationOutput(
                        url = it,
                        mimeType = "video/mp4",
                        durationSeconds = task.double("duration"),
                        resolution = task.string("resolution"),
                        aspectRatio = task.string("ratio"),
                    )
                )
            }.orEmpty(),
            error = errorObject?.string("message")?.let {
                MediaGenerationError(errorObject.string("code") ?: errorObject.string("type"), it)
            },
            createdAtEpochSeconds = task.long("created_at"),
            updatedAtEpochSeconds = task.long("updated_at"),
            usage = usageObject?.let {
                MediaGenerationUsage(
                    inputSeconds = it.double("input_seconds"),
                    outputSeconds = it.double("output_seconds"),
                    totalSeconds = it.double("total_seconds"),
                    inputImageCount = it.int("input_image_count"),
                    totalTokens = it.long("total_tokens"),
                )
            },
            metadata = task,
        )
    }

    /** 模型级自定义请求头（M3a-2 parity，与 OpenAI / SiliconFlow 适配器同语义）。 */
    private fun Request.Builder.modelHeaders(model: MediaGenerationModel): Request.Builder = apply {
        model.customHeaders.filter { it.name.isNotBlank() }.forEach { addHeader(it.name, it.value) }
    }

    private fun authorizedRequest(
        setting: MediaGenerationProviderSetting.MiniMax,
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
        else -> MediaGenerationStatus.UNKNOWN
    }

    private companion object {
        const val PROVIDER_ID = "minimax"
    }
}
