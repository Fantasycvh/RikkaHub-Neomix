package app.androidrik.search

import android.content.Context
import androidx.compose.runtime.Composable
import app.androidrik.common.settings.Enableable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.common.http.KeyRoulette
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.internal.closeQuietly
import okio.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlin.uuid.Uuid

// 各搜索服务 query 参数的共享描述（对齐上游 fcb4bfe4e）：关键词而非整句、按最佳资料语言检索、专有名词保留原文
internal const val SEARCH_QUERY_DESCRIPTION =
    "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic " +
        "are written in: usually English for technology, science and international topics; the local language " +
        "for region-specific topics such as local news, policies, communities or products. " +
        "Keep proper nouns, product names and error messages verbatim."

interface SearchService<T : SearchServiceOptions> {
    val name: String

    fun parameters(options: T): InputSchema?

    fun scrapingParameters(options: T): InputSchema?

    fun supportsImageSearch(options: T): Boolean = false

    @Composable
    fun Description()

    suspend fun search(
        params: JsonObject,
        commonOptions: SearchCommonOptions,
        serviceOptions: T
    ): Result<SearchResult>

    suspend fun searchImages(
        request: ImageSearchRequest,
        commonOptions: SearchCommonOptions,
        serviceOptions: T
    ): Result<SearchResult> =
        Result.failure(UnsupportedOperationException("Image search is not supported by $name"))

    suspend fun scrape(
        params: JsonObject,
        commonOptions: SearchCommonOptions,
        serviceOptions: T
    ): Result<ScrapedResult>

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun <T : SearchServiceOptions> getService(options: T): SearchService<T> {
            return when (options) {
                is SearchServiceOptions.TavilyOptions -> TavilySearchService
                is SearchServiceOptions.ExaOptions -> ExaSearchService
                is SearchServiceOptions.ZhipuOptions -> ZhipuSearchService
                is SearchServiceOptions.DoubaoOptions -> DoubaoSearchService
                is SearchServiceOptions.BingLocalOptions -> BingSearchService
                is SearchServiceOptions.SearXNGOptions -> SearXNGService
                is SearchServiceOptions.LinkUpOptions -> LinkUpService
                is SearchServiceOptions.BraveOptions -> BraveSearchService
                is SearchServiceOptions.MetasoOptions -> MetasoSearchService
                is SearchServiceOptions.OllamaOptions -> OllamaSearchService
                is SearchServiceOptions.PerplexityOptions -> PerplexitySearchService
                is SearchServiceOptions.FirecrawlOptions -> FirecrawlSearchService
                is SearchServiceOptions.JinaOptions -> JinaSearchService
                is SearchServiceOptions.BochaOptions -> BochaSearchService
                is SearchServiceOptions.DeepSeekOptions -> DeepSeekSearchService
                is SearchServiceOptions.GrokOptions -> GrokSearchService
                is SearchServiceOptions.TinyfishOptions -> TinyfishSearchService
                is SearchServiceOptions.SerperOptions -> SerperSearchService
                is SearchServiceOptions.KimiOptions -> KimiSearchService
                is SearchServiceOptions.AnySearchOptions -> AnySearchService
                is SearchServiceOptions.CustomJsOptions -> CustomJsSearchService
            } as SearchService<T>
        }

        @Volatile
        internal var httpClient: OkHttpClient = OkHttpClient.Builder()
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        @Volatile
        internal var keyRoulette: KeyRoulette = KeyRoulette.default()

        fun init(client: OkHttpClient, context: Context? = null) {
            httpClient = client
            keyRoulette = if (context != null) KeyRoulette.lru(context) else KeyRoulette.default()
        }

        internal val json by lazy {
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }
        }
    }
}

@Serializable
data class SearchCommonOptions(
    val resultSize: Int = 10
)

@Serializable
enum class ImageSearchType {
    @SerialName("text_to_image")
    TEXT_TO_IMAGE,

    @SerialName("image_to_image")
    IMAGE_TO_IMAGE,
}

