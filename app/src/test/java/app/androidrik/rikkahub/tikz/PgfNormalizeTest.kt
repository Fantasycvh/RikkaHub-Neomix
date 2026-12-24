package app.androidrik.rikkahub.tikz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TikZ 文档归一化（弧度转换、嵌套 #hex、完整文档合并、preamble 提升、按需宏包与幂等性）单元验证。
 * 纯字符串变换，无 native 依赖，JVM 可跑。
 */
class PgfNormalizeTest {

    private fun norm(s: String) = TectonicNative.normalizePgfMath(s)

    @Test
    fun preambleEscapesStylesAndPackagesSurviveHoisting() {
        val source = """
            \newcommand{\percentlabel}{50\% full}
            \pgfplotsset{compat=1.17}
            \tikzset{every node/.style={draw,fill=#abc}}
            \begin{tikzpicture}\node {\percentlabel};\end{tikzpicture}
        """.trimIndent()
        val result = TectonicNative.wrapDocument(source)
        assertTrue(result.contains("""\newcommand{\percentlabel}{50\% full}"""))
        assertTrue(result.indexOf("\\usepackage{pgfplots}") in 0 until result.indexOf("\\pgfplotsset{compat=1.17}"))
        assertTrue(result.lastIndexOf("every node/.style") == result.indexOf("every node/.style={draw,fill=neomixhex0}"))
    }

    @Test
    fun commentsDoNotDisableAxisWrapperOrLoadUnrelatedPackages() {
        val source = """
            \documentclass{article}
            \begin{document}
            % \begin{tikzpicture} \begin{forest}
            \begin{axis}\addplot {x};\end{axis}
            \end{document}
        """.trimIndent()
        val result = TectonicNative.wrapDocument(source)
        assertTrue(result.contains("\\begin{document}\n\\begin{tikzpicture}"))
        assertTrue("\\usepackage{forest}" !in result)
        assertTrue(TectonicNative.wrapDocument("\\xymatrix{A} % comment").contains("% comment\n\$\n\\end{preview}"))
    }

    @Test
    fun singleVar_withRad_becomes_deg() {
        assertEquals("sin(deg(x))", norm("sin(x rad)"))
        assertEquals("cos(deg(t))", norm("cos(t r)"))
        assertEquals("tan(deg(theta))", norm("tan(theta rad)"))
    }

    @Test
    fun compoundExpr_withRad_becomes_deg() {
        assertEquals("sin(deg(2*x))", norm("sin(2*x rad)"))
        assertEquals("cos(deg((x-1)))", norm("cos((x-1) r)"))
        assertEquals("sin(deg(x*2 + 1))", norm("sin(x*2 + 1 rad)"))
    }

    @Test
    fun alreadyCompat_not_touched() {
        assertEquals("sin(deg(x))", norm("sin(deg(x))"))
        assertEquals("sin(x*pi/180)", norm("sin(x*pi/180)"))
        assertEquals("sin(pi/180*x)", norm("sin(pi/180*x)"))
    }

    @Test
    fun no_rad_no_change() {
        assertEquals("sin(x)", norm("sin(x)"))
        assertEquals("sin(30)", norm("sin(30)"))
        assertEquals("x+y", norm("x+y"))
        assertEquals("\\sin(x rad)", norm("\\sin(x rad)"))
    }

    @Test
    fun commentLine_rad_not_touched() {
        val code = "% sin(x rad)\n\\addplot {sin(2*x rad)};"
        assertEquals("% sin(x rad)\n\\addplot {sin(deg(2*x))};", norm(code))
        assertEquals("""50\% sin(deg(x)) \\% sin(x rad)""", norm("""50\% sin(x rad) \\% sin(x rad)"""))
    }

    @Test
    fun full_pgfplots_line() {
        val line = "\\addplot[blue, thick, samples=200] {sin(x rad)*exp(-x^2/8)};"
        assertEquals(
            "\\addplot[blue, thick, samples=200] {sin(deg(x))*exp(-x^2/8)};",
            norm(line),
        )
    }

    @Test
    fun uppercase_and_mixed() {
        assertEquals("sin(deg(x))", norm("SIN(x RAD)"))
        assertEquals("sin(deg(x))", norm("sin( x  rad )"))
    }

