package app.androidrik.search

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.search.SearchResult.SearchResultItem
import app.androidrik.search.SearchService.Companion.httpClient
import app.androidrik.search.SearchService.Companion.json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * DeepSeek 官方搜索提供方：走 DeepSeek 独立的 Search + Fetch API（与聊天 API **同一个 key**）。
 *
 * - Search: `POST https://api.deepseek.com/v1/tools/search`
 * - Fetch: `POST https://api.deepseek.com/v1/tools/fetch`
 *
 * ## 字段映射（**本实现的核心判据**）
 *
 * 文档把两条文案字段分得很清楚：`snippet`（100~200 字符，**给前端展现**）与
 * `summary`（600~800 字符，**给模型阅读**）。所以 [SearchResultItem.text] 取 `summary`
 * （缺则回退 `snippet`）——`text` 是模型唯一读到的正文，取 `snippet` 会把模型可见信息
 * 砍掉一大截；`highlights` 再放一份 `snippet`（前端/引用展示用）。
 *
 * ## need_content 为什么写死 false
 *
 * 本仓的 `search` 工具交给模型的字段只有 `text` / `highlights` / `publishedDate`
 * （见 [SearchResultItem]），没有承载「网页正文」的位置；而 `need_content=true` 会让 `content`
 * 返回整页正文，直接把响应体撑大（按次计费不变，但耗时/流量显著上升），搜索阶段又用不上。
 * 既然契约里没有消费 `content` 的地方，就不把这个开关暴露给模型——真实正文需求由
 * `scrape`（Fetch 接口，本文件已实现）承担。等契约新增正文位再放开。
 *
 * ## 重试（文档明确）
 *
 * 408 / 429 / 5xx 等待后重试；**402 不重试**（余额不足，等多久都没用，直接给用户可辨识的提示）；
 * 其它 4xx 不重试（请求非法、key 无效、Fetch 被安全策略拒绝等重试无用）。
 *
 * ## 限流注意（**不要**拿多 key 去规避）
 *
 * QPS 限制（Search 100 QPS，文本与图片搜索共用 / Fetch 独立配额）是**账号粒度**、与用哪个 key 无关，
 * 所以这里**不做**「撞 429 就换 key 重试」——换 key 不可能绕过账号级 QPS，只会白烧一次请求。
 * [requestWithSelectedKey] 在这里只承担既有语义（多 key 时选择本次请求使用的 key），不是限流对策。
 */
object DeepSeekSearchService : SearchService<SearchServiceOptions.DeepSeekOptions> {
    override val name: String = "DeepSeek"

    private const val SEARCH_URL = "https://api.deepseek.com/v1/tools/search"
    private const val FETCH_URL = "https://api.deepseek.com/v1/tools/fetch"

    /** 文档：`count` 1~50（本仓 [SearchCommonOptions.resultSize] 可能超出，必须夹紧） */
    private const val MIN_COUNT = 1
    private const val MAX_COUNT = 50

    /** 文档：`query` / `ori_question` 上限 10000 Unicode 字符 */
    private const val MAX_QUERY_CHARS = 10_000

    /** 文档：Fetch 的 `url` 与 `image.url` 均 ≤ 8192 字符 */
    private const val MAX_URL_LENGTH = 8192

    /** 文档：`image.base64` 解码后不超过 32 MiB */
    private const val MAX_IMAGE_DECODED_BYTES = 32L * 1024L * 1024L

    /** 文档：请求体总大小不超过 48 MiB */
    private const val MAX_REQUEST_BODY_BYTES = 48 * 1024 * 1024

    /** 重试退避（下标 = 第几次重试）。长度即最多额外重试次数：1 次 = 直接失败 */
    private val RETRY_DELAY_MILLIS = longArrayOf(500L, 1500L)

    /** 错误体里拿不到结构化 message 时的原文截断长度（防把整页 HTML 塞进提示） */
    private const val MAX_ERROR_BODY_CHARS = 500

    private val JSON_MEDIA_TYPE = "application/json".toMediaType()

