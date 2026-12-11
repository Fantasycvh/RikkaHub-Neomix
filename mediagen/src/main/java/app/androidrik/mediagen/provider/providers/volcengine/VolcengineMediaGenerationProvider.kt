package app.androidrik.mediagen.provider.providers.volcengine

import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationProvider
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 火山方舟：Seedream 图像同步返回结果，Seedance 视频是异步任务。
 */
class VolcengineMediaGenerationProvider(
    client: OkHttpClient,
) : MediaGenerationProvider<MediaGenerationProviderSetting.Volcengine> {
    override val id: String = PROVIDER_ID

    private val image = VolcengineImageGeneration(client)
    private val video = VolcengineVideoGeneration(client)

    override suspend fun create(
        setting: MediaGenerationProviderSetting.Volcengine,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> = runCatching {
        when (model.kind) {
            MediaKind.IMAGE -> image.create(setting, model, request)
            MediaKind.VIDEO -> video.create(setting, model, request)
        }
    }

    override suspend fun query(
        setting: MediaGenerationProviderSetting.Volcengine,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> = when (model.kind) {
        MediaKind.IMAGE -> super.query(setting, model, taskId)
        MediaKind.VIDEO -> runCatching { video.query(setting, model, taskId) }
    }

    // 图像同步返回结果；视频提交后可以按任务 ID 续查
    override fun supportsQuery(
        setting: MediaGenerationProviderSetting.Volcengine,
        kind: MediaKind,
    ): Boolean = kind == MediaKind.VIDEO

    internal companion object {
        const val PROVIDER_ID = "volcengine"
    }
}

/** 模型级自定义请求头（M3a-2 parity，与 OpenAI / SiliconFlow 适配器同语义）。 */
internal fun Request.Builder.modelHeaders(model: MediaGenerationModel): Request.Builder = apply {
    model.customHeaders.filter { it.name.isNotBlank() }.forEach { addHeader(it.name, it.value) }
}
