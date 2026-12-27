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
        val diag = library("rikka-diag.min.js")
        val math = """<link rel="stylesheet" href="${CARD_ASSET_BASE_URL}katex.min.css">""" + library("katex.min.js")
        val board = "const b=RikkaGeo.board(el,{viewBox:[-3,-2,3,2]});"
        listOf(
            fixture(library("rikka-plot.min.js"), """
                RikkaPlot.plot(el,{xDomain:[-1,4],yDomain:[-2,2],series:[{type:'fn',fn:Math.sin,
                shadeTo:'xAxis',shadeDomain:[0,Math.PI],shadeOpacity:.31,dashed:true}],annotations:[{x:1.57,y:1,text:'peak'}]});
            """),
            fixture(geo, board + """
                const c=b.circle([0,0],1);
                for(const p of RikkaGeo.tangentPoints([2,0],c)){
                  b.point(p); b.segment([0,0],p); b.segment([2,0],p); b.rightAngle([0,0],p,[2,0]);
                }
            """),
            fixture(geo, board + """
                b.polygon([[-2,-1],[2,-1],[2,1]],{fillOpacity:.2});
                b.vector([0,0],[0,-1.5],{label:'mg',anchor:'e'}); b.arrow([0,0],[-.6,1.2],{label:'N'});
            """),
            fixture(geo + math, board + """
                b.circle([0,0],1.4);b.segment([0,0],[1.4,0]);b.label([.7,0],'r^2',{tex:true,anchor:'s'});
                if(!el.querySelector('.katex'))throw Error('Missing math');
            """),
            fixture(chem, "RikkaChem.draw(el,'c1ccccc1');"),
            fixture(chem, "RikkaChem.draw(el,'C[C@H](O)C(=O)O');"),
            fixture(chem, "RikkaChem.draw(el,'C1CC2CCC1C2');"),
            fixture(chem, "RikkaChem.draw(el,'CCO.CC(=O)O>>CCOC(=O)C.O');"),
            fixture(chem, "for(let i=0;i<2;i++)RikkaChem.draw(el.appendChild(document.createElement('div')),'CCO>>CC=O');"),
            fixture(chem, "RikkaChem.draw(el,'bad?');if(!el.querySelector('code'))throw Error('No fallback');"),
            fixture(diag, """
                RikkaDiag.circuit(el,{
                  components:[
                    {id:'Cin',type:'capacitor',at:[-1,0],label:'Cin',value:'10µF'},
                    {id:'R1',type:'resistor',at:[1,2],rotate:90,label:'R1',value:'47k',labelPos:'w'},
                    {id:'R2',type:'resistor',at:[1,-2],rotate:90,label:'R2',value:'10k',labelPos:'w'},
                    {id:'Q1',type:'npn',at:[3,0],label:'Q1',labelPos:'e'},
                    {id:'Rc',type:'resistor',at:[3,3],rotate:90,label:'Rc',value:'2.2k',labelPos:'e'},
                    {id:'Re',type:'resistor',at:[3,-3],rotate:90,label:'Re',value:'470',labelPos:'w'},
                    {id:'Ce',type:'cap_pol',at:[5,-3],rotate:270,label:'Ce',labelPos:'e'},
                    {id:'Cout',type:'capacitor',at:[5,1],label:'Cout',value:'10µF'},
                    {id:'V1',type:'vcc',at:[2,4.5],label:'+12V'},
                    {id:'G1',type:'gnd',at:[3,-4.5]}
                  ],
                  wires:[
                    [[-2,0],'Cin.p1'],['Cin.p2',[1,0],'Q1.b'],
                    ['R1.p1','R2.p2'],
                    ['R1.p2',[1,4.5],[3,4.5],'Rc.p2'],
                    ['Rc.p1','Q1.c'],
                    ['Q1.c','Cout.p1'],['Cout.p2',[6,1]],
                    ['Q1.e','Re.p2'],
                    [[3,-2],[5,-2],'Ce.pos'],
                    ['R2.p1',[1,-4.5],[5,-4.5],'Ce.neg'],
                    ['Re.p1',[3,-4.5]]
                  ],
                  terminals:[{at:[-2,0],label:'Vin',anchor:'w'},{at:[6,1],label:'Vout',anchor:'e'}]
                });
            """),
            fixture(diag, """
                RikkaDiag.circuit(el,{
                  components:[
                    {id:'V1',type:'vac',at:[-3,0],label:'Vac',labelPos:'w'},
                    {id:'BR1',type:'bridge',at:[0,0],label:'D1–D4',labelPos:'ne'},
                    {id:'C1',type:'cap_pol',at:[3,0],rotate:270,label:'C1',labelPos:'e'},
                    {id:'R1',type:'resistor',at:[5,0],rotate:90,label:'RL',labelPos:'e'},
                    {id:'G1',type:'gnd',at:[4,-3]}
                  ],
                  wires:[
                    ['V1.p1','BR1.ac1'],
                    ['V1.p2',[-3,-2],[0,-2],'BR1.ac2'],
                    ['BR1.pos',[2,0],[2,1],[5,1],'R1.p2'],
                    ['BR1.neg',[-1.5,0],[-1.5,-3],[5,-3],'R1.p1'],
                    ['C1.neg',[3,-3]]
                  ]
                });
            """),
            fixture(diag, """
                RikkaDiag.circuit(el,{
                  components:[
                    {id:'Rin',type:'resistor',at:[-1,0.5],label:'Rin',value:'10k'},
                    {id:'Rf',type:'resistor',at:[2,2],label:'Rf',value:'100k'},
                    {id:'U1',type:'opamp',at:[2,0],mirror:'y',label:'U1',labelPos:'se'},
                    {id:'G1',type:'gnd',at:[0.4,-1.2]}
                  ],
                  wires:[
                    [[-2,0.5],'Rin.p1'],['Rin.p2','U1.in_n'],
                    [[0.4,0.5],[0.4,2],'Rf.p1'],
                    ['Rf.p2',[3.6,2],[3.6,0]],
                    ['U1.out',[4.5,0]],
                    ['U1.in_p',[0.4,-0.5],'G1.p1']
                  ],
                  terminals:[{at:[-2,0.5],label:'Vin',anchor:'w'},{at:[4.5,0],label:'Vout',anchor:'e'}]
                });
            """),
            fixture(diag + math, """
                RikkaDiag.cd(el,{
                  cells:[
                    {c:0,r:0,tex:'A'},{c:1,r:0,tex:'B'},{c:2,r:0,tex:'C'},
                    {c:0,r:1,tex:"A'"},{c:1,r:1,tex:"B'"},{c:2,r:1,tex:"C'"}
                  ],
                  arrows:[
                    {from:[0,0],to:[1,0],label:'f',hook:'tail'},
                    {from:[1,0],to:[2,0],label:'g'},
                    {from:[0,0],to:[2,0],label:'g\\\\circ f',bend:0.32},
                    {from:[0,1],to:[2,1],label:'h',bend:-0.25},
                    {from:[0,0],to:[0,1],label:'u',dashed:true},
                    {from:[1,0],to:[1,1],shape:'equal'},
                    {from:[2,0],to:[2,1],label:'\\\\alpha',shape:'two'}
                  ]
                });
                if(!el.querySelector('.katex'))throw Error('Missing math');
            """),
            fixture(diag, """
                RikkaDiag.quantum(el,{
                  qubits:2,
                  ops:[{gate:'H',target:0,t:0},{gate:'CNOT',ctrl:0,target:1,t:1},{type:'measure',targets:[0,1],t:2}]
                });
            """),
            fixture(diag, """
                RikkaDiag.quantum(el,{
                  qubits:['|x₀⟩','|x₁⟩','|x₂⟩'],
                  ops:[
                    {gate:'H',target:0,t:0},{gate:'R2',ctrl:1,target:0,t:1},{gate:'R3',ctrl:2,target:0,t:2},
                    {gate:'H',target:1,t:3},{gate:'R2',ctrl:2,target:1,t:4},{type:'swap',targets:[0,2],t:5}
                  ]
                });
            """),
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
                            for (dark in listOf(false, true)) {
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
                                        val pixel = bitmap.getPixel(x, y)
                                        if (Color.alpha(pixel) > 100 &&
                                            (if (dark) Color.green(pixel) > 100 else Color.green(pixel) < 190)) ink++
                                    }
                                    // CardImageExporter clears to white. Reject a missed dark background.
                                    if (dark && Color.green(bitmap.getPixel(4, 4)) > 80) ink = 0
                                    bitmap.recycle()
                                }
                                Log.i("CardParity", "case=$i dark=$dark dom=$success ink=$ink ms=$ms")
                            }
                        }
                        val lifecycle = verifyQuantumLifecycle()
                        Log.i("CardParity", "lifecycle $lifecycle")
                        Log.i("CardParity", "done")
                    }
                }
            }
        }
    }

    private suspend fun verifyQuantumLifecycle(): String {
        val web = window.decorView.allViews.filterIsInstance<WebView>().singleOrNull() ?: return "sameMode=false remount=false"
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript(
            """(() => {
                const el = document.getElementById('root');
                window.__rikkaApplyTheme('light', {'--md-on-surface':'#263750','--rikka-background':'#ffffff'});
                const beforeCss = el.querySelector('style')?.textContent || '';
                const beforeNodes = el.querySelectorAll('svg *').length;
                window.__rikkaApplyTheme('light', {'--md-on-surface':'#592815','--rikka-background':'#fff8f6'});
                const midCss = el.querySelector('style')?.textContent || '';
                const midNodes = el.querySelectorAll('svg *').length;
                window.__rikkaApplyTheme('light', {'--md-on-surface':'#592815','--rikka-background':'#fff8f6'});
                const sameCss = (el.querySelector('style')?.textContent || '') === midCss;
                const sameMode = beforeCss !== midCss && midNodes === beforeNodes && sameCss;
                RikkaDiag.destroy(el);
                const cleared = el.children.length === 0;
                RikkaDiag.quantum(el, {qubits:2, ops:[{gate:'H',target:0},{gate:'CNOT',ctrl:0,target:1}]});
                const remount = cleared && !!el.querySelector('svg');
                return 'sameMode=' + sameMode + ' remount=' + remount;
            })()""".trimIndent(),
        ) { answer.complete(it.trim('"')) }
        return withTimeoutOrNull(3000L) { answer.await() } ?: "sameMode=false remount=false"
    }

    private suspend fun ready(index: Int): Boolean {
        val web = window.decorView.allViews.filterIsInstance<WebView>().singleOrNull() ?: return false
        val answer = CompletableDeferred<String>()
        val test = if (index == 9) "document.querySelector('#root code') !== null"
        else "document.body.dataset.pass === 'yes'"
        web.evaluateJavascript(test) { answer.complete(it) }
        return answer.await() == "true"
    }
}