    @Composable
    override fun Description() {
        val urlHandler = LocalUriHandler.current
        TextButton(
            onClick = {
                urlHandler.openUri("https://platform.deepseek.com/api_keys")
            }
        ) {
            Text(stringResource(R.string.click_to_get_api_key))
        }
    }

    override fun parameters(options: SearchServiceOptions.DeepSeekOptions): InputSchema? =
        InputSchema.Obj(
            properties = buildJsonObject {
                put("query", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "$SEARCH_QUERY_DESCRIPTION; supports `site:`, `-site:`, `-word`, " +
                            "`-\"phrase\"`, `\"exact phrase\"`, `lang:`, `after:`, `before:` " +
                            "and is passed through to the server as-is"
                    )
                })
            },
            required = listOf("query")
        )

    override fun scrapingParameters(options: SearchServiceOptions.DeepSeekOptions): InputSchema? =
        InputSchema.Obj(
            properties = buildJsonObject {
                put("url", buildJsonObject {
                    put("type", "string")
                    put("description", "url to scrape")
                })
            },
            required = listOf("url")
        )

    override fun supportsImageSearch(options: SearchServiceOptions.DeepSeekOptions): Boolean = true

    override suspend fun search(
        params: JsonObject,
        commonOptions: SearchCommonOptions,
        serviceOptions: SearchServiceOptions.DeepSeekOptions
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        serviceOptions.requestWithSelectedKey { apiKey ->
            val query = params["query"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: error("query is required")

            val body = buildJsonObject {
                // 搜索语法（site: / -词 / "短语" / lang: / after: …）原样透传，服务端自己解析
                put("query", query)
                put("count", commonOptions.resultSize.coerceIn(MIN_COUNT, MAX_COUNT))
                // 见类注释：契约里没有承载 content 的位置，所以固定不取正文
                put("need_content", false)
            }

            val bodyRaw = executeWithRetry(
                url = SEARCH_URL,
                body = body.toString(),
                apiKey = apiKey,
                operation = "search",
            )

            val response = runCatching {
                json.decodeFromString<DeepSeekSearchResponse>(bodyRaw)
            }.getOrElse {
                error("Failed to decode DeepSeek search response: ${bodyRaw.take(MAX_ERROR_BODY_CHARS)}")
            }

            // 无匹配时 results 为空数组：这是成功，不是错误
            SearchResult(
                // 该 API 不返回合成答案，只有结果列表
                answer = null,
                items = response.results.map { it.toSearchResultItem() },
            )
        }
    }

    override suspend fun searchImages(
        request: ImageSearchRequest,
        commonOptions: SearchCommonOptions,
        serviceOptions: SearchServiceOptions.DeepSeekOptions
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        serviceOptions.requestWithSelectedKey { apiKey ->
            val bodyJson = buildImageSearchRequestBody(request, commonOptions.resultSize)
            val bodyText = bodyJson.toString()
            if (bodyText.toByteArray(Charsets.UTF_8).size > MAX_REQUEST_BODY_BYTES) {
                error("DeepSeek image search request body exceeds 48 MiB limit")
            }

            val bodyRaw = executeWithRetry(
                url = SEARCH_URL,
                body = bodyText,
                apiKey = apiKey,
                operation = "image search",
            )

            val response = runCatching {
                json.decodeFromString<DeepSeekSearchResponse>(bodyRaw)
            }.getOrElse {
                error("Failed to decode DeepSeek image search response: ${bodyRaw.take(MAX_ERROR_BODY_CHARS)}")
            }

            val items = response.results.map { it.toSearchResultItem() }
            val images = response.results
                .mapNotNull { it.image?.preferredImageUrl() }
                .distinct()

            SearchResult(
                answer = null,
                items = items,
                images = images,
            )
        }
    }

    internal fun buildImageSearchRequestBody(
        request: ImageSearchRequest,
        resultSize: Int,
    ): JsonObject {
        val cleanQuery = request.query
        if (cleanQuery != null) {
            if (cleanQuery.isBlank()) {
                error("query must not be blank when provided")
            }
            if (cleanQuery.codePointCount(0, cleanQuery.length) > MAX_QUERY_CHARS) {
                error("query exceeds $MAX_QUERY_CHARS Unicode characters")
            }
        }
        val cleanOriginalQuestion = request.originalQuestion?.takeIf { it.isNotBlank() }
        if (cleanOriginalQuestion != null &&
            cleanOriginalQuestion.codePointCount(0, cleanOriginalQuestion.length) > MAX_QUERY_CHARS
        ) {
            error("ori_question exceeds $MAX_QUERY_CHARS Unicode characters")
        }

        when (request.type) {
            ImageSearchType.TEXT_TO_IMAGE -> {
                if (cleanQuery == null) error("query is required for text_to_image")
                if (request.image != null) error("image is not accepted for text_to_image")
                if (request.region != null) error("region is not accepted for text_to_image")
            }

            ImageSearchType.IMAGE_TO_IMAGE -> {
                val inputImage = request.image ?: error("image is required for image_to_image")
                when (inputImage) {
                    is ImageSearchInput.Url -> validateHttpUrl(inputImage.url, fieldName = "image.url")
                    is ImageSearchInput.Base64 -> validateBase64Payload(inputImage.data)
                }
                request.region?.let(::validateRegion)
            }
        }

        return buildJsonObject {
            put(
                "type",
                when (request.type) {
                    ImageSearchType.TEXT_TO_IMAGE -> "text_to_image"
                    ImageSearchType.IMAGE_TO_IMAGE -> "image_to_image"
                },
            )
            cleanQuery?.let { put("query", it) }
            if (request.type == ImageSearchType.IMAGE_TO_IMAGE) {
                val inputImage = requireNotNull(request.image)
                put("image", buildJsonObject {
                    when (inputImage) {
                        is ImageSearchInput.Url -> put("url", inputImage.url)
                        is ImageSearchInput.Base64 -> put("base64", inputImage.data.trim())
                    }
                    request.region?.let { region ->
                        put("region", buildJsonObject {
                            put("x_min", region.xMin)
                            put("y_min", region.yMin)
                            put("x_max", region.xMax)
                            put("y_max", region.yMax)
                        })
                    }
                })
            }
            put("count", resultSize.coerceIn(MIN_COUNT, MAX_COUNT))
            cleanOriginalQuestion?.let { put("ori_question", it) }
            put("need_content", false)
        }
    }

    override suspend fun scrape(
        params: JsonObject,
        commonOptions: SearchCommonOptions,
        serviceOptions: SearchServiceOptions.DeepSeekOptions
    ): Result<ScrapedResult> = withContext(Dispatchers.IO) {
        serviceOptions.requestWithSelectedKey { apiKey ->
            val url = params["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: error("url is required")
            validateFetchUrl(url)

            val body = buildJsonObject {
                put("url", url)
            }

            val bodyRaw = executeWithRetry(
                url = FETCH_URL,
                body = body.toString(),
                apiKey = apiKey,
                operation = "fetch",
            )

            val response = runCatching {
                json.decodeFromString<DeepSeekFetchResponse>(bodyRaw)
            }.getOrElse {
                error("Failed to decode DeepSeek fetch response: ${bodyRaw.take(MAX_ERROR_BODY_CHARS)}")
            }

            ScrapedResult(
                urls = listOf(
                    ScrapedResultUrl(
                        url = url,
                        // Fetch 的 content 就是 Markdown 正文
                        content = response.content,
                        metadata = ScrapedResultMetadata(title = response.title.ifBlank { null }),
                    )
                )
            )
        }
    }

    /**
     * 文档约束的本地前置校验：必须是含 host 的 http/https URL、不能带用户名密码、≤8192 字符。
     * 提前失败比等服务端 400 更便宜（也不白占 QPS 额度）。
     */
    private fun validateFetchUrl(url: String) = validateHttpUrl(url, fieldName = "url")

    private fun validateHttpUrl(url: String, fieldName: String) {
        if (url.length > MAX_URL_LENGTH) {
            error("$fieldName is too long (max $MAX_URL_LENGTH characters)")
        }
        val parsed = url.toHttpUrlOrNull()
            ?: error("$fieldName must be an absolute http/https url: $url")
        if (parsed.host.isBlank()) {
            error("$fieldName must contain a host: $url")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            error("$fieldName must not contain credentials: $url")
        }
    }

    private fun validateBase64Payload(rawData: String) {
        val trimmed = rawData.trim()
        if (trimmed.isEmpty()) {
            error("image.base64 must not be blank")
        }
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            error("image.base64 must not include a data: prefix")
        }
        if (trimmed.length % 4 != 0 || !trimmed.all(::isStandardBase64Char)) {
            error("image.base64 must be standard base64 without whitespace")
        }
        val firstPad = trimmed.indexOf('=')
        if (firstPad in 0 until trimmed.length - 2 ||
            (firstPad >= 0 && trimmed.substring(firstPad).any { it != '=' })
        ) {
            error("image.base64 has invalid padding")
        }
        val padding = if (firstPad >= 0) trimmed.length - firstPad else 0
        val decodedBytes = (trimmed.length.toLong() / 4L) * 3L - padding
        if (decodedBytes <= 0L) {
            error("image.base64 is empty")
        }
        if (decodedBytes > MAX_IMAGE_DECODED_BYTES) {
            error("image.base64 decoded size exceeds 32 MiB limit")
        }
    }

    private fun isStandardBase64Char(ch: Char): Boolean =
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '+' || ch == '/' || ch == '='

    private fun validateRegion(region: ImageSearchRegion) {
        val coords = listOf(
            "x_min" to region.xMin,
            "y_min" to region.yMin,
            "x_max" to region.xMax,
            "y_max" to region.yMax,
        )
        coords.forEach { (name, value) ->
            if (!value.isFinite() || value < 0.0 || value > 1.0) {
                error("image.region.$name must be within [0, 1], got $value")
            }
        }
        if (region.xMax <= region.xMin) {
            error("image.region.x_max must be greater than x_min")
        }
        if (region.yMax <= region.yMin) {
            error("image.region.y_max must be greater than y_min")
        }
    }

    /**
     * 发请求 + 按文档的重试规则重试（408/429/5xx）；成功返回响应体原文，失败抛带状态码与
     * 服务端 message 的异常。
     */
    private suspend fun executeWithRetry(
        url: String,
        body: String,
        apiKey: String,
        operation: String,
    ): String {
        var attempt = 0
        while (true) {
            val request = Request.Builder()
                .url(url)
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .build()

            val (code, bodyRaw) = httpClient.newCall(request).execute().use { response ->
                response.code to response.body.string()
            }

            if (code in 200..299) return bodyRaw

            if (isRetryable(code) && attempt < RETRY_DELAY_MILLIS.size) {
                delay(RETRY_DELAY_MILLIS[attempt])
                attempt++
                continue
            }

            error(failureMessage(code, bodyRaw, operation))
        }
    }

    /** 文档：408、429、5xx 等待后重试；其余（含 402 / 401 / 403 / 404 / 413）不重试 */
    private fun isRetryable(code: Int): Boolean =
        code == 408 || code == 429 || code in 500..599

    /**
     * 可辨识的错误信息：OpenAI 兼容错误体（`error.message`/`type`/`code`）优先，
     * 解析不出结构化错误时退回响应原文。402 单独点明「余额不足且不重试」。
     */
    private fun failureMessage(code: Int, bodyRaw: String, operation: String): String {
        val detail = runCatching {
            json.decodeFromString<DeepSeekErrorEnvelope>(bodyRaw).error
        }.getOrNull()?.let { error ->
            listOfNotNull(error.message, error.type, error.code)
                .filter { it.isNotBlank() }
                .joinToString(" | ")
        }?.takeIf { it.isNotBlank() }
            ?: bodyRaw.take(MAX_ERROR_BODY_CHARS).ifBlank { "<empty body>" }

        val hint = when {
            code == 400 && detail.contains("Content Exists Risk", ignoreCase = true) ->
                "DeepSeek 内容安全审核未通过（查询词或图片包含敏感内容）"
            code == 400 -> "DeepSeek $operation 请求参数无效（请检查查询词、图片格式或区域参数）"
            code == 401 -> "DeepSeek API key 无效（请检查 key）"
            code == 402 -> "DeepSeek 余额不足，请前往 DeepSeek 开放平台充值（该错误不重试）"
            code == 403 -> "DeepSeek 拒绝该请求（Fetch 可能被安全策略拦截）"
            code == 404 -> "DeepSeek 未取到可用内容"
            code == 408 -> "DeepSeek 读超时"
            code == 413 -> "DeepSeek 请求体过大"
            code == 429 -> "DeepSeek 请求超出账号级 100 QPS 限制（文本与图片搜索共用，换 key 无效）"
            code == 503 -> "DeepSeek 服务或图片预处理繁忙，请稍后重试"
            else -> "DeepSeek $operation 请求失败"
        }
        return "$hint（HTTP $code）：$detail"
    }

    /**
     * 单条结果映射。`text` = `summary`（给模型阅读，缺则回退 `snippet`）；
     * `highlights` = `snippet`（前端展现用）；`publishedDate` = `date` 原样（RFC 3339）。
     */
    private fun DeepSeekSearchResultDto.toSearchResultItem(): SearchResultItem =
        SearchResultItem(
            title = title,
            url = url,
            text = summary.ifBlank { snippet },
            publishedDate = date?.takeIf { it.isNotBlank() },
            highlights = if (snippet.isBlank()) emptyList() else listOf(snippet),
            image = image?.toSearchResultImage(),
        )

    private fun DeepSeekSearchImageDto.toSearchResultImage(): SearchResultImage? {
        val cleanUrl = url?.takeIf { it.isNotBlank() }
        val cleanThumb = thumbnailUrl?.takeIf { it.isNotBlank() }
        val cleanOrigin = originurl?.takeIf { it.isNotBlank() }
        if (cleanUrl == null && cleanThumb == null && cleanOrigin == null && imageAlt.isBlank()) {
            return null
        }
        return SearchResultImage(
            url = cleanUrl,
            thumbnailUrl = cleanThumb,
            originUrl = cleanOrigin,
            alt = imageAlt,
        )
    }

    private fun DeepSeekSearchImageDto.preferredImageUrl(): String? =
        url?.takeIf { it.isNotBlank() }
            ?: thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: originurl?.takeIf { it.isNotBlank() }

    @Serializable
    data class DeepSeekSearchResponse(
        val type: String? = null,
        val results: List<DeepSeekSearchResultDto> = emptyList(),
    )

    /**
     * Search 结果项。字段按文档；未知字段由 `ignoreUnknownKeys` 忽略，
     * `site_name` / `site_icon` / `date` 允许为 null。
     */
    @Serializable
    data class DeepSeekSearchResultDto(
        val title: String,
        val url: String,
        val snippet: String = "",
        val summary: String = "",
        /** 文本搜索为字符串，图片搜索为分段数组（`need_content=false` 时为 `""` 或 `[]`） */
        val content: JsonElement? = null,
        val image: DeepSeekSearchImageDto? = null,
        @SerialName("site_name")
        val siteName: String? = null,
        @SerialName("site_icon")
        val siteIcon: String? = null,
        /** RFC 3339（文档为 +08:00） */
        val date: String? = null,
        /** -1 未知，≥3 极权威（本仓契约无此位，保留仅用于文档对齐） */
        val authority: Int = -1,
        /** 0~3，≥1.5 为优质（同上，不进入 [SearchResultItem]） */
        @SerialName("rerank_score")
        val rerankScore: Double = 0.0,
    )

    @Serializable
    data class DeepSeekSearchImageDto(
        val originurl: String? = null,
        @SerialName("image_alt")
        val imageAlt: String = "",
        val url: String? = null,
        @SerialName("thumbnail_url")
        val thumbnailUrl: String? = null,
    )

    @Serializable
    data class DeepSeekFetchResponse(
        val title: String = "",
        /** Markdown 正文 */
        val content: String = "",
    )

    @Serializable
    data class DeepSeekErrorEnvelope(
        val error: DeepSeekErrorBody? = null,
    )

    @Serializable
    data class DeepSeekErrorBody(
        val message: String? = null,
        val type: String? = null,
        val code: String? = null,
    )
}