@Serializable
data class ImageSearchRegion(
    @SerialName("x_min") val xMin: Double = 0.0,
    @SerialName("y_min") val yMin: Double = 0.0,
    @SerialName("x_max") val xMax: Double = 1.0,
    @SerialName("y_max") val yMax: Double = 1.0,
)

sealed interface ImageSearchInput {
    data class Url(val url: String) : ImageSearchInput
    data class Base64(val data: String) : ImageSearchInput
}

data class ImageSearchRequest(
    val type: ImageSearchType,
    val query: String? = null,
    val image: ImageSearchInput? = null,
    val region: ImageSearchRegion? = null,
    val originalQuestion: String? = null,
)

@Serializable
data class SearchResultImage(
    val url: String? = null,
    val thumbnailUrl: String? = null,
    val originUrl: String? = null,
    val alt: String = "",
)

@Serializable
data class SearchResult(
    val answer: String? = null,
    val items: List<SearchResultItem>,
    val images: List<String> = emptyList(),
    /** 本地检索时间，非发布日期 */
    val retrievedAt: String? = null,
) {
    @Serializable
    data class SearchResultItem(
        val title: String,
        val url: String,
        val text: String,
        /** 服务商提供的发布日期；null = 未提供 */
        val publishedDate: String? = null,
        val highlights: List<String> = emptyList(),
        val image: SearchResultImage? = null,
    )
}

@Serializable
data class ScrapedResult(
    val urls: List<ScrapedResultUrl>,
    /** 本地检索时间，非发布日期 */
    val retrievedAt: String? = null,
)

@Serializable
data class ScrapedResultUrl(
    val url: String,
    val content: String,
    val metadata: ScrapedResultMetadata? = null,
)

@Serializable
data class ScrapedResultMetadata(
    val title: String? = null,
    val description: String? = null,
    val language: String? = null,
    /** 服务商提供的发布日期；null = 未提供 */
    val publishedDate: String? = null,
)

@Serializable
sealed class SearchServiceOptions : Enableable {
    abstract override val id: Uuid

    /**
     * 启停开关（false = 已停用/归档）。**每个子类型都作为构造参数声明**（同 [id] 的模式）——
     * `searchServices` 整体序列化为单 key JSON，故此字段随同一份 JSON 落盘，
     * 不需要新的 PreferencesStore key；旧 JSON 缺字段时读到默认 true（零迁移）。
     *
     * 语义：停用的服务在聊天搜索选择器里隐藏，且选中项被停用时**不注册搜索工具**
     * （联网搜索整体降级）；管理页恒显，可重新启用。
     */
    abstract override val enabled: Boolean

    /** 兼容旧单 key 字段（部分服务无 key，默认空）。@Transient：子类型覆盖字段各自序列化，避免层级重名 */
    @Transient
    open val apiKey: String = ""

    /** 多 key（结构化，每 key 可独立启停）；空时回退 [apiKey]。@Transient 同上 */
    @Transient
    open val apiKeys: List<ApiKeyEntry> = emptyList()

    open val displayName: String
        get() = TYPES[this::class] ?: "Unknown"

    companion object {
        val DEFAULT = BingLocalOptions()

        val TYPES = mapOf(
            BingLocalOptions::class to "Bing",
            DeepSeekOptions::class to "DeepSeek",
            ZhipuOptions::class to "智谱",
            DoubaoOptions::class to "豆包",
            TavilyOptions::class to "Tavily",
            ExaOptions::class to "Exa",
            SearXNGOptions::class to "SearXNG",
            LinkUpOptions::class to "LinkUp",
            BraveOptions::class to "Brave",
            MetasoOptions::class to "秘塔",
            OllamaOptions::class to "Ollama",
            PerplexityOptions::class to "Perplexity",
            FirecrawlOptions::class to "Firecrawl",
            JinaOptions::class to "Jina",
            BochaOptions::class to "博查",
            GrokOptions::class to "Grok",
            TinyfishOptions::class to "Tinyfish",
            SerperOptions::class to "Serper",
            KimiOptions::class to "Kimi",
            AnySearchOptions::class to "AnySearch",
            CustomJsOptions::class to "Custom JS",
        )
    }

