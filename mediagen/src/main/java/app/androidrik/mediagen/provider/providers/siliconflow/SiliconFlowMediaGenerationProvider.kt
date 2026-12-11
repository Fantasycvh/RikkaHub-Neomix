package app.androidrik.mediagen.provider.providers.siliconflow

import app.androidrik.mediagen.model.MediaGenerationError
import app.androidrik.mediagen.model.MediaGenerationInput
import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationOutput
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationStatus
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.model.ImageRole
import app.androidrik.mediagen.provider.MediaGenerationProvider
import app.androidrik.mediagen.provider.MediaModelLister
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.mediagen.provider.effectiveMediaApiKeys
import app.androidrik.mediagen.provider.isSiliconFlowMiniMaxVideo
import app.androidrik.mediagen.provider.modelCapabilities
import app.androidrik.common.http.KeyRoulette
import app.androidrik.common.http.mergeCustomBody
import app.androidrik.common.http.configureClientWithProxy
import app.androidrik.mediagen.provider.providers.bearerRequest
import app.androidrik.mediagen.provider.providers.executeJson
import app.androidrik.mediagen.provider.providers.siliconFlowVideoModels
import app.androidrik.mediagen.provider.providers.obj
import app.androidrik.mediagen.provider.providers.postJson
import app.androidrik.mediagen.provider.providers.string
import app.androidrik.mediagen.provider.providers.toUrlOrDataUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import app.androidrik.mediagen.model.MediaGenerationUsage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 硅基流动的视频接口：先 POST `/video/submit` 拿到 requestId，再 POST `/video/status` 轮询。
 *
 * 两个接口都是 POST；status 用 GET 会返回 404。接口下有两套请求字段：
 * - Wan 系列（`Wan-AI/Wan2.2-*`）：`image_size` 选像素档位，图生视频用单张 `image`；本地文件编码成 data URI。
 * - MiniMax-H3（`MiniMaxAI/MiniMax-H3`）：`resolution` 是 480p / 768p 档位，比例走 `ratio`、时长走 `duration`，
 *   首帧 / 尾帧通过 `images[].role` 传入；不带图即文生视频。
 */
