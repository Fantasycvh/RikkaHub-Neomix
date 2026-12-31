package app.androidrik.ai.provider.providers.openai

import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.common.http.KeyRoulette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式（delta `parseMessage`）与非流式（message `parseMessage`）`annotations` 畸形字段容错回归。
 *
 * 来源：2026-12-31 评估候选 2（华灯 `b2dd7dea6`）。原实现中 `element.jsonObjectOrNull` 为 null 或
 * `type` 缺失/`JsonNull` 时会 `error("type is null")`；`"type":{}` 或 `url_citation.title` 为数组/对象时
 * `.jsonPrimitive` 会抛 `IllegalArgumentException`——一条脏角标就能中断整轮流或整次非流式回复。
 */
class ChatCompletionsAnnotationsToleranceTest {

    private val streamDecoder = ChatCompletionsStreamDecoder()
    private val api = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())

    private val goodCitation =
        """{"type":"url_citation","url_citation":{"title":"好标题","url":"https://example.com/a"}}"""

    private fun parseBoth(annotationsJson: String): Pair<List<UIMessageAnnotation>, List<UIMessageAnnotation>> {
        val payload = """{"role":"assistant","content":"正文","annotations":$annotationsJson}"""
        val jsonObject = Json.parseToJsonElement(payload).jsonObject
        return streamDecoder.parseMessage(jsonObject).annotations to api.parseMessage(jsonObject).annotations
    }

    private fun assertBodyIntact(annotationsJson: String) {
        val payload = """{"role":"assistant","content":"正文","annotations":$annotationsJson}"""
        val jsonObject = Json.parseToJsonElement(payload).jsonObject
        for (msg in listOf(streamDecoder.parseMessage(jsonObject), api.parseMessage(jsonObject))) {
            assertEquals("正文", msg.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text })
        }
    }

    @Test
    fun `non-object and null annotation elements are skipped while valid sibling survives`() {
        val (stream, nonStream) = parseBoth("""[null,1,"str",true,[],{},$goodCitation]""")
        for (list in listOf(stream, nonStream)) {
            assertEquals(1, list.size)
            val c = list.single() as UIMessageAnnotation.UrlCitation
            assertEquals("好标题", c.title)
            assertEquals("https://example.com/a", c.url)
        }
    }

    @Test
    fun `missing null non-primitive and unknown type are all skipped without throwing`() {
        val (stream, nonStream) = parseBoth(
            """[{"type":null},{"type":{}},{"type":[]},{"type":true},{"type":"brand_new_type"},{"type":"URL_CITATION"},$goodCitation]"""
        )
        for (list in listOf(stream, nonStream)) {
            assertEquals(1, list.size)
            assertTrue(list.single() is UIMessageAnnotation.UrlCitation)
        }
    }

    @Test
    fun `malformed url_citation inner object and title url fall back to empty strings`() {
        val (stream, nonStream) = parseBoth(
            """[
                {"type":"url_citation","url_citation":null},
                {"type":"url_citation","url_citation":"oops"},
                {"type":"url_citation","url_citation":[1]},
                {"type":"url_citation","url_citation":{"title":{"x":1},"url":["https://bad"]}},
                {"type":"url_citation"}
            ]"""
        )
        for (list in listOf(stream, nonStream)) {
            assertEquals(5, list.size)
            list.forEach { item ->
                val c = item as UIMessageAnnotation.UrlCitation
                assertEquals("", c.title)
                assertEquals("", c.url)
            }
        }
        assertBodyIntact("""[{"type":{}},{"type":"url_citation","url_citation":{"title":[],"url":{}}}]""")
    }

    @Test
    fun `annotations field with non-array shape yields empty annotations`() {
        val payload = """{"role":"assistant","content":"正文","annotations":{"type":"url_citation"}}"""
        val jsonObject = Json.parseToJsonElement(payload).jsonObject
        assertTrue(streamDecoder.parseMessage(jsonObject).annotations.isEmpty())
        assertTrue(api.parseMessage(jsonObject).annotations.isEmpty())
    }
}