    @Test
    fun bareFragment_hexReplaced_withDefinecolorDefs() {
        val code = "\\draw[thick, #4A90D9] (A) -- (B);\n" +
            "\\fill[#7ED321!30!white] (1,1) circle (1);\n" +
            "\\node[#E85D75] at (0,0) {x};"
        val (replaced, defs) = TectonicNative.normalizeHexColors(code)
        assertEquals(
            "\\draw[thick, neomixhex0] (A) -- (B);\n" +
                "\\fill[neomixhex1!30!white] (1,1) circle (1);\n" +
                "\\node[neomixhex2] at (0,0) {x};",
            replaced,
        )
        assertEquals(
            listOf(
                "\\definecolor{neomixhex0}{HTML}{4a90d9}",
                "\\definecolor{neomixhex1}{HTML}{7ed321}",
                "\\definecolor{neomixhex2}{HTML}{e85d75}",
            ),
            defs,
        )
    }

    @Test
    fun nestedBrackets_comments_and_escapedHash_areHandled() {
        val code = "% [#112233]\n\\draw[postaction={decorate, draw=#4A90D9}, label={[fill=#FF8800]A}] (0,0) -- node {\\#123456} (1,1);"
        val (replaced, defs) = TectonicNative.normalizeHexColors(code)
        assertEquals(
            "% [#112233]\n\\draw[postaction={decorate, draw=neomixhex0}, label={[fill=neomixhex1]A}] (0,0) -- node {\\#123456} (1,1);",
            replaced,
        )
        assertEquals(
            listOf(
                "\\definecolor{neomixhex0}{HTML}{4a90d9}",
                "\\definecolor{neomixhex1}{HTML}{ff8800}",
            ),
            defs,
        )
    }

    @Test
    fun noHex_noDefs_noChange() {
        val (replaced, defs) = TectonicNative.normalizeHexColors("\\draw[blue] (0,0) -- (1,1);")
        assertEquals("\\draw[blue] (0,0) -- (1,1);", replaced)
        assertEquals(emptyList<String>(), defs)
    }

    @Test
    fun shortRgb_threeDigit_expanded() {
        val (replaced, defs) = TectonicNative.normalizeHexColors("\\draw[#f80] (0,0) -- (1,1);")
        assertEquals("\\draw[neomixhex0] (0,0) -- (1,1);", replaced)
        assertEquals(listOf("\\definecolor{neomixhex0}{HTML}{ff8800}"), defs)
    }

    @Test
    fun eightDigit_rgbIgnoreAlpha() {
        val (replaced, defs) = TectonicNative.normalizeHexColors("\\draw[#4A90D9FF] (0,0) -- (1,1);")
        assertEquals("\\draw[neomixhex0] (0,0) -- (1,1);", replaced)
        assertEquals(listOf("\\definecolor{neomixhex0}{HTML}{4a90d9}"), defs)
    }

    @Test
    fun hexInOptionReplaced_hexInNodeTextKept() {
        val code = "\\draw[#4A90D9] (0,0) node {#E85D75};"
        val (replaced, defs) = TectonicNative.normalizeHexColors(code)
        assertEquals("\\draw[neomixhex0] (0,0) node {#E85D75};", replaced)
        assertEquals(listOf("\\definecolor{neomixhex0}{HTML}{4a90d9}"), defs)
    }

    @Test
    fun fullDocument_isUnifiedIntoStandardTemplateWithCjkAndHexAndBorder() {
        val doc = """
            \documentclass[tikz,border=5pt]{standalone}
            \usepackage{ctex}
            \usepackage{xeCJK}
            \setCJKmainfont{Noto Sans CJK SC}
            \usepackage[american]{circuitikz}
            \usetikzlibrary{customlib}
            \begin{document}
            \begin{tikzpicture}
            \draw[#4A90D9] (0,0) -- (1,1) node {中文};
            \end{tikzpicture}
            \end{document}
        """.trimIndent()
        val wrapped = TectonicNative.wrapDocument(doc)
        assertTrue(wrapped.startsWith(TikzDocumentNormalizer.WRAPPED_MARKER))
        assertTrue("应转为统一 article + preview 模板", wrapped.contains("\\documentclass{article}"))
        assertTrue("应保留 standalone border", wrapped.contains("\\setlength\\PreviewBorder{5pt}"))
        assertTrue("应剥离 ctex/xeCJK/setCJKmainfont", !wrapped.contains("\\usepackage{ctex}") && !wrapped.contains("\\usepackage{xeCJK}") && !wrapped.contains("\\setCJKmainfont"))
        assertTrue("应保留 circuitikz 选项", wrapped.contains("\\usepackage[american]{circuitikz}"))
        assertTrue("应合并用户 tikz 库", wrapped.contains("customlib"))
        assertTrue("完整文档也应统一替换 #hex", wrapped.contains("\\definecolor{neomixhex0}{HTML}{4a90d9}"))
        assertTrue("应注入多字重中文字体钩子", wrapped.contains("notosanssc-bold.otf") && wrapped.contains("neomix@selectzhfont"))
        // 严格幂等
        assertEquals(wrapped, TectonicNative.wrapDocument(wrapped))
    }

