package app.androidrik.mediagen.provider.providers.aliyun

import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.model.MediaKind
import app.androidrik.mediagen.provider.MediaGenerationProvider
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 阿里云百炼：万相 / 千问图像走同步接口直接返回结果，万相视频是异步任务。
 */
class AliyunMediaGenerationProvider(
    client: OkHttpClient,
) : MediaGenerationProvider<MediaGenerationProviderSetting.Aliyun> {
    override val id: String = PROVIDER_ID

    private val image = AliyunImageGeneration(client)
    private val video = AliyunVideoGeneration(client)

    override suspend fun create(
        setting: MediaGenerationProviderSetting.Aliyun,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> = runCatching {
        when (model.kind) {
            MediaKind.IMAGE -> image.create(setting, model, request)
            MediaKind.VIDEO -> video.create(setting, model, request)
        }
    }

    override suspend fun query(
        setting: MediaGenerationProviderSetting.Aliyun,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> = when (model.kind) {
        MediaKind.IMAGE -> super.query(setting, model, taskId)
        MediaKind.VIDEO -> runCatching { video.query(setting, model, taskId) }
    }

    // 图像同步返回结果；视频提交后可以按 task_id 续查
    override fun supportsQuery(
        setting: MediaGenerationProviderSetting.Aliyun,
        kind: MediaKind,
    ): Boolean = kind == MediaKind.VIDEO

    internal companion object {
        const val PROVIDER_ID = "aliyun"
    }
}

internal fun MediaGenerationProviderSetting.Aliyun.resolvedBaseUrl(): String {
    val placeholder = MediaGenerationProviderSetting.Aliyun.WORKSPACE_PLACEHOLDER
    val base = baseUrl.trimEnd('/')
    if (placeholder !in base) return base
    require(workspaceId.isNotBlank()) { "Aliyun workspaceId is required for $baseUrl" }
    return base.replace(placeholder, workspaceId.trim())
}

/** 模型级自定义请求头（M3a-2 parity，与 OpenAI / SiliconFlow 适配器同语义）。 */
internal fun Request.Builder.modelHeaders(model: MediaGenerationModel): Request.Builder = apply {
    model.customHeaders.filter { it.name.isNotBlank() }.forEach { addHeader(it.name, it.value) }
}
