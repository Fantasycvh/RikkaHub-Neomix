package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ServerToolStatus
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.util.EncodedImage
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * T1（包 5）HTML export contract (design §8.5):
 * cached TikZ becomes inline vector SVG, uncached TikZ falls back to source, and html cards are
 * exported as self-contained sandboxed iframes with local libraries inlined.
 */
class ExportHtmlTest {
    @Test fun nativeCalloutsAreSafeInOfflineHtml() = runBlocking {
        val sample = "> [!tip]\n> first\n\n::: danger- **Risk**\nsecond\n:::\n\n???+ note \"Help\"\n    third\n\n" +
            "!!! note \"\"\n    fourth\n\n> [!QUESTION]+ <img src=x onerror=bad>\n> fifth\n\n```\n::: note\ntext\n:::\n```"
        val html = renderTikzHtml(sample) { null }
        val doc = org.jsoup.Jsoup.parseBodyFragment(html)
        assertEquals(html, 5, doc.select(".callout").size)
        assertEquals("Tip", doc.select(".callout-tip .callout-title").text())
        assertEquals("Risk", doc.select("details.callout-caution:not([open]) summary strong").text())
        assertEquals("Help", doc.select("details.callout-note[open] summary").text())
        assertEquals("fourth", doc.select("div.callout-note").text())
        assertTrue(doc.select("pre").text().contains("::: note"))
        assertFalse("onerror" in html || "bt-container" in html)
    }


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
        val files = listOf("rikka-geo.min.js", "smiles-drawer.min.js", "rikka-chem.min.js", "rikka-diag.min.js", "rikka-edu.min.js")
        val doc = files.joinToString("") { """<script src="$CARD_ASSET_BASE_URL$it"></script>""" }
        val result = inlineCardLocalAssets(doc) { root.resolve(it).readBytes() }
        assertFalse(CARD_ASSET_BASE_URL in result)
        assertTrue("RikkaGeo" in result && "RikkaChem" in result && "RikkaDiag" in result && "RikkaEdu" in result)
        assertTrue("alexbol99" in result && "Reymond Research Group" in result && "Gregor Aisch" in result)
        assertTrue("tscircuit" in result && "Microsoft Corporation" in result)
        assertTrue("END OF TERMS AND CONDITIONS" in result)
        assertTrue(Regex("</script", RegexOption.IGNORE_CASE).findAll(result).count() == files.size)
        assertTrue(result == files.joinToString("") { "<script>" + root.resolve(it).readText() + "</script>" })
    }

    @Test
    fun interactiveEduCardAssetsInlineCompletelyForOfflineHtmlExport() {
        val root = listOf(java.io.File("src/main/assets/cards"), java.io.File("app/src/main/assets/cards"))
            .first { it.isDirectory }
        val html = """
            <div id="gantt"></div><div id="quiz"></div>
            <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
            <script>
            RikkaEdu.gantt('#gantt', { tasks: [{ id: 'a', label: 'Plan', start: 0, end: 2 }] });
            RikkaEdu.quiz('#quiz', { questions: [{ prompt: '1+1?', options: ['1', '2'], answer: 1 }] });
            </script>
        """.trimIndent()
        val doc = CardDocumentBuilder.buildDocument(html, CardExportSnapshots.defaultTheme(), allowExternalResources = false)
        val inlined = inlineCardLocalAssets(doc) { path -> root.resolve(path).takeIf { it.isFile }?.readBytes() }
        assertFalse(Regex("""(?:src|href)\s*=\s*["']https://cards\.rikkahub\.invalid""").containsMatchIn(inlined))
        assertTrue("RikkaEdu" in inlined)
        val iframe = buildCardExportIframe(inlined, "Interactive Edu")
        assertTrue(iframe.startsWith("<iframe sandbox=\"allow-scripts\""))
        assertTrue("RikkaEdu.gantt" in iframe)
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

    @Test
    fun `namespaceSvgIds isolates colliding ids while leaving id-less svg unchanged`() {
        val noIds = """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10"/></svg>"""
        assertEquals(noIds, namespaceSvgIds(noIds, "s1_"))

        val withIds = """<svg viewBox="0 0 20 20" aria-labelledby="t1"><defs><linearGradient id="g1"/><clipPath id='c1'><rect width="10" height="10"/></clipPath></defs><title id="t1">X</title><g clip-path="url(#c1)" fill="url('#g1')"><use xlink:href="#g1"/><use href="#c1"/></g></svg>"""
        val namespaced = namespaceSvgIds(withIds, "p7_")
        assertTrue(namespaced.contains("id=\"p7_g1\""))
        assertTrue(namespaced.contains("id='p7_c1'"))
        assertTrue(namespaced.contains("clip-path=\"url(#p7_c1)\""))
        assertTrue(namespaced.contains("fill=\"url('#p7_g1')\""))
        assertTrue(namespaced.contains("xlink:href=\"#p7_g1\""))
        assertTrue(namespaced.contains("href=\"#p7_c1\""))
        assertTrue(namespaced.contains("aria-labelledby=\"p7_t1\""))
    }

    @Test
    fun `impure svg routes to sandboxed iframe while pure svg stays inline`() {
        val pure = MessagePiece.HtmlCard(
            html = """<svg viewBox="0 0 40 20"><defs><clipPath id="clip"><rect width="40" height="20"/></clipPath></defs><rect clip-path="url(#clip)" width="40" height="20"/></svg>""",
            sourceLanguage = "svg",
        )
        val pureOut = renderCardPieceHtml(pure, allowExternalResources = false, svgIdPrefix = "s0_") { null }
        assertTrue(pureOut.startsWith("<div class=\"card-svg\">"))
        assertTrue(pureOut.contains("id=\"s0_clip\""))

        val withStyle = MessagePiece.HtmlCard(
            html = """<svg viewBox="0 0 40 20"><style>body{display:none}</style><rect width="40" height="20"/></svg>""",
            sourceLanguage = "svg",
        )
        val styledOut = renderCardPieceHtml(withStyle, allowExternalResources = false, svgIdPrefix = "s1_") { null }
        assertTrue(styledOut.startsWith("<iframe sandbox=\"allow-scripts\""))
        assertFalse(styledOut.contains("allow-same-origin"))
    }

    @Test
    fun `only static SVG with local references is eligible for inline export`() {
        assertTrue(isPureInlineSvg("""<svg><svg x="2"/><use href="#a"/></svg>"""))
        assertFalse(isPureInlineSvg("""<svg><use href="https://example.org/foo.svg#a"/></svg>"""))
        assertFalse(isPureInlineSvg("""<svg><image href="https://example.org/x.png"/></svg>"""))
        assertFalse(isPureInlineSvg("""<svg><rect style="position:fixed"/></svg>"""))
        assertFalse(isPureInlineSvg("""<svg><animate attributeName="width"/></svg>"""))
        assertFalse(isPureInlineSvg("""<svg><rect fill="url(https://example.org/fill)"/></svg>"""))
    }

    @Test
    fun `query parameters on bundled card assets still inline safely`() {
        val doc = """<script src="${CARD_ASSET_BASE_URL}katex.min.js?v=2"></script><script src="${CARD_ASSET_BASE_URL}../bad.js?v=1"></script>"""
        val inlined = inlineCardLocalAssets(doc) { path ->
            if (path == "katex.min.js") "window.__katexOk=1;".toByteArray() else null
        }
        assertEquals("<script>window.__katexOk=1;</script>", inlined)
    }

    @Test
    fun `full conversation html export survives adversarial markup resizes frames and renders offline`() = runBlocking {
        val appDir = listOf(File("."), File("app")).first { it.resolve("src/main/assets/cards").isDirectory }
        val cardAssets = appDir.resolve("src/main/assets/cards")
        val htmlAssets = appDir.resolve("src/main/assets/html")

        val tallCardBody = """
            <link rel="stylesheet" href="${CARD_ASSET_BASE_URL}katex.min.css">
            <script src="${CARD_ASSET_BASE_URL}katex.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-diag.min.js"></script>
            <div style="font-weight:600;margin-bottom:8px">Tall Diagram Card (>450px)</div>
            <div id="tall-ce"></div>
            <div id="tall-spacer" style="height:140px;background:#eef;padding:8px">Additional card notes</div>
            <script>
            RikkaDiag.circuit('#tall-ce',{
              components:[
                {id:'Cin',type:'capacitor',at:[-1,0],label:'Cin',value:'10µF'},
                {id:'R1',type:'resistor',at:[1,2],rotate:90,label:'R1',value:'47k',labelPos:'w'},
                {id:'R2',type:'resistor',at:[1,-2],rotate:90,label:'R2',value:'10k',labelPos:'w'},
                {id:'Q1',type:'npn',at:[3,0],label:'Q1',labelPos:'e'},
                {id:'Rc',type:'resistor',at:[3,3],rotate:90,label:'Rc',value:'2.2k',labelPos:'e'},
                {id:'Re',type:'resistor',at:[3,-3],rotate:90,label:'Re',value:'470',labelPos:'w'},
                {id:'V1',type:'vcc',at:[2,4.5],label:'+12V'},
                {id:'G1',type:'gnd',at:[3,-4.5]}
              ],
              wires:[
                [[-2,0],'Cin.p1'],['Cin.p2',[1,0],'Q1.b'],
                ['R1.p1','R2.p2'],
                ['R1.p2',[1,4.5],[3,4.5],'Rc.p2'],
                ['Rc.p1','Q1.c'],
                ['Q1.e','Re.p2'],
                ['R2.p1',[1,-4.5],[3,-4.5]],
                ['Re.p1',[3,-4.5]]
              ]
            });
            </script>
        """.trimIndent()
        val shortCardBody = """<div style="padding:8px;background:#e8f5e9;border-radius:6px">Compact card 110px</div>"""
        val vhCardBody = """<style>body{min-height:100vh;background:#f3e5f5;margin:0}</style><div style="height:100px;background:#ce93d8;padding:8px">Viewport-height card</div>"""

        val messages = listOf(
            UIMessage(
                role = MessageRole.SYSTEM,
                parts = listOf(UIMessagePart.Notice(eventId = "n1", text = "Notice **markdown** preserved")),
            ),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(
                    UIMessagePart.Text("Inline ${'$'}a < b${'$'}, trimmed \\( x + y \\), chem ${'$'}\\ce{2H2 + O2 -> 2H2O}${'$'}, List<String> & <redacted api_key/>."),
                    UIMessagePart.Document(url = "file:///tmp/notes.pdf", fileName = "notes.pdf"),
                ),
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning(reasoning = "Thinking with unclosed <style>body{display:none}\n\nAnd still readable after style."),
                    UIMessagePart.Text(
                        listOf(
                            """
                            Display math with spacing and leading minus:

                            \[
                            \begin{aligned}
                            f(x) &= x^2 \\[4pt]
                            - y &= z
                            \end{aligned}
                            \]

                            ```mermaid
                            graph LR
                              Start --> Done
                            ```
                            """.trimIndent(),
                            "```html-card\n$tallCardBody\n```",
                            "```html-card\n$shortCardBody\n```",
                            "```html-card\n$vhCardBody\n```",
                            """
                            ```svg
                            <svg viewBox="0 0 120 40"><defs><linearGradient id="clip1"><stop offset="0%" stop-color="#f00"/></linearGradient></defs><rect width="120" height="40" fill="url(#clip1)"/></svg>
                            ```

                            ```svg
                            <svg viewBox="0 0 120 40"><defs><linearGradient id="clip1"><stop offset="0%" stop-color="#00f"/></linearGradient></defs><rect width="120" height="40" fill="url(#clip1)"/></svg>
                            ```

                            ```svg
                            <svg viewBox="0 0 80 30"><style>.message{display:none!important}</style><circle cx="40" cy="15" r="10"/></svg>
                            ```

                            | ColA | ColB | ColC | ColD | ColE | ColF | ColG | ColH |
                            |---|---|---|---|---|---|---|---|
                            | 1234567890 | 1234567890 | 1234567890 | 1234567890 | 1234567890 | 1234567890 | 1234567890 | 1234567890 |

                            Adversarial trailing tags:
                            <script>/* unclosed
                            <!-- broken comment
                            </div></details><div>unclosed
                            """.trimIndent(),
                        ).joinToString("\n\n"),
                    ),
                    UIMessagePart.Tool(
                        toolCallId = "chart_1",
                        toolName = "chart_display",
                        input = """{"title":"Sales","style":"bar","series":[{"name":"North","values":[3,7,5,9]}]}""",
                        output = listOf(UIMessagePart.Text("""{"success":true}""")),
                    ),
                    UIMessagePart.ServerTool(
                        toolCallId = "srv_1",
                        toolName = "web_search",
                        status = ServerToolStatus.COMPLETED,
                        input = JsonPrimitive("query"),
                        output = JsonPrimitive("result"),
                    ),
                ),
            ),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text("TAIL_SURVIVAL_SENTINEL_12345")),
            ),
        )

        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Export <Regression> E2E",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" }
        val cardConfig = CardRenderConfig(
            enabled = true,
            autoRenderFencedHtml = true,
            autoRenderRawHtml = true,
            allowExternalResources = false,
            maxActiveCards = 4,
            useWebCharts = true,
        )

        val html = buildConversationHtmlDocument(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            cardConfig = cardConfig,
            chartLabels = labels,
            reasoningSummaryLabel = "Reasoning",
            exportedAt = "2026-12-27 12:00:00",
            encodeImage = { EncodedImage("data:image/png;base64," + it.url, "image/png") },
            compileTikz = { null },
            readCardAsset = { path -> cardAssets.resolve(path).takeIf { it.isFile }?.readBytes() },
            readHtmlAsset = { path -> htmlAssets.resolve(path).takeIf { it.isFile }?.readBytes() },
        )

        val reportFile = appDir.resolve("build/reports/export-html/conversation-e2e.html")
        requireNotNull(reportFile.parentFile).mkdirs()
        reportFile.writeText(html, Charsets.UTF_8)

        assertTrue("Expected parent resize script in head", html.contains("rikka-card-height"))
        assertTrue("Expected KaTeX stylesheet inlined", html.contains(".katex"))
        assertTrue("Expected mhchem inlined for \\ce", html.contains("\\ce{2H2 + O2 -&gt; 2H2O}") && html.contains("mhchem"))
        assertTrue("Expected mermaid inlined", html.contains("rikka-mmd-"))
        assertTrue("Expected Notice part", html.contains("class=\"notice\""))
        assertTrue("Expected ServerTool part", html.contains("web_search"))
        assertTrue("Expected Document part", html.contains("notes.pdf"))
        assertTrue("Expected final message sentinel to survive", html.contains("TAIL_SURVIVAL_SENTINEL_12345"))
        assertFalse(
            "Un-inlined card asset src/href must not remain",
            Regex("""(?:src|href)\s*=\s*(?:["']|&quot;)https://cards\.rikkahub\.invalid""", RegexOption.IGNORE_CASE)
                .containsMatchIn(html),
        )
        val parsed = org.jsoup.Jsoup.parse(html)
        val topMessages = parsed.select("body > div.message")
        assertEquals("All 4 messages must stay top-level siblings", 4, topMessages.size)
        assertTrue(topMessages.last()!!.text().contains("TAIL_SURVIVAL_SENTINEL_12345"))
        val clipIds = Regex("""id="(rsvg\d+_clip1)"""").findAll(html).map { it.groupValues[1] }.toSet()
        assertEquals("Two pure SVGs should get distinct IDs", 2, clipIds.size)
        assertEquals(
            "Must contain 5 sandboxed card/chart iframes (tall, short, 100vh, impure svg, chart)",
            5,
            parsed.select("iframe[data-rikka-card-frame]").size,
        )
    }

    @Test
    fun `plain conversation omits katex and mermaid payloads`() = runBlocking {
        val appDir = listOf(File("."), File("app")).first { it.resolve("src/main/assets/cards").isDirectory }
        val cardAssets = appDir.resolve("src/main/assets/cards")
        val htmlAssets = appDir.resolve("src/main/assets/html")
        val messages = listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("Hello offline world."))),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("Plain Markdown **only** reply."))),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Plain Conversation",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val html = buildConversationHtmlDocument(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            cardConfig = CardRenderConfig(
                enabled = true,
                autoRenderFencedHtml = true,
                autoRenderRawHtml = true,
                allowExternalResources = false,
                maxActiveCards = 4,
            ),
            chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" },
            readCardAsset = { path -> cardAssets.resolve(path).takeIf { it.isFile }?.readBytes() },
            readHtmlAsset = { path -> htmlAssets.resolve(path).takeIf { it.isFile }?.readBytes() },
        )
        assertFalse(html.contains("katex.render"))
        assertFalse(html.contains("rikka-mmd-"))
        assertTrue(html.contains("<strong>only</strong>"))
    }

    @Test
    fun `batch 2 structured containers and inline enhancements render cleanly offline`() = runBlocking {
        val sample = """
            ::: steps Setup Guide
            ### Install dependencies
            Press <kbd>Ctrl+C</kbd> to cancel and mark ==important== output ||hidden **secret**||.
            ### Verify
            Ready to launch[^n1].
            :::

            ::: timeline Releases
            - [v1.0] Initial GA
            :::

            ::: tabs Commands
            ::: tab Linux
            ```bash
            sudo apt install app
            ```
            :::
            ::: tab macOS
            ```bash
            brew install app
            ```
            :::
            :::

            ::: compare Options
            ::: item SQLite
            Embedded storage
            :::
            ::: item Postgres
            Clustered storage
            :::
            :::

            ::: details- Extra Note
            Collapsed by default
            :::

            ```tree
            app/
            ├── src/
            │   └── Main.kt # entrypoint <script>alert(1)</script>
            └── README.md
            ```

            ```tree
            fun plainCode() {
                println(1)
            }
            ```

            [^n1]: Footnote body with ||secret|| and <script>alert(9)</script>.
        """.trimIndent()
        val html = app.androidrik.rikkahub.ui.components.richtext.generateMarkdownHtml(sample, idPrefix = "m1-")
        val doc = org.jsoup.Jsoup.parseBodyFragment(html)
        assertEquals(2, doc.select(".md-steps .md-step-item").size)
        assertEquals(1, doc.select(".md-timeline .md-timeline-item").size)
        assertEquals("v1.0", doc.selectFirst(".md-timeline-tag")?.text())
        assertEquals(2, doc.select(".md-tabs .md-tab-panel").size)
        assertEquals(2, doc.select(".md-compare-grid .md-compare-item").size)
        assertEquals(1, doc.select("details.md-details:not([open])").size)
        assertEquals(1, doc.select(".md-file-tree").size)
        assertEquals(1, doc.select("pre > code.language-tree").size)
        assertTrue(doc.selectFirst(".md-file-tree")?.text()?.contains("Main.kt") == true)
        assertEquals(0, doc.select("script").size)
        assertTrue(doc.select("kbd").any { it.text() == "Ctrl+C" })
        assertTrue(doc.select("mark").any { it.text() == "important" })
        val spoilers = doc.select("span.md-spoiler[tabindex=0]")
        assertEquals(2, spoilers.size)
        assertTrue(spoilers.first()!!.html().contains("<strong>secret</strong>"))
        assertEquals("#m1-fn-1", doc.selectFirst("#m1-fnref-1 a")?.attr("href"))
        assertEquals("#m1-fnref-1", doc.selectFirst("#m1-fn-1 a.footnote-backref")?.attr("href"))
    }

    @Test
    fun `multiple messages isolate footnote anchors with distinct per message prefixes`() = runBlocking {
        val messages = listOf(
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Text(
                        "First[^1] and again[^1].\n\n[^1]: Note for first message.",
                    ),
                ),
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Text(
                        "Second[^1].\n\n[^1]: Note for second message.",
                    ),
                ),
            ),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Footnote Prefix Isolation",
            messageNodes = messages.map { MessageNode.of(it) },
        )
        val html = buildConversationHtmlDocument(
            conversation = conv,
            messages = messages,
            settings = Settings(),
            cardConfig = CardRenderConfig(
                enabled = false,
                autoRenderFencedHtml = false,
                autoRenderRawHtml = false,
                allowExternalResources = false,
                maxActiveCards = 0,
            ),
            chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" },
        )
        val doc = org.jsoup.Jsoup.parse(html)
        assertEquals(1, doc.select("#m1-fnref-1").size)
        assertEquals(1, doc.select("#m1-fn-1").size)
        assertEquals(1, doc.select("#m2-fnref-1").size)
        assertEquals(1, doc.select("#m2-fn-1").size)
        assertEquals("#m1-fn-1", doc.selectFirst("#m1-fnref-1 a")?.attr("href"))
        assertEquals("#m2-fn-1", doc.selectFirst("#m2-fnref-1 a")?.attr("href"))
        assertEquals(2, doc.select("sup.footnote-ref a[href=#m1-fn-1]").size)
    }

    @Test
    fun `notice only message is not dropped from html export`() = runBlocking {
        // 不静默丢弃：Notice-only 消息（外部任务结果）必须完整进入 HTML 导出
        val output = "external task result\n    value = **literal**\n\n[src]: https://example.org\n<status> & done"
        val notice = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = Uuid.random(),
            groupSpeakerName = "STALE_SPEAKER",
            parts = listOf(UIMessagePart.Notice("event-1", output)),
        )
        val conv = Conversation(
            assistantId = Uuid.random(),
            title = "Notice Only",
            messageNodes = listOf(MessageNode.of(notice)),
        )
        val html = buildConversationHtmlDocument(
            conversation = conv,
            messages = listOf(notice),
            settings = Settings(),
            cardConfig = CardRenderConfig(
                enabled = false,
                autoRenderFencedHtml = false,
                autoRenderRawHtml = false,
                allowExternalResources = false,
                maxActiveCards = 0,
            ),
            chartLabels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" },
        )
        val card = org.jsoup.Jsoup.parse(html).select(".message.system .notice").single()
        assertFalse(html.contains("STALE_SPEAKER"))
        assertEquals(output, card.wholeText())
        assertTrue(card.children().isEmpty())
    }
}