    @Test
    fun xcolorWithNamedTablesPrecedesTikzAndMathPackagesAreLoaded() {
        val bare = "\\begin{tikzpicture}\n\\node {\$\\dfrac{a}{b}\$};\n\\end{tikzpicture}"
        val wrapped = TectonicNative.wrapDocument(bare)
        val xcolorIdx = wrapped.indexOf("\\usepackage[dvipsnames,svgnames,x11names]{xcolor}")
        val tikzIdx = wrapped.indexOf("\\usepackage{tikz}")
        assertTrue("xcolor 必须带三张命名色表", xcolorIdx >= 0)
        assertTrue("xcolor 必须位于 tikz 之前防 Option clash", xcolorIdx < tikzIdx)
        for (pkg in listOf("amsmath", "amssymb", "mathtools", "bm", "cancel", "calc")) {
            assertTrue("常驻 preamble 必须包含 $pkg", wrapped.contains("\\usepackage{$pkg}"))
        }
    }

    @Test
    fun leadingPreambleDirectivesInBareFragmentAreHoisted() {
        val bare = """
            \usepackage{chemfig}
            \usetikzlibrary{decorations.text}
            \definecolor{myaccent}{RGB}{10,20,30}
            \chemfig{H-O-H}
        """.trimIndent()
        val wrapped = TectonicNative.wrapDocument(bare)
        val docIdx = wrapped.indexOf("\\begin{document}")
        assertTrue("chemfig 应提升到 preamble", wrapped.indexOf("\\usepackage{chemfig}") in 0 until docIdx)
        assertTrue("definecolor 应提升到 preamble", wrapped.indexOf("\\definecolor{myaccent}") in 0 until docIdx)
        assertTrue("裸 chemfig 应外包 preview 裁剪", wrapped.contains("\\begin{preview}"))
    }

    @Test
    fun bareAxisAndFeynmanAreWrappedInTikzpicture() {
        val axis = "\\begin{semilogxaxis}\n\\addplot coordinates {(1,1) (10,2)};\n\\end{semilogxaxis}"
        val wrappedAxis = TectonicNative.wrapDocument(axis)
        assertTrue(wrappedAxis.contains("\\usepackage{pgfplots}"))
        assertTrue(wrappedAxis.contains("\\begin{tikzpicture}\n\\begin{semilogxaxis}"))

        val feynman = "\\begin{feynman}\n\\vertex (a);\n\\end{feynman}"
        val wrappedFeyn = TectonicNative.wrapDocument(feynman)
        assertTrue(wrappedFeyn.contains("\\usepackage[compat=1.1.0]{tikz-feynman}"))
        assertTrue(wrappedFeyn.contains("\\begin{tikzpicture}\n\\begin{feynman}"))
    }

    @Test
    fun ulemUsesNormalemAndMathRootEnvironmentsEnterMathMode() {
        val sout = "\\begin{tikzpicture}\\node {\\sout{删掉}};\\end{tikzpicture}"
        assertTrue(TectonicNative.wrapDocument(sout).contains("\\usepackage[normalem]{ulem}"))

        val xy = "\\xymatrix{A \\ar[r] & B}"
        val wrappedXy = TectonicNative.wrapDocument(xy)
        assertTrue(wrappedXy.contains("\\usepackage[all]{xy}"))
        assertTrue(wrappedXy.contains("\\begin{preview}\n\$\\xymatrix{A \\ar[r] & B}\$\n\\end{preview}"))
    }