    /**
     * Bing 本地搜索（无参数）。
     *
     * **必须是 `data class`**（上游 `640496127` 的同类修正）：普通 `class` 用的是**引用相等**，
     * 于是每次从设置 JSON 解码出来的实例都互不相等 ⇒ `Settings` 的 `distinctUntilChanged()`
     * 挡不住它，**任何一次设置写入都会让「读设置」的界面整树重组**（一次拖动 slider 触发多次）。
     * 无可变字段、没有别的语义，改 `data` 只影响相等性。
     */
    @Serializable
    @SerialName("bing_local")
    data class BingLocalOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("zhipu")
    data class ZhipuOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("doubao")
    data class DoubaoOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val mode: DoubaoSearchMode = DoubaoSearchMode.CUSTOM,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("tavily")
    data class TavilyOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val depth: String = "advanced",
        val includeAnswer: Boolean = true,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("exa")
    data class ExaOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("searxng")
    data class SearXNGOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        val url: String = "",
        val engines: String = "",
        val language: String = "",
        val username: String = "",
        val password: String = "",
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("linkup")
    data class LinkUpOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val depth: String = "standard",
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("brave")
    data class BraveOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("metaso")
    data class MetasoOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("ollama")
    data class OllamaOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("perplexity")
    data class PerplexityOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val maxTokens: Int? = null,
        val maxTokensPerPage: Int? = null,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("firecrawl")
    data class FirecrawlOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("jina")
    data class JinaOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val searchUrl: String = "https://s.jina.ai/",
        val scrapeUrl: String = "https://r.jina.ai/",
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("bocha")
    data class BochaOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val summary: Boolean = true,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("deepseek")
    data class DeepSeekOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val cacheResultImages: Boolean = false,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("grok")
    data class GrokOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val model: String = "grok-4-1-fast-non-reasoning",
        val customUrl: String = "https://api.x.ai/v1/responses",
        val systemPrompt: String = "You are a helpful search assistant. Search the web to find accurate and up-to-date information for the user's query. Provide a comprehensive answer with citations.",
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("tinyfish")
    data class TinyfishOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("serper")
    data class SerperOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("kimi")
    data class KimiOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
        val baseUrl: String = KimiSearchService.DEFAULT_BASE_URL,
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("anysearch")
    data class AnySearchOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        /** 可留空，留空时使用按 IP 限制的匿名额度 */
        override val apiKey: String = "",
        override val apiKeys: List<ApiKeyEntry> = emptyList(),
    ) : SearchServiceOptions()

    @Serializable
    @SerialName("custom_js")
    data class CustomJsOptions(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        val name: String = "",
        val searchScript: String = DEFAULT_SEARCH_SCRIPT,
        val scrapeScript: String = "",
    ) : SearchServiceOptions() {
        override val displayName: String
            get() = name.ifBlank { "Custom JS" }
        companion object {
            const val DEFAULT_SCRAPE_SCRIPT = """// Implement scrape(urls) function
// urls is an array of URL strings
// Use fetch(url, options?) for HTTP requests
// fetch() returns { status, ok, text(), json() }
// Return { urls: [{ url, content, metadata?: { title?, description?, language? } }] }

function scrape(urls) {
  return {
    urls: urls.map(function(url) {
      const res = fetch(url);
      const body = res.text();
      return { url: url, content: body };
    })
  };
}"""

            const val DEFAULT_SEARCH_SCRIPT = """// Implement search(query, resultSize) function
// Use fetch(url, options?) for HTTP requests
// fetch() returns { status, ok, text(), json() }
// Return { items: [{ title, url, text }], answer?: string }

function search(query, resultSize) {
  const encoded = encodeURIComponent(query);
  const res = fetch("https://example.com/search?q=" + encoded + "&limit=" + resultSize);
  const data = res.json();
  return {
    items: data.results.map(function(r) {
      return { title: r.title, url: r.url, text: r.snippet };
    })
  };
}"""
        }
    }
}

