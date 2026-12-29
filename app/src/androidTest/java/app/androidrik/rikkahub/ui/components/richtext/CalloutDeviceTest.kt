package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.pages.chat.buildConversationHtmlDocument
import kotlin.uuid.Uuid
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.ui.components.message.splitMarkdownParagraphs
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import com.dokar.sonner.rememberToasterState
import app.androidrik.rikkahub.ui.pages.setting.components.CalloutStyleCustomSheet
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import kotlinx.coroutines.*
import me.rerere.bettertext.markdown.CalloutKind
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.text.BetterSelectionContainer
import me.rerere.bettertext.text.BetterSelectionTextToolbar
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CalloutDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    private fun capture(name: String, bitmap: Bitmap) {
        File(target.cacheDir, "callout-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun kindsStylesSkinsAndNestedMarkdown() {
        val source = CalloutKind.entries.mapIndexed { i, kind ->
            when (i % 4) {
                0 -> "> [!$kind]\n> Example $i"
                1 -> "> [!$kind]+\n> Example $i"
                2 -> "::: $kind\nExample $i\n:::"
                else -> "!!! $kind\n    Example $i"
            }
        }.joinToString("\n\n") + "\n\n::: example Nested\n- list\n\n```kt\nval x = 1\n```\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n$$ x^2 $$\n:::"
        val doc = MarkdownStreamParser().parseRenderDocument(source)
        assertEquals(13, doc.document.blocks.size)
        var style by mutableStateOf(CalloutStyle.SOFT_CARD)
        var dark by mutableStateOf(false)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                val settings = remember(style) { Settings(displaySetting = DisplaySetting(calloutStyle = style)) }
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalNavController provides remember { Navigator(mutableListOf()) },
                    LocalToaster provides rememberToasterState(),
                    LocalDarkMode provides dark,
                    LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[if (dark) 1 else 0].skin),
                ) {
                    Surface {
                        Column(Modifier.testTag("demo").verticalScroll(rememberScrollState()).padding(12.dp)) {
                            MarkdownBlock(source, renderDocument = doc)
                        }
                    }
                }
            }
        }
        for (night in listOf(false, true)) for (option in CalloutStyle.entries) {
            compose.runOnIdle { dark = night; style = option }
            for (kind in CalloutKind.entries) {
                compose.onAllNodesWithTag("callout-$kind", true).assertCountEquals(if (kind == CalloutKind.EXAMPLE) 2 else 1)
            }
            capture("$option-$night", compose.onNodeWithTag("demo").captureToImage().asAndroidBitmap())
        }
        compose.onNodeWithTag("callout-BUG", true).performScrollTo().assertIsDisplayed()
    }

    @Test fun streamingDisclosureIsStableAndPngForcesExpansion() {
        val parser = MarkdownStreamParser()
        val base = "::: warning- Details\nfirst"
        var doc by mutableStateOf(parser.parseRenderDocument(base, true))
        val settings = Settings()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides settings) {
                    Surface { MarkdownBlock(doc.document.source, renderDocument = doc, streaming = true) }
                }
            }
        }
        val card = compose.onNodeWithTag("callout-WARNING", true)
        val toggle = compose.onNode(hasClickAction())
        fun height() = card.fetchSemanticsNode().size.height
        val closed = height()
        toggle.performClick()
        val expanded = height()
        assertTrue(expanded > closed)
        val end = "\n\nsecond\n\nthird\n\nfourth\n:::"
        val id = doc.units.single().id
        for (n in 1..end.length) {
            val text = base + end.take(n)
            assertEquals(1, splitMarkdownParagraphs(text, true).size)
            val next = parser.parseRenderDocument(text, n < end.length)
            assertEquals(id, next.units.single().id)
            compose.runOnIdle { doc = next }
            assertTrue("collapsed at $n", height() >= expanded)
        }
        assertTrue(height() > expanded)
        toggle.performClick()
        assertEquals(closed, height())
        val activity = compose.activity
        fun render(text: String): Bitmap = runBlocking {
            val exportDoc = MarkdownStreamParser().parseRenderDocument(text)
            BitmapComposer(CoroutineScope(Dispatchers.Main.immediate)).composableToBitmap(
                activity, width = 340.dp, screenDensity = Density(activity),
            ) {
                MaterialTheme {
                    CompositionLocalProvider(LocalSettings provides settings) {
                        Surface { MarkdownBlock(text, renderDocument = exportDoc) }
                    }
                }
            }
        }
        val bitmap = render(doc.document.source)
        capture("export", bitmap)
        assertTrue(bitmap.height > expanded)
        assertTrue(bitmap.sameAs(render(doc.document.source.replace("warning-", "warning"))))
        assertEquals(closed, height())
    }

    @Test fun offlinePreviewAndExportHaveWorkingDisclosure() {
        val sample = "> [!tip]\n> One\n\n::: warn- Inspect\nTwo\n:::\n\n???+ note\n    Three"
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(sample)))
        val html = runBlocking {
            buildConversationHtmlDocument(
                conversation = Conversation(assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(message))),
                messages = listOf(message),
                settings = Settings(),
                cardConfig = CardRenderConfig(
                    enabled = true, autoRenderFencedHtml = true, autoRenderRawHtml = true,
                    allowExternalResources = false, maxActiveCards = 2,
                ),
                chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" },
            )
        }
        lateinit var browser: WebView
        compose.setContent {
            AndroidView(factory = {
                WebView(it).apply {
                    browser = this
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    // Only the test harness evaluates JS, against fixed fixtures in an offline WebView.
                    settings.javaScriptEnabled = true
                }
            }, modifier = Modifier.fillMaxSize(), onRelease = { it.destroy() })
        }
        for (page in listOf(html, buildMarkdownPreviewHtml(target, sample, darkColorScheme()))) {
            val result = AtomicReference<String>()
            compose.runOnIdle {
                browser.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript("""
                            (() => {
                              let card = document.querySelector('details.callout-warning')
                              if (!card || card.open || document.querySelectorAll('.callout').length !== 3) return false
                              let height = card.offsetHeight
                              card.querySelector('summary').click()
                              return card.open && card.offsetHeight > height &&
                                getComputedStyle(card).borderLeftWidth === '4px' &&
                                !!document.querySelector('details.callout-note[open]')
                            })()
                        """.trimIndent()) { result.set(it) }
                    }
                }
                browser.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null)
            }
            compose.waitUntil(10000) { result.get() != null }
            assertEquals("true", result.get())
        }
    }

    @Test fun settingsPreviewAndCommit() {
        var result: Triple<CalloutStyle, CalloutAppearanceConfig, MarkdownVisualGuidanceMode>? = null
        val settings = Settings()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides settings) {
                    CalloutStyleCustomSheet(settings.displaySetting, {}) { style, config, mode -> result = Triple(style, config, mode) }
                }
            }
        }
        fun choose(label: Int) = compose.onNodeWithText(target.getString(label)).performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("callout-TIP", true).fetchSemanticsNodes().isNotEmpty() }
        val switches = compose.onAllNodes(isToggleable())
        switches[0].performScrollTo().performClick()
        switches[1].performScrollTo().performClick()
        switches[2].performScrollTo().performClick()
        val sliders = compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress))
        sliders[0].performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(22f) }
        sliders[1].performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(.6f) }
        choose(R.string.callout_left_bar)
        choose(R.string.callout_expand)
        choose(R.string.callout_rich)
        compose.onNodeWithText(target.getString(R.string.common_save)).performClick()
        compose.runOnIdle {
            assertEquals(CalloutStyle.LEFT_BAR, result?.first)
            assertEquals(false, result?.second?.showHeaderIcon)
            assertEquals(false, result?.second?.showBorder)
            assertEquals(22f, result?.second?.cornerRadiusDp)
            assertEquals(.6f, result?.second?.backgroundIntensity)
            assertEquals(CalloutCollapsePolicy.EXPAND_ALL, result?.second?.collapsePolicy)
            assertEquals(MarkdownVisualGuidanceMode.RICH, result?.third)
        }
    }

    @Test fun longPressCopiesAndQuotesWithoutWritingSystemClipboard() {
        var copied: String? = null
        var quoted: String? = null
        var copy: (() -> Unit)? = null
        var quote: (() -> Unit)? = null
        val source = "> [!tip] Heading\n> AlphaBetaGammaDelta"
        val doc = MarkdownStreamParser().parseRenderDocument(source)
        compose.setContent {
            val clipboard = LocalClipboard.current
            val toolbar = LocalTextToolbar.current
            val actions = remember {
                object : BetterSelectionTextToolbar, TextToolbar by toolbar {
                    override fun showMenu(
                        rect: Rect, onCopyRequested: (() -> Unit)?, onQuoteRequested: (() -> Unit)?,
                        onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?,
                        onSelectAllRequested: (() -> Unit)?, onAutofillRequested: (() -> Unit)?,
                    ) { copy = onCopyRequested; quote = onQuoteRequested }
                }
            }
            val isolated = remember {
                object : Clipboard by clipboard {
                    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                        copied = clipEntry?.clipData?.getItemAt(0)?.text?.toString()
                    }
                }
            }
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings(), LocalTextToolbar provides actions, LocalClipboard provides isolated) {
                    BetterSelectionContainer(onQuoteSelection = { _, text -> quoted = text }) {
                        MarkdownBlock(source, renderDocument = doc)
                    }
                }
            }
        }
        fun hold(y: Float) {
            compose.onNodeWithTag("callout-TIP", true).performTouchInput { longClick(Offset(width * .19f, height * y)) }
            compose.waitUntil(4000) { copy != null && quote != null }
        }
        hold(.7f)
        compose.runOnIdle { checkNotNull(copy).invoke(); copy = null; quote = null }
        compose.waitUntil(4000) { copied != null }
        assertEquals("AlphaBetaGammaDelta", copied)
        hold(.30f)
        compose.runOnIdle { checkNotNull(quote).invoke() }
        assertEquals("Heading", quoted)
    }
}