    @Test
    fun fullDocumentTruncatedWithoutEndDocumentStillCompilesBody() {
        val bad = "\\documentclass{article}\\begin{document}\\undefinedmacro"
        val wrapped = TectonicNative.wrapDocument(bad)
        assertTrue(wrapped.contains("\\undefinedmacro"))
        assertTrue(wrapped.contains("\\end{document}"))
    }

    @Test
    fun standaloneTikzWithoutExplicitTikzpictureWrapsBody() {
        val doc = "\\documentclass[tikz,border=3pt]{standalone}\\begin{document}\\draw (0,0) -- (1,1);\\end{document}"
        val wrapped = TectonicNative.wrapDocument(doc)
        assertTrue(wrapped.contains("\\setlength\\PreviewBorder{3pt}"))
        assertTrue(wrapped.contains("\\begin{tikzpicture}\n\\draw (0,0) -- (1,1);\n\\end{tikzpicture}"))
    }

    @Test
    fun distinctHexColorsInPreambleAndBodyDoNotCollide() {
        val doc = """
            \tikzset{mybox/.style={fill=#112233}}
            \begin{tikzpicture}
            \node[mybox, draw=#445566] {hi};
            \draw[#112233] (0,0) -- (1,1);
            \end{tikzpicture}
        """.trimIndent()
        val wrapped = TectonicNative.wrapDocument(doc)
        assertTrue(wrapped.contains("\\definecolor{neomixhex0}{HTML}{112233}"))
        assertTrue(wrapped.contains("\\definecolor{neomixhex1}{HTML}{445566}"))
        assertTrue(wrapped.contains("fill=neomixhex0"))
        assertTrue(wrapped.contains("draw=neomixhex1"))
        assertTrue(wrapped.contains("\\draw[neomixhex0]"))
    }

    @Test
    fun physicsLoadsBeforeSiunitxEvenWhenUserRequestsSiunitxFirst() {
        val doc = """
            \usepackage{siunitx}
            \usepackage{physics}
            \begin{tikzpicture}
            \node {$\pdv{f}{x}$ and $\SI{9.81}{m/s^2}$};
            \end{tikzpicture}
        """.trimIndent()
        val wrapped = TectonicNative.wrapDocument(doc)
        val physicsIdx = wrapped.indexOf("\\usepackage{physics}")
        val siunitxIdx = wrapped.indexOf("\\usepackage{siunitx}")
        assertTrue("physics 应被加载", physicsIdx >= 0)
        assertTrue("siunitx 应被加载", siunitxIdx >= 0)
        assertTrue("physics 必须早于 siunitx 加载", physicsIdx < siunitxIdx)
    }

    @Test
    fun tdplotsetmaincoordsConsumesBothArgumentsWhenHoisted() {
        val doc = """
            \tdplotsetmaincoords{60}{120}
            \begin{tikzpicture}[tdplot_main_coords]
            \draw (0,0,0) -- (1,0,0);
            \end{tikzpicture}
        """.trimIndent()
        val wrapped = TectonicNative.wrapDocument(doc)
        val docIdx = wrapped.indexOf("\\begin{document}")
        val tdplotIdx = wrapped.indexOf("\\tdplotsetmaincoords{60}{120}")
        assertTrue("tdplotsetmaincoords 应完整双参数提升至 preamble", tdplotIdx in 0 until docIdx)
        assertTrue("正文开头不应残留 {120}", !wrapped.substring(docIdx).trimStart().contains("{120}"))
    }

    @Test
    fun spacingRepairProtectsLabelsMathAndOptionsInsidePaths() {
        val source = """
            \begin{tikzpicture}
            \node {Interval (1,\,2) and \(f(1,\,2)\)};
            \draw [label={(0,\ 1)}] (1,2) node {$(0,\ 1)$};
            \foreach \label in {\,A,\,B,A\ ,\,2 kg,{(1,\,2)}} {\node {\label};}
            \foreach \x/\t in {0/{(1,\,2)},1/\,B} {\node {\t};}
            \end{tikzpicture}
        """.trimIndent()
        assertEquals(source, TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(source))
        assertTrue(TectonicNative.wrapDocument(source).contains(source))
    }