/**
 * 豆包搜索模式：
 * - GLOBAL（global_search）：全球搜索——精选文档，上限 20 条（DocCount），带图片数控制（MaxImageCountPerDoc），适合综合摘要/快速答案
 * - CUSTOM（web_search）：自定义 Web 搜索——常规网页搜索，上限 50 条（Count），可关查询重写（QueryControl.QueryRewrite=false），适合需要更多候选/完整网页列表
 * 日常默认 CUSTOM（更通用），需要精炼带图摘要可切 GLOBAL。
 */
@Serializable
enum class DoubaoSearchMode {
    @SerialName("global")
    GLOBAL,

    @SerialName("custom")
    CUSTOM,
}

internal suspend fun Call.await(): Response {
    return suspendCancellableCoroutine { continuation ->
        // 先注册取消联动再 enqueue：协程若已进入即取消，invokeOnCancellation 会立即触发并标记 call.cancel()，
        // 后续 OkHttp 回调里的 continuation.isActive / resume(onCancellation) 均能安全收敛。
        continuation.invokeOnCancellation { this@await.cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    response.closeQuietly()
                    return
                }
                // 搜索接口都读取完整正文。收到响应头就恢复协程会提前解绑 cancel，
                // 让后续 body.string() 在慢响应上阻塞。直接填充原有 Okio 缓冲区，不复制正文。
                try {
                    response.body.source().request(Long.MAX_VALUE)
                } catch (e: Exception) {
                    response.closeQuietly()
                    onFailure(call, e as? IOException ?: IOException("Failed to read search response", e))
                    return
                }
                continuation.resume(response) { cause, _, _ ->
                    response.closeQuietly()
                }
            }
        })
    }
}


// ---------- 搜索多 key（与服务端 provider 侧同款语义） ----------

/**
 * 启停过滤（**纯函数**，选择器 UI 与单测共用）。
 *
 * 返回 (真实索引, 服务) 对：`searchServiceSelected` 是**完整列表的索引**而非 id，
 * 选择器隐藏停用项后点击回调必须仍回传真实索引，否则会选错服务。
 */
fun List<SearchServiceOptions>.enabledServicesWithIndex(): List<Pair<Int, SearchServiceOptions>> =
    withIndex().filter { it.value.enabled }.map { (index, value) -> index to value }

/** 当前选中项是否可用（存在且未停用）；停用 ⇒ 使用点不注册搜索工具。 */
fun List<SearchServiceOptions>.isServiceUsable(selectedIndex: Int): Boolean =
    getOrNull(selectedIndex)?.enabled == true

/** 列表中首个已启用且配置了有效 Key 的 DeepSeek 搜索服务（供聊天区手动以图搜图入口判断）。 */
fun List<SearchServiceOptions>.findUsableDeepSeekImageSearch(): SearchServiceOptions.DeepSeekOptions? =
    firstOrNull { options ->
        options is SearchServiceOptions.DeepSeekOptions &&
            options.enabled &&
            splitSearchApiKeys(options.effectiveApiKeys).isNotEmpty()
    } as? SearchServiceOptions.DeepSeekOptions

/**
 * 返回改了 [enabled] 的副本。
 *
 * 分发到各子类型是必要的：`enabled` 是各子类自己的构造参数，密封基类上拿不到统一的 `copy`
 * （与 [withNextKey] 同因；那边 Bing/SearXNG/CustomJs 无 key 故直接返回 null，这里三者也要改）。
 */
