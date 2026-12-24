package app.androidrik.rikkahub.tikz

import app.androidrik.rikkahub.ui.pages.chat.extractTikzPlaceholders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TikzDiagramDetectorTest {

    @Test
    fun `fence languages trigger diagram rendering`() {
        for (lang in listOf("tikz", "tikzpicture", "tikzcd", "tikztiming", "pgfplots", "circuitikz", "forest", "chemfig", "quantikz")) {
            assertTrue("expected fence lang $lang to render", TikzDiagramDetector.shouldRenderFence(lang, "body"))
        }
        assertTrue(TikzDiagramDetector.shouldRenderFence("TikZ", "\\draw (0,0)--(1,1);"))
    }

    @Test
    fun `arbitrary code fences never trigger content fallback`() {
        val sample = """val x = "\\begin{tikzpicture}\\draw (0,0)--(1,1);\\end{tikzpicture}""""
        assertFalse(TikzDiagramDetector.shouldRenderFence("kotlin", sample))
        assertFalse(TikzDiagramDetector.shouldRenderFence("python", sample))
        assertFalse(TikzDiagramDetector.shouldRenderFence("json", """{"tex": "\\begin{circuitikz}\\end{circuitikz}"}"""))
        assertFalse(TikzDiagramDetector.shouldRenderFence("markdown", sample))
    }

    @Test
    fun `latex tex text and blank fences allow content fallback`() {
        val diagram = "\\begin{circuitikz}\\draw (0,0) to[R] (2,0);\\end{circuitikz}"
        for (lang in listOf("", "plaintext", "text", "latex", "tex")) {
            assertTrue("expected $lang fallback for circuitikz", TikzDiagramDetector.shouldRenderFence(lang, diagram))
        }
        assertFalse(TikzDiagramDetector.shouldRenderFence("latex", """\begin{align}a&=b\end{align}"""))
    }

    @Test
    fun `standalone and documentclass diagrams are detected`() {
        assertTrue(
            TikzDiagramDetector.isDiagramCode(
                """\documentclass[tikz,border=5pt]{standalone}\begin{document}\draw (0,0)--(1,1);\end{document}""",
            ),
        )
        assertTrue(
            TikzDiagramDetector.isDiagramCode(
                """\documentclass{article}\usepackage{chemfig}\begin{document}\chemfig{H-O-H}\end{document}""",
            ),
        )
        assertFalse(
            TikzDiagramDetector.isDiagramCode(
                """\documentclass{article}\begin{document}Hello world\end{document}""",
            ),
        )
    }

    @Test
    fun `new domain environments and commands are detected`() {
        val positive = listOf(
            """\begin{semilogxaxis}\addplot coordinates {(1,1)(10,2)};\end{semilogxaxis}""",
            """\begin{groupplot}\end{groupplot}""",
            """\begin{karnaugh-map}[2][2][1][${'$'}A${'$'}][${'$'}B${'$'}]\end{karnaugh-map}""",
            """\begin{blochsphere}\end{blochsphere}""",
            """\begin{quantikz}\lstick{0} & \gate{H} & \qw\end{quantikz}""",
            """\begin{forest}[VP[V][NP]]\end{forest}""",
            """\begin{tcolorbox}Hello\end{tcolorbox}""",
            """\begin{bchart}{10}\bcbar{5}\end{bchart}""",
            """\begin{sequencediagram}\end{sequencediagram}""",
            """\begin{feynman}\vertex (a);\end{feynman}""",
            """\begin{pNiceMatrix}1 & 2\\ 3 & 4\end{pNiceMatrix}""",
            """\chemfig{*6(=-=-=-)}""",
            """\schemestart A \arrow B \schemestop""",
            """\smartdiagram[circular diagram]{A,B,C}""",
            """\xymatrix{A \ar[r] & B}""",
        )
        for (sample in positive) {
            assertTrue("expected positive match for: $sample", TikzDiagramDetector.isDiagramCode(sample))
        }
    }

    @Test
    fun `plain math and standalone mhchem stay in katex`() {
        assertFalse(TikzDiagramDetector.isDiagramCode("""\ce{H2O + CO2 -> H2CO3}"""))
        assertFalse(TikzDiagramDetector.isDiagramCode("""\dfrac{a}{b} = \sum_{i=1}^n x_i"""))
        assertFalse(TikzDiagramDetector.isDiagramCode("""\begin{pmatrix}1 & 2\\ 3 & 4\end{pmatrix}"""))
        assertFalse(TikzDiagramDetector.isDiagramCode("""\begin{aligned}a &= b\end{aligned}"""))
    }

    @Test
    fun `stripMathWrappers removes outer display math delimiters`() {
        assertEquals(
            "\\begin{tikzpicture}\\end{tikzpicture}",
            TikzDiagramDetector.stripMathWrappers("  $$\\begin{tikzpicture}\\end{tikzpicture}$$  "),
        )
        assertEquals(
            "\\begin{circuitikz}\\end{circuitikz}",
            TikzDiagramDetector.stripMathWrappers("\\[\n\\begin{circuitikz}\\end{circuitikz}\n\\]"),
        )
        assertEquals(
            "\\chemfig{H-O-H}",
            TikzDiagramDetector.stripMathWrappers("\\chemfig{H-O-H}"),
        )
    }

    @Test
    fun `extractTikzPlaceholders normalizes bare envs handles brackets and protects code fences`() {
        val md = """
            裸环境：
            \begin{circuitikz}
            \draw (0,0) to[R] (2,0);
            \end{circuitikz}

            括号块公式：
            \[
            \begin{quantikz}
            \lstick{${'$'}\ket{0}${'$'}} & \gate{H} & \qw
            \end{quantikz}
            \]

            LaTeX 围栏：
            ```latex
            \chemfig{*6(=-=-=-)}
            ```

            Python 示例代码不应被提取：
            ```python
            s = "${'$'}${'$'}\\begin{tikzpicture}\\draw (0,0)--(1,1);\\end{tikzpicture}${'$'}${'$'}"
            ```
        """.trimIndent()
        val (replaced, pending) = extractTikzPlaceholders(md)
        assertEquals(3, pending.size)
        assertTrue(pending[0].contains("\\begin{circuitikz}"))
        assertTrue(pending[1].contains("\\begin{quantikz}"))
        assertEquals("\\chemfig{*6(=-=-=-)}", pending[2])
        assertTrue(replaced.contains("%%TIKZ_PH_0%%"))
        assertTrue(replaced.contains("%%TIKZ_PH_1%%"))
        assertTrue(replaced.contains("%%TIKZ_PH_2%%"))
        assertTrue(replaced.contains("```python"))
        assertTrue(replaced.contains("s = \"${'$'}${'$'}\\\\begin{tikzpicture}"))
    }
}
