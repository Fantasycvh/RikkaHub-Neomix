package me.rerere.bettertext.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes

data class FootnoteDefinition(
    val id: String,
    val number: Int,
    val rawBody: String,
    val atStreamEnd: Boolean,
)

data class FootnotePlaceholder(
    val id: String,
    val number: Int,
)

data class FootnoteExtraction(
    val body: String,
    val markerPrefix: String,
    val placeholders: Map<String, FootnotePlaceholder>,
    val items: List<FootnoteDefinition>,
    val definitionRanges: List<IntRange>,
    val hasDefinitions: Boolean,
)

/**
 * Extracts top-level `[^id]: ...` footnote definitions outside code/math fences and rewrites matching
 * `[^id]` references to collision-free inline tokens so GFM link definitions do not consume footnotes.
 */
object MarkdownFootnotes {
    private val defOpener = Regex("""^ {0,3}\[\^([^\s\[\]]+)\]:(?:[ \t]+(.*)|[ \t]*)$""")
    private val refPattern = Regex("""\[\^([^\s\[\]]+)\]""")
    private val fenceStart = Regex("""^ {0,3}(`{3,}|~{3,})""")
    private val nonContinuationStarter = Regex(
        """^ {0,3}(?:#{1,6}(?:[ \t]|$)|>|`{3,}|~{3,}|:{3,}|!!!|\?\?\?\+?|\$\$|\\\[|\[\^[^\s\[\]]+\]:|([-*_])(?:\s*\1){2,}\s*$|([-*+]|\d{1,9}[.)])[ \t]|---+[ \t]*$|===+[ \t]*$)"""
    )
    private val previewTokenRegex = Regex("""BTFN\d+N(\d+)X""")

    fun readablePreview(text: String): String =
        previewTokenRegex.replace(text) { "[${it.groupValues[1]}]" }

    fun hasDefinitions(source: String): Boolean =
        "[^" in source && scanDefinitionRanges(source).isNotEmpty()

    fun definitionRanges(source: String): List<IntRange> {
        if ("[^" !in source) return emptyList()
        return scanDefinitionRanges(source).map { it.range }
    }

    fun extract(source: String, streaming: Boolean = false): FootnoteExtraction {
        if ("[^" !in source) {
            return FootnoteExtraction(source, "", emptyMap(), emptyList(), emptyList(), hasDefinitions = false)
        }
        val scanned = scanDefinitionRanges(source)
        if (scanned.isEmpty()) {
            return FootnoteExtraction(source, "", emptyMap(), emptyList(), emptyList(), hasDefinitions = false)
        }

        val definitionsById = LinkedHashMap<String, ScannedDefinition>()
        for (def in scanned) {
            definitionsById.putIfAbsent(def.id, def)
        }

        val stripped = stripRanges(source, scanned.map { it.range })
        if ("[^" !in stripped) {
            return FootnoteExtraction(
                body = stripped,
                markerPrefix = "",
                placeholders = emptyMap(),
                items = emptyList(),
                definitionRanges = scanned.map { it.range },
                hasDefinitions = true,
            )
        }

        val strippedTree = parseTree(stripped)
        val pendingCode = if (streaming) unclosedCodeRange(stripped, strippedTree) else null
        val protected = collectProtectedRanges(stripped, strippedTree, pendingCode)
        val markerPrefix = pickMarkerPrefix(source)
        val numbers = LinkedHashMap<String, Int>()
        val placeholders = LinkedHashMap<String, FootnotePlaceholder>()
        val bodyOut = StringBuilder(stripped.length + 32)

        var cursor = 0
        for (match in refPattern.findAll(stripped)) {
            val start = match.range.first
            val endExclusive = match.range.last + 1
            if (start < cursor) continue
            if (isInsideProtected(start, protected) || isBackslashEscaped(stripped, start)) continue
            val nextChar = stripped.getOrNull(endExclusive)
            if (nextChar == '(' || nextChar == '[') continue
            val id = match.groupValues[1]
            if (id !in definitionsById) continue
            val number = numbers.getOrPut(id) { numbers.size + 1 }
            val token = "${markerPrefix}N${number}X"
            placeholders[token] = FootnotePlaceholder(id, number)
            bodyOut.append(stripped, cursor, start).append(token)
            cursor = endExclusive
        }
        if (cursor == 0) {
            return FootnoteExtraction(
                body = stripped,
                markerPrefix = markerPrefix,
                placeholders = emptyMap(),
                items = emptyList(),
                definitionRanges = scanned.map { it.range },
                hasDefinitions = true,
            )
        }
        bodyOut.append(stripped, cursor, stripped.length)
        val items = numbers.entries.map { (id, number) ->
            val def = definitionsById.getValue(id)
            FootnoteDefinition(
                id = id,
                number = number,
                rawBody = def.body,
                atStreamEnd = def.atStreamEnd,
            )
        }
        return FootnoteExtraction(
            body = bodyOut.toString(),
            markerPrefix = markerPrefix,
            placeholders = placeholders,
            items = items,
            definitionRanges = scanned.map { it.range },
            hasDefinitions = true,
        )
    }

    private data class ScannedDefinition(
        val id: String,
        val body: String,
        val range: IntRange,
        val atStreamEnd: Boolean,
    )

