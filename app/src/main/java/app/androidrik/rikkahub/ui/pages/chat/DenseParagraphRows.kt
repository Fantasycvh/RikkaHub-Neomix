package app.androidrik.rikkahub.ui.pages.chat

import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownRenderRange
import me.rerere.bettertext.markdown.MarkdownRenderUnit
import java.util.regex.Pattern

private const val ROW_CHARS = 1024
private val grapheme = Pattern.compile("\\X")

// Parser ids start at zero. Within a text part, a continuation has a unique, positive UTF-16
// start offset. Negate it to keep the two key spaces disjoint as the last row grows.
internal val MarkdownRenderUnit.isDenseContinuation: Boolean get() = id < 0

/** Display rows only. The parser document, its units and the original copy source stay intact. */
internal fun splitDenseParagraphs(
    source: String,
    units: List<MarkdownRenderUnit>,
    reusable: StaticMessageDocument?,
    part: Int,
): List<MarkdownRenderUnit> {
    var rows: MutableList<MarkdownRenderUnit>? = null
    var previous: List<MarkdownRenderUnit>? = null
    for ((index, unit) in units.withIndex()) {
        val text = unit.literalParagraph(source)
        if (text == null) {
            rows?.add(unit)
            continue
        }
        if (rows == null) {
            rows = units.subList(0, index).toMutableList()
            // A raw append can rewrite the projection (streaming completions, definitions, etc.).
            if (reusable != null) {
                val old = reusable.markdown[part]
                if (old != null && source.startsWith(old.renderSource)) previous = reusable.lazyUnits(part)
            }
        }
        rows.addParagraphRows(unit, text, previous)
    }
    return rows ?: units
}

private fun MarkdownRenderUnit.literalParagraph(source: String): String? {
    val length = syntaxRange.end - syntaxRange.start
    if (length <= LARGE_ATOMIC_BLOCK_CHARS) return null
    val paragraph = blocks.singleOrNull() as? MarkdownBlock.Paragraph ?: return null
    if (paragraph.style != null) return null
    val text = (paragraph.content.singleOrNull() as? MarkdownInline.Text)?.text ?: return null
    // Even a Text node can contain decoded entities, escapes or normalized soft breaks.
    return text.takeIf { it.length == length && source.regionMatches(syntaxRange.start, it, 0, length) }
}

private fun MutableList<MarkdownRenderUnit>.addParagraphRows(
    unit: MarkdownRenderUnit,
    text: String,
    previous: List<MarkdownRenderUnit>?,
) {
    val base = unit.syntaxRange.start
    var start = 0
    if (previous != null) {
        var index = previous.binarySearchBy(base) { it.syntaxRange.start }
        // Only reuse completed rows. The old tail may acquire more text or even a combining mark.
        while (index >= 0 && previous.getOrNull(index + 1)?.isDenseContinuation == true) {
            val old = previous[index++]
            if (old.firstBlockIndex != unit.firstBlockIndex || old.syntaxRange.end >= unit.syntaxRange.end) break
            if (start == 0 && (old.id != unit.id || old.sourceRange.start != unit.sourceRange.start)) break
            add(old)
            start = old.syntaxRange.end - base
        }
    }

    val boundaries = grapheme.matcher(text).region(start, text.length)
    while (boundaries.find()) {
        val end = boundaries.end()
        if (end < text.length) {
            if (end - start < ROW_CHARS) continue
            // Avoid a spare empty line where a layout boundary would abut an explicit line break.
            if (end - start < ROW_CHARS + 32 && (text[end - 1] == '\n' || text[end] == '\n')) continue
        }
        val syntax = MarkdownRenderRange(base + start, base + end)
        val source = MarkdownRenderRange(
            if (start == 0) unit.sourceRange.start else syntax.start,
            if (end == text.length) unit.sourceRange.end else syntax.end,
        )
        val inline = MarkdownInline.Text(text.substring(start, end))
        add(unit.copy(
            id = if (start == 0) unit.id else -syntax.start.toLong(),
            syntaxRange = syntax,
            sourceRange = source,
            blocks = listOf(MarkdownBlock.Paragraph(listOf(inline))),
        ))
        start = end
    }
}
