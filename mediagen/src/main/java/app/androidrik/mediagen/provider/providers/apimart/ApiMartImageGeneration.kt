package app.androidrik.mediagen.provider.providers.apimart

import app.androidrik.common.http.KeyRoulette
import app.androidrik.common.http.configureClientWithProxy
import app.androidrik.common.http.mergeCustomBody
import app.androidrik.mediagen.model.MediaGenerationInput
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.effectiveMediaApiKeys
import app.androidrik.mediagen.provider.providers.bearerRequest
import app.androidrik.mediagen.provider.providers.executeJson
import app.androidrik.mediagen.provider.providers.postJson
import app.androidrik.mediagen.provider.providers.toUrlOrDataUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient

/**
 * APIMart 的图像接口（GPT-Image 等）：`POST /images/generations` 提交任务，带 `image_urls` 就是编辑 / 参考图生图。
 */
internal class ApiMartImageGeneration(
    private val client: OkHttpClient,
) {
    private val id = ApiMartMediaGenerationProvider.PROVIDER_ID

    // 顺序模式（列表顺序即优先级），与其余适配器口径一致
    private val keyRoulette = KeyRoulette.default()

    suspend fun create(
        setting: MediaGenerationProviderSetting.ApiMart,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): MediaGenerationTask {
        // 本地图片要读出来编码成 data URI
        val body = withContext(Dispatchers.IO) { buildBody(model, request) }
        val httpRequest = bearerRequest(
            "${setting.baseUrl.trimEnd('/')}/images/generations",
            keyRoulette.next(setting.effectiveMediaApiKeys, setting.id.toString()),
        ).modelHeaders(model).postJson(body).build()
        return ApiMartMediaGenerationProvider.parseSubmission(
            client.configureClientWithProxy(setting.proxy).executeJson(httpRequest, id),
            model,
        )
    }

    internal fun buildBody(
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = buildJsonObject {
        validate(request)
        request.extraParameters.forEach { (key, value) -> put(key, value) }
        put("model", model.modelId)
        put("prompt", request.prompt)
        val images = request.inputs.map { input ->
            require(input is MediaGenerationInput.Image) {
                "APIMart image generation does not support ${input::class.simpleName} input"
            }
            JsonPrimitive(input.toUrlOrDataUri())
        }
        if (images.isNotEmpty()) put("image_urls", JsonArray(images))
        request.count?.let { put("n", it) }

        // size 既可以是比例（配合 resolution 档位），也可以是像素尺寸（此时 resolution 被忽略）
        val resolution = request.resolution?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        val aspectRatio = request.aspectRatio?.takeIf(String::isNotBlank)
        if (resolution != null && PIXEL_SIZE.matches(resolution)) {
            require(aspectRatio == null) { "APIMart image size takes either a pixel size or an aspect ratio" }
            put("size", resolution.lowercase())
        } else {
            // 档位只接受小写的 1k / 2k / 4k
            resolution?.let { put("resolution", it.lowercase()) }
            aspectRatio?.let { put("size", it) }
        }
    }
        // 模型级 customBodies 最后合并：custom 值可覆盖公共字段（与 OpenAI / SiliconFlow 适配器同语义）
        .mergeCustomBody(model.customBodies)

    private fun validate(request: MediaGenerationRequest) {
        require(!request.prompt.isNullOrBlank()) { "APIMart image generation requires a non-empty prompt" }
        require(request.durationSeconds == null) { "APIMart image generation does not expose duration" }
        require(request.generateAudio == null) { "APIMart image generation does not expose generateAudio" }
        require(request.watermark == null) { "APIMart image generation does not expose watermark" }
        require(request.seed == null) { "APIMart image generation does not expose seed" }
        require(request.promptEnhancement == null) {
            "APIMart image generation does not expose prompt enhancement"
        }
        require(request.callbackUrl == null) { "APIMart image generation does not expose a callback url" }
    }
}

private val PIXEL_SIZE = Regex("""\d+[xX]\d+""")