    private fun scanDefinitionRanges(source: String): List<ScannedDefinition> {
        val normalized = normalizeLineEndings(source)
        val lines = normalized.lines()
        val starts = IntArray(lines.size + 1)
        for (idx in lines.indices) {
            starts[idx + 1] = minOf(normalized.length, starts[idx] + lines[idx].length + 1)
        }
        val origStarts = IntArray(lines.size + 1)
        run {
            var pos = 0
            for (idx in lines.indices) {
                origStarts[idx] = pos
                pos += lines[idx].length
                if (source.startsWith("\r\n", pos)) pos += 2 else if (pos < source.length) pos += 1
            }
            origStarts[lines.size] = source.length
        }

        val results = mutableListOf<ScannedDefinition>()
        var fence = ""
        var inDisplayMath = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (fence.isNotEmpty()) {
                if (trimmed.startsWith(fence) && trimmed.all { it == fence[0] }) fence = ""
                i++
                continue
            }
            if (inDisplayMath) {
                if ("$$" in trimmed) inDisplayMath = false
                i++
                continue
            }
            fenceStart.find(line)?.let {
                fence = it.groupValues[1]
                i++
                continue
            }
            if (trimmed.startsWith("$$") && trimmed.indexOf("$$", 2) < 0) {
                inDisplayMath = true
                i++
                continue
            }

            val opener = defOpener.matchEntire(line)
            if (opener == null) {
                i++
                continue
            }

            val startLine = i
            val id = opener.groupValues[1]
            val defLines = ArrayList<String>()
            defLines += opener.groupValues[2].trimEnd()
            i++
            var sawBlank = false
            while (i < lines.size) {
                val next = lines[i]
                when {
                    next.isBlank() -> {
                        sawBlank = true
                        defLines += ""
                        i++
                    }
                    next.startsWith("    ") -> {
                        sawBlank = false
                        defLines += next.drop(4)
                        i++
                    }
                    next.startsWith('\t') -> {
                        sawBlank = false
                        defLines += next.drop(1)
                        i++
                    }
                    !sawBlank && !nonContinuationStarter.containsMatchIn(next) -> {
                        defLines += next.trimStart()
                        i++
                    }
                    else -> break
                }
            }
            while (defLines.size > 1 && defLines.last().isEmpty()) {
                defLines.removeAt(defLines.lastIndex)
                i--
            }
            val atStreamEnd = i >= lines.size || (i == lines.lastIndex && lines[i].isEmpty())
            val endOffset = origStarts[minOf(i, lines.size)]
            val rangeEnd = if (endOffset > origStarts[startLine]) endOffset - 1 else endOffset
            results += ScannedDefinition(
                id = id,
                body = defLines.joinToString("\n").trim(),
                range = origStarts[startLine]..rangeEnd,
                atStreamEnd = atStreamEnd,
            )
        }
        return results
    }

    private fun stripRanges(source: String, ranges: List<IntRange>): String {
        val sb = StringBuilder(source.length)
        var cursor = 0
        for (range in ranges) {
            val start = range.first.coerceIn(cursor, source.length)
            if (start > cursor) {
                sb.append(source, cursor, start)
            }
            cursor = (range.last + 1).coerceIn(start, source.length)
            // Keep at least one line break if removing a middle definition would join two lines.
            if (cursor < source.length && sb.isNotEmpty() && sb.last() != '\n') {
                sb.append('\n')
            }
        }
        if (cursor < source.length) {
            sb.append(source, cursor, source.length)
        }
        return sb.toString().trimEnd('\n')
    }

    private fun pickMarkerPrefix(source: String): String {
        var idx = 0
        while (true) {
            val candidate = "BTFN$idx"
            if (candidate !in source) return candidate
            idx++
        }
    }

    private fun collectProtectedRanges(text: String, tree: ASTNode, pendingCode: IntRange?): List<IntRange> {
        val out = ArrayList<IntRange>()
        collectNodeProtected(tree, out)
        if (pendingCode != null) {
            out.removeAll { it.first >= pendingCode.first }
            out += pendingCode
        }
        out.sortBy { it.first }
        return out
    }

    private fun collectNodeProtected(node: ASTNode, into: MutableList<IntRange>) {
        if (node.type in FOOTNOTE_PROTECTED_TYPES) {
            if (node.startOffset < node.endOffset) {
                into += node.startOffset until node.endOffset
            }
            return
        }
        for (child in node.children) collectNodeProtected(child, into)
    }

    private val FOOTNOTE_PROTECTED_TYPES = setOf(
        MarkdownElementTypes.CODE_FENCE,
        MarkdownElementTypes.CODE_BLOCK,
        MarkdownElementTypes.CODE_SPAN,
        GFMElementTypes.INLINE_MATH,
        GFMElementTypes.BLOCK_MATH,
        MarkdownTokenTypes.AUTOLINK,
        GFMTokenTypesCompat.GFM_AUTOLINK,
        MarkdownElementTypes.LINK_DESTINATION,
    )

    private object GFMTokenTypesCompat {
        val GFM_AUTOLINK = org.intellij.markdown.flavours.gfm.GFMTokenTypes.GFM_AUTOLINK
    }

    private fun isInsideProtected(pos: Int, ranges: List<IntRange>): Boolean {
        for (range in ranges) {
            if (range.first > pos) return false
            if (pos in range) return true
        }
        return false
    }

    private fun isBackslashEscaped(text: String, index: Int): Boolean {
        var count = 0
        var p = index - 1
        while (p >= 0 && text[p] == '\\') {
            count++
            p--
        }
        return count % 2 == 1
    }
}
