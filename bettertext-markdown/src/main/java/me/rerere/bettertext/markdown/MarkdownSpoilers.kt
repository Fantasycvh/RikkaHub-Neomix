package me.rerere.bettertext.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

/**
 * Transforms closed `||spoiler||` runs outside code, math, GFM tables, links, and raw HTML into
 * `<span class="md-spoiler">...</span>` so nested inline formatting (bold, code, math) stays intact.
 */
internal object MarkdownSpoilers {
    private val PROTECTED_EXTRA_TYPES = setOf(
        GFMElementTypes.INLINE_MATH,
        GFMElementTypes.BLOCK_MATH,
        GFMElementTypes.TABLE,
        MarkdownTokenTypes.AUTOLINK,
        GFMTokenTypes.GFM_AUTOLINK,
        MarkdownElementTypes.LINK_DESTINATION,
        MarkdownTokenTypes.HTML_TAG,
        MarkdownElementTypes.HTML_BLOCK,
    )

    private val BLANK_LINE_OR_QUOTE_BLANK = Regex("""\n[ \t]*>[ \t]*\n|\n[ \t]*\n""")

    fun hasCandidates(text: String): Boolean = "||" in text

    fun spoilerProtectedRanges(node: ASTNode, base: Int): List<IntRange> =
        ArrayList<IntRange>().also { collectExtraProtected(node, base, it) }

    private fun collectExtraProtected(node: ASTNode, base: Int, into: MutableList<IntRange>) {
        if (node.type in PROTECTED_EXTRA_TYPES) {
            if (node.startOffset < node.endOffset) {
                into += (base + node.startOffset) until (base + node.endOffset)
            }
            return
        }
        for (child in node.children) collectExtraProtected(child, base, into)
    }

    fun collectAllProtected(tree: ASTNode, base: Int, pendingCode: IntRange? = null): List<IntRange> {
        val code = withUnclosedCode(codeRanges(tree, base), pendingCode)
        val extra = spoilerProtectedRanges(tree, base)
        if (extra.isEmpty()) return code
        return (code + extra).sortedBy { it.first }
    }

    fun transform(text: String, protected: List<IntRange>): String {
        if ("||" !in text) return text
        val pairs = findPairs(text, protected)
        if (pairs.isEmpty()) return text
        val out = StringBuilder(text.length + pairs.size * 24)
        var cursor = 0
        for ((open, close) in pairs) {
            out.append(text, cursor, open)
            out.append("<span class=\"md-spoiler\">")
            out.append(text, open + 2, close)
            out.append("</span>")
            cursor = close + 2
        }
        out.append(text, cursor, text.length)
        return out.toString()
    }

    /**
     * Finds the offset of an unclosed left-flanking `||` inside `[rangeStart, rangeEnd)`, if any, so
     * streaming rendering can mask the spoiler before the closing `||` arrives.
     */
    fun findUnclosedOpener(text: String, rangeStart: Int, rangeEnd: Int, protected: List<IntRange>): Int? {
        var openStart = -1
        var i = rangeStart
        while (i < rangeEnd - 1) {
            val skipTo = skipIfProtected(i, protected)
            if (skipTo >= 0) {
                i = minOf(skipTo, rangeEnd)
                continue
            }
            if (text[i] == '|') {
                if (isEscaped(text, i)) {
                    i++
                    continue
                }
                var runEnd = i + 1
                while (runEnd < rangeEnd && text[runEnd] == '|') runEnd++
                val len = runEnd - i
                if (len == 2) {
                    val prev = text.getOrNull(i - 1)
                    val next = text.getOrNull(i + 2)
                    if (openStart >= 0 && canClose(text, openStart, i, prev)) {
                        openStart = -1
                    } else if (openStart < 0 && (i + 2 == rangeEnd || canOpen(next))) {
                        openStart = i
                    }
                }
                i = runEnd
            } else {
                i++
            }
        }
        return openStart.takeIf { it >= 0 }
    }

    private fun findPairs(text: String, protected: List<IntRange>): List<Pair<Int, Int>> {
        val pairs = ArrayList<Pair<Int, Int>>()
        var openStart = -1
        var i = 0
        while (i < text.length - 1) {
            val skipTo = skipIfProtected(i, protected)
            if (skipTo >= 0) {
                if (openStart >= 0 && BLANK_LINE_OR_QUOTE_BLANK.containsMatchIn(text.substring(i, minOf(skipTo, text.length)))) {
                    openStart = -1
                }
                i = skipTo
                continue
            }
            if (text[i] == '\n') {
                // Blank line or quote blank separator ends paragraph scope for inline spoilers.
                var k = i + 1
                while (k < text.length && (text[k] == ' ' || text[k] == '\t' || text[k] == '>')) k++
                if (k < text.length && text[k] == '\n') {
                    openStart = -1
                }
                i++
                continue
            }
            if (text[i] != '|') {
                i++
                continue
            }
            if (isEscaped(text, i)) {
                i++
                continue
            }
            var runEnd = i + 1
            while (runEnd < text.length && text[runEnd] == '|') runEnd++
            val len = runEnd - i
            if (len == 2) {
                val prev = text.getOrNull(i - 1)
                val next = text.getOrNull(i + 2)
                if (openStart >= 0 && canClose(text, openStart, i, prev)) {
                    pairs += openStart to i
                    openStart = -1
                } else if (openStart < 0 && canOpen(next)) {
                    openStart = i
                }
            }
            i = runEnd
        }
        return pairs
    }

    private fun canOpen(nextChar: Char?): Boolean =
        nextChar != null && !nextChar.isWhitespace() && nextChar != '|'

    private fun canClose(text: String, openStart: Int, closeStart: Int, prevChar: Char?): Boolean {
        if (prevChar == null || prevChar.isWhitespace() || prevChar == '|') return false
        if (closeStart <= openStart + 2) return false
        if (BLANK_LINE_OR_QUOTE_BLANK.containsMatchIn(text.substring(openStart + 2, closeStart))) return false
        for (idx in (openStart + 2) until closeStart) {
            if (!text[idx].isWhitespace()) return true
        }
        return false
    }

    private fun skipIfProtected(index: Int, ranges: List<IntRange>): Int {
        var lo = 0
        var hi = ranges.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val r = ranges[mid]
            when {
                index < r.first -> hi = mid - 1
                index > r.last -> lo = mid + 1
                else -> return r.last + 1
            }
        }
        return -1
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var backslashes = 0
        var p = index - 1
        while (p >= 0 && text[p] == '\\') {
            backslashes++
            p--
        }
        return backslashes % 2 == 1
    }
}
