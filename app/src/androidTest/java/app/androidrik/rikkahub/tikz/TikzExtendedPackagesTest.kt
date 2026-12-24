package app.androidrik.rikkahub.tikz

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.caverock.androidsvg.SVG
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 扩展 TikZ 宏包、多字重中文与完整文档归一化的 arm64-v8a 真机全包编译烟测。
 *
 * 覆盖全部 6 组新增宏包 + 颜色表 + 嵌套 #hex + 复合弧度 + standalone/ctex 完整文档 +
 * 裸 axis/semilogxaxis/groupplot/polaraxis + 常驻扩展库 + 粗/斜/多字号中文。
 * 必须配合 `-PnativeIsolatedTests=true` 运行，避免覆盖用户已安装的 App。
 */
@RunWith(AndroidJUnit4::class)
class TikzExtendedPackagesTest {

    private data class DiagramCase(
        val name: String,
        val source: String,
        val requireTightCrop: Boolean = true,
    )

    private val cases = listOf(
        DiagramCase(
            name = "preamble_percent_and_node_style",
            source = """
                \documentclass{standalone}
                \newcommand{\percentlabel}{50\% full}
                \tikzset{every node/.style={draw,fill=green!20}}
                \begin{document}
                \begin{tikzpicture}
                \node {\percentlabel}; % \begin{forest}
                \end{tikzpicture}
                \end{document}
            """.trimIndent(),
        ),
        // --- 字体与多字重/多字号中文 + 数学宏包 ---
        DiagramCase(
            name = "01_cjk_weights_and_sizes",
            source = """
                \begin{tikzpicture}
                \node[draw, align=left] {常规中文 Regular\\ \textbf{真粗体中文 Bold}\\ \textit{斜体中文 Italic}\\ \textbf{\textit{粗斜体 BoldItalic}}\\ {\small 小字 9pt} {\large 大字 12pt} {\Large 更大 14pt}};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "02_math_bm_cancel_siunitx_physics_braket",
            source = """
                \begin{tikzpicture}
                \node[draw, align=center] {$\bm{v} = \dfrac{\cancel{2}a}{2}$, $\SI{9.81}{m/s^2}$\\ $\pdv{f}{x}$, $\ket{\psi}$, $\mathbb{R}$};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "02b_math_physics_only",
            source = """
                \begin{tikzpicture}
                \node[draw] {$\dv{x}{t} + \pdv[2]{u}{x} = \mel{\psi}{\hat{H}}{\phi}$};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        // --- 颜色表、嵌套 #hex、复合弧度、删除线 ---
        DiagramCase(
            name = "03_xcolor_dvips_svg_x11_and_nested_hex",
            source = """
                \begin{tikzpicture}
                \node[draw=RoyalBlue, fill=CornflowerBlue!25] (a) at (0,0) {dvips色};
                \node[draw=DarkSlateBlue, fill=Honeydew, right=of a] (b) {svg/x11色};
                \draw[->, thick, draw=#4A90D9, label={[fill=#FF8800!30]mid}] (a) -- (b);
                \node[below=0.5cm of a] {\sout{删除线} \st{Strikethrough} \emph{强调}};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "04_standalone_ctex_full_doc",
            source = """
                \documentclass[tikz,border=5pt]{standalone}
                \usepackage{ctex}
                \setCJKmainfont{Noto Sans CJK SC}
                \begin{document}
                \draw[thick, fill=#7ED321!30] (0,0) rectangle (3,1.5);
                \node at (1.5,0.75) {\textbf{完整文档归一}};
                \end{document}
            """.trimIndent(),
        ),
        // --- 常驻扩展库（fit / backgrounds / decorations / shadows / angles / quotes） ---
        DiagramCase(
            name = "05_core_tikz_libs",
            source = """
                \begin{tikzpicture}
                \node[draw, drop shadow, fill=white] (a) {A};
                \node[draw, right=1.5cm of a] (b) {B};
                \begin{scope}[on background layer]
                  \node[draw, dashed, fit=(a)(b), fill=blue!10, rounded corners] {};
                \end{scope}
                \draw[decorate, decoration={brace, amplitude=5pt}] (a.north west) -- (b.north east) node[midway, above=6pt] {括注};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        // --- PGFPlots：裸 axis、semilogxaxis、groupplot、polaraxis、fillbetween、复合弧度 ---
        DiagramCase(
            name = "06_bare_axis_compound_rad",
            source = """
                \begin{axis}[width=6cm, height=4cm, domain=0:6.28, samples=60]
                \addplot[blue, thick] {sin(2*x rad)};
                \end{axis}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "07_bare_semilogxaxis",
            source = """
                \begin{semilogxaxis}[width=6cm, height=4cm, grid=major]
                \addplot coordinates {(1,1) (10,2) (100,3)};
                \end{semilogxaxis}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "08_groupplot_and_fillbetween",
            source = """
                \begin{groupplot}[group style={group size=2 by 1, horizontal sep=1cm}, width=4cm, height=3.5cm]
                \nextgroupplot[title={左}]
                \addplot[name path=A, domain=0:2] {x^2};
                \addplot[name path=B, domain=0:2] {x};
                \addplot[blue!20] fill between[of=A and B];
                \nextgroupplot[title={右}]
                \addplot[red] coordinates {(0,1) (1,3) (2,2)};
                \end{groupplot}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "09_polaraxis",
            source = """
                \begin{polaraxis}[width=5cm, height=5cm]
                \addplot[domain=0:360, samples=80] {1 + cos(x)};
                \end{polaraxis}
            """.trimIndent(),
        ),
        // --- 第 2 组：电子与数字逻辑 ---
        DiagramCase(
            name = "10_circuitikz",
            source = """
                \begin{circuitikz}[american]
                \draw (0,0) to[V=5V] (0,2) to[R=$1\,\mathrm{k\Omega}$] (3,2) to[C=$10\,\mu\mathrm{F}$] (3,0) -- (0,0);
                \end{circuitikz}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "11_tikz_timing",
            source = """
                \begin{tikztimingtable}
                CLK & 8{C} \\
                DATA & 2L 2H 2L 2H \\
                \end{tikztimingtable}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "12_karnaugh_map",
            source = """
                \begin{karnaugh-map}[2][2][1][${'$'}B${'$'}][${'$'}A${'$'}]
                \minterms{1,2,3}
                \implicant{1}{3}
                \implicant{2}{3}
                \end{karnaugh-map}
            """.trimIndent(),
        ),
        // --- 第 3 组：化学 ---
        DiagramCase(
            name = "13_chemfig_benzene",
            source = """\chemfig{*6(=-=-=-)}""",
        ),
        DiagramCase(
            name = "14_chemfig_scheme_mhchem",
            source = """
                \schemestart
                \chemfig{H-O-H} \arrow{->[\ce{H+}]} \chemfig{H-O(-[2]H)-H}
                \schemestop
            """.trimIndent(),
        ),
        // --- 第 4 组：CS / 树 / 框图 / 信息图 ---
        DiagramCase(
            name = "15_forest_tree",
            source = """
                \begin{forest}
                [根节点 [左子树 [叶1] [叶2]] [右子树]]
                \end{forest}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "16_tcolorbox_enhanced",
            source = """
                \begin{tcolorbox}[enhanced, colback=blue!5, colframe=blue!60!black, title={提示框}]
                这是一个带标题的中文卡片框。
                \end{tcolorbox}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "17_pgf_pie",
            source = """
                \begin{tikzpicture}
                \pie{40/甲, 35/乙, 25/丙}
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "18_smartdiagram",
            source = """\smartdiagram[circular diagram]{需求,设计,实现,验证}""",
        ),
        DiagramCase(
            name = "19_bchart",
            source = """
                \begin{bchart}[max=100, step=50]
                \bcbar[text=A组]{60}
                \bcbar[text=B组]{85}
                \end{bchart}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "20_pgf_umlsd",
            source = """
                \begin{sequencediagram}
                \newthread{c}{客户端}
                \newinst[1.5]{s}{服务端}
                \begin{call}{c}{请求}{s}{响应}
                \end{call}
                \end{sequencediagram}
            """.trimIndent(),
        ),
        // --- 第 5 组：数学几何 / 3D / 矩阵 / 范畴 ---
        DiagramCase(
            name = "21_tkz_euclide",
            source = """
                \begin{tikzpicture}
                \tkzDefPoints{0/0/A, 3/0/B, 1/2/C}
                \tkzDrawPolygon(A,B,C)
                \tkzDrawPoints(A,B,C)
                \tkzLabelPoints(A,B)
                \tkzLabelPoints[above](C)
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "22_tikz_3dplot",
            source = """
                \tdplotsetmaincoords{60}{120}
                \begin{tikzpicture}[tdplot_main_coords]
                \draw[thick,->] (0,0,0) -- (2,0,0) node[anchor=north east]{${'$'}x${'$'}};
                \draw[thick,->] (0,0,0) -- (0,2,0) node[anchor=north west]{${'$'}y${'$'}};
                \draw[thick,->] (0,0,0) -- (0,0,2) node[anchor=south]{${'$'}z${'$'}};
                \end{tikzpicture}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "23_nicematrix",
            source = """
                \begin{pNiceMatrix}[first-row, first-col]
                & c_1 & c_2 \\
                r_1 & 1 & 2 \\
                r_2 & 3 & 4
                \end{pNiceMatrix}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "24_xypic_and_amscd",
            source = """\xymatrix{A \ar[r]^f \ar[d]_g & B \ar[d]^h \\ C \ar[r]_k & D}""",
        ),
        DiagramCase(
            name = "24b_amscd",
            source = """
                \begin{CD}
                A @>f>> B \\
                @VVgV @VVhV \\
                C @>k>> D
                \end{CD}
            """.trimIndent(),
        ),
        // --- 第 6 组：量子与物理 ---
        DiagramCase(
            name = "25_quantikz",
            source = """
                \begin{quantikz}
                \lstick{$\ket{0}$} & \gate{H} & \ctrl{1} & \qw \\
                \lstick{$\ket{0}$} & \qw & \targ{} & \qw
                \end{quantikz}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "26_blochsphere",
            source = """
                \begin{blochsphere}[radius=1.5cm, tilt=15, rotation=-20]
                \drawBallGrid[style={opacity=0.2}]{30}{30}
                \labelLatLon{up}{90}{0}
                \node[above] at (up) {$\ket{0}$};
                \end{blochsphere}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "27_tikz_feynman_explicit",
            source = """
                \begin{feynman}
                \vertex (i1) at (-1,1) {${'$'}e^-${'$'}};
                \vertex (i2) at (-1,-1) {${'$'}e^+${'$'}};
                \vertex (a) at (0,0);
                \vertex (b) at (1.5,0);
                \vertex (f1) at (2.5,1) {${'$'}\mu^-${'$'}};
                \vertex (f2) at (2.5,-1) {${'$'}\mu^+${'$'}};
                \diagram*{
                  (i1) -- [fermion] (a) -- [fermion] (i2),
                  (a) -- [photon, edge label=$\gamma$] (b),
                  (f2) -- [fermion] (b) -- [fermion] (f1),
                };
                \end{feynman}
            """.trimIndent(),
        ),
        DiagramCase(
            name = "28_foreach_leaked_control_space",
            source = """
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
            """.trimIndent(),
        ),
    )

    @Test
    fun compileAllExtendedPackagesToSvg() {
        requirePackagedTectonic()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val outDir = File(ctx.getExternalFilesDir(null), "tikz-extended-smoke").apply { mkdirs() }
        val failures = mutableListOf<String>()

        for (case in cases) {
            val pdf = TectonicNative.compileIsolated(ctx, case.source)
            if (pdf == null) {
                val err = TectonicNative.lastErrorText()
                Log.e("TikzExtended", "FAIL PDF [${case.name}]: $err")
                failures.add("${case.name}: PDF compile failed ($err)")
                continue
            }
            val svg = MupdfSvgBridge.pdfToSvg(pdf)
            if (svg == null || !svg.contains("<svg")) {
                Log.e("TikzExtended", "FAIL SVG [${case.name}]: null or invalid")
                failures.add("${case.name}: SVG convert failed (pdf=${pdf.size}B)")
                continue
            }
            val parsed = runCatching { SVG.getFromString(svg) }.getOrNull()
            val w = parsed?.documentWidth ?: -1f
            val h = parsed?.documentHeight ?: -1f
            if (!w.isFinite() || !h.isFinite() || w <= 10f || h <= 10f || w >= 20_000f || h >= 20_000f) {
                failures.add("${case.name}: invalid SVG size w=$w h=$h")
                continue
            }
            // tightpage 断言：不应回退成未裁剪的 A4（595×842pt / 612×792pt）
            val looksUncroppedA4 = (w in 590f..615f && h in 785f..845f)
            if (case.requireTightCrop && looksUncroppedA4) {
                failures.add("${case.name}: looks uncropped A4 w=$w h=$h")
                continue
            }
            val pathCount = Regex("<path\\b").findAll(svg).count()
            File(outDir, "${case.name}.svg").writeText(svg)
            Log.i("TikzExtended", "PASS [${case.name}]: pdf=${pdf.size}B svg=${svg.length}c w=$w h=$h paths=$pathCount")
        }

        assertTrue(
            "Extended TikZ smoke failures (${failures.size}/${cases.size}):\n${failures.joinToString("\n")}",
            failures.isEmpty(),
        )
    }
}
