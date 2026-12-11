package app.androidrik.mediagen.provider.providers.volcengine

import app.androidrik.common.http.KeyRoulette
import app.androidrik.common.http.configureClientWithProxy
import app.androidrik.common.http.mergeCustomBody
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
import app.androidrik.mediagen.provider.providers.executeJson
import app.androidrik.mediagen.provider.providers.imageMimeType
import app.androidrik.mediagen.provider.providers.long
import app.androidrik.mediagen.provider.providers.obj
import app.androidrik.mediagen.provider.providers.postJson
import app.androidrik.mediagen.provider.providers.string
import app.androidrik.mediagen.provider.providers.toUrlOrDataUri
import app.androidrik.mediagen.provider.providers.urlFileExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

/**
 * Seedream 图像生成。带图片输入时是图生图 / 多图参考，接口同步返回结果。
 */
internal class VolcengineImageGeneration(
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
        // 本地图片要读出来编码成 data URI
        val body = withContext(Dispatchers.IO) { buildBody(model, request) }
        val httpRequest = bearerRequest(
            "${setting.baseUrl.trimEnd('/')}/images/generations",
            keyRoulette.next(setting.effectiveMediaApiKeys, setting.id.toString()),
        ).modelHeaders(model)
            .postJson(body)
            .build()
        return parseTask(
            client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id),
            model.modelId,
        )
    }

    internal fun buildBody(
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = buildJsonObject {
        validate(request)
        request.extraParameters.forEach { (key, value) -> put(key, value) }
        put("model", model.modelId)
        request.prompt?.takeIf(String::isNotBlank)?.let { put("prompt", it) }
        val images = request.inputs.map { input ->
            require(input is MediaGenerationInput.Image) {
                "Volcengine image generation does not support ${input::class.simpleName} input"
            }
            JsonPrimitive(input.toUrlOrDataUri())
        }
        when (images.size) {
            0 -> Unit
            1 -> put("image", images.single())
            else -> put("image", JsonArray(images))
        }
        request.resolution?.takeIf(String::isNotBlank)?.let { put("size", it) }
        request.watermark?.let { put("watermark", it) }
    }
        // 模型级 customBodies 最后合并：custom 值可覆盖公共字段（与 OpenAI / SiliconFlow 适配器同语义）
        .mergeCustomBody(model.customBodies)

    internal fun parseTask(root: JsonObject, fallbackModel: String? = null): MediaGenerationTask {
        val items = (root["data"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        // 组图里单张失败的项只有 error，没有图片
        val outputs = items.mapNotNull { item ->
            val url = item.string("url")
            val base64 = item.string("b64_json")
            if (url == null && base64 == null) return@mapNotNull null
            MediaGenerationOutput(
                url = url,
                data = base64?.let { Base64.decode(it) },
                mimeType = imageMimeType(item.string("output_format") ?: url?.urlFileExtension(), "image/jpeg"),
                resolution = item.string("size"),
            )
        }
        val errorObject = root.obj("error") ?: items.firstNotNullOfOrNull { it.obj("error") }
        return MediaGenerationTask(
            // 同步接口没有服务端任务 ID
            id = Uuid.random().toString(),
            provider = id,
            model = root.string("model") ?: fallbackModel,
            status = if (outputs.isEmpty()) MediaGenerationStatus.FAILED else MediaGenerationStatus.SUCCEEDED,
            outputs = outputs,
            error = if (outputs.isEmpty()) {
                MediaGenerationError(
                    code = errorObject?.string("code"),
                    message = errorObject?.string("message") ?: "Volcengine returned no image",
                )
            } else {
                null
            },
            createdAtEpochSeconds = root.long("created"),
            usage = root.obj("usage")?.let {
                MediaGenerationUsage(totalTokens = it.long("total_tokens"))
            },
            // 保留图层等逐图信息，但不把整张图片的 base64 放进 metadata
            metadata = JsonObject(root + ("data" to JsonArray(items.map { JsonObject(it - "b64_json") }))),
        )
    }

    private fun validate(request: MediaGenerationRequest) {
        require(request.count == null || request.count == 1) {
            "Volcengine generates one image per request; use sequential_image_generation in extraParameters for image sets"
        }
        require(request.aspectRatio == null) {
            "Volcengine image generation takes the aspect ratio from the prompt or a pixel resolution"
        }
        require(request.durationSeconds == null) { "Volcengine image generation does not expose duration" }
        require(request.generateAudio == null) { "Volcengine image generation does not expose generateAudio" }
        require(request.seed == null) { "Volcengine image generation does not expose seed" }
        require(request.promptEnhancement == null) {
            "Volcengine image generation configures prompt optimization through optimize_prompt_options in extraParameters"
        }
        require(request.callbackUrl == null) { "Volcengine image generation returns results synchronously" }
    }
}
