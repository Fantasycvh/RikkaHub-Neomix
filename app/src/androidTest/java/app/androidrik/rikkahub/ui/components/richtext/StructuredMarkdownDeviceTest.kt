package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.message.splitMarkdownParagraphs
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.buildConversationHtmlDocument
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.rerere.bettertext.markdown.MarkdownStreamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class StructuredMarkdownDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    private fun capture(name: String, bitmap: Bitmap) {
        File(target.cacheDir, "structured-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Composable
    private fun StructuredTestEnv(
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides dark,
                LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[if (dark) 1 else 0].skin),
            ) {
                Surface {
                    content()
                }
            }
        }
    }

    @Test
    fun allBatch2StructuredComponentsRenderAndCompareRespondsToWidth() {
        val sample = """
            ::: steps Setup
            ### Prepare
            Press <kbd>Ctrl+S</kbd> and ==highlight== this[^1].
            ### Finish
            ||secret step||
            :::

            ::: timeline History
            - 2026-12 · Second batch release
            :::

            ::: tabs Commands
            ::: tab Linux
            apt install demo
            :::
            ::: tab macOS
            brew install demo
            :::
            :::

            ::: compare Choices
            ::: item SQLite
            Local engine
            :::
            ::: item Postgres
            Server engine
            :::
            :::

            ::: details+ Extra Note
            Detailed notes
            :::

            ```tree
            src/
            ├── Main.kt # entry
            └── README.md
            ```

            [^1]: Batch 2 footnote text.
        """.trimIndent()
        val sampleDoc = MarkdownStreamParser().parseRenderDocument(sample)
        val compareOnlySource = """
            ::: compare
            ::: item Left Option
            Alpha item
            :::
            ::: item Right Option
            Beta item
            :::
            :::
        """.trimIndent()
        val compareDoc = MarkdownStreamParser().parseRenderDocument(compareOnlySource)

        var dark by mutableStateOf(false)
        var compareWidth by mutableStateOf(360.dp)
        compose.setContent {
            StructuredTestEnv(dark = dark) {
                Column(
                    Modifier
                        .testTag("batch2-demo")
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    MarkdownBlock(sample, renderDocument = sampleDoc)
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        Box(Modifier.width(compareWidth)) {
                            MarkdownBlock(compareOnlySource, renderDocument = compareDoc)
                        }
                    }
                }
            }
        }

        for (night in listOf(false, true)) {
            compose.runOnIdle { dark = night }
            compose.waitForIdle()
            compose.onNodeWithTag("structured-steps").assertExists()
            compose.onNodeWithTag("structured-timeline").assertExists()
            compose.onNodeWithTag("structured-tabs").assertExists()
            compose.onAllNodesWithTag("structured-compare").assertCountEquals(2)
            compose.onNodeWithTag("markdown-details").assertExists()
            compose.onNodeWithTag("file-tree-card").assertExists()
            compose.onNodeWithTag("markdown-footnotes").assertExists()
            compose.onNodeWithTag("footnote-item-1").assertExists()
            compose.onNodeWithTag("structured-steps").performScrollTo().assertIsDisplayed()
            capture("theme-$night", compose.onNodeWithTag("batch2-demo").captureToImage().asAndroidBitmap())
        }

        compose.runOnIdle { compareWidth = 360.dp }
        compose.waitForIdle()
        val narrowItems = compose.onAllNodesWithTag("structured-compare-item-0")
        val narrowFirst = narrowItems[1].fetchSemanticsNode().boundsInRoot
        val narrowSecond = compose.onAllNodesWithTag("structured-compare-item-1")[1].fetchSemanticsNode().boundsInRoot
        assertTrue("Narrow width should stack cards vertically", narrowSecond.top >= narrowFirst.bottom - 2f)

        compose.runOnIdle { compareWidth = 600.dp }
        compose.waitForIdle()
        val wideFirst = compose.onAllNodesWithTag("structured-compare-item-0")[1].fetchSemanticsNode().boundsInRoot
        val wideSecond = compose.onAllNodesWithTag("structured-compare-item-1")[1].fetchSemanticsNode().boundsInRoot
        assertTrue("Wide width should place compare cards side by side", wideSecond.left > wideFirst.right - 2f)
        assertTrue("Side by side cards should align near top", abs(wideSecond.top - wideFirst.top) < 24f)
    }

    @Test
    fun tabsStreamingSelectionStabilityAndPngExpansion() {
        val parser = MarkdownStreamParser()
        val base = "::: tabs Guide\n::: tab Linux\nInstall via apt\n:::\n::: tab macOS\nInstall via brew"
        var doc by mutableStateOf(parser.parseRenderDocument(base, true))

        compose.setContent {
            StructuredTestEnv {
                MarkdownBlock(doc.document.source, renderDocument = doc, streaming = true)
            }
        }

        compose.onNodeWithTag("structured-tab-1").performClick()
        compose.onNodeWithText("Install via brew", substring = true).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Install via apt", substring = true).fetchSemanticsNodes().size)

        val tail = "\n:::\n::: tab Windows\nInstall via winget\n:::\n:::"
        val stableId = doc.units.single().id
        for (n in 1..tail.length) {
            val nextSource = base + tail.take(n)
            assertEquals(1, splitMarkdownParagraphs(nextSource, true).size)
            val nextDoc = parser.parseRenderDocument(nextSource, n < tail.length)
            assertEquals(stableId, nextDoc.units.single().id)
            compose.runOnIdle { doc = nextDoc }
            compose.onNodeWithText("Install via brew", substring = true).assertIsDisplayed()
        }

        compose.onNodeWithTag("structured-tab-2").assertExists()
        compose.onNodeWithText("Install via brew", substring = true).assertIsDisplayed()
        val interactiveHeight = compose.onNodeWithTag("structured-tabs").fetchSemanticsNode().size.height

        val exportBitmap = runBlocking {
            val exportDoc = parser.parseRenderDocument(doc.document.source)
            BitmapComposer(CoroutineScope(Dispatchers.Main.immediate)).composableToBitmap(
                compose.activity,
                width = 340.dp,
                screenDensity = Density(compose.activity),
            ) {
                StructuredTestEnv {
                    MarkdownBlock(exportDoc.document.source, renderDocument = exportDoc)
                }
            }
        }
        capture("tabs-export", exportBitmap)
        assertTrue(
            "Export PNG expanding all tabs should be taller than single-tab interactive box",
            exportBitmap.height > interactiveHeight,
        )
        compose.onNodeWithText("Install via brew", substring = true).assertIsDisplayed()
    }

    @Test
    fun fileTreeToggleCollapseSourceAndPngExport() {
        val treeMd = """
            ```tree
            src/
            ├── Main.kt # entry
            └── Util.kt
            README.md
            ```
        """.trimIndent()
        val doc = MarkdownStreamParser().parseRenderDocument(treeMd)
        var exportMode by mutableStateOf(false)

        compose.setContent {
            StructuredTestEnv {
                CompositionLocalProvider(LocalExportContext provides exportMode) {
                    MarkdownBlock(treeMd, renderDocument = doc)
                }
            }
        }

        compose.onNodeWithText("Main.kt", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("file-tree-dir-src").performClick()
        assertEquals(0, compose.onAllNodesWithText("Main.kt", substring = true).fetchSemanticsNodes().size)

        compose.runOnIdle { exportMode = true }
        compose.waitForIdle()
        compose.onNodeWithText("Main.kt", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("file-tree-toggle-source").assertDoesNotExist()
        compose.onNodeWithTag("file-tree-expand-collapse-all").assertDoesNotExist()

        compose.runOnIdle { exportMode = false }
        compose.waitForIdle()
        compose.onNodeWithTag("file-tree-dir-src").performClick()
        compose.onNodeWithText("Main.kt", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("file-tree-toggle-source").performClick()
        compose.onNodeWithText(target.getString(R.string.markdown_file_tree_view_tree)).assertIsDisplayed()
        compose.onNodeWithText(target.getString(R.string.markdown_file_tree_view_tree)).performClick()
        compose.onNodeWithTag("file-tree-dir-src").assertIsDisplayed()

        val exportBitmap = runBlocking {
            BitmapComposer(CoroutineScope(Dispatchers.Main.immediate)).composableToBitmap(
                compose.activity,
                width = 340.dp,
                screenDensity = Density(compose.activity),
            ) {
                StructuredTestEnv {
                    MarkdownBlock(treeMd, renderDocument = doc)
                }
            }
        }
        capture("tree-export", exportBitmap)
        assertTrue(exportBitmap.height > 0)
    }

    @Test
    fun spoilerRevealDoesNotCarryAcrossContentOrExposeLinkStyles() {
        val parser = MarkdownStreamParser()
        var doc by mutableStateOf(parser.parseRenderDocument("||secretword||"))
        compose.setContent {
            StructuredTestEnv {
                Box(Modifier.background(Color.White).padding(12.dp).testTag("mask")) {
                    MarkdownBlock(doc.document.source, renderDocument = doc)
                }
            }
        }
        val mask = compose.onNodeWithTag("mask")
        val initial = mask.captureToImage().asAndroidBitmap()
        mask.performTouchInput { click(center) }
        compose.waitForIdle()
        assertFalse(initial.sameAs(mask.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { doc = parser.parseRenderDocument("||[secretword](https://example.org)||") }
        compose.waitForIdle()
        assertTrue("Same text with a link must be fully masked again", initial.sameAs(mask.captureToImage().asAndroidBitmap()))
    }

    @Test
    fun spoilerTapRevealAndPngDashedReveal() {
        val secretMd = "||secretword||"
        val secretDoc = MarkdownStreamParser().parseRenderDocument(secretMd)
        val plainDoc = MarkdownStreamParser().parseRenderDocument("secretword")

        compose.setContent {
            StructuredTestEnv {
                Box(
                    Modifier
                        .background(Color.White)
                        .padding(12.dp)
                        .testTag("spoiler-surface"),
                ) {
                    MarkdownBlock(secretMd, renderDocument = secretDoc)
                }
            }
        }

        val maskedBitmap = compose.onNodeWithTag("spoiler-surface").captureToImage().asAndroidBitmap()
        compose.onNodeWithTag("spoiler-surface").performTouchInput { click(center) }
        compose.waitForIdle()
        val revealedBitmap = compose.onNodeWithTag("spoiler-surface").captureToImage().asAndroidBitmap()
        assertFalse("Tapping spoiler must reveal its visual appearance", maskedBitmap.sameAs(revealedBitmap))

        compose.onNodeWithTag("spoiler-surface").performTouchInput { click(center) }
        compose.waitForIdle()
        val remaskedBitmap = compose.onNodeWithTag("spoiler-surface").captureToImage().asAndroidBitmap()
        assertTrue("Second tap should re-mask spoiler", maskedBitmap.sameAs(remaskedBitmap))

        val activity = compose.activity
        fun renderExportBitmap(forceExport: Boolean, source: String, doc: me.rerere.bettertext.markdown.MarkdownRenderDocument): Bitmap =
            runBlocking {
                BitmapComposer(CoroutineScope(Dispatchers.Main.immediate)).composableToBitmap(
                    activity,
                    width = 300.dp,
                    screenDensity = Density(activity),
                ) {
                    StructuredTestEnv {
                        CompositionLocalProvider(LocalExportContext provides forceExport) {
                            Box(
                                Modifier
                                    .background(Color.White)
                                    .padding(12.dp),
                            ) {
                                MarkdownBlock(source, renderDocument = doc)
                            }
                        }
                    }
                }
            }

        val exportRevealed = renderExportBitmap(forceExport = true, secretMd, secretDoc)
        val exportMasked = renderExportBitmap(forceExport = false, secretMd, secretDoc)
        val exportPlain = renderExportBitmap(forceExport = true, "secretword", plainDoc)
        capture("spoiler-export", exportRevealed)
        assertFalse("PNG export must reveal spoiler text rather than painting solid mask", exportRevealed.sameAs(exportMasked))
        assertFalse("PNG export must draw pale dashed pill border around revealed spoiler", exportRevealed.sameAs(exportPlain))
    }

    @Test
    fun footnoteJumpReturnAndLazySliceSheet() {
        val longDocSource = buildString {
            append("Click footnote[^n1]\n\n")
            for (i in 1..32) {
                append("Filler paragraph line $i for vertical scroll spacing.\n\n")
            }
            append("[^n1]: Detailed bottom note explanation")
        }
        val fullDoc = MarkdownStreamParser().parseRenderDocument(longDocSource)
        var sliceOnly by mutableStateOf(false)
        lateinit var scrollState: androidx.compose.foundation.ScrollState

        compose.setContent {
            scrollState = rememberScrollState()
            StructuredTestEnv {
                if (!sliceOnly) {
                    Column(
                        Modifier
                            .width(340.dp)
                            .height(240.dp)
                            .verticalScroll(scrollState)
                            .padding(8.dp),
                    ) {
                        MarkdownBlock(longDocSource, renderDocument = fullDoc)
                    }
                } else {
                    Column(
                        Modifier
                            .width(340.dp)
                            .padding(8.dp),
                    ) {
                        MarkdownBlock(
                            content = longDocSource,
                            renderUnit = fullDoc.units.first(),
                            renderDocument = fullDoc,
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        assertEquals(0, scrollState.value)
        compose.onNode(hasText("1") and hasClickAction()).performClick()
        compose.waitUntil(4000) { scrollState.value > 0 }
        compose.onNodeWithTag("footnote-item-1").assertIsDisplayed()

        compose.onNodeWithTag("footnote-back-1").performClick()
        compose.waitUntil(4000) { scrollState.value < 60 }

        compose.runOnIdle { sliceOnly = true }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("markdown-footnotes").fetchSemanticsNodes().size)
        compose.onNode(hasText("1") and hasClickAction()).performClick()
        compose.waitUntil(4000) {
            compose.onAllNodesWithText("Detailed bottom note explanation", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithText("Detailed bottom note explanation", substring = true).assertIsDisplayed()
    }

    @Test
    fun offlineHtmlExportAndPreviewRenderBatch2() {
        val sample = """
            ::: steps Flow
            ### Step One
            Press <kbd>Ctrl</kbd> ==fast== ||hidden||[^1].
            :::

            ::: timeline Track
            - 2026-12 · Milestone
            :::

            ::: tabs Variants
            ::: tab Alpha
            First tab content
            :::
            ::: tab Beta
            Second tab content
            :::
            :::

            ::: compare Matrix
            ::: item Option A
            Pros A
            :::
            ::: item Option B
            Pros B
            :::
            :::

            ::: details Inspect
            Collapsed offline detail
            :::

            ```tree
            app/
            └── Main.kt
            ```

            [^1]: Footnote detail body
        """.trimIndent()
        val msg1 = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(sample)))
        val msg2 = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("Second reply[^1]\n\n[^1]: Isolated note two")),
        )
        val html = runBlocking {
            buildConversationHtmlDocument(
                conversation = Conversation(
                    assistantId = Uuid.random(),
                    messageNodes = listOf(MessageNode.of(msg1), MessageNode.of(msg2)),
                ),
                messages = listOf(msg1, msg2),
                settings = Settings(),
                cardConfig = CardRenderConfig(
                    enabled = true,
                    autoRenderFencedHtml = true,
                    autoRenderRawHtml = true,
                    allowExternalResources = false,
                    maxActiveCards = 2,
                ),
                chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" },
            )
        }
        val preview = buildMarkdownPreviewHtml(target, sample, darkColorScheme())

        lateinit var browser: WebView
        compose.setContent {
            AndroidView(
                factory = {
                    WebView(it).apply {
                        browser = this
                        settings.blockNetworkLoads = true
                        settings.allowFileAccess = false
                        // Only the test harness runs this assertion probe inside an offline WebView.
                        settings.javaScriptEnabled = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.destroy() },
            )
        }

        val cases = listOf(
            html to true,
            preview to false,
        )
        for ((page, isConversationDoc) in cases) {
            val result = AtomicReference<String>()
            compose.runOnIdle {
                browser.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        val js = """
                            (() => {
                              const d = document.querySelector('details.md-details');
                              if (!d || d.open) return 'details-state';
                              const h0 = d.offsetHeight;
                              d.querySelector('summary').click();
                              if (!d.open || d.offsetHeight <= h0) return 'details-toggle';
                              const okCommon =
                                !!document.querySelector('.md-steps .md-step-item') &&
                                !!document.querySelector('.md-timeline .md-timeline-item') &&
                                document.querySelectorAll('.md-tabs .md-tab-panel').length === 2 &&
                                document.querySelectorAll('.md-compare-grid .md-compare-item').length === 2 &&
                                !!document.querySelector('.md-file-tree') &&
                                !!document.querySelector('kbd') &&
                                !!document.querySelector('mark') &&
                                !!document.querySelector('span.md-spoiler[tabindex="0"]');
                              if (!okCommon) return 'missing-dom';
                              if (${isConversationDoc}) {
                                return (!!document.getElementById('m1-fn-1') && !!document.getElementById('m2-fn-1')) ? 'ok' : 'fn-prefix';
                              }
                              return document.getElementById('fn-1') ? 'ok' : 'fn-single';
                            })()
                        """.trimIndent()
                        view.evaluateJavascript(js) { result.set(it?.trim('"')) }
                    }
                }
                browser.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null)
            }
            compose.waitUntil(10000) { result.get() != null }
            assertEquals("ok", result.get())
        }
    }
}
