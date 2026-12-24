package app.androidrik.rikkahub.ui.components.richtext

/** Only a closed fence has a body. Inline spans and unfinished fences stay literal. */
internal data class MarkdownCodeRegion(
    val range: IntRange,
    val language: String = "",
    val body: IntRange? = null,
)

private val fenceLine = Regex("""(?m)^[ \t]*(`{3,}|~{3,})([^\r\n]*)""")
private val inlineCode = Regex("""(?<!`)(`++)(?!`)[^\n]*?(?<!`)\1(?!`)""")

internal fun transformOutsideMarkdownCode(text: String, transform: (String) -> String): String {
    val regions = markdownCodeRegions(text)
    if (regions.isEmpty()) return transform(text)
    return buildString(text.length) {
        var cursor = 0
        for (region in regions) {
            append(transform(text.substring(cursor, region.range.first)))
            append(text, region.range.first, region.range.last + 1)
            cursor = region.range.last + 1
        }
        append(transform(text.substring(cursor)))
    }
}

/** A shorter run, a different marker, or a marker in a string cannot close a fence. */
internal fun markdownCodeRegions(text: String): List<MarkdownCodeRegion> = buildList {
    if ('`' !in text && "~~~" !in text) return@buildList
    fun inline(start: Int, end: Int) {
        if (start >= end) return
        inlineCode.findAll(text.substring(start, end)).forEach {
            add(MarkdownCodeRegion((start + it.range.first)..(start + it.range.last)))
        }
    }
    var cursor = 0
    var opening: MatchResult? = null
    for (line in fenceLine.findAll(text)) {
        val marker = line.groupValues[1]
        val info = line.groupValues[2]
        val start = opening
        if (start == null) {
            if (marker[0] == '`' && '`' in info) continue
            inline(cursor, line.range.first)
            opening = line
        } else {
            if (!marker.startsWith(start.groupValues[1]) || info.isNotBlank()) continue
            val bodyStart = text.indexOf('\n', start.range.last + 1) + 1
            add(MarkdownCodeRegion(
                start.range.first..line.range.last,
                start.groupValues[2].trim().takeWhile { !it.isWhitespace() },
                bodyStart until line.range.first,
            ))
            cursor = line.range.last + 1
            opening = null
        }
    }
    val unfinished = opening
    if (unfinished == null) inline(cursor, text.length)
    else add(MarkdownCodeRegion(unfinished.range.first until text.length))
}
