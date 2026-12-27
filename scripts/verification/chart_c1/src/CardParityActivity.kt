package app.androidrik.rikkahub

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.view.allViews
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.cards.*
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.uuid.Uuid

/** Synthetic only. No intent-provided HTML, app storage, network or chat bridge. */
class CardParityActivity : ComponentActivity() {
    private fun library(file: String) = """<script src="$CARD_ASSET_BASE_URL$file"></script>"""
    private fun fixture(libs: String, js: String) =
        """<style>html,body{background:var(--rikka-background)}</style><div id="root"></div>$libs<script>const el=document.getElementById('root');$js
        document.body.dataset.pass=el.querySelector('svg') && !el.querySelector('code') ? 'yes':'no'</script>"""

    private val examples by lazy {
        val geo = library("rikka-geo.min.js")
        val chem = library("smiles-drawer.min.js") + library("rikka-chem.min.js")
        val math = """<link rel="stylesheet" href="${CARD_ASSET_BASE_URL}katex.min.css">""" + library("katex.min.js")
        val board = "const b=RikkaGeo.board(el,{viewBox:[-3,-2,3,2]});"
        listOf(
            fixture(library("rikka-plot.min.js"), """
                RikkaPlot.plot(el,{xDomain:[-1,4],yDomain:[-2,2],series:[{type:'fn',fn:Math.sin,
                shadeTo:'xAxis',shadeDomain:[0,Math.PI],shadeOpacity:.31,dashed:true}],annotations:[{x:1.57,y:1,text:'peak'}]});
            """),
            fixture(geo,board + """
                const c=b.circle([0,0],1);
                for(const p of RikkaGeo.tangentPoints([2,0],c)){
                  b.point(p); b.segment([0,0],p); b.segment([2,0],p); b.rightAngle([0,0],p,[2,0]);
                }
            """),
            fixture(geo,board + """
                b.polygon([[-2,-1],[2,-1],[2,1]],{fillOpacity:.2});
                b.vector([0,0],[0,-1.5],{label:'mg',anchor:'e'}); b.arrow([0,0],[-.6,1.2],{label:'N'});
            """),
            fixture(geo + math,board + """
                b.circle([0,0],1.4);b.segment([0,0],[1.4,0]);b.label([.7,0],'r^2',{tex:true,anchor:'s'});
                if(!el.querySelector('.katex'))throw Error('Missing math');
            """),
            fixture(chem,"RikkaChem.draw(el,'c1ccccc1');"),
            fixture(chem,"RikkaChem.draw(el,'C[C@H](O)C(=O)O');"),
            fixture(chem,"RikkaChem.draw(el,'C1CC2CCC1C2');"),
            fixture(chem,"RikkaChem.draw(el,'CCO.CC(=O)O>>CCOC(=O)C.O');"),
            fixture(chem,"for(let i=0;i<2;i++)RikkaChem.draw(el.appendChild(document.createElement('div')),'CCO>>CC=O');"),
            fixture(chem,"RikkaChem.draw(el,'bad?');if(!el.querySelector('code'))throw Error('No fallback');"),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val index = remember { mutableIntStateOf(0) }
            CompositionLocalProvider(LocalSettings provides remember { Settings() }, LocalToaster provides rememberToasterState()) {
                MaterialTheme {
                    key(index.intValue) {
                        val i = index.intValue
                        val html = examples[i]
                        val id = remember { Uuid.random() }
                        val list = rememberLazyListState()
                        HtmlCardHost("fixture-$i", false, 1, list, keyToMessageId = mapOf("row" to id),
                            orderedMessageIds = listOf(id)) {
                            LazyColumn(state = list, modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                                item(key = "row") { ChatCardBlock("piece", id, html) }
                            }
                        }
                    }
                    LaunchedEffect(Unit) {
                        for ((i, html) in examples.withIndex()) {
                            index.intValue = i
                            delay(350)
                            val success = withTimeoutOrNull(5000L) {
                                while (!ready(i)) delay(80)
                                true
                            } == true
                            for (dark in listOf(false,true)) {
                                val theme = if (!dark) CardExportSnapshots.defaultTheme() else CardThemeColors(
                                    dark = true, colors = mapOf(
                                        "--md-on-surface" to "#EEEEFF", "--md-primary" to "#BBD1FF",
                                        "--md-surface-container-low" to "#15171B",
                                    ),
                                )
                                val start = SystemClock.elapsedRealtime()
                                val bitmap = renderCardSnapshot(this@CardParityActivity,
                                    CardExportSnapshots.request(html, "html", false), 960, theme)
                                val ms = SystemClock.elapsedRealtime() - start
                                var ink = 0
                                if (bitmap != null) {
                                    for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
                                        val pixel = bitmap.getPixel(x,y)
                                        if (Color.alpha(pixel) > 100 &&
                                            (if (dark) Color.green(pixel) > 100 else Color.green(pixel) < 190)) ink++
                                    }
                                    // CardImageExporter clears to white. Reject a missed dark background.
                                    if (dark && Color.green(bitmap.getPixel(4,4)) > 80) ink = 0
                                    bitmap.recycle()
                                }
                                Log.i("CardParity","case=$i dark=$dark dom=$success ink=$ink ms=$ms")
                            }
                        }
                        Log.i("CardParity","done")
                    }
                }
            }
        }
    }

    private suspend fun ready(index: Int): Boolean {
        val web = window.decorView.allViews.filterIsInstance<WebView>().singleOrNull() ?: return false
        val answer = CompletableDeferred<String>()
        val test = if (index == examples.lastIndex) "document.querySelector('#root code') !== null"
            else "document.body.dataset.pass === 'yes'"
        web.evaluateJavascript(test) { answer.complete(it) }
        return answer.await() == "true"
    }
}
