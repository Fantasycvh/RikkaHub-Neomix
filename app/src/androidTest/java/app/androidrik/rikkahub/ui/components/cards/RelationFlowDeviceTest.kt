package app.androidrik.rikkahub.ui.components.cards

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.test.onNodeWithText
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.visual.VisualCardActions
import app.androidrik.rikkahub.ui.components.visual.rememberVisualSvgExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.visual.VisualCapabilityCatalog
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock as RenderMarkdownBlock
import app.androidrik.rikkahub.ui.components.richtext.RelationMapStatus
import app.androidrik.rikkahub.ui.components.richtext.RelationSpecLabels
import app.androidrik.rikkahub.ui.components.richtext.TableRelationConfig
import app.androidrik.rikkahub.ui.components.richtext.TableRelationKind
import app.androidrik.rikkahub.ui.components.richtext.TableRelationSheet
import app.androidrik.rikkahub.ui.components.richtext.buildMarkdownTableCsv
import app.androidrik.rikkahub.ui.components.richtext.buildRelationInteractiveHtml
import app.androidrik.rikkahub.ui.components.richtext.mapTableToRelation
import app.androidrik.rikkahub.ui.components.visual.captureVisualFrame
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class RelationFlowDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    private val contentSlot = mutableStateOf<(@Composable () -> Unit)?>(null)
    private val mountEpoch = mutableIntStateOf(0)
    private var slotHostActivity: SketchTestHostActivity? = null

    private fun setTestContent(content: @Composable () -> Unit) {
        var currentActivity: SketchTestHostActivity? = null
        compose.activityRule.scenario.onActivity { currentActivity = it }
        contentSlot.value = content
        if (slotHostActivity !== currentActivity) {
            slotHostActivity = currentActivity
            compose.setContent {
                val slot = contentSlot.value
                key(mountEpoch.intValue) {
                    if (slot != null) slot()
                }
            }
        } else {
            mountEpoch.intValue++
            compose.waitForIdle()
        }
    }

    @Composable
    private fun TestEnv(dark: Boolean = false, content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides dark,
                LocalAppSkin provides ResolvedAppSkin(),
            ) {
                Surface { content() }
            }
        }
    }

    private fun savePng(name: String, bitmap: Bitmap) {
        try {
            File(target.cacheDir, "batch10-$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun distinctColors(bitmap: Bitmap): Int {
        val set = HashSet<Int>()
        val sx = (bitmap.width / 32).coerceAtLeast(1)
        val sy = (bitmap.height / 32).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                set += bitmap.getPixel(x, y)
                x += sx
            }
            y += sy
        }
        return set.size
    }

    private fun hasDarkOnLight(bitmap: Bitmap): Boolean {
        var darkCount = 0
        var lightCount = 0
        for (y in 0 until bitmap.height step 3) {
            for (x in 0 until bitmap.width step 3) {
                val p = bitmap.getPixel(x, y)
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                if (r < 120 && g < 120 && b < 120) darkCount++
                if (r > 240 && g > 240 && b > 240) lightCount++
            }
        }
        return darkCount >= 40 && lightCount > darkCount * 5
    }

    private fun eval(webView: WebView, script: String): String {
        val ref = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        compose.runOnUiThread {
            webView.evaluateJavascript(script) { res ->
                ref.set(res)
                latch.countDown()
            }
        }
        assertTrue("evaluateJavascript timed out", latch.await(12, TimeUnit.SECONDS))
        val raw = ref.get() ?: return "null"
        return runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrDefault(raw)
    }

    private fun mountEdu(
        bodyHtml: String,
        widthDp: Int = 360,
        heightDp: Int = 900,
        dark: Boolean = false,
    ): WebView = mountHtml(bodyHtml, widthDp, heightDp, dark)

    private fun themeFor(dark: Boolean): CardThemeColors {
        val base = CardExportSnapshots.defaultTheme()
        if (!dark) return base
        return base.copy(
            dark = true,
            colors = base.colors + mapOf(
                "--md-background" to "#101218",
                "--md-on-background" to "#E4E6EE",
                "--md-surface" to "#151821",
                "--md-surface-container-lowest" to "#151821",
                "--md-surface-container-low" to "#1B1F2B",
                "--md-surface-container" to "#232838",
                "--md-surface-container-high" to "#2B3144",
                "--md-surface-container-highest" to "#333B50",
                "--md-on-surface" to "#E4E6EE",
                "--md-on-surface-variant" to "#B4B8C8",
                "--md-outline-variant" to "#3A4258",
                "--md-primary" to "#A9BCFF",
                "--md-secondary-container" to "#2A3247",
                "--md-on-secondary-container" to "#E4E6EE",
                "--md-primary-container" to "#2E3D66",
                "--md-on-primary-container" to "#DCE3FF",
                "--md-error" to "#FF8A80",
            ),
            rikkaBackground = "#1B1F2B",
            rikkaForeground = "#E4E6EE",
            rikkaAccent = "#A9BCFF",
        )
    }

    private fun findMatchCount(webView: WebView, needle: String): Int {
        val found = java.util.concurrent.atomic.AtomicInteger(-1)
        val latch = CountDownLatch(1)
        compose.runOnUiThread {
            webView.setFindListener { _, numberOfMatches, isDoneCounting ->
                if (isDoneCounting) {
                    found.set(numberOfMatches)
                    latch.countDown()
                }
            }
            webView.findAllAsync(needle)
        }
        assertTrue("findAllAsync timed out for $needle", latch.await(8, TimeUnit.SECONDS))
        compose.runOnUiThread {
            webView.setFindListener(null)
            webView.clearMatches()
        }
        return found.get()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun mountHtml(
        html: String,
        widthDp: Int = 360,
        heightDp: Int = 900,
        dark: Boolean = false,
        blockNetwork: Boolean = true,
        actions: @Composable () -> Unit = {},
    ): WebView {
        val loaded = CountDownLatch(1)
        val holder = AtomicReference<WebView>()
        val withEdu = if (html.contains("rikka-edu.min.js")) html
        else "<script src=\"${CARD_ASSET_BASE_URL}rikka-edu.min.js\"></script>\n$html"
        val doc = CardDocumentBuilder.buildDocument(
            withEdu,
            themeFor(dark),
            allowExternalResources = false,
        )
        setTestContent {
            TestEnv(dark = dark) {
                AndroidView(
                    modifier = Modifier.requiredSize(width = widthDp.dp, height = heightDp.dp).testTag("test-webview"),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.blockNetworkLoads = blockNetwork
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? {
                                    val url = request.url.toString()
                                    return when {
                                        CardLocalAssets.isLocalCardHost(url) ->
                                            CardLocalAssets.intercept(ctx, request) ?: CardLocalAssets.blockedResponse()
                                        url.startsWith("data:") || url.startsWith("blob:") -> null
                                        else -> CardLocalAssets.blockedResponse()
                                    }
                                }

                                override fun onPageFinished(view: WebView, url: String) {
                                    if (url != "about:blank") loaded.countDown()
                                }
                            }
                            holder.set(this)
                            loadDataWithBaseURL(CardDocumentBuilder.ORIGIN, doc, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { wv -> wv.destroy() },
                )
                actions()
            }
        }
        assertTrue("WebView page load timed out", loaded.await(15, TimeUnit.SECONDS))
        return holder.get()!!
    }

    @Test
    fun svgPickerResultOutlivesMenuAndCancelledCaptureRestoresControls() {
        val request = AtomicReference<Int?>(null)
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
            ) {
                request.set(requestCode)
            }
        }
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        var menuView by mutableStateOf<WebView?>(null)
        val wv = mountHtml("""
            <div id="root"></div>
            <script>RikkaEdu.graph('#root', {nodes:[{id:'a'},{id:'b'}],edges:[{from:'a',to:'b'}]});</script>
        """.trimIndent(), heightDp = 350) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                val export = rememberVisualSvgExport()
                menuView?.let { view ->
                    Column { VisualCardActions(view, false, {}, export) { menuView = null } }
                }
            }
        }
        compose.runOnUiThread { menuView = wv }
        val label = target.getString(R.string.table_chart_export_svg)
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText(label).fetchSemanticsNode() }.isSuccess }
        compose.onNodeWithText(label).performClick()
        compose.waitUntil(5000) { request.get() != null && menuView == null }
        compose.onNodeWithText(label).assertDoesNotExist()
        val output = File.createTempFile("batch10-save-", ".svg", target.cacheDir)
        compose.runOnUiThread { registry.dispatchResult(request.get()!!, Uri.fromFile(output)) }
        compose.waitUntil(5000) { output.readText().contains("</svg>") }
        val saved = output.readText()
        assertTrue(saved.contains("marker-end="))
        assertFalse(isStaticDiagramSvg(saved.replaceFirst("<svg ", "<svg onload='bad' ")))
        assertFalse(isStaticDiagramSvg(saved.replaceFirst("url(#", "url(https://example.invalid/#")))

        val styled = "!!document.querySelector('style[data-rikka-capture-clean]')"
        runBlocking {
            val capture = launch(Dispatchers.Main) { CardImageExporter.captureFullBitmap(wv).recycle() }
            withTimeout(5000) { while (eval(wv, styled) != "true") delay(5) }
            capture.cancelAndJoin()
            assertTrue(capture.isCancelled)
        }
        assertEquals("false", eval(wv, styled))
        assertEquals("true", eval(wv, "document.querySelector('.re-search').getBoundingClientRect().width > 0"))
    }

    @Test
    fun sankeyGeometryParallelZeroCycleAndFallback() {
        val html = """
            <div id="s1"></div>
            <div id="s2"></div>
            <div id="s3"></div>
            <div id="s4"></div>
            <div id="s5"></div>
            <script>
            RikkaEdu.sankey('#s1', {
              title: 'Flow Sample', unit: 'kg',
              nodes: [{id:'A',label:'源头 Alpha 超长中文标签用于验证省略号处理与展开详情'},{id:'B',label:'B'},{id:'C',label:'C'},{id:'D',label:'D'}],
              edges: [
                {from:'A',to:'B',weight:6,sourceRow:1},
                {from:'A',to:'C',weight:4,sourceRow:2},
                {from:'B',to:'D',weight:5,sourceRow:3}
              ],
              table: { headers: ['#','From','To','W'], rows: [['1','A','B','6'],['2','A','C','4'],['3','B','D','5']] }
            });
            RikkaEdu.sankey('#s2', {
              unit: 'kg',
              nodes: [{id:'A'},{id:'B'},{id:'C'},{id:'D'}],
              edges: [
                {from:'A',to:'B',weight:2,sourceRow:10},
                {from:'A',to:'B',weight:3,sourceRow:20},
                {from:'A',to:'C',weight:1},
                {from:'B',to:'D',weight:0}
              ]
            });
            RikkaEdu.sankey('#s3', {
              title: 'Cycle Flow',
              nodes: [{id:'A'},{id:'B'},{id:'C'}],
              edges: [{from:'A',to:'B',weight:1},{from:'B',to:'C',weight:1},{from:'C',to:'A',weight:1}],
              table: { headers: ['From','To','W'], rows: [['A','B','1'],['B','C','1'],['C','A','1']] }
            });
            RikkaEdu.sankey('#s4', {
              nodes: [{id:'A'},{id:'B'},{id:'C'}],
              edges: [{from:'A',to:'B',weight:2,unit:'kg'},{from:'B',to:'C',weight:3,unit:'s'}]
            });
            RikkaEdu.sankey('#s5', {
              nodes: [{id:'dup'},{id:'dup'}],
              edges: [{from:'dup',to:'dup',weight:1}]
            });
            </script>
        """.trimIndent()

        val wv = mountEdu(html)
        compose.waitUntil(10000) {
            eval(wv, "!!document.querySelector('#s1 svg') && !!document.querySelector('#s5 .re-card')") == "true"
        }

        val s1 = eval(wv, """
            (() => {
              const root = document.querySelector('#s1 .re-card');
              if (!root || root.dataset.kind !== 'sankey') return 'kind';
              const scale = parseFloat(root.querySelector('svg').dataset.sankeyScale);
              const links = root.querySelectorAll('path.re-sankey-link');
              if (links.length !== 3) return 'links=' + links.length;
              const ab = root.querySelector('path.re-sankey-link[data-rikka-from="A"][data-rikka-to="B"]');
              const ac = root.querySelector('path.re-sankey-link[data-rikka-from="A"][data-rikka-to="C"]');
              if (Math.abs(parseFloat(ab.getAttribute('stroke-width')) / scale - 6) > 1e-6) return 'ab-width';
              if (Math.abs(parseFloat(ac.getAttribute('stroke-width')) / scale - 4) > 1e-6) return 'ac-width';
              ab.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              const note = root.querySelector('.re-note');
              if (!note.textContent.includes('60%') || note.dataset.weight !== '6') return 'note=' + note.textContent;
              const bNode = root.querySelector('[data-rikka-node="B"]');
              bNode.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              if (note.dataset.nodeId !== 'B' || !note.textContent.includes('Inflow: 6 kg') ||
                  !note.textContent.includes('Outflow: 5 kg') || !/Difference.*: 1 kg/.test(note.textContent)) return 'bnote=' + note.textContent;
              const search = root.querySelector('.re-search');
              search.value = 'B'; search.dispatchEvent(new Event('input', {bubbles:true}));
              const dimmed = Array.from(root.querySelectorAll('.re-sankey-link')).filter(p => p.getAttribute('opacity') === '0.16').length;
              if (dimmed < 1) return 'search-dim=' + dimmed;
              search.value = ''; search.dispatchEvent(new Event('input', {bubbles:true}));
              if (root.querySelectorAll('.re-data-table tbody tr').length !== 3) return 'table-rows';
              if (document.documentElement.scrollWidth > window.innerWidth + 2) return 'overflow-x';
              return 'ok';
            })()
        """.trimIndent())
        assertEquals("ok", s1)

        val s2 = eval(wv, """
            (() => {
              const root = document.querySelector('#s2 .re-card');
              const links = root.querySelectorAll('path.re-sankey-link');
              if (links.length !== 2) return 'links=' + links.length;
              const ab = root.querySelector('path.re-sankey-link[data-rikka-from="A"][data-rikka-to="B"]');
              const ac = root.querySelector('path.re-sankey-link[data-rikka-from="A"][data-rikka-to="C"]');
              const ratio = parseFloat(ab.getAttribute('stroke-width')) / parseFloat(ac.getAttribute('stroke-width'));
              if (Math.abs(ratio - 5) > 1e-4) return 'ratio=' + ratio;
              if (root.querySelector('path.re-sankey-link[data-rikka-to="D"]')) return 'zero-drawn';
              ab.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              const note = root.querySelector('.re-note');
              if (!note.textContent.includes('Parts (2)') || note.dataset.sourceRows !== '10,20') return 'parts=' + note.textContent + '/' + note.dataset.sourceRows;
              if (!root.querySelector('.re-data-table').textContent.includes('Zero weight')) return 'zero-table';
              return 'ok';
            })()
        """.trimIndent())
        assertEquals("ok", s2)

        assertEquals("ok", eval(wv, """
            (() => {
              const root = document.querySelector('#s3 .re-card');
              if (root.dataset.status !== 'fallback' || root.dataset.reason !== 'cycle') return 'meta';
              const btn = root.querySelector('.re-open-relation');
              if (!btn) return 'no-open-btn';
              if (root.querySelectorAll('.re-data-table tbody tr').length !== 3) return 'cycle-table';
              btn.click();
              return document.querySelector('#s3 .re-card[data-kind="graph"] svg') ? 'ok' : 'no-graph';
            })()
        """.trimIndent()))

        assertEquals("ok", eval(wv, """
            (() => {
              const r4 = document.querySelector('#s4 .re-card');
              if (r4.dataset.status !== 'fallback' || r4.dataset.reason !== 'mixed-unit') return 's4=' + r4.dataset.reason;
              if (r4.querySelectorAll('.re-data-table tbody tr').length !== 2) return 's4-rows';
              const r5 = document.querySelector('#s5 .re-card');
              if (r5.dataset.status !== 'fallback' || r5.dataset.reason !== 'duplicate-id') return 's5=' + r5.dataset.reason;
              return 'ok';
            })()
        """.trimIndent()))

        val frame = runBlocking { captureVisualFrame(wv, true) }
        assertTrue("Expected reader labels, got ${frame.labels.size}", frame.labels.isNotEmpty())
        val labelIds = frame.labels.map { it.id }.toSet()
        assertTrue(labelIds.any { it.startsWith("0:") })
        assertTrue(labelIds.any { it.startsWith("1:") })
        assertTrue(frame.edges.isNotEmpty())
        assertTrue("Reader edges must resolve within their own SVG: " + frame.edges.map { "${it.from}->${it.to}:${it.points.size}" },
            frame.edges.all { it.from in labelIds && it.to in labelIds && it.points.size == 13 })
        frame.bitmap.recycle()

        val clean = runBlocking { CardImageExporter.exportCleanSvg(wv) }
        assertNotNull(clean)
        assertTrue(clean!!.startsWith("<?xml"))
        assertFalse(clean.lowercase().contains("<script"))
        assertFalse(clean.contains("re-no-print"))
        assertFalse(clean.contains("type=\"search\""))
        assertFalse(clean.contains("opacity=\"0.3\""))

        val bmp = runBlocking { CardImageExporter.captureFullBitmap(wv) }
        savePng("sankey-light", bmp)
        assertTrue("Expected clean export style removed and search restored", eval(wv, "String(!document.querySelector('style[data-rikka-capture-clean]') && document.querySelector('#s1 .re-search').getBoundingClientRect().width > 0)") == "true")

        val tickHtml = "<div id='t'></div><script>window.__ticks=0;setInterval(function(){window.__ticks++;},50);</script>"
        val loaded = CountDownLatch(1)
        val cardRef = AtomicReference<CardWebView>()
        setTestContent {
            TestEnv {
                AndroidView(
                    modifier = Modifier.requiredSize(320.dp, 240.dp),
                    factory = { ctx ->
                        CardWebView(
                            context = ctx,
                            rawHtml = tickHtml,
                            initialTheme = CardExportSnapshots.defaultTheme(),
                            allowExternalResources = false,
                        ).also { card ->
                            card.onPageLoaded = { loaded.countDown() }
                            cardRef.set(card)
                        }.view
                    },
                    onRelease = { cardRef.getAndSet(null)?.dispose() },
                )
            }
        }
        assertTrue("Timer card load timed out", loaded.await(12, TimeUnit.SECONDS))
        compose.waitUntil(5000) { ((eval(cardRef.get()!!.view, "window.__ticks || 0").toIntOrNull() ?: 0) > 1) }
        compose.runOnUiThread { cardRef.get()!!.pause() }
        Thread.sleep(250)
        val t2 = eval(cardRef.get()!!.view, "window.__ticks || 0").toIntOrNull() ?: 0
        Thread.sleep(350)
        val t3 = eval(cardRef.get()!!.view, "window.__ticks || 0").toIntOrNull() ?: 0
        compose.runOnUiThread { cardRef.get()!!.resume() }
        compose.waitUntil(5000) { ((eval(cardRef.get()!!.view, "window.__ticks || 0").toIntOrNull() ?: 0) > t3) }
        val t4 = eval(cardRef.get()!!.view, "window.__ticks || 0").toIntOrNull() ?: 0
        assertTrue("Paused ticks must freeze and resume afterwards: $t2,$t3,$t4", t3 - t2 <= 1 && t4 > t3)
        compose.runOnUiThread { cardRef.getAndSet(null)?.dispose() }
    }

    @Test
    fun treemapAreasDrillBreadcrumbsAndCleanExports() {
        val html = """
            <div id="tm"></div>
            <script>
            RikkaEdu.treemap('#tm', {
              title: '产品构成', unit: '件',
              nodes: [
                {id:'root', parentId:null, label:'全部产品'},
                {id:'a', parentId:'root', label:'产品线 A（长中文标签用于测试截断后详情完整展示）'},
                {id:'a1', parentId:'a', label:'基础版', weight:2, sourceRow:3},
                {id:'a2', parentId:'a', label:'专业版', weight:3, sourceRow:4},
                {id:'b', parentId:'root', label:'产品线 B', weight:5, sourceRow:5},
                {id:'z', parentId:'a', label:'零权子项', weight:0, sourceRow:6}
              ]
            });
            </script>
        """.trimIndent()
        val wv = mountHtml(html, widthDp = 340, heightDp = 780)
        compose.waitUntil(8000) { eval(wv, "!!document.querySelector('#tm .re-treemap-rect')") == "true" }

        assertEquals("ok", eval(wv, """
            (() => {
              const root = document.querySelector('#tm .re-card');
              const ra = root.querySelector('[data-rikka-node="a"] .re-treemap-rect');
              const rb = root.querySelector('[data-rikka-node="b"] .re-treemap-rect');
              if (!ra || !rb) return 'missing-ab';
              const areaA = ra.getBBox().width * ra.getBBox().height;
              const areaB = rb.getBBox().width * rb.getBBox().height;
              if (Math.abs(areaA - areaB) / areaB > 0.02) return 'area-ratio=' + (areaA/areaB);
              if (root.dataset.path !== '' || root.dataset.viewTotal !== '10') return 'root-meta=' + root.dataset.path + '/' + root.dataset.viewTotal;
              if (!root.querySelector('.re-treemap-reset').disabled) return 'reset-not-disabled';
              const ga = root.querySelector('[data-rikka-node="a"]');
              ga.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', bubbles:true}));
              if (root.dataset.path !== 'a' || root.dataset.viewTotal !== '5') return 'after-drill=' + root.dataset.path + '/' + root.dataset.viewTotal;
              if (!root.querySelector('svg').dataset.pathLabel.includes('产品线 A')) return 'caption-path';
              if (!root.querySelector('.re-path-caption').textContent.includes('Total') || !root.querySelector('.re-path-caption').textContent.includes('5')) return 'caption-total';
              if (root.querySelector('.re-treemap-reset').disabled) return 'reset-still-disabled';
              const zInList = !!root.querySelector('.re-side-item[data-node-id="z"]');
              const zRect = root.querySelector('[data-rikka-node="z"] .re-treemap-rect');
              if (!zInList && !zRect) return 'zero-missing-everywhere';
              root.querySelectorAll('.re-crumb')[0].click();
              if (root.dataset.path !== '' || !root.querySelector('.re-treemap-reset').disabled) return 'crumb-back-failed';
              return 'ok';
            })()
        """.trimIndent()))

        eval(wv, "document.querySelector('#tm [data-rikka-node=\"a\"]').dispatchEvent(new MouseEvent('click', {bubbles:true})); 'done'")
        compose.waitUntil(5000) { eval(wv, "document.querySelector('#tm .re-card').dataset.path") == "a" }

        val svg = runBlocking { CardImageExporter.exportCleanSvg(wv) }
        assertNotNull(svg)
        assertTrue("clean SVG must carry path and total caption", svg!!.contains("Total") && svg.contains("5"))
        assertFalse(svg.contains("re-breadcrumb"))
        assertFalse(svg.contains("<input"))
        assertFalse(svg.contains("<script"))
        assertTrue(svg.contains("xmlns=\"http://www.w3.org/2000/svg\""))

        val bmp = runBlocking { CardImageExporter.captureFullBitmap(wv) }
        assertTrue(bmp.width > 100 && bmp.height > 100)
        assertTrue(distinctColors(bmp) > 5)
        savePng("treemap-drill-clean", bmp)
        assertEquals("true", eval(wv, "String(!document.querySelector('style[data-rikka-capture-clean]') && document.querySelector('#tm .re-card').dataset.path === 'a')"))

        val frame = runBlocking { captureVisualFrame(wv, true) }
        assertTrue(frame.labels.isNotEmpty())
        savePng("treemap-reader-view", frame.bitmap)
    }

    @Test
    fun twoNetworksIsolationGroupsKeyboardAndCatalogSamples() {
        val html = """
            <div id="g1"></div>
            <div id="g2"></div>
            <div id="mm"></div>
            <div id="gn"></div>
            <script>
            RikkaEdu.graph('#g1', {
              title: 'G1', directed: true, layout: 'auto',
              groups: [{id:'core', label:'Core'}, {id:'edge', label:'Edge'}],
              nodes: [
                {id:'a', label:'Alpha', group:'core'},
                {id:'b', label:'Beta', group:'core'},
                {id:'c', label:'同名节点', group:'edge'},
                {id:'d', label:'同名节点', group:'edge'},
                {id:'iso', label:'Isolated', group:'edge'}
              ],
              edges: [
                {from:'a', to:'b', label:'ab-1'},
                {from:'a', to:'b', label:'ab-2'},
                {from:'b', to:'c', label:'bc'},
                {from:'c', to:'a', label:'ca'},
                {from:'d', to:'d', label:'self', bidirectional:true}
              ]
            });
            RikkaEdu.graph('#g2', {
              title: 'G2', directed: false, layout: 'auto',
              nodes: [{id:'x', label:'X'},{id:'y', label:'Y'}],
              edges: [{from:'x', to:'y'}, {from:'y', to:'x', directed:true}]
            });
            RikkaEdu.mindmap('#mm', {
              layout: 'right',
              root: { label: 'Root', children: [{ id: 'm1', label: 'Branch1', children: [{ label: 'Leaf' }] }, { label: 'Branch2' }] }
            });
            RikkaEdu.gantt('#gn', {
              unit: 'd',
              tasks: [{ id: 't1', label: 'Design', start: 0, end: 3 }, { id: 't2', label: 'Build', start: 3, end: 5, dependsOn: ['t1'] }]
            });
            </script>
        """.trimIndent()
        val wv = mountEdu(html, widthDp = 360, heightDp = 1100)
        compose.waitUntil(10000) {
            eval(wv, "!!document.querySelector('#g1 svg') && !!document.querySelector('#g2 svg')") == "true"
        }

        assertEquals("ok", eval(wv, """
            (() => {
              const r1 = document.querySelector('#g1 .re-card');
              const r2 = document.querySelector('#g2 .re-card');
              if (r1.dataset.layout !== 'group' && r1.dataset.layout !== 'circular') return 'layout=' + r1.dataset.layout;
              if (r1.dataset.directed !== 'true' || r2.dataset.directed !== 'false') return 'directed-meta';
              const e2 = r2.querySelector('path[data-rikka-from="x"]');
              if (!e2 || e2.hasAttribute('marker-end')) return 'g2-undirected-arrow';
              if (!r2.querySelector('.re-adj-table').textContent.includes('→ X')) return 'mixed-direction';
              const exported = new DOMParser().parseFromString(RikkaEdu.exportSvg('#g1'), 'image/svg+xml');
              const markerId = exported.querySelector('marker')?.id;
              if (!markerId || exported.querySelector('[marker-end]')?.getAttribute('marker-end') !== 'url(#' + markerId + ')') return 'lost-marker';
              const initial = r1.querySelector('svg').getAttribute('viewBox');
              r1.querySelector('[data-layout="circular"]').click();
              const bounds = r1.querySelector('svg').getAttribute('data-rikka-bounds');
              if (bounds === initial || bounds !== r1.querySelector('svg').getAttribute('viewBox')) return 'stale-bounds';
              r1.querySelector('[data-layout="auto"]').click();
              const abPaths = r1.querySelectorAll('path[data-rikka-from="a"][data-rikka-to="b"]');
              if (abPaths.length !== 2 || abPaths[0].getAttribute('d') === abPaths[1].getAttribute('d')) return 'parallel';
              const selfPath = r1.querySelector('path[data-rikka-from="d"][data-rikka-to="d"]');
              if (!selfPath || selfPath.getAttribute('d').trim().split(/\s+/).length < 2) return 'self-loop';

              const ga = r1.querySelector('[data-rikka-node="a"]');
              ga.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              if (!r1.querySelectorAll('path[opacity="0.22"]').length) return 'g1-dim-edges';
              if (!r1.querySelectorAll('[data-rikka-node][opacity="0.35"]').length) return 'g1-dim-nodes';
              if (r2.querySelectorAll('[data-rikka-node][opacity="0.35"], path[opacity="0.22"]').length !== 0) return 'g2-leaked-highlight';
              if (r1.querySelectorAll('.re-adj-table tbody tr').length !== 5) return 'adj-rows';

              const edgeBtn = r1.querySelector('.re-group-filter[data-group="edge"]');
              edgeBtn.click();
              if (edgeBtn.getAttribute('aria-pressed') !== 'false') return 'group-aria';
              if (r1.querySelector('[data-rikka-node="c"]') || r1.querySelector('[data-rikka-node="iso"]')) return 'group-not-hidden';
              if (r1.querySelectorAll('.re-adj-table tbody tr').length !== 2) return 'adj-not-updated';
              edgeBtn.click();
              if (!r1.querySelector('[data-rikka-node="c"]')) return 'group-restore';

              const iso = r1.querySelector('[data-rikka-node="iso"]');
              iso.focus();
              iso.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', bubbles:true}));
              if (!r1.querySelectorAll('[data-rikka-node][opacity="0.35"]').length) return 'kb-enter';
              r1.querySelector('svg').dispatchEvent(new MouseEvent('click', {bubbles:true}));

              const s = r1.querySelector('.re-search');
              s.value = '同名'; s.dispatchEvent(new Event('input', {bubbles:true}));
              if (!r1.querySelector('[data-rikka-node="c"]')) return 'search-removed-c';
              s.value = 'zzzz-not-found'; s.dispatchEvent(new Event('input', {bubbles:true}));
              if (r1.querySelectorAll('[data-rikka-node][opacity="0.35"]').length !== 5) return 'search-dim';
              s.value = ''; s.dispatchEvent(new Event('input', {bubbles:true}));

              const b1 = Array.from(document.querySelectorAll('#mm svg g')).find(g => g.textContent.includes('Branch1'));
              const rectsBefore = document.querySelectorAll('#mm svg rect').length;
              b1.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              if (document.querySelectorAll('#mm svg rect').length >= rectsBefore) return 'mindmap-collapse';
              if (document.querySelectorAll('#gn svg rect').length < 2) return 'gantt';
              return 'ok';
            })()
        """.trimIndent()))

        assertEquals("fallback:budget", eval(wv, """
            (() => {
              const div = document.createElement('div'); document.body.appendChild(div);
              const nodes = Array.from({length: 101}, (_, i) => ({id: 'n' + i}));
              RikkaEdu.graph(div, { nodes, edges: [] });
              const card = div.querySelector('.re-card');
              if (card.querySelectorAll('.re-node-table tbody tr').length !== nodes.length) return 'lost-nodes';
              return card.dataset.status + ':' + card.dataset.reason;
            })()
        """.trimIndent()))

        for ((id, kind) in listOf(
            "edu_graph" to "graph",
            "edu_sankey" to "sankey",
            "edu_treemap" to "treemap",
            "edu_relation_network" to "graph",
        )) {
            val sample = VisualCapabilityCatalog.items.single { it.id == id }.sampleContent
            val wvSample = mountHtml(sample, widthDp = 360, heightDp = 900)
            compose.waitUntil(10000) {
                eval(wvSample, "!!document.querySelector('.re-card[data-kind=\"$kind\"] svg')") == "true"
            }
            assertEquals("null", eval(wvSample, "String(document.querySelector('.re-card') && document.querySelector('.re-card').getAttribute('data-status'))"))
            val frame = runBlocking { captureVisualFrame(wvSample, true) }
            assertTrue("$id should produce reader labels", frame.labels.isNotEmpty())
            frame.bitmap.recycle()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun noJsStaticFallbackAndOfflineInlineHtml() {
        val table = parseMarkdown("| Source | Target | Flow |\n|---|---|---|\n|A|B|6|\n|A|C|4|\n|B|D|5|")
            .blocks.filterIsInstance<Table>().single()
        val cfg = TableRelationConfig(kind = TableRelationKind.Sankey, sourceCol = 0, targetCol = 1, weightCol = 2)
        val res = mapTableToRelation(table, cfg, RelationSpecLabels("离线流向", "总览", "邻接表"))
        assertEquals(RelationMapStatus.Ready, res.status)
        val matrix = res.statusMatrix("状态") { "有效" }
        val fragment = buildRelationInteractiveHtml(TableRelationKind.Sankey, res.specWithTable(matrix.first, matrix.second)!!, matrix.first, matrix.second)
        val doc = CardDocumentBuilder.buildDocument(fragment, CardExportSnapshots.defaultTheme(), allowExternalResources = false)
        val offline = inlineCardLocalAssets(doc) { path ->
            runCatching { target.assets.open("cards/$path").use { it.readBytes() } }.getOrNull()
        }
        assertFalse(offline.contains("<script src="))
        assertTrue(offline.contains("<table") && offline.contains("RikkaEdu"))

        val noJsLatch = CountDownLatch(1)
        val noJsRef = AtomicReference<WebView>()
        setTestContent {
            TestEnv {
                AndroidView(
                    modifier = Modifier.requiredSize(width = 340.dp, height = 700.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = false
                            settings.blockNetworkLoads = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                    val url = request.url.toString()
                                    return if (url.startsWith("data:") || url.startsWith("blob:")) null
                                    else CardLocalAssets.blockedResponse()
                                }

                                override fun onPageFinished(view: WebView, url: String) {
                                    if (url != "about:blank") noJsLatch.countDown()
                                }
                            }
                            noJsRef.set(this)
                            loadDataWithBaseURL(CardDocumentBuilder.ORIGIN, offline, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { wv -> wv.destroy() },
                )
            }
        }
        assertTrue(noJsLatch.await(10, TimeUnit.SECONDS))
        Thread.sleep(400)
        val noJsWv = noJsRef.get()!!
        compose.waitUntil(5000) { noJsWv.width > 10 && noJsWv.height > 10 }
        val candidate = Bitmap.createBitmap(noJsWv.width, noJsWv.height, Bitmap.Config.ARGB_8888)
        var hasText = false
        val drawDeadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < drawDeadline && !hasText) {
            compose.runOnUiThread {
                candidate.eraseColor(Color.WHITE)
                noJsWv.draw(Canvas(candidate))
            }
            hasText = hasDarkOnLight(candidate)
            if (!hasText) Thread.sleep(200)
        }
        savePng("no-js-static-table", candidate)
        assertTrue("No-JS fallback page should paint dark table text on light background", hasText)
        assertTrue("No-JS static table must render the Source column header", findMatchCount(noJsWv, "Source") > 0)
        assertEquals(0, findMatchCount(noJsWv, "ERR_HTTP"))

        val inlinedHolder = AtomicReference<WebView>()
        val inlinedLatch = CountDownLatch(1)
        setTestContent {
            TestEnv {
                AndroidView(
                    modifier = Modifier.requiredSize(width = 360.dp, height = 800.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.blockNetworkLoads = true
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (url != "about:blank") inlinedLatch.countDown()
                                }
                            }
                            inlinedHolder.set(this)
                            loadDataWithBaseURL(CardDocumentBuilder.ORIGIN, offline, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { wv -> wv.destroy() },
                )
            }
        }
        assertTrue(inlinedLatch.await(10, TimeUnit.SECONDS))
        compose.waitUntil(10000) {
            eval(inlinedHolder.get()!!, "!!document.querySelector('#table-relation-root .re-card[data-kind=\"sankey\"] svg')") == "true"
        }
        assertEquals("3", eval(inlinedHolder.get()!!, "String(document.querySelectorAll('#table-relation-root .re-sankey-link').length)"))
    }

    @Test
    fun tableEntryRequiresExplicitRolesAndConvertsSankeyAndCycle() {
        val md = "| 来源 | 去向 | 权重 |\n|---|---|---|\n|A|B|6|\n|A|C|2|\n|B|D|5|\n|A|B|2|" +
            "\n\n| 环源 | 环去向 | 环权重 (kg) |\n|---|---|---|\n|P|Q|1|\n|Q|P|1|"
        assertEquals(2, parseMarkdown(md).blocks.filterIsInstance<Table>().size)

        setTestContent {
            TestEnv {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    RenderMarkdownBlock(content = md, streaming = false)
                }
            }
        }
        compose.waitUntil(8000) { compose.onAllNodesWithTag("table-relation-entry").fetchSemanticsNodes().size == 2 }
        compose.onAllNodesWithTag("table-relation-entry")[0].performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("table-relation-sheet").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("table-relation-preview-card").assertDoesNotExist()
        compose.onNodeWithTag("table-relation-convert").performScrollTo().assertIsNotEnabled()

        fun pick(tag: String, optionTag: String) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(optionTag).performScrollTo().performClick()
            compose.waitForIdle()
        }
        pick("table-relation-source-col", "table-relation-source-col-option-0")
        pick("table-relation-target-col", "table-relation-target-col-option-1")
        pick("table-relation-weight-col", "table-relation-weight-col-option-2")
        compose.onNodeWithTag("table-relation-preview-card").assertDoesNotExist()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitUntil(8000) {
            runCatching { compose.onAllNodesWithTag("table-relation-sheet").fetchSemanticsNodes().isEmpty() }.getOrDefault(true)
        }

        val sankeyTable: Table = parseMarkdown("| 来源 | 去向 | 权重 |\n|---|---|---|\n|A|B|6|\n|A|C|2|\n|B|D|5|\n|A|B|2|")
            .blocks.filterIsInstance<Table>().single()
        var previewWv by mutableStateOf<WebView?>(null)
        setTestContent {
            TestEnv {
                TableRelationSheet(
                    table = sankeyTable,
                    onPreviewWebViewChanged = { wv -> if (wv != null) previewWv = wv },
                ) {}
            }
        }
        compose.onNodeWithTag("table-relation-preview-card").assertDoesNotExist()
        pick("table-relation-source-col", "table-relation-source-col-option-0")
        pick("table-relation-target-col", "table-relation-target-col-option-1")
        pick("table-relation-weight-col", "table-relation-weight-col-option-2")
        compose.onNodeWithTag("table-relation-preview-card").assertDoesNotExist()
        compose.onNodeWithTag("table-relation-convert").performScrollTo().performClick()
        compose.onNodeWithTag("table-relation-preview-card").performScrollTo().assertIsDisplayed()
        compose.waitUntil(10000) {
            previewWv?.let { wv ->
                runCatching { eval(wv, "String(document.querySelectorAll('.re-sankey-link').length)") }.getOrNull()
            } == "3"
        }
        val svgInfo = eval(previewWv!!, """
            (() => {
              const ab = document.querySelector('path.re-sankey-link[data-rikka-from="A"][data-rikka-to="B"]');
              ab.dispatchEvent(new MouseEvent('click', {bubbles:true}));
              const note = document.querySelector('.re-note');
              return note.textContent + '|' + note.dataset.weight + '|' + note.dataset.sourceRows;
            })()
        """.trimIndent())
        assertTrue(
            "parallel merge share shown, got $svgInfo",
            svgInfo.contains("80%") && svgInfo.contains("Parts (2)") && svgInfo.endsWith("|8|1,4"),
        )
        assertEquals(5, buildMarkdownTableCsv(sankeyTable).trim().lines().size)

        val cycleTable: Table = parseMarkdown("| 环源 | 环去向 | 环权重 (kg) |\n|---|---|---|\n|P|Q|1|\n|Q|P|1|")
            .blocks.filterIsInstance<Table>().single()
        previewWv = null
        setTestContent {
            TestEnv(dark = true) {
                TableRelationSheet(
                    table = cycleTable,
                    onPreviewWebViewChanged = { wv -> if (wv != null) previewWv = wv },
                ) {}
            }
        }
        pick("table-relation-source-col", "table-relation-source-col-option-0")
        pick("table-relation-target-col", "table-relation-target-col-option-1")
        pick("table-relation-weight-col", "table-relation-weight-col-option-2")
        compose.onNodeWithTag("table-relation-convert").performScrollTo().performClick()
        compose.onNodeWithTag("table-relation-open-network").performScrollTo().assertIsDisplayed()
        compose.waitUntil(10000) {
            previewWv?.let { wv ->
                runCatching { eval(wv, "!!document.querySelector('.re-open-relation')") }.getOrNull()
            } == "true"
        }
        compose.onNodeWithTag("table-relation-open-network").performScrollTo().performClick()
        compose.waitUntil(10000) {
            previewWv?.let { wv ->
                runCatching { eval(wv, "!!document.querySelector('.re-card[data-kind=\"graph\"] svg')") }.getOrNull()
            } == "true"
        }
        assertEquals("true", eval(previewWv!!, "document.querySelector('svg').textContent.includes('1 kg')"))
        compose.onNodeWithTag("table-relation-export-menu").performScrollTo().performClick()
        compose.onNodeWithText(target.getString(R.string.table_chart_share_svg)).assertExists()
        // Dispose the sheet and its popup together. Espresso targets the unfocused activity below them.
        setTestContent {}
    }

    @Test
    fun tableEntryInvalidRowsShowsFullStatusTableWithoutPartialGraph() {
        val md = "| S | T | W |\n|---|---|---|\n|A|B|6|\n|A|C|-2|\n|B|D|5|"
        val table: Table = parseMarkdown(md).blocks.filterIsInstance<Table>().single()
        var previewWv by mutableStateOf<WebView?>(null)
        compose.setContent {
            TestEnv(dark = true) {
                TableRelationSheet(
                    table = table,
                    onPreviewWebViewChanged = { previewWv = it },
                ) {}
            }
        }
        compose.onNodeWithTag("table-relation-preview-card").assertDoesNotExist()
        fun pick(tag: String, optionTag: String) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(optionTag).performScrollTo().performClick()
            compose.waitForIdle()
        }
        pick("table-relation-source-col", "table-relation-source-col-option-0")
        pick("table-relation-target-col", "table-relation-target-col-option-1")
        pick("table-relation-weight-col", "table-relation-weight-col-option-2")
        compose.onNodeWithTag("table-relation-convert").performScrollTo().performClick()
        compose.onNodeWithTag("table-relation-preview-card").performScrollTo().assertIsDisplayed()
        compose.waitUntil(10000) { previewWv != null }
        compose.waitUntil(10000) {
            previewWv?.let { eval(it, "String(document.querySelectorAll('.re-relation-static tbody tr').length)") } == "3"
        }
        assertEquals("0", eval(previewWv!!, "String(document.querySelectorAll('svg').length)"))
        assertEquals("0", eval(previewWv!!, "String(document.querySelectorAll('body script').length)"))
        assertEquals("undefined", eval(previewWv!!, "typeof window.RikkaEdu"))
        val bodyText = eval(previewWv!!, "document.querySelector('table').textContent")
        assertTrue("full rows and reasons present: $bodyText", bodyText.contains("1") && bodyText.contains("3") && bodyText.contains("-2"))

        assertEquals(4, buildMarkdownTableCsv(table).trim().lines().size)
    }

    @Test
    fun narrowDarkLandscapeAndRestoreRenderCleanly() {
        val html = """
            <div id="sk"></div>
            <div id="tm2"></div>
            <script>
            RikkaEdu.sankey('#sk', {
              title: '窄屏中文标签桑基图', unit: '千瓦时',
              nodes: [
                {id:'s1', label:'超长的中国西北风电基地名称测试省略'},
                {id:'m1', label:'特高压直流输电通道一号'},
                {id:'m2', label:'特高压交流环网二号'},
                {id:'e1', label:'东部沿海负荷中心'}
              ],
              edges: [
                {from:'s1',to:'m1',weight:60},{from:'s1',to:'m2',weight:40},{from:'m1',to:'e1',weight:55}
              ]
            });
            RikkaEdu.treemap('#tm2', {
              title: '窄屏矩形树图',
              nodes: [
                {id:'r', parentId:null, label:'根'},
                {id:'c1', parentId:'r', label:'超长分组甲', weight:7},
                {id:'c2', parentId:'r', label:'超长分组乙', weight:3}
              ]
            });
            </script>
        """.trimIndent()

        val narrowWv = mountEdu(html, widthDp = 260, heightDp = 900, dark = true)
        compose.waitUntil(10000) {
            eval(narrowWv, "!!document.querySelector('#sk svg') && !!document.querySelector('#tm2 svg')") == "true"
        }
        assertEquals("true", eval(narrowWv, "String(document.documentElement.scrollWidth <= window.innerWidth + 2)"))
        val shotNarrow = runBlocking { CardImageExporter.captureFullBitmap(narrowWv) }
        assertTrue(distinctColors(shotNarrow) > 6)
        savePng("narrow-dark", shotNarrow)

        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(8000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        val landWv = mountHtml(html, widthDp = 640, heightDp = 420, dark = true)
        compose.waitUntil(10000) {
            eval(landWv, "!!document.querySelector('#sk svg') && !!document.querySelector('#tm2 svg')") == "true"
        }
        val landBmp = runBlocking { CardImageExporter.captureFullBitmap(landWv) }
        savePng("landscape-dark", landBmp)
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        Thread.sleep(500)

        compose.activityRule.scenario.recreate()
        slotHostActivity = null
        Thread.sleep(500)
        setTestContent {
            TestEnv {
                RenderMarkdownBlock(
                    content = "| From | To | W |\n|---|---|---|\n|A|B|6|\n|A|C|4|",
                    streaming = false,
                )
            }
        }
        compose.waitUntil(8000) { compose.onAllNodesWithTag("table-relation-entry").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("table-relation-entry").assertIsDisplayed()
        savePng("restored-markdown-entry", compose.onRoot().captureToImage().asAndroidBitmap())
    }
}
