package app.androidrik.rikkahub

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.platform.ComposeView
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardWebView
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.charts.ChartWebDocument
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels

/** A single synthetic chart at a time. This file is never included in normal app variants. */
class ChartComparisonActivity : ComponentActivity() {
    private val stage by lazy { FrameLayout(this) }
    private var card: CardWebView? = null
    private var index = 0
    private val fixtures = listOf(
        """{"style":"line","x_axis":{"data":["A","B","C"]},"series":[{"values":[1,3,2]}]}""",
        """{"style":"bar","series":[{"name":"A","values":[-1,3,2]},{"name":"B","values":[1,2,4]}]}""",
        """{"style":"scatter","x_axis":{"scale":"log"},"series":[{"points":[{"x":1,"y":2},{"x":100,"y":3}]}]}""",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(stage)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stage.post { mount() }
    }

    private fun mount() {
        if (isDestroyed || isFinishing) return
        stage.removeAllViews()
        card?.dispose()
        card = null
        val sample = index
        if (sample == 48) {
            Log.i("ChartC1", "completed")
            finish()
            return
        }
        val web = (sample % 2 == 1) xor intent.getBooleanExtra("webFirst", false)
        val dark = (sample / 6) % 2 == 1
        val width = if ((sample / 12) % 2 == 0) stage.width else (280 * resources.displayMetrics.density).toInt()
        val params = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        val raw = fixtures[(sample / 2) % fixtures.size]
        val start = SystemClock.elapsedRealtimeNanos()
        val model = requireNotNull(ChartModel.fromJson(kotlinx.serialization.json.Json.parseToJsonElement(raw)))
        fun done(ok: Boolean) {
            if (index != sample || isDestroyed) return
            val ms = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
            Log.i("ChartC1", "sample=$sample web=$web type=${model.style.wireName} width=$width dark=$dark ms=$ms ok=$ok")
            index++
            stage.postDelayed({ mount() }, 200)
        }
        stage.postDelayed({ done(false) }, 5000)
        if (!web) {
            val native = ComposeView(this)
            native.setContent {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    ChartCard(model)
                }
            }
            stage.addView(native, params)
            native.viewTreeObserver.registerFrameCommitCallback { stage.post { done(native.height > 0) } }
        } else {
            val light = CardExportSnapshots.defaultTheme()
            val theme = if (!dark) light else light.copy(dark = true, colors = light.colors + mapOf(
                "--md-on-surface" to "#eeeeee", "--md-surface-container-low" to "#202124",
                "--md-surface-container-high" to "#37383a", "--md-primary" to "#bbcafa",
                "--md-outline-variant" to "#555555",
            ))
            val body = ChartWebDocument(model, ChartWebLabels.from(this)).body()
            val host = CardWebView(this, body, theme, allowExternalResources = false)
            card = host
            params.height = (460 * resources.displayMetrics.density).toInt()
            stage.addView(host.view, params)
            host.onCrash = { done(false) }
            fun awaitReady() {
                if (index != sample || isDestroyed) return
                host.view.evaluateJavascript(
                    "window.RikkaCard || window.TavernHelper ? 'failed' : (document.body.dataset.chart || 'waiting')"
                ) { ready ->
                    if (ready == "\"waiting\"") {
                        stage.postDelayed({ awaitReady() }, 16)
                    } else if (index == sample && !isDestroyed) {
                        host.view.postVisualStateCallback(sample.toLong(), object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (index == sample && !isDestroyed) {
                                    host.view.viewTreeObserver.registerFrameCommitCallback {
                                        stage.post { done(ready == "\"ready\"") }
                                    }
                                    host.view.invalidate()
                                }
                            }
                        })
                    }
                }
            }
            host.onPageLoaded = ::awaitReady
        }
    }

    override fun onDestroy() {
        card?.dispose()
        super.onDestroy()
    }
}