    @Test
    fun spacingRepairCoversEscapedSemicolonsAndNumericSuffixes() {
        val input = """
            \foreach \x/\l in {0/0,\;2/\,3,4\ /5} {
                \draw (0,\;2) -- (2,\:3) -- (0\ ,1) -- (2,3\ ) -- (\x,\ \l);
                \node at (\ 2,\;0.5) {Interval (1,\,2)};
            }
            \addplot coordinates {(0,\ 1) (2,\;3)};
        """.trimIndent()
        val expected = """
            \foreach \x/\l in {0/0, 2/3,4/5} {
                \draw (0, 2) -- (2, 3) -- (0,1) -- (2,3) -- (\x, \l);
                \node at (2, 0.5) {Interval (1,\,2)};
            }
            \addplot coordinates {(0, 1) (2, 3)};
        """.trimIndent()
        assertEquals(expected, TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(input))
        assertEquals(expected, TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(expected))
    }

    @Test
    fun normalizeLeakedSpacingEscapesFixesForeachAndCoordinatesWithoutTouchingProseOrMath() {
        val queueing = """
            \begin{tikzpicture}[>=stealth, every node/.style={font=\small}]
            \draw[->,thick] (-0.3,0) -- (9.8,0) node[right,font=\scriptsize]{${'$'}t${'$'}};
            \foreach \x/\l in {0/0,\ 2/0.6,\ 6/1.4,\ 9/2.0} {\draw (\x,0.02) -- (\x,0.18); \node[above,font=\scriptsize] at (\x,0.18) {${'$'}\l${'$'}};}
            \draw[fill=blue!35,draw=blue!60] (0,0.45) rectangle (2,0.9);
            \node[font=\scriptsize] at (1.0,1.25) {排队 ${'$'}W${'$'}};
            \draw[fill=green!35,draw=green!50!black] (2,0.45) rectangle (6,0.9);
            \node[font=\scriptsize] at (4.0,1.25) {服务 ${'$'}S${'$'}};
            \draw[fill=gray!25,draw=gray!60] (6,0.45) rectangle (9,0.9);
            \node[font=\scriptsize] at (7.5,1.25) {下游调用};
            \draw[<->] (0,-0.35) -- (2,-0.35) node[midway,below,font=\scriptsize]{${'$'}W${'$'}};
            \draw[<->] (2,-0.35) -- (6,-0.35) node[midway,below,font=\scriptsize]{${'$'}S${'$'}};
            \draw[<->] (0,-0.85) -- (6,-0.85) node[midway,below,font=\scriptsize]{${'$'}T=W+S${'$'}};
            \node[font=\scriptsize,align=center] at (4.5,-1.5) {若下游依赖也排队，则 ${'$'}T${'$'} 是若干指数随机变量之和，尾部被逐级放大};
            \end{tikzpicture}
        """.trimIndent()
        val normalized = TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(queueing)
        assertTrue("foreach 列表控制空格应被清理", normalized.contains("{0/0, 2/0.6, 6/1.4, 9/2.0}"))
        assertTrue("正文公式与中文应原样保留", normalized.contains("{排队 ${'$'}W${'$'}}") && normalized.contains("{${'$'}t${'$'}}"))

        val wrapped = TectonicNative.wrapDocument(queueing)
        assertTrue("wrapDocument 应应用 foreach 控制空格清理", wrapped.contains("{0/0, 2/0.6, 6/1.4, 9/2.0}"))

        val coords = """\draw (\ 2, \ 0.5) -- (\x,\ 0.18) -- (0, \,1.5);"""
        assertEquals(
            """\draw (2, 0.5) -- (\x, 0.18) -- (0, 1.5);""",
            TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(coords),
        )

        val slashAndBounds = """\foreach \x/\y in {\ 0/\ 0.5, 1\ , 2/{${'$'}x\,y${'$'}}, 3/a\ b} {}"""
        assertEquals(
            """\foreach \x/\y in {0/0.5, 1, 2/{${'$'}x\,y${'$'}}, 3/a\ b} {}""",
            TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(slashAndBounds),
        )

        val preserved = """
            % \foreach \x in {0,\ 1}
            \node {${'$'}a\ b${'$'} \\ 2 (1,\ 见下注)};
        """.trimIndent()
        assertEquals(preserved, TikzDocumentNormalizer.normalizeLeakedSpacingEscapes(preserved))
    }
}
