package app.androidrik.mediagen.provider

import app.androidrik.mediagen.model.MediaGenerationModel
import app.androidrik.mediagen.model.MediaGenerationRequest
import app.androidrik.mediagen.model.MediaGenerationTask
import app.androidrik.mediagen.provider.providers.aliyun.AliyunMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.apimart.ApiMartMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.google.GoogleMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.minimax.MiniMaxMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.openai.OpenAIMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.openrouter.OpenRouterMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.siliconflow.SiliconFlowMediaGenerationProvider
import app.androidrik.mediagen.provider.providers.volcengine.VolcengineMediaGenerationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class MediaGenerationManager(
    client: OkHttpClient = OkHttpClient(),
) {
    private val openAI = OpenAIMediaGenerationProvider(client)
    private val openRouter = OpenRouterMediaGenerationProvider(client)
    private val google = GoogleMediaGenerationProvider(client)
    private val siliconFlow = SiliconFlowMediaGenerationProvider(client)
    private val aliyun = AliyunMediaGenerationProvider(client)
    private val volcengine = VolcengineMediaGenerationProvider(client)
    private val miniMax = MiniMaxMediaGenerationProvider(client)
    private val apiMart = ApiMartMediaGenerationProvider(client)

    suspend fun create(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> = withContext(Dispatchers.Default) {
        val adapter = provider(setting) ?: return@withContext unsupportedProvider(setting)
        unsupportedKind(adapter, setting, model) ?: adapter.createUnsafe(setting, model, request)
    }

    suspend fun query(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> = withContext(Dispatchers.Default) {
        val adapter = provider(setting) ?: return@withContext unsupportedProvider(setting)
        unsupportedKind(adapter, setting, model) ?: adapter.queryUnsafe(setting, model, taskId)
    }

    /**
     * 提交请求并跟踪到终态。同步返回结果的供应商只会发出一次终态任务；异步供应商先发出提交结果，
     * 再按 [interval] 轮询。Flow 被取消时，轮询也会立即停止。
     */
    fun generate(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
        interval: Duration = 5.seconds,
    ): Flow<MediaGenerationTask> = flow {
        require(interval.isPositive()) { "interval must be positive" }
        val task = create(setting, model, request).getOrThrow()
        emit(task)
        if (task.isTerminal) return@flow
        delay(interval)
        emitAll(watch(setting, model, task.id, interval))
    }

    /**
     * 轮询并依次发出服务端状态。Flow 被取消时，轮询也会立即停止。
     */
    fun watch(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        taskId: String,
        interval: Duration = 5.seconds,
    ): Flow<MediaGenerationTask> = flow {
        require(interval.isPositive()) { "interval must be positive" }
        while (true) {
            val task = query(setting, model, taskId).getOrThrow()
            emit(task)
            if (task.isTerminal) return@flow
            delay(interval)
        }
    }

    /** 该供应商是否支持从接口拉取模型列表（设置页据此显示「获取模型列表」）。 */
    fun supportsModelList(setting: MediaGenerationProviderSetting): Boolean =
        provider(setting) is MediaModelLister<*>

    /** 该供应商的这个模型是否支持按任务 ID 查询（上层据此决定中断后的恢复语义）。 */
    fun supportsQuery(setting: MediaGenerationProviderSetting, model: MediaGenerationModel): Boolean {
        val adapter = provider(setting) ?: return false
        if (model.kind !in setting.supportedKinds) return false
        @Suppress("UNCHECKED_CAST")
        val typed = adapter as MediaGenerationProvider<MediaGenerationProviderSetting>
        return typed.supportsQuery(setting, model.kind)
    }

    /** 该供应商的这个模型是否支持按对账键对账（上层据此决定中断记录能否自动找回）。 */
    fun supportsReconciliation(setting: MediaGenerationProviderSetting, model: MediaGenerationModel): Boolean {
        val adapter = provider(setting) ?: return false
        if (model.kind !in setting.supportedKinds) return false
        @Suppress("UNCHECKED_CAST")
        val typed = adapter as MediaGenerationProvider<MediaGenerationProviderSetting>
        return typed.supportsReconciliation(setting, model.kind)
    }

    suspend fun queryByRequestId(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        requestId: String,
    ): Result<MediaGenerationTask> = withContext(Dispatchers.Default) {
        val adapter = provider(setting) ?: return@withContext unsupportedProvider(setting)
        unsupportedKind(adapter, setting, model)
            ?: adapter.queryByRequestIdUnsafe(setting, model, requestId)
    }

    /**
     * 拉取厂商可用的媒体模型。未接入或没有列表接口的供应商返回 [UnsupportedOperationException]，
     * 与 [create] / [query] 的「Provider not ported yet」保持同一口径。
     */
    suspend fun listModels(
        setting: MediaGenerationProviderSetting,
    ): Result<List<MediaGenerationModel>> = withContext(Dispatchers.Default) {
        @Suppress("UNCHECKED_CAST")
        val lister = provider(setting) as? MediaModelLister<MediaGenerationProviderSetting>
            ?: return@withContext Result.failure(
                UnsupportedOperationException("Provider not ported yet: ${setting::class.simpleName}")
            )
        lister.listModels(setting)
    }

    // 已接入的厂商适配器；其余厂商的类型尚未移植
    internal fun provider(setting: MediaGenerationProviderSetting): MediaGenerationProvider<*>? {
        if (!supportsProvider(setting)) return null
        return when (setting) {
            is MediaGenerationProviderSetting.OpenAI -> openAI
            is MediaGenerationProviderSetting.Google -> google
            is MediaGenerationProviderSetting.OpenRouter -> openRouter
            is MediaGenerationProviderSetting.SiliconFlow -> siliconFlow
            is MediaGenerationProviderSetting.Aliyun -> aliyun
            is MediaGenerationProviderSetting.Volcengine -> volcengine
            is MediaGenerationProviderSetting.MiniMax -> miniMax
            is MediaGenerationProviderSetting.ApiMart -> apiMart
        }
    }

    // 尚未移植的供应商返回失败而不是崩溃
    private fun unsupportedProvider(setting: MediaGenerationProviderSetting): Result<MediaGenerationTask> =
        Result.failure(
            UnsupportedOperationException("Provider not ported yet: ${setting::class.simpleName}")
        )

    // 厂商适配器尚未实现该模型的 kind 时返回失败，否则返回 null
    private fun unsupportedKind(
        provider: MediaGenerationProvider<*>,
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
    ): Result<MediaGenerationTask>? {
        if (model.kind in setting.supportedKinds) return null
        return Result.failure(
            UnsupportedOperationException("${provider.id} does not support ${model.kind} generation")
        )
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun MediaGenerationProvider<*>.createUnsafe(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        request: MediaGenerationRequest,
    ): Result<MediaGenerationTask> =
        (this as MediaGenerationProvider<MediaGenerationProviderSetting>).create(setting, model, request)

    @Suppress("UNCHECKED_CAST")
    private suspend fun MediaGenerationProvider<*>.queryUnsafe(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        taskId: String,
    ): Result<MediaGenerationTask> =
        (this as MediaGenerationProvider<MediaGenerationProviderSetting>).query(setting, model, taskId)

    @Suppress("UNCHECKED_CAST")
    private suspend fun MediaGenerationProvider<*>.queryByRequestIdUnsafe(
        setting: MediaGenerationProviderSetting,
        model: MediaGenerationModel,
        requestId: String,
    ): Result<MediaGenerationTask> =
        (this as MediaGenerationProvider<MediaGenerationProviderSetting>)
            .queryByRequestId(setting, model, requestId)

    companion object {
        /**
         * 该供应商类型是否已有适配器接入。设置页新建菜单、模型目录与 [provider] 共用这一判据，
         * 避免出现「目录/菜单能选、运行时 Provider not ported yet」的半接线状态。
         *
         * 新增适配器时把对应类型改为 true；未接入的类型只保留设置类用于反序列化旧配置。
         */
        fun supportsProvider(setting: MediaGenerationProviderSetting): Boolean = when (setting) {
            is MediaGenerationProviderSetting.OpenAI,
            is MediaGenerationProviderSetting.Google,
            is MediaGenerationProviderSetting.OpenRouter,
            is MediaGenerationProviderSetting.SiliconFlow,
            is MediaGenerationProviderSetting.Aliyun,
            is MediaGenerationProviderSetting.Volcengine,
            is MediaGenerationProviderSetting.MiniMax -> true
            is MediaGenerationProviderSetting.ApiMart -> true
        }
    }
}
