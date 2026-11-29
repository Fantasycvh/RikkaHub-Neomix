package app.androidrik.rikkahub.utils

import android.content.Intent
import android.graphics.Bitmap
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.common.tokenizer.DeepSeekTokenizer
import app.androidrik.common.tokenizer.TokenizerRegistry
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.PromptInspection
import app.androidrik.rikkahub.data.ai.PromptSegment
import app.androidrik.rikkahub.data.ai.PromptSegmentKind
import app.androidrik.rikkahub.data.ai.refineTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import java.util.zip.GZIPOutputStream

private const val TAG = "DeepSeekAcceptance"
private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
private val context get() = instrumentation.targetContext
private val probeText get() = "DeepSeek restart cache fixture 中文 🧑‍💻 <think>hello</think> 2026-11-29\n".repeat(200)

private fun ready() = runBlocking {
    assumeTrue("Run only with -PnativeIsolatedTests=true; never use a user profile",
        context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
    check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
    withTimeout(30_000) { while (!TokenizerRegistry.isReady || !TokenCountDiskCache.attached) delay(25) }
    check(TokenizerRegistry.current!!.cacheKey == "deepseek-api-v1:${DeepSeekTokenizer.SOURCE_SHA256}")
}

/** Run on a real device with the production Application and the isolated native-verification ID. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeepSeekTokenizerAcceptanceTest {
    @Before fun awaitStartup() = ready()

    @Test fun a_realApplicationInstallsDeepSeek() {
        assertEquals(129_280, TokenizerRegistry.current!!.vocabSize)
        assertNull(TokenizerRegistry.lastError)
        assertEquals(3, estimateTokens("<think>foo</think>"))
        Log.i(TAG, "startup package=${context.packageName} vocab=129280 diskAttached=${TokenCountDiskCache.attached}")
    }

    @Test fun b_officialReferenceIdsAndCounts() {
        val vectors = instrumentation.context.assets.open("tokenizer/deepseek_api_reference.json").use {
            Json.parseToJsonElement(it.readBytes().decodeToString()).jsonObject.getValue("vectors").jsonArray
        }
        val tokenizer = TokenizerRegistry.current!!
        val started = SystemClock.elapsedRealtime()
        vectors.forEachIndexed { index, element ->
            val vector = element.jsonObject
            val text = vector.getValue("text").jsonPrimitive.content
            val ids = vector.getValue("ids").jsonArray.map { it.jsonPrimitive.content.toInt() }.toIntArray()
            assertArrayEquals("vector $index", ids, tokenizer.encode(text))
            assertEquals("estimate $index", ids.size, estimateTokens(text))
        }
        assertEquals(216, vectors.size)
        Log.i(TAG, "officialVectors=${vectors.size} mismatches=0 elapsedMs=${SystemClock.elapsedRealtime() - started}")
    }

    @Test fun c_changedDatesReuseStableChunksWithoutDrift() {
        val tokenizer = TokenizerRegistry.current!!
        val stable = HashMap<String, Int>()
        var hits = 0
        var misses = 0
        var chunks = 0
        val started = SystemClock.elapsedRealtime()
        repeat(40) { iteration ->
            val date = "2026-11-29 12:${iteration.toString().padStart(2, '0')}"
            val text = "Stable history 中文 mixed ASCII. ".repeat(300) + "\nDate $date\n" +
                "Stable suffix 🧑‍💻 and <think>trace</think>. ".repeat(300)
            val offset = text.indexOf(date)
            val spans = listOf(offset until offset + date.length)
            val incremental = tokenizer.countWithVolatileSpans(text, spans) { chunk ->
                chunks++
                stable[chunk]?.also { hits++ } ?: tokenizer.count(chunk).also { stable[chunk] = it; misses++ }
            }
            assertEquals("iteration $iteration", tokenizer.count(text), incremental)
            assertEquals(incremental, VolatileTokenCounter(mapOf(text to spans)).count(text))
        }
        assertTrue("stable chunks were not reused", hits > misses)
        Log.i(TAG, "incremental iterations=40 stableHits=$hits stableMisses=$misses chunks=$chunks elapsedMs=${SystemClock.elapsedRealtime() - started}")
    }

    @Test fun d_progressivePreviewRefinesToDeepSeekCounts() = runBlocking<Unit> {
        val text = "History 中文 <think>reasoning</think> 🧑‍💻 2026-11-29\n".repeat(200)
        val offset = text.indexOf("2026-11-29")
        val segment = PromptSegment(
            kind = PromptSegmentKind.CHAT_HISTORY, label = "device fixture", role = "user",
            content = text, isSynthetic = false, tokens = heuristicTokenCount(text), tokensApproximate = true,
            countingParts = listOf(text), countingVolatileSpans = listOf(listOf(offset until offset + 10)),
        )
        val preview = PromptInspection(listOf(segment), segment.tokens, 0, 1, 1)
        val refined = preview.refineTokens()
        assertFalse(refined.segments.single().tokensApproximate)
        assertEquals(TokenizerRegistry.current!!.count(text), refined.totalTokens)
        assertEquals(refined, refined.refineTokens())
        Log.i(TAG, "preview heuristic=${segment.tokens} refined=${refined.totalTokens} approximate=false")
    }

    @Test fun e_longTextAndForegroundFrames() {
        ActivityScenario.launch<RouteActivity>(Intent(context, RouteActivity::class.java)).use { scenario ->
            instrumentation.waitForIdleSync()
            val frames = Collections.synchronizedList(ArrayList<Long>())
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(time: Long) {
                    frames.add(time)
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
            instrumentation.runOnMainSync { Choreographer.getInstance().postFrameCallback(callback) }
            val tokenizer = TokenizerRegistry.current!!
            val chinese = "这是一段没有空格的中文文本用于验证长片段合并".repeat(1500)
            val started = SystemClock.elapsedRealtime()
            val count = tokenizer.count(chinese)
            val chineseMs = SystemClock.elapsedRealtime() - started
            assertTrue("long Chinese BPE could stall a request: ${chineseMs}ms", chineseMs < 4000)
            val parallelMs = runBlocking {
                val begin = SystemClock.elapsedRealtime()
                withContext(Dispatchers.Default) {
                    countTokensInParallel((0 until 12).map { "Device paragraph $it\n" + chinese })
                }.forEach { assertTrue(it >= count) }
                delay(500)
                SystemClock.elapsedRealtime() - begin
            }
            instrumentation.runOnMainSync { Choreographer.getInstance().removeFrameCallback(callback) }
            val snapshot = synchronized(frames) { frames.toList() }
            val worstGapMs = snapshot.zipWithNext { a, b -> (b - a) / 1_000_000.0 }.maxOrNull() ?: Double.MAX_VALUE
            assertTrue("no foreground frames", snapshot.size >= 10)
            assertTrue("main thread stalled: ${worstGapMs}ms", worstGapMs < 1000)
            val output = File(context.filesDir, "deepseek-device-acceptance.png")
            output.outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
            scenario.onActivity { assertFalse(it.isFinishing) }
            Log.i(TAG, "perf chineseChars=${chinese.length} tokens=$count coldPieceMs=$chineseMs parallel12Ms=$parallelMs frames=${snapshot.size} maxFrameGapMs=$worstGapMs")
        }
    }

    @Test fun f_sameSizeVocabularyChangeAndFallbackNeverReuseOldCounts() {
        val dir = File(context.cacheDir, "deepseek-vocabulary-isolation").apply { mkdirs() }
        fun install(vararg tokens: String) {
            TokenizerRegistry.release()
            val bytes = ByteArrayOutputStream()
            GZIPOutputStream(bytes).use { out -> tokens.forEach { out.write(it.length); out.write(it.toByteArray()) } }
            check(TokenizerRegistry.install(bytes.toByteArray().inputStream()))
        }
        try {
            install("a", "b", "aa")
            TokenCountDiskCache.attach(dir)
            val text = "a".repeat(64)
            assertEquals(32, estimateTokens(text))
            install("a", "b", "ab")
            assertNull(TokenCountDiskCache.get(text))
            TokenCountDiskCache.onTokenizerReady()
            assertEquals(64, estimateTokens(text))
            TokenizerRegistry.release()
            assertNull(TokenCountDiskCache.get(text))
            assertEquals(heuristicTokenCount(text), estimateTokens(text))
            Log.i(TAG, "cacheIsolation sameSizeDifferentData=passed unavailableFallback=passed")
        } finally {
            TokenizerRegistry.release()
            check(TokenizerRegistry.installFromClasspath())
            TokenCountDiskCache.attach(context.filesDir)
        }
    }
}

/** Invoke #seed and #reuse in separate instrumentation processes, force-stopping between them. */
@RunWith(AndroidJUnit4::class)
class DeepSeekCacheRestartAcceptanceTest {
    @Before fun awaitStartup() = ready()
    private val dir get() = File(context.filesDir, "deepseek-restart-acceptance").apply { mkdirs() }

    @Test fun seed() {
        TokenCountDiskCache.attach(dir)
        val tokens = estimateTokens(probeText)
        TokenCountDiskCache.flush()
        val file = File(dir, "token_counts.v2.bin")
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (!file.isFile && SystemClock.elapsedRealtime() < deadline) Thread.sleep(20)
        assertTrue("cache not persisted", file.isFile)
        File(dir, "seed.txt").writeText("${Process.myPid()}\n$tokens")
        Log.i(TAG, "restartSeed pid=${Process.myPid()} tokens=$tokens fileBytes=${file.length()}")
    }

    @Test fun reuse() {
        val seed = File(dir, "seed.txt").readLines()
        assertNotEquals("must restart the process", seed[0].toInt(), Process.myPid())
        TokenCountDiskCache.attach(dir)
        assertEquals(seed[1].toInt(), TokenCountDiskCache.get(probeText))
        assertEquals(seed[1].toInt(), estimateTokens(probeText))
        assertEquals(TokenizerRegistry.current!!.count(probeText), estimateTokens(probeText))
        Log.i(TAG, "restartReuse previousPid=${seed[0]} pid=${Process.myPid()} tokens=${seed[1]} entries=${TokenCountDiskCache.size}")
    }
}
