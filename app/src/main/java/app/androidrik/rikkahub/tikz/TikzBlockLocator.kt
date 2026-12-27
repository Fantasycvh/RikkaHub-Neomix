package app.androidrik.rikkahub.tikz

import app.androidrik.rikkahub.ui.components.richtext.markdownCodeRegions

/**
 * 在原消息正文中精确定位会进入 [app.androidrik.rikkahub.ui.components.richtext.TikzJax] 的 TikZ 片段。
 *
 * 口径与三处渲染入口保持一致：
 * - 围栏（[app.androidrik.rikkahub.ui.components.richtext.HighlightCodeBlock]）：
 *   闭合围栏 + [TikzDiagramDetector.shouldRenderFence]，code 取 [TikzDiagramDetector.stripMathWrappers] 之后；
 * - `$$...$$` / `\[...\]` 块公式（`FormulaBlock`）：剥外层定界符后满足 [TikzDiagramDetector.isDiagramCode]；
 * - 裸 LaTeX 环境（`LatexEnvironments` 自动补 `$$` 的路径）：仅行首缩进、不在代码或数学定界符区间内的环境。
 *
 * 返回的 [TikzSpan.code] 即缓存键对应的 `code`（`TikzSvgCache` 内部还会 `trim()`）。
 * 本对象不依赖 Android，可在 JVM 单测直接验证。
 */
object TikzBlockLocator {
    enum class Kind { FENCE, MATH, BARE_ENV }

    data class TikzSpan(
        val start: Int,
        val endExclusive: Int,
        val code: String,
        val kind: Kind,
    )

    private val beginRegex = Regex("""\\begin\{([A-Za-z*-]+)\}""")

    fun findSpans(text: String): List<TikzSpan> {
        if (text.isBlank()) return emptyList()
        val codeRegions = markdownCodeRegions(text)
        val spans = mutableListOf<TikzSpan>()

        for (region in codeRegions) {
            val body = region.body ?: continue
            val inner = if (body.isEmpty()) "" else text.substring(body.first, body.last + 1)
            if (TikzDiagramDetector.shouldRenderFence(region.language.lowercase(), inner)) {
                spans += TikzSpan(
                    start = region.range.first,
                    endExclusive = region.range.last + 1,
                    code = TikzDiagramDetector.stripMathWrappers(inner),
                    kind = Kind.FENCE,
                )
            }
        }

        // markdownCodeRegions 同时覆盖围栏与行内反引号代码；它们之间的空隙才是正文与公式区。
        var gapStart = 0
        for (region in codeRegions + listOf(null)) {
            val gapEnd = region?.range?.first ?: text.length
            if (gapStart < gapEnd) {
                collectOutsideCode(text, gapStart, gapEnd, spans)
            }
            if (region != null) gapStart = maxOf(gapStart, region.range.last + 1)
        }

        // 按位置排序并去重（优先保序靠前的外层块，剔除重叠候选）。
        val sorted = spans.sortedBy { it.start }
        val result = ArrayList<TikzSpan>(sorted.size)
        for (candidate in sorted) {
            val last = result.lastOrNull()
            if (last == null || candidate.start >= last.endExclusive) {
                result += candidate
            }
        }
        return result
    }

    private fun collectOutsideCode(text: String, gapStart: Int, gapEnd: Int, out: MutableList<TikzSpan>) {
        val gapText = text.substring(gapStart, gapEnd)
        val claimed = mutableListOf<IntRange>() // half-open [start, end)

        // 1. 显式块级数学定界符 $$...$$ 与 \[...\]
        for (match in Regex("""\$\$[\s\S]*?\$\$|\\\[([\s\S]*?)\\\]""").findAll(gapText)) {
            val formula = TikzDiagramDetector.stripMathWrappers(
                app.androidrik.rikkahub.ui.components.richtext.normalizeDisplayMath(match.value),
            )
            val start = gapStart + match.range.first
            val end = gapStart + match.range.last + 1
            claimed += start until end
            if (TikzDiagramDetector.isDiagramCode(formula)) {
                out += TikzSpan(start, end, formula, Kind.MATH)
            }
        }

        // 2. 裸环境：与 LatexEnvironments 一样要求行首缩进、不在受保护区间内、同名环境配对闭合
        for (match in beginRegex.findAll(gapText)) {
            val env = match.groupValues[1]
            val isTikzEnv = env.startsWith("tikz") || env in TikzDiagramDetector.BARE_ENVIRONMENTS
            if (!isTikzEnv) continue
            val beginPos = gapStart + match.range.first
            val localBegin = match.range.first
            if (claimed.any { localBegin in it }) continue
            val lineStart = text.lastIndexOf('\n', beginPos - 1) + 1
            val indent = text.substring(lineStart, beginPos)
            if (indent.any { it != ' ' && it != '\t' }) continue
            val endRange = findEnvironmentEnd(text, env, gapStart + match.range.last + 1)
                ?: continue
            // 裸环境不得跨越代码块或显式公式区间
            if (endRange.last + 1 > gapEnd) continue
            val localEnd = endRange.last + 1 - gapStart
            if (claimed.any { range -> localBegin < range.last + 1 && localEnd > range.first }) continue
            val code = text.substring(beginPos, endRange.last + 1)
            if (!TikzDiagramDetector.isDiagramCode(code)) continue
            claimed += beginPos until (endRange.last + 1)
            out += TikzSpan(beginPos, endRange.last + 1, code, Kind.BARE_ENV)
        }
    }

    private fun findEnvironmentEnd(content: String, environment: String, searchStart: Int): IntRange? {
        val open = "\\begin{$environment}"
        val close = "\\end{$environment}"
        var depth = 0
        var index = searchStart
        while (index < content.length) {
            val nextOpen = content.indexOf(open, index)
            val nextClose = content.indexOf(close, index)
            if (nextClose < 0) return null
            if (nextOpen in 0 until nextClose) {
                depth++
                index = nextOpen + open.length
                continue
            }
            if (depth == 0) return nextClose until nextClose + close.length
            depth--
            index = nextClose + close.length
        }
        return null
    }
}