fun <T : SearchServiceOptions> T.withEnabled(enabled: Boolean): T {
    if (this.enabled == enabled) return this
    @Suppress("UNCHECKED_CAST")
    return when (this) {
        is SearchServiceOptions.BingLocalOptions -> SearchServiceOptions.BingLocalOptions(id = id, enabled = enabled)
        is SearchServiceOptions.SearXNGOptions -> copy(enabled = enabled)
        is SearchServiceOptions.CustomJsOptions -> copy(enabled = enabled)
        is SearchServiceOptions.ZhipuOptions -> copy(enabled = enabled)
        is SearchServiceOptions.DoubaoOptions -> copy(enabled = enabled)
        is SearchServiceOptions.TavilyOptions -> copy(enabled = enabled)
        is SearchServiceOptions.ExaOptions -> copy(enabled = enabled)
        is SearchServiceOptions.LinkUpOptions -> copy(enabled = enabled)
        is SearchServiceOptions.BraveOptions -> copy(enabled = enabled)
        is SearchServiceOptions.MetasoOptions -> copy(enabled = enabled)
        is SearchServiceOptions.OllamaOptions -> copy(enabled = enabled)
        is SearchServiceOptions.PerplexityOptions -> copy(enabled = enabled)
        is SearchServiceOptions.FirecrawlOptions -> copy(enabled = enabled)
        is SearchServiceOptions.JinaOptions -> copy(enabled = enabled)
        is SearchServiceOptions.BochaOptions -> copy(enabled = enabled)
        is SearchServiceOptions.DeepSeekOptions -> copy(enabled = enabled)
        is SearchServiceOptions.GrokOptions -> copy(enabled = enabled)
        is SearchServiceOptions.TinyfishOptions -> copy(enabled = enabled)
        is SearchServiceOptions.SerperOptions -> copy(enabled = enabled)
        is SearchServiceOptions.KimiOptions -> copy(enabled = enabled)
        is SearchServiceOptions.AnySearchOptions -> copy(enabled = enabled)
    } as T
}

/** 搜索多 key 统一读取：enabled 过滤后回退旧单 key 字段（与 ProviderSetting.effectiveApiKeys 一致） */
val SearchServiceOptions.effectiveApiKeys: String
    get() {
        val keys = apiKeys.filter { it.enabled }.map { it.key }.filter { it.isNotBlank() }.distinct()
        return if (keys.isNotEmpty()) keys.joinToString("\n") else apiKey
    }

/** 拆分 key 列表（空白/逗号分隔，与 KeyRoulette.splitKey / 桌面版 splitSearchApiKeys 同规则） */
fun splitSearchApiKeys(keys: String): List<String> =
    keys.split("[\\s,]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }.distinct()

/** The index is relative to this attempt’s enabled key list. Never attach key material to errors. */
class SearchKeyFailure(val keyIndex: Int, cause: Exception) : Exception(cause.message, cause)

internal inline fun <T> SearchServiceOptions.requestWithSelectedKey(request: (String) -> T): Result<T> {
    val keys = effectiveApiKeys
    val selected = try {
        SearchService.keyRoulette.next(keys, id.toString())
    } catch (e: Exception) {
        return Result.failure(e)
    }
    return try {
        Result.success(request(selected))
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        val candidates = splitSearchApiKeys(keys)
        Result.failure(if (candidates.size > 1) SearchKeyFailure(candidates.indexOf(selected), e) else e)
    }
}

/** Drop the failed key from the transient settings copy, retaining enabled key order. */
fun <T : SearchServiceOptions> T.withNextKey(failedIndex: Int = 0): T? {
    val keys = splitSearchApiKeys(effectiveApiKeys)
    if (keys.size <= 1) return null
    if (failedIndex !in keys.indices) return null
    val remaining = keys.filterIndexed { index, _ -> index != failedIndex }
    val entries = remaining.map { ApiKeyEntry(it) }
    val legacy = remaining.joinToString("\n")
    @Suppress("UNCHECKED_CAST")
    return when (this) {
        is SearchServiceOptions.BingLocalOptions -> null
        is SearchServiceOptions.SearXNGOptions -> null
        is SearchServiceOptions.CustomJsOptions -> null
        is SearchServiceOptions.ZhipuOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.DoubaoOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.TavilyOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.ExaOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.LinkUpOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.BraveOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.MetasoOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.OllamaOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.PerplexityOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.FirecrawlOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.JinaOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.BochaOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.DeepSeekOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.GrokOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.TinyfishOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.SerperOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.KimiOptions -> copy(apiKeys = entries, apiKey = legacy)
        is SearchServiceOptions.AnySearchOptions -> copy(apiKeys = entries, apiKey = legacy)
    } as T?
}
