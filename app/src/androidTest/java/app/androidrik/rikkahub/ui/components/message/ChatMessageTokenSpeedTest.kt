package app.androidrik.rikkahub.ui.components.message

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.StreamChunkHandler
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.common.tokenizer.TokenizerRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.utils.estimateTokens
import app.androidrik.rikkahub.utils.formatNumber
import java.io.File
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.toJavaLocalDateTime
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Controlled stream through the production handler and production statistics composable. */
class ChatMessageTokenSpeedTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test fun liveEstimateTracksNewTextDespitePreviousStepUsage() {
        assertTrue(TokenizerRegistry.installFromClasspath())
        val base = " alpha beta gamma delta".repeat(100)
        val delta = " alpha beta gamma delta".repeat(5)
        val baselineTokens = estimateTokens(base)
        val state = mutableStateOf(UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(base)),
            createdAt = (Clock.System.now() - 10.seconds).toLocalDateTime(TimeZone.currentSystemDefault()),
            usage = TokenUsage(completionTokens = baselineTokens),
        ))
        val handler = StreamChunkHandler()
        state.value = handler.handle(listOf(state.value), StreamChunk.TextStart("next")).last()
        val settings = Settings()
        rule.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialTheme {
                    Column(Modifier.padding(18.dp)) {
                        Text("Token speed regression")
                        Text("Same text and timestamps in both rows")
                        Text("Previous-step usage retained")
                        Column(Modifier.testTag("stale")) {
                            ChatMessageNerdLine(state.value, loading = true)
                        }
                        Text("No previous usage - local estimate")
                        Column(Modifier.testTag("estimate")) {
                            ChatMessageNerdLine(state.value.copy(usage = null), loading = true)
                        }
                        Text("Current text length: ${state.value.parts.filterIsInstance<UIMessagePart.Text>().sumOf { it.text.length }}")
                        Text(state.value.parts.filterIsInstance<UIMessagePart.Text>().last().text.takeLast(320))
                    }
                }
            }
        }
        val output = File(rule.activity.filesDir, "token-speed-regression").apply { mkdirs() }
        val rows = mutableListOf("seconds,new_chars,local_tokens,retained_usage,stale_tps,estimate_tps")
        val speeds = mutableListOf<Pair<Float, Float>>()
        fun speed(tag: String): Float {
            val nodes = rule.onAllNodes(
                hasText("tok/s", substring = true) and hasAnyAncestor(hasTestTag(tag)),
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            val text = nodes.single().config[SemanticsProperties.Text].joinToString { it.text }
            return text.substringBefore(" tok/s").removePrefix("≈").toFloat()
        }
        fun capture(name: String) {
            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(output, "$name.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            screenshot.recycle()
        }
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText("tok/s", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().size == 2
        }
        val started = SystemClock.elapsedRealtime()
        for (index in 0..24) {
            if (index > 0) {
                val deadline = started + index * 500L
                SystemClock.sleep((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                rule.runOnIdle {
                    state.value = handler.handle(listOf(state.value), StreamChunk.TextDelta("next", delta)).last()
                }
            }
            // Wall time drives the duration, while Compose's test clock drives delay().
            // Advance both so the background sampler actually runs throughout the stream.
            rule.mainClock.advanceTimeBy(600)
            if (index % 4 == 0) {
                rule.waitForIdle()
                val stale = speed("stale")
                val estimate = speed("estimate")
                speeds += stale to estimate
                val text = state.value.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
                rows += "${(SystemClock.elapsedRealtime() - started) / 1000.0},${text.length - base.length},${estimateTokens(text)},$baselineTokens,$stale,$estimate"
                File(output, "samples.csv").writeText(rows.joinToString("\n"))
                capture("sample-${index / 2}s")
            }
        }
        assertTrue("Live speed must stay stable as new text arrives", speeds.last().first > speeds.first().first * 0.85f)
        assertTrue("Previous usage must not change the live estimate", speeds.all { kotlin.math.abs(it.first - it.second) < 2f })
        // A frozen first sample could also pass the constant-rate assertions. Change the
        // output rate sharply and require the same mounted component to sample new text.
        rule.runOnIdle {
            state.value = handler.handle(
                listOf(state.value), StreamChunk.TextDelta("next", delta.repeat(100))
            ).last()
        }
        rule.mainClock.advanceTimeBy(600)
        rule.waitUntil(10_000) { speed("stale") > speeds.last().first * 2 }
        capture("output-burst")
        val finalTokens = estimateTokens(state.value.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }) + 37
        rule.runOnIdle {
            state.value = state.value.copy(
                usage = TokenUsage(completionTokens = finalTokens),
                finishedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
            )
        }
        rule.waitForIdle()
        val terminalSpeed = speed("stale")
        val finalMillis = java.time.Duration.between(
            state.value.createdAt.toJavaLocalDateTime(),
            state.value.finishedAt!!.toJavaLocalDateTime(),
        ).toMillis()
        val expectedTerminalSpeed = finalTokens * 1000f / finalMillis
        rule.onAllNodes(hasText("${finalTokens.formatNumber()} tokens"), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue("Final rate uses provider usage", kotlin.math.abs(terminalSpeed - expectedTerminalSpeed) < 0.1f)
        SystemClock.sleep(1_000)
        rule.waitForIdle()
        assertTrue("Finished message rate must stay frozen", speed("stale") == terminalSpeed)
        capture("terminal-usage")
        File(output, "result.txt").writeText("PASS\n" + rows.joinToString("\n"))
    }
}
