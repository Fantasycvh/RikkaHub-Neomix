package app.androidrik.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.utils.JsonInstantPretty
import app.androidrik.rikkahub.utils.toLocalString
import app.androidrik.search.SearchService
import app.androidrik.search.SearchServiceOptions
import app.androidrik.search.effectiveApiKeys
import app.androidrik.search.isServiceUsable
import app.androidrik.search.splitSearchApiKeys
import app.androidrik.search.SearchKeyFailure
import app.androidrik.search.withNextKey
import app.androidrik.rikkahub.data.ai.isKeySwitchingError
import java.time.LocalDate
import kotlin.time.Clock
import kotlin.uuid.Uuid

fun createSearchTools(settings: Settings, concise: Boolean = false): Set<Tool> {
    // 停用降级：当前选中的搜索服务被停用 ⇒ 不注册搜索工具（等价于该会话关闭联网搜索），
    // 而不是让模型调用时才失败。用户重新启用或换选服务后，下一次生成自动恢复。
    if (!settings.searchServices.isServiceUsable(settings.searchServiceSelected)) {
        return emptySet()
    }
    return buildSet {
        val options = settings.searchServices.getOrElse(
            index = settings.searchServiceSelected,
            defaultValue = { SearchServiceOptions.DEFAULT })
        val service = SearchService.getService(options)
        // 描述是模型判断工具能力的唯一依据：日期/域名过滤只有部分服务在 schema 里实现
        // （如 Exa 的 startPublishedDate/includeDomains），scrape_web 也只在支持抓取的服务上注册，
        // 两段提示按真实能力拼装，避免向模型声明签名里不存在的能力
        val schemaProps = (service.parameters(options) as? InputSchema.Obj)?.properties?.keys.orEmpty()
        val supportsFilters = schemaProps.any { key ->
            key.contains("PublishedDate", ignoreCase = true) || key.contains("Domains", ignoreCase = true)
        }
        val supportsScrape = service.scrapingParameters(options) != null
        add(
            Tool(
                name = "search_web",
                description = if (concise) "Search the web for information." else searchWebDescription(
                    today = LocalDate.now().toLocalString(true),
                    supportsFilters = supportsFilters,
                    supportsScrape = supportsScrape,
                ),
                parameters = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT })
                    val service = SearchService.getService(options)
                    service.parameters(options)
                },
                concurrentSafe = true,
                execute = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT })
                    val service = SearchService.getService(options)
                    val result = withSearchKeyFailover(options) { current ->
                        service.search(
                            params = it.jsonObject,
                            commonOptions = settings.searchCommonOptions,
                            serviceOptions = current,
                        )
                    }
                    val searchResult = result.getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                    val results =
                        JsonInstantPretty.encodeToJsonElement(searchResult).jsonObject.let { json ->
                            val map = json.toMutableMap()
                            map["items"] =
                                JsonArray(map["items"]!!.jsonArray.mapIndexed { index, item ->
                                    JsonObject(item.jsonObject.toMutableMap().apply {
                                        put("id", JsonPrimitive(Uuid.random().toString().take(6)))
                                        put("index", JsonPrimitive(index + 1))
                                    })
                                })
                            JsonObject(map)
                        }
                    listOf(UIMessagePart.Text(results.toString()))
                }
            )
        )

        if (supportsScrape) {
            add(
                Tool(
                    name = "scrape_web",
                    description = if (concise) "Read the contents of a web page by URL." else """
                        Scrape a URL for detailed page content.
                        Use this when the user requests content from a specific page or when search snippets are insufficient.
                        Avoid using it for common questions unless the user asks.
                        """.trimIndent(),
                    parameters = {
                        val options = settings.searchServices.getOrElse(
                            index = settings.searchServiceSelected,
                            defaultValue = { SearchServiceOptions.DEFAULT })
                        val service = SearchService.getService(options)
                        service.scrapingParameters(options)
                    },
                    concurrentSafe = true,
                    execute = {
                        val options = settings.searchServices.getOrElse(
                            index = settings.searchServiceSelected,
                            defaultValue = { SearchServiceOptions.DEFAULT })
                        val service = SearchService.getService(options)
                        val result = withSearchKeyFailover(options) { current ->
                            service.scrape(
                                params = it.jsonObject,
                                commonOptions = settings.searchCommonOptions,
                                serviceOptions = current,
                            )
                        }
                        val scraped = result.getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                        val payload = JsonInstantPretty.encodeToJsonElement(scraped).jsonObject
                        listOf(UIMessagePart.Text(payload.toString()))
                    }
                ))
        }
    }
}

