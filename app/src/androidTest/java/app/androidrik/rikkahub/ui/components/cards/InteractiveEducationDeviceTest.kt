package app.androidrik.rikkahub.ui.components.cards

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import app.androidrik.rikkahub.ui.pages.chat.renderCardPieceHtml
import app.androidrik.rikkahub.ui.pages.setting.components.VisualCapabilityCatalogSheet
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class InteractiveEducationDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    private fun savePng(name: String, bitmap: Bitmap) {
        File(target.cacheDir, name).outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun distinctSampleColors(bitmap: Bitmap): Int {
        val set = HashSet<Int>()
        val stepX = (bitmap.width / 24).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                set += bitmap.getPixel(x, y)
            }
        }
        return set.size
    }

    @Composable
    private fun CardTestEnv(
        content: @Composable () -> Unit,
    ) {
        MaterialTheme(colorScheme = lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides false,
                LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[0].skin),
            ) {
                Surface {
                    content()
                }
            }
        }
    }

    @Test
    fun rikkaEduInteractiveWidgetsRenderAndRespondOffline() {
        val fixtureHtml = """
            <div id="lab"></div>
            <div id="step"></div>
            <div id="fc"></div>
            <div id="qz"></div>
            <div id="gn"></div>
            <div id="bd"></div>
            <div id="mm"></div>
            <div id="gr"></div>
            <div id="cmp"></div>
            <div id="ann"></div>
            <div id="gal"></div>
            <script src="${CARD_ASSET_BASE_URL}rikka-plot.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
            <script>
            window.__labThemeRenders = 0;
            RikkaEdu.lab('#lab', {
              title: 'Wave Lab',
              params: [{ id: 'k', label: 'Freq', type: 'range', min: 1, max: 6, step: 1, value: 2 }],
              render(stage, vals, ctx) {
                window.__labThemeRenders += 1;
                ctx.setMetric('Peak', String(vals.k));
                RikkaPlot.plot(stage, {
                  xDomain: [0, 6.28], yDomain: [-1.2, 1.2],
                  series: [{ type: 'fn', fn: x => Math.sin(vals.k * x) }],
                  interactive: false
                });
              }
            });
            RikkaEdu.stepper('#step', {
              code: 'let a = 1;\nlet b = 2;\nreturn a + b;',
              steps: [
                { title: 'Step 1', line: 1, array: [1, 2], highlight: [0], vars: { a: 1 } },
                { title: 'Step 2', line: 2, array: [1, 2], highlight: [1], vars: { b: 2 } },
                { title: 'Step 3', line: 3, array: [1, 2], vars: { sum: 3 } }
              ]
            });
            RikkaEdu.flashcards('#fc', {
              cards: [{ front: 'Front Q', back: 'Back A', hint: 'Tiny hint' }]
            });
            RikkaEdu.quiz('#qz', {
              questions: [{ prompt: 'Pick two', options: ['One', 'Two'], answer: 1, explanation: 'Two is index 1' }]
            });
            RikkaEdu.gantt('#gn', {
              unit: 'd',
              tasks: [
                { id: 't1', label: 'Design', start: 0, end: 3, progress: 100 },
                { id: 't2', label: 'Impl', start: 3, end: 6, progress: 50, dependsOn: ['t1'] }
              ]
            });
            RikkaEdu.board('#bd', {
              columns: [
                { id: 'todo', title: 'Todo', items: [{ title: 'Item A', tags: ['UI'] }, { title: 'Item B', tags: ['Core'] }] },
                { id: 'done', title: 'Done', items: [{ title: 'Item C', tags: ['Core'] }] }
              ]
            });
            RikkaEdu.mindmap('#mm', {
              layout: 'right',
              root: { label: 'Root', children: [{ id: 'f', label: 'Frontend', children: [{ label: 'UI' }, { label: 'State' }] }, { label: 'DB' }] }
            });
            RikkaEdu.graph('#gr', {
              direction: 'LR',
              nodes: [{ id: 'ui', label: 'Compose UI' }, { id: 'vm', label: 'VM' }, { id: 'db', label: 'DB' }],
              edges: [{ from: 'ui', to: 'vm' }, { from: 'vm', to: 'db' }]
            });
            RikkaEdu.compare('#cmp', {
              before: { label: 'Old', svg: '<svg viewBox="0 0 100 50"><' + 'script>window.__xss=1;<' + '/script><rect width="100" height="50" fill="#cbd5e1" onclick="alert(1)"/></svg>' },
              after: { label: 'New', svg: '<svg viewBox="0 0 100 50"><rect width="100" height="50" fill="#3b82f6"/></svg>' },
              initial: 50
            });
            RikkaEdu.annotate('#ann', {
              svg: '<svg viewBox="0 0 100 50"><rect width="100" height="50" fill="#e2e8f0"/></svg>',
              hotspots: [{ x: 25, y: 50, label: 'VCC', detail: 'Supply' }, { x: 75, y: 50, label: 'TX', detail: 'Serial' }]
            });
            RikkaEdu.gallery('#gal', {
              items: [
                { title: 'S1', caption: 'First', svg: '<svg viewBox="0 0 100 50"><circle cx="25" cy="25" r="15" fill="#2563eb"/></svg>' },
                { title: 'S2', caption: 'Second', svg: '<svg viewBox="0 0 100 50"><rect x="35" y="10" width="30" height="30" fill="#10b981"/></svg>' }
              ]
            });
            </script>
        """.trimIndent()

        val loaded = CountDownLatch(1)
        lateinit var card: CardWebView
        compose.setContent {
            AndroidView(
                factory = { ctx ->
                    CardWebView(
                        context = ctx,
                        rawHtml = fixtureHtml,
                        initialTheme = CardExportSnapshots.defaultTheme(),
                        allowExternalResources = false,
                    ).also {
                        card = it
                        it.onPageLoaded = { loaded.countDown() }
                    }.view
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { card.dispose() },
            )
        }
        assertTrue("Timed out loading CardWebView", loaded.await(12, TimeUnit.SECONDS))

        fun eval(script: String): String {
            val ref = AtomicReference<String>()
            compose.runOnUiThread {
                card.view.evaluateJavascript(script) { res -> ref.set(res ?: "null") }
            }
            compose.waitUntil(8000) { ref.get() != null }
            return ref.get()!!.trim('"')
        }

        compose.waitUntil(5000) { eval("!!document.querySelector('#lab svg') && !!document.querySelector('#gn svg')") == "true" }

        val interactionCheck = eval("""
            (() => {
              if (!window.RikkaEdu) return 'no-api';
              // 1. lab range
              const lr = document.querySelector('#lab .re-range');
              lr.value = '4';
              lr.dispatchEvent(new Event('input', { bubbles: true }));
              if (!document.querySelector('#lab .re-metric')?.textContent?.includes('4')) return 'lab-range';
              // 2. stepper next
              const nextStep = Array.from(document.querySelectorAll('#step button')).find(b => b.textContent === 'Next');
              nextStep.click();
              if (!document.querySelector('#step .re-pill')?.textContent?.includes('2 / 3')) return 'stepper';
              // 3. flashcards flip
              document.querySelector('#fc .re-flash').click();
              if (!document.querySelector('#fc .re-flash .re-pill')?.textContent?.includes('Answer')) return 'flashcards';
              // 4. quiz check
              document.querySelectorAll('#qz .re-opt')[1].click();
              Array.from(document.querySelectorAll('#qz button')).find(b => b.textContent === 'Check').click();
              if (document.querySelectorAll('#qz .re-opt')[1].dataset.state !== 'correct') return 'quiz';
              if (!document.querySelector('#qz .re-pill')?.textContent?.includes('Score 1/1')) return 'quiz-score';
              // 5. gantt + board tag filter
              if (document.querySelectorAll('#gn svg rect').length < 3) return 'gantt';
              const uiTag = Array.from(document.querySelectorAll('#bd button')).find(b => b.textContent === 'UI');
              uiTag.click();
              if (document.querySelectorAll('#bd .re-task').length !== 1) return 'board-filter';
              Array.from(document.querySelectorAll('#bd button')).find(b => b.textContent === 'All').click();
              if (document.querySelectorAll('#bd .re-task').length !== 3) return 'board-all';
              // 6. mindmap collapse + expand
              if (document.querySelectorAll('#mm svg[data-rikka-bounds] [data-rikka-node]').length < 2 ||
                  !document.querySelector('#mm path[data-rikka-from][data-rikka-to]') ||
                  !document.querySelector('#gn svg[data-rikka-bounds] [data-rikka-node]')) return 'reading-metadata';
              const mmRects0 = document.querySelectorAll('#mm svg rect').length;
              const frontNode = Array.from(document.querySelectorAll('#mm svg g')).find(g => g.textContent.includes('Frontend'));
              frontNode.dispatchEvent(new MouseEvent('click', { bubbles: true }));
              if (document.querySelectorAll('#mm svg rect').length >= mmRects0) return 'mindmap-collapse';
              Array.from(document.querySelectorAll('#mm button')).find(b => b.textContent === 'Expand All').click();
              if (document.querySelectorAll('#mm svg rect').length !== mmRects0) return 'mindmap-expand';
              // 7. graph node highlight
              const uiNode = Array.from(document.querySelectorAll('#gr svg g')).find(g => g.textContent.includes('Compose UI'));
              uiNode.dispatchEvent(new MouseEvent('click', { bubbles: true }));
              if (!Array.from(document.querySelectorAll('#gr svg path')).some(p => p.getAttribute('opacity') === '0.22')) return 'graph-hl';
              // 8. compare sanitization + slider split
              if (document.querySelectorAll('#cmp svg script').length > 0 || document.querySelector('#cmp [onclick]') || window.__xss) return 'cmp-sanitize';
              const cr = document.querySelector('#cmp .re-range');
              cr.value = '75';
              cr.dispatchEvent(new Event('input', { bubbles: true }));
              if (!document.querySelector('#cmp .re-compare-over')?.style?.clipPath?.includes('25%')) return 'cmp-split';
              // 9. annotate pin 2
              document.querySelectorAll('#ann .re-pin')[1].click();
              if (!document.querySelector('#ann .re-note')?.textContent?.includes('TX')) return 'annotate';
              // 10. gallery next
              Array.from(document.querySelectorAll('#gal button')).find(b => b.textContent === 'Next').click();
              if (!document.querySelector('#gal .re-pill')?.textContent?.includes('2 / 2')) return 'gallery';
              return 'ok';
            })()
        """.trimIndent())
        assertEquals("ok", interactionCheck)

        compose.runOnUiThread {
            card.applyTheme(CardExportSnapshots.defaultTheme().copy(dark = true))
        }
        compose.waitUntil(6000) {
            eval("document.documentElement.dataset.theme === 'dark' && window.__labThemeRenders >= 3") == "true"
        }

        assertEquals("0", eval("RikkaEdu.destroy('#gal'); String(document.querySelector('#gal').children.length)"))
    }

    @Test
    fun rikkaEduOfflineExportAndPngSnapshotSucceed() {
        val ganttMindmapHtml = """
            <div id="gn"></div>
            <div id="mm" style="margin-top:10px"></div>
            <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
            <script>
            RikkaEdu.gantt('#gn', {
              title: 'Sprint Plan', unit: 'w',
              tasks: [
                { id: 'a', label: 'Architecture', start: 0, end: 2, progress: 100 },
                { id: 'b', label: 'Implementation', start: 2, end: 5, progress: 65, dependsOn: ['a'] },
                { id: 'c', label: 'Verification', start: 5, milestone: true, dependsOn: ['b'] }
              ]
            });
            RikkaEdu.mindmap('#mm', {
              title: 'Visual Tree', layout: 'balanced',
              root: { label: 'Markdown', children: [{ label: 'Blocks' }, { label: 'Cards' }] }
            });
            </script>
        """.trimIndent()
        val labHtml = """
            <div id="lab"></div>
            <script src="${CARD_ASSET_BASE_URL}rikka-plot.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
            <script>
            RikkaEdu.lab('#lab', {
              title: 'Damped Wave',
              params: [{ id: 'w', label: 'Omega', type: 'range', min: 1, max: 5, step: 0.5, value: 2 }],
              render(stage, vals, ctx) {
                ctx.setMetric('Omega', vals.w);
                RikkaPlot.plot(stage, {
                  xDomain: [0, 6.28], yDomain: [-1.2, 1.2],
                  series: [{ type: 'fn', fn: x => Math.exp(-0.2 * x) * Math.sin(vals.w * x), shadeTo: 'xAxis', shadeDomain: [0, 3.14], shadeOpacity: 0.25 }],
                  interactive: false
                });
              }
            });
            </script>
        """.trimIndent()

        // 1. Offline card piece HTML export verification
        val exportIframe = renderCardPieceHtml(
            context = target,
            piece = MessagePiece.HtmlCard(html = ganttMindmapHtml, title = "Edu Export", sourceLanguage = "html"),
            allowExternalResources = false,
        )
        assertTrue(exportIframe.startsWith("<iframe sandbox=\"allow-scripts\""))
        val inlinedDoc = inlineCardLocalAssets(
            CardDocumentBuilder.buildDocument(ganttMindmapHtml, CardExportSnapshots.defaultTheme(), false),
        ) { path ->
            target.assets.open("cards/$path").use { it.readBytes() }
        }
        lateinit var offlineWeb: WebView
        val offlineDone = AtomicReference<String>()
        compose.setContent {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        offlineWeb = this
                        settings.blockNetworkLoads = true
                        settings.allowFileAccess = false
                        // Only the test harness checks rendered DOM inside offline WebView.
                        settings.javaScriptEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                view.evaluateJavascript(
                                    "(document.querySelectorAll('.re-card').length === 2 && document.querySelectorAll('svg').length >= 2) ? 'ok' : 'bad'",
                                ) { offlineDone.set(it?.trim('"')) }
                            }
                        }
                        loadDataWithBaseURL(null, inlinedDoc, "text/html", "UTF-8", null)
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { offlineWeb.destroy() },
            )
        }
        compose.waitUntil(10000) { offlineDone.get() != null }
        assertEquals("ok", offlineDone.get())

        // 2. Synchronous PNG snapshots for Batch 4 RikkaEdu cards
        val ganttBmp = runBlocking {
            renderCardSnapshot(
                activity = compose.activity,
                request = CardExportSnapshots.request(ganttMindmapHtml, "html", false),
                widthPx = 1080,
                theme = CardExportSnapshots.defaultTheme(),
            )
        }
        assertNotNull("Expected non-null gantt/mindmap snapshot bitmap", ganttBmp)
        savePng("edu-gantt-mindmap.png", ganttBmp!!)
        assertTrue("Gantt/mindmap height=${ganttBmp.height}", ganttBmp.height > 140)
        assertTrue("Expected drawn pixels in gantt/mindmap bitmap", distinctSampleColors(ganttBmp) > 4)

        val labBmp = runBlocking {
            renderCardSnapshot(
                activity = compose.activity,
                request = CardExportSnapshots.request(labHtml, "html", false),
                widthPx = 1080,
                theme = CardExportSnapshots.defaultTheme(),
            )
        }
        assertNotNull("Expected non-null lab snapshot bitmap", labBmp)
        savePng("edu-lab.png", labBmp!!)
        assertTrue("Lab height=${labBmp.height}", labBmp.height > 120)
        assertTrue("Expected drawn pixels in lab bitmap", distinctSampleColors(labBmp) > 4)
    }

    @Test
    fun visualCapabilityCatalogSheetFiltersPreviewsAndCopies() {
        var copiedText: String? = null
        compose.setContent {
            val clipboard = LocalClipboard.current
            val isolatedClipboard = remember {
                object : Clipboard by clipboard {
                    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                        copiedText = clipEntry?.clipData?.getItemAt(0)?.text?.toString()
                    }
                }
            }
            CardTestEnv {
                CompositionLocalProvider(LocalClipboard provides isolatedClipboard) {
                    VisualCapabilityCatalogSheet(
                        displaySetting = DisplaySetting(enableHtmlCards = true),
                        onDismiss = {},
                    )
                }
            }
        }

        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("visual-catalog-cat-INTERACTIVE_LEARNING").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("visual-catalog-cat-INTERACTIVE_LEARNING").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("visual-catalog-item-markdown_callout").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("visual-catalog-item-edu_quiz").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("visual-catalog-preview-edu_quiz").performScrollTo().performClick()
        compose.waitUntil(6000) {
            compose.onAllNodesWithTag("visual-catalog-card-edu_quiz").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("visual-catalog-copy-edu_quiz").performScrollTo().performClick()
        compose.waitUntil(4000) { copiedText != null }
        assertTrue(copiedText!!.contains("```html-card"))
        assertTrue(copiedText!!.contains("RikkaEdu.quiz"))

        compose.onNodeWithTag("visual-catalog-cat-DATA_CHARTS").performScrollTo().performClick()
        compose.onNodeWithTag("visual-catalog-preview-chart_display_tool").performScrollTo().performClick()
        compose.onNodeWithTag("visual-catalog-chart-hint-chart_display_tool").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("visual-catalog-chart-chart_display_tool").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("visual-catalog-chart-toggle-chart_display_tool").performScrollTo().performClick()
        compose.onNodeWithTag("visual-catalog-json-chart_display_tool").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("visual-catalog-cat-MARKDOWN_NATIVE").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("visual-catalog-preview-markdown_callout").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("visual-catalog-preview-markdown_callout").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("callout-TIP", true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