class SiliconFlowMediaGenerationProvider(
    private val client: OkHttpClient,
) : MediaGenerationProvider<MediaGenerationProviderSetting.SiliconFlow>,
    MediaModelLister<MediaGenerationProviderSetting.SiliconFlow> {
    override val id: String = PROVIDER_ID

    // 顺序模式（列表顺序即优先级），与 OpenAI 适配器及旧链路口径一致
    private val keyRoulette = KeyRoulette.default()

    private fun apiKey(setting: MediaGenerationProviderSetting.SiliconFlow): String =
        keyRoulette.next(setting.effectiveMediaApiKeys, setting.id.toString())

    private fun OkHttpClient.withProxy(setting: MediaGenerationProviderSetting.SiliconFlow): OkHttpClient =
        configureClientWithProxy(setting.proxy)

    /**
     * `GET {baseUrl}/models?type=video`：文档里的 `type` 参数只返回视频模型。
     * 自建/中转地址可能忽略该参数而返回全部模型，所以解析时仍按 id 特征兜底过滤一次。
     */
    override suspend fun listModels(
        setting: MediaGenerationProviderSetting.SiliconFlow,
    ): Result<List<MediaGenerationModel>> = runCatching {
        val httpRequest = bearerRequest(
            "${setting.baseUrl.trimEnd('/')}/models?type=video",
            apiKey(setting),
        ).get().build()
        siliconFlowVideoModels(client.withProxy(setting).executeJson(httpRequest, id))
    }

    override suspend fun create(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> = runCatching {
        // 本地首帧要读出来编码成 data URI
        val body = withContext(Dispatchers.IO) { buildSubmitBody(setting, model, request) }
        val httpRequest = bearerRequest("${setting.baseUrl.trimEnd('/')}/video/submit", apiKey(setting))
            .modelHeaders(model)
            .postJson(body)
            .build()
        val root = client.withProxy(setting).executeJson(httpRequest, id)
        val requestId = root.string("requestId")
            ?: error("SiliconFlow response does not contain requestId")
        MediaGenerationTask(
            id = requestId,
            provider = id,
            model = model.modelId,
            status = MediaGenerationStatus.QUEUED,
            metadata = root,
        )
    }

    override suspend fun query(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> = runCatching {
        val body = buildJsonObject { put("requestId", taskId) }
        val httpRequest = bearerRequest("${setting.baseUrl.trimEnd('/')}/video/status", apiKey(setting))
            .modelHeaders(model)
            .postJson(body)
            .build()
        parseTask(client.withProxy(setting).executeJson(httpRequest, id), taskId, model.modelId)
    }

    /**
     * 按提交时下发的对账键查回任务。响应形态与 status 相同；查无时接口以 404 拒绝，
     * [MediaGenerationApiException] 原样透出，上层据此判定「服务端确认没收到」。
     */
    override suspend fun queryByRequestId(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        model: MediaGenerationModel,
        requestId: String,
    ): Result<MediaGenerationTask> = runCatching {
        val body = buildJsonObject { put("requestId", requestId) }
        val httpRequest = bearerRequest("${setting.baseUrl.trimEnd('/')}/video/reconcile", apiKey(setting))
            .modelHeaders(model)
            .postJson(body)
            .build()
        parseTask(client.withProxy(setting).executeJson(httpRequest, id), requestId, model.modelId)
    }

    /** 模型级自定义请求头（M3a-2 parity，与 OpenAI 适配器同语义）。 */
    private fun Request.Builder.modelHeaders(model: MediaGenerationModel): Request.Builder = apply {
        model.customHeaders.filter { it.name.isNotBlank() }.forEach { addHeader(it.name, it.value) }
    }

    override fun supportsQuery(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        kind: MediaKind,
    ): Boolean = kind == MediaKind.VIDEO

    override fun supportsReconciliation(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        kind: MediaKind,
    ): Boolean = kind == MediaKind.VIDEO

    internal fun buildSubmitBody(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = (if (model.isSiliconFlowMiniMaxVideo()) {
        // 本地素材要读出来编码成 data URI
        buildMiniMaxSubmitBody(model, request)
    } else {
        buildWanSubmitBody(setting, model, request)
    })
        // 模型级 customBodies 最后合并：custom 值可覆盖公共字段（与 OpenAI 适配器同语义）
        .mergeCustomBody(model.customBodies)
        // 对账键在 custom body 之后追加：它是协议字段，不允许被自定义载荷覆盖
        .let { body ->
            request.requestId?.let { requestId -> JsonObject(body + ("requestId" to JsonPrimitive(requestId))) }
                ?: body
        }

    /** Wan 系列：`image_size` 是像素档位，图生视频用单张 `image`。 */
    private fun buildWanSubmitBody(
        setting: MediaGenerationProviderSetting.SiliconFlow,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = buildJsonObject {
        validateWan(request)
        // 模型级约束统一来自 modelCapabilities：只有 I2V 接受首帧图（且必填），T2V 不接受图片输入。
        // 不给这一层校验的话，选错模型会白白发一次注定 400 的请求。
        val requiredInputs = setting.modelCapabilities(model)?.requiredImageInputs.orEmpty()
        require(ImageRole.FIRST_FRAME !in requiredInputs || request.inputs.size == 1) {
            "SiliconFlow I2V model requires exactly one first-frame image: ${model.modelId}"
        }
        require(requiredInputs.isNotEmpty() || request.inputs.isEmpty()) {
            "SiliconFlow T2V model does not accept image inputs: ${model.modelId}"
        }
        // 供应商私有参数（如 negative_prompt）先写入，公共字段再覆盖同名项
        request.extraParameters.forEach { (key, value) -> put(key, value) }
        put("model", model.modelId)
        put("prompt", request.prompt)
        put("image_size", request.resolution)
        request.inputs.forEach { input ->
            require(input is MediaGenerationInput.Image) {
                "SiliconFlow video generation does not support ${input::class.simpleName} input"
            }
            put("image", input.toUrlOrDataUri())
        }
        request.seed?.let { put("seed", it) }
    }

    /** MiniMax-H3：`resolution` 档位 + `ratio` / `duration`，首帧、尾帧走 `images[].role`。 */
    private fun buildMiniMaxSubmitBody(
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): JsonObject = buildJsonObject {
        validateMiniMax(request)
        // 供应商私有参数先写入，公共字段再覆盖同名项
        request.extraParameters.forEach { (key, value) -> put(key, value) }
        put("model", model.modelId)
        put("prompt", request.prompt)
        request.resolution?.let { put("resolution", it) }
        request.aspectRatio?.let { put("ratio", it) }
        request.durationSeconds?.let { put("duration", it) }
        request.seed?.let { put("seed", it) }
        if (request.inputs.isNotEmpty()) {
            put(
                "images",
                JsonArray(
                    request.inputs.map { input ->
                        val image = input as MediaGenerationInput.Image
                        buildJsonObject {
                            put("url", image.toUrlOrDataUri())
                            put("role", image.role.siliconFlowName)
                        }
                    }
                ),
            )
        }
    }

    internal fun parseTask(
        root: JsonObject,
        taskId: String,
        fallbackModel: String? = null,
    ): MediaGenerationTask {
        val status = mapStatus(root.string("status"))
        val outputs = if (status == MediaGenerationStatus.SUCCEEDED) {
            val videos = root.obj("results")?.get("videos") as? JsonArray ?: JsonArray(emptyList())
            videos.mapNotNull { element ->
                val url = (element as? JsonObject)?.string("url") ?: return@mapNotNull null
                MediaGenerationOutput(url = url, mimeType = "video/mp4")
            }
        } else {
            emptyList()
        }
        // 推理耗时（秒）是 SiliconFlow 的计费单位：结果里带上，用量流水按秒入账
        val usage = if (status == MediaGenerationStatus.SUCCEEDED) {
            root.obj("results")?.obj("timings")?.let { timings ->
                (timings["inference"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                    ?.let { MediaGenerationUsage(totalSeconds = it) }
            }
        } else {
            null
        }
        return MediaGenerationTask(
            id = root.string("requestId") ?: taskId,
            provider = id,
            model = root.string("model") ?: fallbackModel,
            status = status,
            outputs = outputs,
            usage = usage,
            error = root.string("reason")?.let { MediaGenerationError(message = it) },
            metadata = root,
        )
    }

    private fun validateWan(request: MediaGenerationRequest) {
        require(!request.prompt.isNullOrBlank()) {
            "SiliconFlow video generation requires a non-empty prompt"
        }
        require(!request.resolution.isNullOrBlank()) {
            "SiliconFlow video generation requires image_size (resolution)"
        }
        require(request.aspectRatio == null) {
            "SiliconFlow video generation uses image_size instead of aspectRatio"
        }
        require(request.durationSeconds == null) {
            "SiliconFlow video generation does not expose duration"
        }
        require(request.generateAudio == null) {
            "SiliconFlow video generation does not expose generateAudio"
        }
        require(request.watermark == null) {
            "SiliconFlow video generation does not expose watermark"
        }
        require(request.count == null || request.count == 1) {
            "SiliconFlow generates one video per task"
        }
        require(request.promptEnhancement == null) {
            "SiliconFlow video generation does not expose prompt enhancement"
        }
        require(request.callbackUrl == null) {
            "SiliconFlow video generation does not expose callbackUrl"
        }
        require(request.inputs.size <= 1) {
            "SiliconFlow video generation accepts at most one image input"
        }
        request.inputs.forEach { input ->
            require(input is MediaGenerationInput.Image) {
                "SiliconFlow video generation does not support ${input::class.simpleName} input"
            }
        }
    }

    private fun validateMiniMax(request: MediaGenerationRequest) {
        require(!request.prompt.isNullOrBlank()) {
            "SiliconFlow MiniMax video generation requires a non-empty prompt"
        }
        require(request.generateAudio == null) {
            "SiliconFlow MiniMax video generation does not expose generateAudio"
        }
        require(request.watermark == null) {
            "SiliconFlow MiniMax video generation does not expose watermark"
        }
        require(request.count == null || request.count == 1) {
            "SiliconFlow generates one video per task"
        }
        require(request.promptEnhancement == null) {
            "SiliconFlow MiniMax video generation does not expose prompt enhancement"
        }
        require(request.callbackUrl == null) {
            "SiliconFlow MiniMax video generation does not expose callbackUrl"
        }
        // 接口按时长计费，只接受 5..15 秒；-1（交给模型决定）不在协议里
        require(request.durationSeconds == null || request.durationSeconds in 5..15) {
            "SiliconFlow MiniMax video duration must be between 5 and 15 seconds"
        }
        require(request.inputs.size <= 2) {
            "SiliconFlow MiniMax video accepts at most two frame images"
        }
        request.inputs.forEach { input ->
            require(input is MediaGenerationInput.Image && input.role != ImageRole.REFERENCE) {
                "SiliconFlow MiniMax video only accepts first-frame / last-frame images"
            }
        }
        val roles = request.inputs.map { (it as MediaGenerationInput.Image).role }
        require(roles.size == roles.toSet().size) {
            "SiliconFlow MiniMax video accepts one image per frame role"
        }
    }

    private val ImageRole.siliconFlowName: String
        get() = when (this) {
            ImageRole.FIRST_FRAME -> "first_frame"
            ImageRole.LAST_FRAME -> "last_frame"
            ImageRole.REFERENCE -> error("SiliconFlow MiniMax video does not accept reference images")
        }

    private fun mapStatus(status: String?): MediaGenerationStatus = when (status?.lowercase()) {
        "succeed", "succeeded" -> MediaGenerationStatus.SUCCEEDED
        // 任务在队列里
        "inqueue", "queued", "pending" -> MediaGenerationStatus.QUEUED
        "inprogress", "running" -> MediaGenerationStatus.RUNNING
        "failed" -> MediaGenerationStatus.FAILED
        "cancelled", "canceled" -> MediaGenerationStatus.CANCELLED
        else -> MediaGenerationStatus.UNKNOWN
    }

    private companion object {
        const val PROVIDER_ID = "siliconflow"
    }
}
