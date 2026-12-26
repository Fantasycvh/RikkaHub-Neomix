package app.androidrik.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.search.ImageSearchExecutionRequest
import app.androidrik.rikkahub.data.search.ImageSearchQueryImage
import app.androidrik.rikkahub.data.search.SearchImageExecutor
import app.androidrik.rikkahub.data.search.withSearchKeyFailover
import app.androidrik.rikkahub.utils.JsonInstantPretty
import app.androidrik.rikkahub.utils.toLocalString
import app.androidrik.search.ImageSearchInput
import app.androidrik.search.ImageSearchRegion
import app.androidrik.search.ImageSearchRequest
import app.androidrik.search.ImageSearchType
import app.androidrik.search.SearchCommonOptions
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchService
import app.androidrik.search.SearchServiceOptions
import app.androidrik.search.isServiceUsable
import java.time.LocalDate
import kotlin.time.Clock
import kotlin.uuid.Uuid

fun createSearchTools(
    settings: Settings,
    concise: Boolean = false,
    imageReferences: Map<String, String> = emptyMap(),
    searchImageExecutor: SearchImageExecutor? = null,
): Set<Tool> {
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
                    val currentOptions = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT })
                    val currentService = SearchService.getService(currentOptions)
                    currentService.parameters(currentOptions)
                },
                concurrentSafe = true,
                execute = {
                    val currentOptions = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT })
                    val currentService = SearchService.getService(currentOptions)
                    val result = withSearchKeyFailover(currentOptions) { current ->
                        currentService.search(
                            params = it.jsonObject,
                            commonOptions = settings.searchCommonOptions,
                            serviceOptions = current,
                        )
                    }
                    val searchResult = result.getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                    val results = serializeSearchResultJson(searchResult)
                    listOf(UIMessagePart.Text(results.toString()))
                }
            )
        )

        if (service.supportsImageSearch(options)) {
            add(
                Tool(
                    name = "search_image",
                    description = if (concise) {
                        "Search images by text (`text_to_image`) or by an image (`image_to_image`)."
                    } else {
                        searchImageDescription()
                    },
                    parameters = {
                        buildSearchImageParametersSchema(imageReferences.keys)
                    },
                    concurrentSafe = true,
                    execute = { input ->
                        val currentOptions = settings.searchServices.getOrElse(
                            index = settings.searchServiceSelected,
                            defaultValue = { SearchServiceOptions.DEFAULT })
                        val currentService = SearchService.getService(currentOptions)
                        executeSearchImageToolCall(
                            args = input.jsonObject,
                            options = currentOptions,
                            commonOptions = settings.searchCommonOptions,
                            imageReferences = imageReferences,
                            runImageSearch = { opts, common, execReq ->
                                if (searchImageExecutor != null) {
                                    searchImageExecutor.execute(opts, common, execReq)
                                } else {
                                    val directInput = when (val img = execReq.image) {
                                        null -> null
                                        is ImageSearchQueryImage.Url -> ImageSearchInput.Url(img.url)
                                        is ImageSearchQueryImage.LocalSource -> error(
                                            "Local image encoding requires SearchImageExecutor"
                                        )
                                    }
                                    withSearchKeyFailover(opts) { current ->
                                        currentService.searchImages(
                                            request = ImageSearchRequest(
                                                type = execReq.type,
                                                query = execReq.query,
                                                image = directInput,
                                                region = execReq.region,
                                                originalQuestion = execReq.originalQuestion,
                                            ),
                                            commonOptions = common,
                                            serviceOptions = current,
                                        )
                                    }
                                }
                            },
                        )
                    }
                )
            )
        }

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
                        val currentOptions = settings.searchServices.getOrElse(
                            index = settings.searchServiceSelected,
                            defaultValue = { SearchServiceOptions.DEFAULT })
                        val currentService = SearchService.getService(currentOptions)
                        currentService.scrapingParameters(currentOptions)
                    },
                    concurrentSafe = true,
                    execute = {
                        val currentOptions = settings.searchServices.getOrElse(
                            index = settings.searchServiceSelected,
                            defaultValue = { SearchServiceOptions.DEFAULT })
                        val currentService = SearchService.getService(currentOptions)
                        val result = withSearchKeyFailover(currentOptions) { current ->
                            currentService.scrape(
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

internal fun buildSearchImageParametersSchema(availableImageIds: Set<String>): InputSchema =
    InputSchema.Obj(
        properties = buildJsonObject {
            put("mode", buildJsonObject {
                put("type", "string")
                put(
                    "description",
                    "Image search mode: `text_to_image` (search images by text query) or " +
                        "`image_to_image` (reverse-search by image_id or image_url, optionally with auxiliary query and region).",
                )
                put("enum", buildJsonArray {
                    add("text_to_image")
                    add("image_to_image")
                })
            })
            put("query", buildJsonObject {
                put("type", "string")
                put(
                    "description",
                    "Required for `text_to_image`; optional auxiliary text description for `image_to_image`. " +
                        "Use concise keywords in the most appropriate language and keep proper nouns verbatim.",
                )
            })
            put("image_id", buildJsonObject {
                put("type", "string")
                val availableHint = if (availableImageIds.isEmpty()) {
                    "No local conversation images are currently in this branch."
                } else {
                    "Available IDs in chronological order (last is newest): ${availableImageIds.joinToString(", ")}."
                }
                put(
                    "description",
                    "For `image_to_image` only (mutually exclusive with `image_url`): opaque image ID from the conversation or " +
                        "`\"latest\"` for the newest image. Never pass raw file paths. $availableHint",
                )
            })
            put("image_url", buildJsonObject {
                put("type", "string")
                put(
                    "description",
                    "For `image_to_image` only (mutually exclusive with `image_id`): public http/https URL of the query image.",
                )
            })
            put("region", buildJsonObject {
                put("type", "object")
                put(
                    "description",
                    "Optional normalized crop rectangle [0, 1] for `image_to_image` to search only a specific part of the image.",
                )
                put("properties", buildJsonObject {
                    put("x_min", buildJsonObject {
                        put("type", "number")
                        put("description", "Left edge [0, 1], default 0")
                    })
                    put("y_min", buildJsonObject {
                        put("type", "number")
                        put("description", "Top edge [0, 1], default 0")
                    })
                    put("x_max", buildJsonObject {
                        put("type", "number")
                        put("description", "Right edge [0, 1], default 1 (must be > x_min)")
                    })
                    put("y_max", buildJsonObject {
                        put("type", "number")
                        put("description", "Bottom edge [0, 1], default 1 (must be > y_min)")
                    })
                })
            })
        },
        required = listOf("mode"),
    )

internal suspend fun executeSearchImageToolCall(
    args: JsonObject,
    options: SearchServiceOptions,
    commonOptions: SearchCommonOptions,
    imageReferences: Map<String, String>,
    runImageSearch: suspend (SearchServiceOptions, SearchCommonOptions, ImageSearchExecutionRequest) -> Result<SearchResult>,
): List<UIMessagePart> {
    val modeRaw = args["mode"]?.jsonPrimitive?.contentOrNull?.trim()
        ?: error("mode is required")
    val type = when (modeRaw) {
        "text_to_image" -> ImageSearchType.TEXT_TO_IMAGE
        "image_to_image" -> ImageSearchType.IMAGE_TO_IMAGE
        else -> error("mode must be one of `text_to_image`, `image_to_image`")
    }
    val query = args["query"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
    val imageId = args["image_id"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
    val imageUrl = args["image_url"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
    val region = parseSearchImageRegion(args["region"])

    val queryImage: ImageSearchQueryImage? = when (type) {
        ImageSearchType.TEXT_TO_IMAGE -> {
            if (query == null) error("query is required when mode is `text_to_image`")
            if (imageId != null || imageUrl != null) {
                error("image_id and image_url are not accepted when mode is `text_to_image`")
            }
            if (region != null) {
                error("region is not accepted when mode is `text_to_image`")
            }
            null
        }

        ImageSearchType.IMAGE_TO_IMAGE -> {
            if (imageId != null && imageUrl != null) {
                error("Provide only one of `image_id` or `image_url`, not both")
            }
            when {
                imageId != null -> {
                    val resolvedPath = if (imageId == "latest") {
                        imageReferences.values.lastOrNull()
                            ?: error("No image is available in this conversation branch")
                    } else {
                        imageReferences[imageId]
                            ?: error("Unknown image_id `$imageId`. Use one of the listed conversation image IDs or \"latest\".")
                    }
                    ImageSearchQueryImage.LocalSource(resolvedPath)
                }

                imageUrl != null -> ImageSearchQueryImage.Url(imageUrl)

                else -> error("Provide either `image_id` or `image_url` when mode is `image_to_image`")
            }
        }
    }

    val result = runImageSearch(
        options,
        commonOptions,
        ImageSearchExecutionRequest(
            type = type,
            query = query,
            image = queryImage,
            region = region,
        ),
    )
    val searchResult = result.getOrThrow().copy(retrievedAt = Clock.System.now().toString())
    val payload = serializeSearchResultJson(searchResult, extraMode = modeRaw)
    return listOf(UIMessagePart.Text(payload.toString()))
}

private fun parseSearchImageRegion(element: kotlinx.serialization.json.JsonElement?): ImageSearchRegion? {
    if (element == null || element is JsonNull) return null
    val obj = element as? JsonObject ?: error("region must be an object with x_min, y_min, x_max, y_max")
    fun coord(name: String, default: Double): Double {
        val raw = obj[name] ?: return default
        if (raw is JsonNull) return default
        return raw.jsonPrimitive.doubleOrNull ?: error("region.$name must be a number")
    }
    return ImageSearchRegion(
        xMin = coord("x_min", 0.0),
        yMin = coord("y_min", 0.0),
        xMax = coord("x_max", 1.0),
        yMax = coord("y_max", 1.0),
    )
}

private fun serializeSearchResultJson(
    searchResult: SearchResult,
    extraMode: String? = null,
): JsonObject = JsonInstantPretty.encodeToJsonElement(searchResult).jsonObject.let { json ->
    val map = json.toMutableMap()
    extraMode?.let { map["mode"] = JsonPrimitive(it) }
    map["items"] = JsonArray(map["items"]!!.jsonArray.mapIndexed { index, item ->
        JsonObject(item.jsonObject.toMutableMap().apply {
            put("id", JsonPrimitive(Uuid.random().toString().take(6)))
            put("index", JsonPrimitive(index + 1))
        })
    })
    JsonObject(map)
}

private fun searchImageDescription(): String = buildString {
    appendLine("Search the web for images by text description (`text_to_image`) or by a reference image (`image_to_image`).")
    appendLine("Use this when the user wants to find pictures, posters, diagrams, visual references, or identify/find sources of an image.")
    appendLine("For `image_to_image`, pass either a conversation `image_id` (or \"latest\") or a public `image_url`,")
    appendLine("optionally with an auxiliary `query` and a normalized [0, 1] `region` to focus on a sub-area of the image.")
    appendLine()
    appendLine("Response format:")
    appendLine("- items[].id (short id), index, title, url (source page), publishedDate (if supplied), highlights, text")
    appendLine("- items[].image (if supplied): url (7-day link), thumbnailUrl, originUrl, alt")
    appendLine("- images[]: image urls related to the query")
    appendLine()
    appendLine("Display & citations:")
    appendLine("- Embed relevant images in your reply using Markdown `![](url)` using exact URLs from `items[].image.url` or `images[]`.")
    appendLine("- Cite used source pages with `[citation,domain](id)`. Never fabricate or alter URLs.")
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