/**
 * search_web 描述：`supportsFilters`/`supportsScrape` 来自当前搜索服务的真实能力
 * （schema 里的日期/域名参数、scrapingParameters 是否为空），见 [createSearchTools]。
 */
private fun searchWebDescription(
    today: String,
    supportsFilters: Boolean,
    supportsScrape: Boolean,
): String = buildString {
    appendLine("Search the web for up-to-date or specific information.")
    appendLine("Use this when the user asks for the latest news, current facts, or needs verification.")
    appendLine("Do not treat result order as proof of freshness. Prefer primary sources and inspect")
    appendLine("each result's title, URL, publication date, and content before making a current claim.")
    if (supportsFilters) {
        appendLine("Use the optional publication-date and domain filters only when they match the question.")
    }
    if (supportsScrape) {
        appendLine("If a date or primary source is missing, or sources conflict, run another focused search")
        appendLine("or use scrape_web to verify the most relevant source before answering.")
    } else {
        appendLine("If a date or primary source is missing, or sources conflict, run another focused search before answering.")
    }
    appendLine("Generate focused keywords and run multiple searches if needed.")
    appendLine("Today is $today.")
    appendLine()
    appendLine("Response format:")
    appendLine("- retrievedAt is the local retrieval time, never a publication date")
    appendLine("- items[].id (short id), index, title, url, publishedDate (if supplied), highlights (if supplied), text")
    appendLine("- images[]: image urls related to the query (may be empty)")
    appendLine()
    appendLine("Citations:")
    appendLine("- After using results, add `[citation,domain](id)` after the sentence.")
    appendLine("- Multiple citations are allowed.")
    appendLine("- If no results are cited, omit citations.")
    appendLine()
    appendLine("Images:")
    appendLine("- When images help the user understand the answer, embed relevant ones using Markdown: `![](url)`.")
    appendLine("- Embed 2 to 4 images, and only use urls from `images[]` (never fabricate or alter urls).")
    appendLine("- Usually place the images at the very beginning of your reply; skip them entirely if none are relevant.")
    appendLine()
    appendLine("Example:")
    appendLine("The capital of France is Paris. [citation,example.com](abc123)")
    append("The population is about 2.1 million. [citation,example.com](abc123) [citation,example2.com](def456)")
}

/**
 * 搜索 key 失败转移：请求遇"换 key 可解决"错误（401/403/429/余额耗尽/限流，复用生成侧
 * isKeySwitchingError 分类）且还有下一个 key 时，轮转副本重试（按请求实际使用的索引剔除失败 key）。
 * 每 key 至多试一次：剩 1 个 key 时不再切换，错误原样上抛（Result.failure）。
 * 单 key 用户零开销（effectiveApiKeys 拆分 ≤1 → 直接返回原结果）。
 */
private suspend fun <T : SearchServiceOptions, R> withSearchKeyFailover(
    options: T,
    block: suspend (T) -> Result<R>,
): Result<R> {
    var current = options
    while (true) {
        val result = block(current)
        val error = result.exceptionOrNull()
        if (error != null && isSearchKeySwitchable(current, error)) {
            val rotated = current.withNextKey((error as? SearchKeyFailure)?.keyIndex ?: 0) ?: return result
            android.util.Log.w("SearchTools", "search key error, switching key (${splitSearchApiKeys(rotated.effectiveApiKeys).size} left): ${error.message}")
            current = rotated
            continue
        }
        return result
    }
}

private fun <T : SearchServiceOptions> isSearchKeySwitchable(options: T, error: Throwable): Boolean {
    if (!isKeySwitchingError(error)) return false
    return splitSearchApiKeys(options.effectiveApiKeys).size > 1
}
