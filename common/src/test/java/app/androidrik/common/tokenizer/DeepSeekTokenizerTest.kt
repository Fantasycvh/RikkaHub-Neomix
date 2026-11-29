package app.androidrik.common.tokenizer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DeepSeekTokenizerTest {
    companion object {
        private val tokenizer by lazy {
            DeepSeekTokenizer.load(
                DeepSeekTokenizerTest::class.java.getResourceAsStream(TokenizerRegistry.DEEPSEEK_API_RESOURCE)!!,
                keepDecodeTable = true,
            )
        }
        private val vectors by lazy {
            DeepSeekTokenizerTest::class.java.getResourceAsStream("/tokenizer/deepseek_api_reference.json")!!.use {
                Json.parseToJsonElement(it.readBytes().decodeToString()).jsonObject.getValue("vectors").jsonArray
                    .map { it.jsonObject }
            }
        }
    }

    @After fun release() = TokenizerRegistry.release()

    @Test fun `token IDs and counts match the official offline tokenizer`() {
        assertTrue(vectors.size > 200)
        vectors.forEachIndexed { index, vector ->
            val text = vector.getValue("text").jsonPrimitive.content
            val expected = vector.getValue("ids").jsonArray.map { it.jsonPrimitive.content.toInt() }.toIntArray()
            assertArrayEquals("vector $index", expected, tokenizer.encode(text))
            assertEquals("count vector $index", expected.size, tokenizer.count(text))
            assertEquals("roundtrip vector $index", text, tokenizer.decode(expected))
        }
    }

    @Test fun `default registry uses the pinned DeepSeek vocabulary`() {
        TokenizerRegistry.release()
        assertTrue("${TokenizerRegistry.lastError}", TokenizerRegistry.installFromClasspath())
        assertEquals(129_280, TokenizerRegistry.current!!.vocabSize)
        assertEquals(tokenizer.cacheKey, TokenizerRegistry.current!!.cacheKey)
        assertEquals(3, TokenizerRegistry.count("<think>foo</think>"))
        assertEquals(tokenizer.count("你好，世界！"), TokenizerRegistry.count("你好，世界！"))
    }

    @Test fun `volatile span counts match full tokenization at arbitrary boundaries`() {
        val prefix = "Stable history before date. ".repeat(8)
        val suffix = " stable history afterwards. ".repeat(8)
        val samples = listOf(
            "2026-11-29 10:30:00", "中文长句没有空格".repeat(10),
            "<think>😀 reasoning</think>", "\t  \r\n\u0085\u00a0\u3000!hello",
        ) + vectors.takeLast(30).map { it.getValue("text").jsonPrimitive.content }
        var stableCalls = 0
        for (sample in samples) {
            val text = prefix + sample + suffix
            for (point in prefix.length until prefix.length + sample.length) {
                assertEquals("point $point in $sample", tokenizer.count(text), tokenizer.countWithVolatileSpans(
                    text, listOf(point..point),
                ) { stableCalls++; tokenizer.count(it) })
            }
        }
        assertTrue("stable chunks must actually be reused", stableCalls > 0)
        assertEquals(tokenizer.count(prefix), tokenizer.countWithVolatileSpans(prefix, listOf(-1..3)) {
            fail("invalid ranges must bypass stable cache"); 0
        })
    }

    @Test fun `parallel requests and long CJK runs remain bounded`() {
        val text = "这是一段没有空格的中文文本用于验证长片段合并".repeat(1500)
        tokenizer.count("warmup")
        val started = System.nanoTime()
        val expected = tokenizer.count(text)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        println("DeepSeek ${text.length} chars -> $expected tokens in ${elapsedMs}ms")
        assertTrue("pathological BPE cost: ${elapsedMs}ms", elapsedMs < 5000)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val texts = vectors.takeLast(64).map { it.getValue("text").jsonPrimitive.content }
            val counts = texts.map(tokenizer::count)
            assertEquals(counts, texts.map { pool.submit(Callable { tokenizer.count(it) }) }.map { it.get(10, TimeUnit.SECONDS) })
        } finally { pool.shutdownNow() }
    }
}
