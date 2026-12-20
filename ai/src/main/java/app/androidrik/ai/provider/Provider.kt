package app.androidrik.ai.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.CustomHeader
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.util.stripReasoningOverrides

// 提供商实现
// 采用无状态设计，使用时除了需要传入需要的参数外，还需要传入provider setting作为参数
interface Provider<T : ProviderSetting> {
    suspend fun fetchModelCatalog(providerSetting: T): CatalogFetchResult = CatalogFetchResult.Unsupported()

    suspend fun listModels(providerSetting: T): List<Model> = fetchModelCatalog(providerSetting).candidateModels()

    /**
     * 查询额度（对齐上游 #2186 的余额体系）。返回 null = 该提供商没有额度可查。
     *
     * API Key 类提供商走用户配置的 [QuotaQuery]（见 `runQuotaQuery`）；账号类由各自实现
     * 写死查询地址（P4 落地）。
     */
    suspend fun getQuota(providerSetting: T): ProviderQuota? = null

    suspend fun generateText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult

    suspend fun streamText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk>

    suspend fun generateEmbedding(
        providerSetting: T,
        params: EmbeddingGenerationParams,
    ): EmbeddingGenerationResult {
        error("Embedding generation is not supported")
    }

    // 图片/视频生成已迁移 mediagen 模块（MediaGenerationProvider），M3b-2 退役本接口的
    // generateImage/editImage——消费方一律走 MediaGenerationManager/Executor
}

/**
 * 非流式生成结果（移植自上游 #1648）。
 *
 * 与 [StreamChunk] 体系配套：provider 的 `generateText` 返回完整消息 + 终态信息，
 * 消费端用 `List<UIMessage>.handleTextGenerationResult(...)` 合并进消息列表。
 */
@Serializable
data class TextGenerationResult(
    val id: String = "",
    val model: String = "",
    val message: UIMessage,
    val finishReason: String? = null,
    val usage: TokenUsage? = null,
)

@Serializable
data class TextGenerationParams(
    val model: Model,
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxTokens: Int? = null,
    val tools: List<Tool> = emptyList(),
    val reasoningLevel: ReasoningLevel = ReasoningLevel.OFF,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBody: List<CustomBody> = emptyList(),
    /**
     * 会话 ID（上游 #2186）：作为 Responses 的 `prompt_cache_key`、以及部分网关的会话头，
     * 同一会话的请求能命中服务端提示缓存。
     *
     * ⚠️ 与上游的偏离：上游默认值是 `Uuid.random().toString()`，本仓默认 **null**——
     * 本仓的 `prompt_cache_key` 在 Codex 订阅态下由 `codexPromptCacheKey`（provider+model 稳定键）
     * 兜底，随机默认值会破坏这段既有行为与既有单测；app 层尚未接入会话 ID，等接入后显式传入。
     */
    val sessionId: String? = null,
) {
    /**
     * 实际发给 provider 的自定义请求体：思考档位为 OFF（[ReasoningLevel.isEnabled] == false）时，
     * 剥离顶层与已知配置对象中会覆盖思考开关/强度的键；AUTO/显式开启时原样保留（用户可能正要
     * 用自定义体调具体参数）。见 `ai/util/Request.kt` 的 [stripReasoningOverrides]。
     */
    val effectiveCustomBody: List<CustomBody>
        get() = if (reasoningLevel.isEnabled) customBody else customBody.stripReasoningOverrides()
}

@Serializable
data class EmbeddingGenerationParams(
    val model: Model,
    val input: List<String>,
    val dimensions: Int? = null,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBody: List<CustomBody> = emptyList(),
) {
    /** 向量请求没有思考档位：自定义体里的思考覆盖键同样不发送。 */
    val effectiveCustomBody: List<CustomBody>
        get() = customBody.stripReasoningOverrides()
}

@Serializable
data class EmbeddingGenerationResult(
    val model: String,
    val embeddings: List<List<Float>>,
)
