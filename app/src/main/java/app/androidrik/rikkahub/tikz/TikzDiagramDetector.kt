package app.androidrik.rikkahub.tikz

// Match escaped backslashes and percent signs before treating a percent as a TeX comment.
private val texCommentOrEscape = Regex("""\\[\\%]|%[^\r\n]*""")

internal fun String.withoutTexComments(): String =
    if ('%' !in this) this else texCommentOrEscape.replace(this) { if (it.value.startsWith('%')) "" else it.value }

/**
 * TikZ / LaTeX 图表识别单一真相源。
 *
 * 统一聊天 Markdown（[app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock]）、
 * 代码围栏（[app.androidrik.rikkahub.ui.components.richtext.HighlightCodeBlock]）、
 * 裸环境归一化（[app.androidrik.rikkahub.ui.components.richtext.LatexEnvironments]）
 * 与导出链（HTML / PNG）的判定口径，避免各处正则漂移。
 *
 * 边界：
 * - 普通数学公式与单独的 `\ce{H2O}` 不进入 TikZ 引擎（仍走 BetterText/KaTeX）；
 * - 任意编程语言围栏（如 `python`/`kotlin`/`json`）不做内容特征兜底，防止示例代码误触发编译。
 */
internal object TikzDiagramDetector {

    /** 明确触发图表渲染的代码围栏语言（小写化后匹配）。 */
    val FENCE_LANGUAGES: Set<String> = setOf(
        "tikz",
        "tikzpicture",
        "tikzcd",
        "tikztiming",
        "pgfplots",
        "circuitikz",
        "forest",
        "chemfig",
        "quantikz",
    )

    /** 允许走内容特征兜底的代码围栏语言（空标注 / 纯文本 / LaTeX）。 */
    val CONTENT_FALLBACK_FENCE_LANGUAGES: Set<String> = setOf(
        "",
        "plaintext",
        "text",
        "latex",
        "tex",
    )

    /**
     * 需要被视为图表块的 LaTeX 环境集合。
     *
     * 同时供 [app.androidrik.rikkahub.ui.components.richtext.LatexEnvironments.DISPLAY_MATH_ENVIRONMENTS]
     * 复用，以便裸块级环境在聊天和导出两条路径都能自动补齐 `$$` 定界符。
     */
    val BARE_ENVIRONMENTS: Set<String> = setOf(
        "tikzpicture",
        "tikzcd",
        "tikztimingtable",
        "circuitikz",
        "forest",
        "axis",
        "semilogxaxis",
        "semilogyaxis",
        "loglogaxis",
        "polaraxis",
        "groupplot",
        "smithchart",
        "ternaryaxis",
        "karnaugh-map",
        "blochsphere",
        "quantikz",
        "tcolorbox",
        "bchart",
        "sequencediagram",
        "CD",
        "pgfpicture",
        "feynman",
        "NiceMatrix",
        "pNiceMatrix",
        "bNiceMatrix",
        "BNiceMatrix",
        "vNiceMatrix",
        "VNiceMatrix",
    )

    /** 触发图表识别的完整文档宏包/类关键字（仅在出现 `\documentclass` 时检查）。 */
    private val DOCUMENTCLASS_DIAGRAM_REGEX = Regex(
        """(?:\\documentclass\s*(?:\[[^\]]*\]\s*)?\{\s*standalone\s*\}|\\(?:usepackage|RequirePackage)\s*(?:\[[^\]]*\]\s*)?\{[^}]*\b(?:tikz|pgfplots|circuitikz|chemfig|forest|tcolorbox|quantikz2?|blochsphere|tkz-euclide|tikz-3dplot|nicematrix|xy|bchart|smartdiagram|pgf-pie|pgf-umlsd|karnaugh-map|tikz-timing|tikz-feynman|tikz-cd)\b)""",
    )

    private val BEGIN_ENV_REGEX: Regex = Regex(
        """\\begin\{(?:tikz[\w-]*|""" + BARE_ENVIRONMENTS.joinToString("|") { Regex.escape(it) } + """)\}""",
    )

    private val DIAGRAM_COMMAND_PATTERNS: List<Regex> = listOf(
        Regex("""\\chemfig\s*(?:\[[^\]]*\])?\s*\{"""),
        Regex("""\\schemestart\b"""),
        Regex("""\\xymatrix\s*(?:@[^\s{]*)?\s*\{"""),
        Regex("""\\smartdiagram\s*(?:\[[^\]]*\])?\s*\{"""),
    )

    private val DOCUMENTCLASS_REGEX = Regex("""\\documentclass\b""")

    /** 判断一段 LaTeX/TikZ 文本是否应交给 Tectonic 图表引擎渲染。 */
    fun isDiagramCode(code: String): Boolean {
        if (code.isBlank()) return false
        val active = code.withoutTexComments()
        if (BEGIN_ENV_REGEX.containsMatchIn(active)) return true
        if (DIAGRAM_COMMAND_PATTERNS.any { it.containsMatchIn(active) }) return true
        if (DOCUMENTCLASS_REGEX.containsMatchIn(active) && DOCUMENTCLASS_DIAGRAM_REGEX.containsMatchIn(active)) {
            return true
        }
        return false
    }

    /** 判断代码围栏是否应交给 TikZ 引擎渲染。 */
    fun shouldRenderFence(normalizedLanguage: String, code: String): Boolean {
        val lang = normalizedLanguage.trim().lowercase()
        if (lang in FENCE_LANGUAGES) return true
        if (lang in CONTENT_FALLBACK_FENCE_LANGUAGES) return isDiagramCode(code)
        return false
    }

    /** 去掉外层 `$$...$$` 或 `\[...\]` 数学定界符（AI 常在代码围栏内多包一层）。 */
    fun stripMathWrappers(code: String): String {
        val trimmed = code.trim()
        return when {
            trimmed.startsWith("$$") && trimmed.endsWith("$$") && trimmed.length > 4 ->
                trimmed.substring(2, trimmed.length - 2).trim()
            trimmed.startsWith("\\[") && trimmed.endsWith("\\]") && trimmed.length > 4 ->
                trimmed.substring(2, trimmed.length - 2).trim()
            else -> trimmed
        }
    }
}
