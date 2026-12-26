package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ToolOutputCompressor
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.search.ImageSearchQueryImage
import app.androidrik.rikkahub.data.search.isSearchKeySwitchable
import app.androidrik.search.ImageSearchRegion
import app.androidrik.search.ImageSearchType
import app.androidrik.search.SearchCommonOptions
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchResultImage
import app.androidrik.search.SearchServiceOptions
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchImageToolsTest {

    @Test
    fun `search_image is registered only when selected service supports image search`() {
        val deepSeekSettings = Settings.dummy().copy(
            searchServices = listOf(
                SearchServiceOptions.DeepSeekOptions(enabled = true, apiKey = "sk-ds"),
                SearchServiceOptions.BingLocalOptions(enabled = true),
                SearchServiceOptions.TavilyOptions(enabled = true, apiKey = "tvly-1"),
            ),
            searchServiceSelected = 0,
        )
        val deepSeekTools = createSearchTools(
            settings = deepSeekSettings,
            imageReferences = mapOf("msg1:0" to "/data/user/0/pkg/files/upload/a.png"),
        )
        val imageTool = deepSeekTools.firstOrNull { it.name == "search_image" }
        assertNotNull("DeepSeek 启用时必须注册 search_image 工具", imageTool)
        val schema = imageTool!!.parameters() as InputSchema.Obj
        val imageIdDesc = schema.properties["image_id"]?.jsonObject?.get("description")?.jsonPrimitive?.content.orEmpty()
        assertTrue("schema 描述应列出当前分支可用 image_id", imageIdDesc.contains("msg1:0"))

        val bingTools = createSearchTools(deepSeekSettings.copy(searchServiceSelected = 1))
        assertFalse(bingTools.any { it.name == "search_image" })

        val tavilyTools = createSearchTools(deepSeekSettings.copy(searchServiceSelected = 2))
        assertFalse(tavilyTools.any { it.name == "search_image" })

        val disabledDeepSeek = deepSeekSettings.copy(
            searchServices = listOf(SearchServiceOptions.DeepSeekOptions(enabled = false, apiKey = "sk-ds")),
            searchServiceSelected = 0,
        )
        assertTrue(createSearchTools(disabledDeepSeek).isEmpty())
    }

    @Test
    fun `executeSearchImageToolCall validates mode parameters and isolates local file paths`() = runBlocking {
        val refs = linkedMapOf(
            "m1:0" to "/private/app/files/upload/first.jpg",
            "m2:0" to "/private/app/files/upload/latest.jpg",
        )
        var capturedPath: String? = null
        var capturedRegion: ImageSearchRegion? = null

        val output = executeSearchImageToolCall(
            args = buildJsonObject {
                put("mode", "image_to_image")
                put("image_id", "latest")
                put("query", "同款海报")
                put("region", buildJsonObject {
                    put("x_min", 0.1)
                    put("y_min", 0.2)
                    put("x_max", 0.8)
                    put("y_max", 0.9)
                })
            },
            options = SearchServiceOptions.DeepSeekOptions(apiKey = "sk-ds"),
            commonOptions = SearchCommonOptions(resultSize = 5),
            imageReferences = refs,
        ) { _, _, req ->
            assertEquals(ImageSearchType.IMAGE_TO_IMAGE, req.type)
            assertEquals("同款海报", req.query)
            capturedPath = (req.image as? ImageSearchQueryImage.LocalSource)?.uriOrPath
            capturedRegion = req.region
            Result.success(
                SearchResult(
                    items = listOf(
                        SearchResult.SearchResultItem(
                            title = "Result Title",
                            url = "https://example.com/page",
                            text = "Page summary",
                            image = SearchResultImage(
                                url = "https://cdn.deepseek.test/img/1",
                                thumbnailUrl = "https://cdn.deepseek.test/thumb/1",
                                originUrl = "https://origin.example.com/1.png",
                                alt = "poster",
                            ),
                        )
                    ),
                    images = listOf("https://cdn.deepseek.test/img/1"),
                )
            )
        }

        assertEquals("/private/app/files/upload/latest.jpg", capturedPath)
        assertEquals(ImageSearchRegion(0.1, 0.2, 0.8, 0.9), capturedRegion)

        val textPayload = (output.single() as UIMessagePart.Text).text
        assertFalse("工具返回 JSON 绝不能泄漏本地路径", textPayload.contains("/private/app/files"))
        val json = Json.parseToJsonElement(textPayload).jsonObject
        assertEquals("image_to_image", json["mode"]?.jsonPrimitive?.content)
        assertEquals(1, json["items"]?.jsonArray?.size)
        assertEquals(
            "https://cdn.deepseek.test/img/1",
            json["items"]!!.jsonArray[0].jsonObject["image"]!!.jsonObject["url"]?.jsonPrimitive?.content,
        )
        assertEquals("https://cdn.deepseek.test/img/1", json["images"]?.jsonArray?.get(0)?.jsonPrimitive?.content)
    }

    @Test
    fun `executeSearchImageToolCall rejects raw file path as image_id and invalid parameter combinations`() = runBlocking {
        val refs = mapOf("m1:0" to "/private/app/files/upload/a.jpg")
        val opts = SearchServiceOptions.DeepSeekOptions(apiKey = "sk-ds")
        val common = SearchCommonOptions()

        suspend fun runCall(args: JsonObject): Result<List<UIMessagePart>> = runCatching {
            executeSearchImageToolCall(args, opts, common, refs) { _, _, _ ->
                error("should not reach network")
            }
        }

        // 禁止直接传路径当 image_id
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "image_to_image")
                    put("image_id", "/private/app/files/upload/a.jpg")
                }
            ).isFailure
        )
        // image_id 与 image_url 互斥
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "image_to_image")
                    put("image_id", "m1:0")
                    put("image_url", "https://example.com/a.jpg")
                }
            ).isFailure
        )
        // image_to_image 缺少图片输入
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "image_to_image")
                    put("query", "cat")
                }
            ).isFailure
        )
        // text_to_image 禁止带 image_id / image_url / region / 空 query
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "text_to_image")
                    put("query", "cat")
                    put("image_id", "m1:0")
                }
            ).isFailure
        )
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "text_to_image")
                    put("query", "cat")
                    put("region", buildJsonObject { put("x_min", 0.2) })
                }
            ).isFailure
        )
        assertTrue(
            runCall(
                buildJsonObject {
                    put("mode", "text_to_image")
                    put("query", "   ")
                }
            ).isFailure
        )
    }

    @Test
    fun `DeepSeek 429 QPS error does not rotate keys while 401 does`() {
        val multiKeyDeepSeek = SearchServiceOptions.DeepSeekOptions(
            apiKeys = listOf(ApiKeyEntry("k1"), ApiKeyEntry("k2")),
        )
        assertFalse(
            isSearchKeySwitchable(
                multiKeyDeepSeek,
                IllegalStateException("DeepSeek 请求超出账号级 100 QPS 限制（HTTP 429）：rate limit"),
            )
        )
        assertTrue(
            isSearchKeySwitchable(
                multiKeyDeepSeek,
                IllegalStateException("DeepSeek API key 无效（HTTP 401）：invalid_api_key"),
            )
        )
    }

    @Test
    fun `ToolOutputCompressor exempts search_image at base budget tier`() {
        val tool = UIMessagePart.Tool(toolCallId = "img-1", toolName = "search_image", input = "{}")
        val output = listOf(UIMessagePart.Text("image-item-".repeat(3000)))

        val result = ToolOutputCompressor.compressSuccess(
            context = null,
            tool = tool,
            output = output,
            maxChars = 16384,
            globalCapChars = 16384,
            workspaceBound = false,
            hasShellAccess = false,
            baseCapChars = 16384,
        )

        assertTrue(result.complete)
        assertEquals(ToolOutputCompressor.Method.VERBATIM, result.method)
    }
}
