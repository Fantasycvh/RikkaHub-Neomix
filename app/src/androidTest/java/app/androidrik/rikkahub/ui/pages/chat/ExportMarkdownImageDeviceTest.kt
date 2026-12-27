package app.androidrik.rikkahub.ui.pages.chat

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.context.LocalSettings
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Synthetic fixture only. No MediaStore writes, persisted conversations or model requests. */
class ExportMarkdownImageDeviceTest {
    @Test
    fun staticExportKeepsAllColumnsAndCodeRegardlessOfChatPreferences() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val messages = listOf(UIMessage.user(buildString {
            appendLine("```text")
            repeat(15) { appendLine("Source line ${it + 1}") }
            appendLine("long line " + "abc ".repeat(30) + "RIGHT_EDGE")
            appendLine("CODE_END")
            appendLine("```\n")
            appendLine("| Key | A | B | C | D | E | F | G | H |")
            appendLine("|---|---|---|---|---|---|---|---|---|")
            appendLine("| 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | LAST |")
            appendLine("\n<details><summary>Details</summary>\n\nDETAIL_END\n\n</details>\n")
            appendLine("```svg")
            appendLine("""<svg viewBox="0 0 400 40"><rect width="400" height="40" fill="#107777"/></svg>""")
            appendLine("```\n\nMESSAGE_END")
        }))
        val plan = planImageExportText(messages, CardRenderConfig(true, true, true, false, 2))
        val conversation = Conversation(
            assistantId = Uuid.random(), title = "Static Markdown", messageNodes = messages.map { MessageNode.of(it) },
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            ActivityScenario.launch(SketchTestHostActivity::class.java).use { scenario ->
                lateinit var activity: SketchTestHostActivity
                scenario.onActivity {
                    it.setContentView(android.widget.FrameLayout(it))
                    activity = it
                }
                val composer = BitmapComposer(scope)
                val density = Density(activity.resources.displayMetrics.density, activity.resources.configuration.fontScale)
                val defaults = Settings()
                fun content(collapse: Boolean): @Composable () -> Unit {
                    val settings = defaults.copy(displaySetting = defaults.displaySetting.copy(
                        codeBlockAutoCollapse = collapse, codeBlockAutoWrap = !collapse,
                    ))
                    return {
                        CompositionLocalProvider(LocalSettings provides settings) {
                            ExportedChatImage(plan, conversation, messages, displayConfig = settings.exportDisplayConfig)
                        }
                    }
                }
                val height = composer.measureContentHeight(activity, 540.dp, density, content(false))
                assertEquals(height, composer.measureContentHeight(activity, 540.dp, density, content(true)))
                check(height in 1..15_000)
                val bitmap = composer.composableToBitmapPage(
                    activity, 540.dp, with(density) { height.toDp() }, 0.dp, density, content(true),
                )
                try {
                    assertEquals(height, bitmap.height)
                    File(context.cacheDir, "static-markdown.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            scope.cancel()
        }
    }
}
