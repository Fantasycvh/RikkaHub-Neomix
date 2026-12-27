package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlinx.coroutines.runBlocking

/**
 * T1（包 5）HTML export contract (design §8.5):
 * cached TikZ becomes inline vector SVG, uncached TikZ falls back to source, and html cards are
 * exported as self-contained sandboxed iframes with local libraries inlined.
 */
class ExportHtmlTest {

    private val tikzBlock = """
        ```tikz
        \begin{tikzpicture}
        \draw (0,0) -- (1,1);
        \end{tikzpicture}
        ```
    """.trimIndent()

    @Test
    fun buildOfflineRedrawGallery() {
        val app = listOf(java.io.File("."), java.io.File("app")).first { it.resolve("src/main/assets/cards").isDirectory }
        val root = app.resolve("src/main/assets/cards")
        val body = """
            <link rel="stylesheet" href="${CARD_ASSET_BASE_URL}katex.min.css">
            <script src="${CARD_ASSET_BASE_URL}katex.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-geo.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}smiles-drawer.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-chem.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-diag.min.js"></script>
            <div id="geo"></div><div id="a"></div><div id="b"></div>
            <div id="ce"></div><div id="bridge"></div><div id="opamp"></div>
            <div id="cd"></div><div id="bell"></div><div id="qft"></div>
            <script>
            const board=RikkaGeo.board('#geo',{viewBox:[-3,-2,3,2],axes:true});
            const circle=board.circle([0,0],1);
            for(const p of RikkaGeo.tangentPoints([2,0],circle)){
              board.segment([2,0],p);
              board.point(p);
              board.rightAngle([0,0],p,[2,0]);
            }
            board.label([0,1],'x^2',{tex:true,anchor:'ne',dx:4,dy:-4});
            for(const target of ['#a','#b']) RikkaChem.draw(target,'CCO.CC(=O)O>>CCOC(=O)C.O');
            RikkaDiag.circuit('#ce',{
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
            RikkaDiag.circuit('#bridge',{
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
            RikkaDiag.circuit('#opamp',{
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
            RikkaDiag.cd('#cd',{
              cells:[
                {c:0,r:0,tex:'A'},{c:1,r:0,tex:'B'},{c:2,r:0,tex:'C'},
                {c:0,r:1,tex:"A'"},{c:1,r:1,tex:"B'"},{c:2,r:1,tex:"C'"}
              ],
              arrows:[
                {from:[0,0],to:[1,0],label:'f',hook:'tail'},
                {from:[1,0],to:[2,0],label:'g'},
                {from:[0,0],to:[2,0],label:'g\\circ f',bend:0.32},
                {from:[0,1],to:[2,1],label:'h',bend:-0.25},
                {from:[0,0],to:[0,1],label:'u',dashed:true},
                {from:[1,0],to:[1,1],shape:'equal'},
                {from:[2,0],to:[2,1],label:'\\alpha',shape:'two'}
              ]
            });
            RikkaDiag.quantum('#bell',{
              qubits:2,
              ops:[
                {gate:'H',target:0,t:0},
                {gate:'CNOT',ctrl:0,target:1,t:1},
                {type:'measure',targets:[0,1],t:2}
              ]
            });
            RikkaDiag.quantum('#qft',{
              qubits:['|x₀⟩','|x₁⟩','|x₂⟩'],
              ops:[
                {gate:'H',target:0,t:0},
                {gate:'R2',ctrl:1,target:0,t:1},
                {gate:'R3',ctrl:2,target:0,t:2},
                {gate:'H',target:1,t:3},
                {gate:'R2',ctrl:2,target:1,t:4},
                {type:'swap',targets:[0,2],t:5}
              ]
            });
            </script>
        """.trimIndent()
        val doc = CardDocumentBuilder.buildDocument(body, CardExportSnapshots.defaultTheme(), false)
        val inlined = inlineCardLocalAssets(doc) { root.resolve(it).readBytes() }
        assertFalse(Regex("""(?:src|href)="https://cards\.rikkahub\.invalid""").containsMatchIn(inlined))
        app.resolve("build/reports/card-parity/gallery.html").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("""<!doctype html><meta charset="utf-8">""" + buildCardExportIframe(inlined, "Parity"))
        }
    }

    @Test
    fun bundledGeometryAndChemistrySurviveOfflineInliningWithNotices() {
        val root = listOf(java.io.File("src/main/assets/cards"), java.io.File("app/src/main/assets/cards"))
            .first { it.isDirectory }
        val files = listOf("rikka-geo.min.js", "smiles-drawer.min.js", "rikka-chem.min.js", "rikka-diag.min.js")
        val doc = files.joinToString("") { """<script src="$CARD_ASSET_BASE_URL$it"></script>""" }
        val result = inlineCardLocalAssets(doc) { root.resolve(it).readBytes() }
        assertFalse(CARD_ASSET_BASE_URL in result)
        assertTrue("RikkaGeo" in result && "RikkaChem" in result && "RikkaDiag" in result)
        assertTrue("alexbol99" in result && "Reymond Research Group" in result && "Gregor Aisch" in result)
        assertTrue("tscircuit" in result && "Microsoft Corporation" in result)
        assertTrue("END OF TERMS AND CONDITIONS" in result)
        assertTrue(Regex("</script", RegexOption.IGNORE_CASE).findAll(result).count() == files.size)
        assertTrue(result == files.joinToString("") { "<script>" + root.resolve(it).readText() + "</script>" })
    }

    @Test
    fun `uncached tikz exports as escaped source block`() = runBlocking {
        val html = renderTikzHtml(tikzBlock) { null }
        assertTrue(html.contains("language-tikz"))
        assertTrue(html.contains("\\begin{tikzpicture}"))
        assertFalse(html.contains("<svg"))
    }

    @Test
    fun `cached tikz exports as inline vector svg`() = runBlocking {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"></svg>"
        val html = renderTikzHtml(tikzBlock) { svg }
        assertTrue(html.contains(svg))
        assertFalse(html.contains("language-tikz"))
    }

    @Test
    fun `local script references are inlined for offline export`() {
        val document = "<html><body><script src=\"${CARD_ASSET_BASE_URL}chart.umd.min.js\"></script></body></html>"
        val inlined = inlineCardLocalAssets(document) { path ->
            if (path == "chart.umd.min.js") "console.log('chart')".toByteArray() else null
        }
        assertFalse(inlined.contains("src=\"${CARD_ASSET_BASE_URL}chart.umd.min.js\""))
        assertTrue(inlined.contains("<script>console.log('chart')</script>"))
    }

    @Test
    fun `unknown or traversal asset paths are dropped, never inlined`() {
        val document = "<script src=\"${CARD_ASSET_BASE_URL}../secret.js\"></script>"
        val inlined = inlineCardLocalAssets(document) { "any".toByteArray() }
        assertFalse(inlined.contains("../secret.js"))
        assertFalse(inlined.contains("<script>"))
    }

    @Test
    fun `stylesheet links become inline style with base64 fonts`() {
        val fontBytes = byteArrayOf(1, 2, 3)
        val css = "@font-face{src:url(fonts/KaTeX_Main-Regular.woff2)}"
        val document = "<link rel=\"stylesheet\" href=\"${CARD_ASSET_BASE_URL}katex.min.css\">"
        val inlined = inlineCardLocalAssets(document) { path ->
            when {
                path == "katex.min.css" -> css.toByteArray()
                path == "fonts/KaTeX_Main-Regular.woff2" -> fontBytes
                else -> null
            }
        }
        assertTrue(inlined.contains("<style>"))
        assertFalse(inlined.contains("<link"))
        assertTrue(inlined.contains("data:font/woff2;base64," + Base64.getEncoder().encodeToString(fontBytes)))
    }

    @Test
    fun `iframe srcdoc is attribute-escaped and sandboxed`() {
        val iframe = buildCardExportIframe("<p class=\"x\">hi & bye</p>", "Card \"title\"")
        assertTrue(iframe.startsWith("<iframe sandbox=\"allow-scripts\""))
        assertTrue(iframe.contains("&lt;p class=&quot;x&quot;&gt;hi &amp; bye&lt;/p&gt;"))
        assertFalse(iframe.contains("srcdoc=\"<p"))
    }

    @Test
    fun `tikz fallback block escapes raw markup`() {
        val block = tikzSourceFallbackBlock("\\node {a < b};")
        assertTrue(block.contains("&lt;"))
        assertFalse(block.contains("a < b"))
    }
}
