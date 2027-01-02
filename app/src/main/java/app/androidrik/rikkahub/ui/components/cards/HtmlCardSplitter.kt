package app.androidrik.rikkahub.ui.components.cards

import me.rerere.bettertext.markdown.MarkdownContainers

sealed interface MessagePiece {
    data class Markdown(val content: String) : MessagePiece
    data class HtmlCard(
        val html: String,
        val title: String? = null,
        val collapsedByDefault: Boolean = false,
        val sourceLanguage: String = "html",
    ) : MessagePiece
}

/**
 * Splits a closed Markdown message segment into interleaved [MessagePiece.Markdown] and
 * [MessagePiece.HtmlCard] blocks while keeping code examples and inline markup intact.
 */
object HtmlCardSplitter {
    private val marker = Regex("<|&lt;|`+|~{3,}", RegexOption.IGNORE_CASE)
    private val fence = Regex("""(`{3,}|~{3,})(.*)""")
    private val blockPrefix = Regex("""(?:>|(?:[-+*]|[0-9]{1,9}[.)])(?=[ \t]))[ \t]?""")
    private val tag = Regex(
        """<!--[\s\S]*?-->|<!doctype\s+html[^<>]*>|</?([a-z][\w:-]*)\b(?:[^>"']++|"[^"]*"|'[^']*')*+>""",
        RegexOption.IGNORE_CASE,
    )
    private val containers = setOf("div", "section", "article", "main", "aside", "header", "footer", "table", "svg")
    private val nestedUi = containers + setOf("p", "ul", "ol", "li", "img", "label", "progress", "meter", "h1", "h2", "h3", "h4")
    private val widgets = setOf("style", "script", "form", "button", "input", "select", "canvas", "iframe")
    private val rawText = setOf("style", "script", "textarea", "title")
    private val voidTags = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")
    private val cardAttributes = setOf("style", "class", "id")
    private val explicitCardFences = setOf("html-card", "rikka-card", "rikka-status", "svg-card", "svg")
    private val svgFences = setOf("svg", "svg-card")
    private val htmlFences = setOf("html", "htm")
    private val svgOpening = Regex("""<svg(?=\s|>|/)""", RegexOption.IGNORE_CASE)
    private val svgClosing = Regex("""</svg\s*>""", RegexOption.IGNORE_CASE)
    private val svgGraphics = setOf(
        "path", "rect", "circle", "ellipse", "line", "polyline", "polygon", "text", "g", "use", "image", "foreignobject",
    )
    private val summary = Regex("""^\s*<summary\b[^>]*>([\s\S]*?)</summary\s*>""", RegexOption.IGNORE_CASE)
    private val htmlAttribute = Regex("""([^\s=/<>]+)(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+))?""")
    private val titlePatterns = listOf(
        Regex("""<!--\s*title\s*:\s*([\s\S]*?)-->""", RegexOption.IGNORE_CASE),
        Regex("""<title\b[^>]*>([\s\S]*?)</title\s*>""", RegexOption.IGNORE_CASE),
        Regex("""<h[1-4]\b[^>]*>([\s\S]*?)</h[1-4]\s*>""", RegexOption.IGNORE_CASE),
    )
    private val entity = Regex("""&(lt|gt|quot|apos|amp|nbsp|#39);""", RegexOption.IGNORE_CASE)
    private val escapedCardStart = Regex("""&lt;(?:!doctype\b|html\b|style\b)""", RegexOption.IGNORE_CASE)

    // Ordinary code samples are not card candidates. Avoid projecting every container and
    // protected code range just to disprove a card on the final, synchronous preflight.
    // This is a necessary condition only: the full splitter still decides context and flags.
    private fun mayContainCard(text: String): Boolean {
        if ('<' in text || ('&' in text && escapedCardStart.containsMatchIn(text))) return true
        return hasCardFenceHint(text, "```") || hasCardFenceHint(text, "~~~")
    }

    private fun hasCardFenceHint(text: String, fence: String): Boolean {
        var start = text.indexOf(fence)
        while (start >= 0) {
            var info = start + fence.length
            while (info < text.length && text[info] == fence[0]) info++
            while (info < text.length && text[info].isWhitespace()) info++
            if (explicitCardFences.any { text.startsWith(it, info, ignoreCase = true) } ||
                htmlFences.any { text.startsWith(it, info, ignoreCase = true) }
            ) return true
            start = text.indexOf(fence, info)
        }
        return false
    }

    fun hasHtmlCard(
        text: String,
        autoRenderFencedHtml: Boolean = true,
        autoRenderRawHtml: Boolean = autoRenderFencedHtml,
    ): Boolean {
        return split(text, autoRenderFencedHtml, autoRenderRawHtml).any { it is MessagePiece.HtmlCard }
    }

    fun split(
        text: String,
        autoRenderFencedHtml: Boolean = true,
        autoRenderRawHtml: Boolean = autoRenderFencedHtml,
    ): List<MessagePiece> = splitInternal(
        content = text,
        autoRenderFencedHtml = autoRenderFencedHtml,
        autoRenderRawHtml = autoRenderRawHtml,
        allowDetails = true,
    )

    private fun splitInternal(
        content: String,
        autoRenderFencedHtml: Boolean,
        autoRenderRawHtml: Boolean,
        allowDetails: Boolean,
    ): List<MessagePiece> {
        if (!mayContainCard(content)) return listOf(MessagePiece.Markdown(content))
        val protectedContainers = MarkdownContainers.Default.project(content).ranges
        var containerIndex = 0
        val pieces = mutableListOf<MessagePiece>()
        var cursor = 0
        var markdownStart = 0
        var renderedFence = false
        val decoded by lazy(LazyThreadSafetyMode.NONE) { decodeWithOffsets(content) }
        val code = protectedCodeRanges(content)
        val codeCursor = CodeRangeCursor(code)
        val index by lazy(LazyThreadSafetyMode.NONE) { indexElementEnds(content, code) }
        val decodedIndex by lazy(LazyThreadSafetyMode.NONE) {
            indexElementEnds(decoded.first, protectedCodeRanges(decoded.first))
        }

        fun emit(start: Int, end: Int, card: MessagePiece.HtmlCard) {
            if (start > markdownStart) {
                pieces += MessagePiece.Markdown(content.substring(markdownStart, start))
            }
            pieces += card
            markdownStart = end
        }

        while (cursor < content.length) {
            val next = marker.find(content, cursor) ?: break
            val start = next.range.first
            cursor = next.range.last + 1
            while (containerIndex < protectedContainers.size && protectedContainers[containerIndex].last < start) containerIndex++
            val range = protectedContainers.getOrNull(containerIndex)
            if (range != null && start in range) {
                cursor = range.last + 1
                continue
            }
            val protected = codeCursor.at(start)
            if (protected != null) {
                cursor = protected.end
                val lang = protected.language
                val isSvgFence = lang in svgFences
                val isExplicitCardFence = lang in explicitCardFences
                val isPlainHtmlFence = lang in htmlFences
                if (isExplicitCardFence || (autoRenderFencedHtml && isPlainHtmlFence)) {
                    val html = content.substring(protected.bodyStart, protected.bodyEnd).trim()
                    if (html.isNotEmpty() && (!isSvgFence || containsSvgElement(html))) {
                        renderedFence = true
                        emit(
                            protected.start,
                            cursor,
                            card(
                                html = html,
                                isSvg = isSvgFence,
                                collapsedByDefault = protected.collapsed,
                            ),
                        )
                    }
                }
                continue
            }
            if (next.value.startsWith('`') || next.value.startsWith('~')) {
                cursor = skipInlineCode(content, next)
                continue
            }
            if (start > 0 && content[start - 1] == '\\') continue
            if (next.value.equals("&lt;", ignoreCase = true)) {
                if (!autoRenderRawHtml || escapedCardStart.matchAt(content, start) == null) continue
                val (decodedText, originalOffsets) = decoded
                val decodedStart = originalOffsets.binarySearch(start)
                if (decodedStart < 0) continue
                val parsed = rawCard(
                    content = decodedText,
                    start = decodedStart,
                    autoRenderFencedHtml = autoRenderFencedHtml,
                    autoRenderRawHtml = autoRenderRawHtml,
                    allowDetails = allowDetails,
                    index = decodedIndex,
                    atBlockBoundary = isBlockBoundary(decodedText, decodedStart),
                )
                if (parsed != null) {
                    cursor = originalOffsets[parsed.first]
                    emit(start, cursor, parsed.second)
                }
                continue
            }
            val parsed = rawCard(
                content = content,
                start = start,
                autoRenderFencedHtml = autoRenderFencedHtml,
                autoRenderRawHtml = autoRenderRawHtml,
                allowDetails = allowDetails,
                index = index,
                atBlockBoundary = isBlockBoundary(content, start),
            )
            if (parsed != null) {
                cursor = parsed.first
                emit(start, cursor, parsed.second)
            } else {
                cursor = tag.matchAt(content, start)?.let { match ->
                    if (match.name() == "details" && !match.value.startsWith("</")) {
                        index.ends[start] ?: match.range.last + 1
                    } else {
                        match.range.last + 1
                    }
                } ?: cursor
            }
        }
        if (markdownStart < content.length) {
            pieces += MessagePiece.Markdown(content.substring(markdownStart))
        }
        if (!allowDetails && renderedFence && pieces.count { it is MessagePiece.HtmlCard } != 1) {
            return listOf(MessagePiece.Markdown(content))
        }
        return pieces.ifEmpty { listOf(MessagePiece.Markdown(content)) }
    }

    private fun isBlockBoundary(content: String, offset: Int): Boolean {
        var idx = offset - 1
        while (idx >= 0) {
            val c = content[idx]
            if (c == '\n') return true
            if (c != ' ' && c != '\t' && c != '\r') return false
            idx--
        }
        return true
    }

    private fun rawCard(
        content: String,
        start: Int,
        autoRenderFencedHtml: Boolean,
        autoRenderRawHtml: Boolean,
        allowDetails: Boolean,
        index: ElementIndex,
        atBlockBoundary: Boolean,
    ): Pair<Int, MessagePiece.HtmlCard>? {
        val first = tag.matchAt(content, start) ?: return null
        if (first.value.startsWith("</")) return null
        val ends = index.ends
        val name = first.name()
        var end = when {
            first.value.startsWith("<!doctype", ignoreCase = true) -> {
                if (!autoRenderRawHtml) return null
                val element = index.documentElements[start] ?: return null
                ends[element] ?: return null
            }
            first.value.startsWith("<!--") && titlePatterns.first().matches(first.value) -> {
                val next = tag.find(content, first.range.last + 1)?.takeUnless { it.value.startsWith("<!--") }
                    ?: return null
                if (content.substring(first.range.last + 1, next.range.first).isNotBlank()) return null
                val (nextEnd, nextCard) = rawCard(
                    content = content,
                    start = next.range.first,
                    autoRenderFencedHtml = autoRenderFencedHtml,
                    autoRenderRawHtml = autoRenderRawHtml,
                    allowDetails = allowDetails,
                    index = index,
                    atBlockBoundary = atBlockBoundary,
                ) ?: return null
                return nextEnd to nextCard.copy(title = extractTitle(first.value) ?: nextCard.title)
            }
            name in containers || name in widgets || name == "html" || name == "details" ->
                ends[start] ?: return null
            else -> return null
        }
        if (name == "details") {
            if (!allowDetails || first.value.endsWith("/>")) return null
            val body = content.substring(first.range.last + 1, content.lastIndexOf("</", end - 1))
            val heading = summary.find(body)
            val pieces = splitInternal(
                content = body.drop(heading?.let { it.range.last + 1 } ?: 0),
                autoRenderFencedHtml = autoRenderFencedHtml,
                autoRenderRawHtml = autoRenderRawHtml,
                allowDetails = false,
            )
            val inner = pieces.filterIsInstance<MessagePiece.HtmlCard>()
            if (inner.isEmpty() || pieces.any { it is MessagePiece.Markdown && it.content.isNotBlank() }) {
                return null
            }
            val singleSvg = inner.size == 1 && inner.first().sourceLanguage == "svg"
            return end to MessagePiece.HtmlCard(
                html = inner.joinToString("\n") { it.html },
                title = heading?.groupValues?.get(1)?.let(::readableTitle) ?: inner.first().title,
                collapsedByDefault = htmlAttribute.findAll(first.value, "<details".length)
                    .none { it.groupValues[1].equals("open", ignoreCase = true) },
                sourceLanguage = if (singleSvg) "svg" else "html",
            )
        }
        if (name == "style" || name == "script") {
            if (!autoRenderRawHtml) return null
            while (true) {
                val next = tag.find(content, end) ?: break
                if (content.substring(end, next.range.first).isNotBlank() || next.value.startsWith("</")) break
                val nextName = next.name()
                if (nextName !in widgets && nextName !in containers) break
                end = ends[next.range.first] ?: break
                if (nextName != "style" && nextName != "script") break
            }
        }
        if (name in containers || name == "style" || name == "script") {
            while (true) {
                val next = adjacentTag(content, end) ?: break
                val nextEnd = ends[next.range.first] ?: break
                if (next.name() == "style") {
                    val following = adjacentTag(content, nextEnd)
                    if (following?.name() in containers) break
                } else if (next.name() != "script") {
                    break
                }
                end = nextEnd
            }
        }
        val followingExample = index.exampleStarts.binarySearch(start).let { if (it < 0) -it - 1 else it }
        if (index.exampleStarts.getOrNull(followingExample)?.let { it < end } == true) return null
        val html = content.substring(start, end)
        val isStandaloneSvg = svgOpening.matchAt(first.value, 0) != null && end == ends[start]
        if (isStandaloneSvg) {
            if (!containsSvgElement(html) || !hasSvgGraphicOrViewBox(html)) return null
            val hasScript = containsScriptTag(html)
            return end to card(html = html, isSvg = !hasScript)
        }
        if (!autoRenderRawHtml) return null
        if (!atBlockBoundary && !first.value.startsWith("<!doctype", true) && name != "html") {
            return null
        }
        if (!shouldRenderAsHtmlCard(html)) return null
        return end to card(html = html, isSvg = false)
    }

    private fun containsScriptTag(html: String): Boolean =
        tag.findAll(html).any { !it.value.startsWith("</") && it.name() == "script" }

    private fun hasSvgGraphicOrViewBox(html: String): Boolean {
        for (match in tag.findAll(html)) {
            if (match.value.startsWith("</")) continue
            val name = match.name()
            if (name in svgGraphics) return true
            if (name == "svg" && htmlAttribute.findAll(match.value, name.length + 1).any {
                    '=' in it.value && it.groupValues[1].equals("viewbox", ignoreCase = true)
                }
            ) return true
        }
        return false
    }

    fun shouldRenderAsHtmlCard(html: String): Boolean {
        var uiCount = 0
        var hasContainer = false
        var svgDepth = 0
        for (opening in tag.findAll(html)) {
            val name = opening.name()
            if (opening.value.startsWith("</")) {
                if (svgDepth > 0 && svgClosing.matches(opening.value)) svgDepth--
                continue
            }
            val isSvg = name == "svg" && svgOpening.matchAt(opening.value, 0) != null
            if (isSvg && !opening.value.endsWith("/>")) svgDepth++
            if (svgDepth > 0 && name in svgGraphics) return true
            if (name == "html" || name in widgets || opening.value.startsWith("<!doctype", true)) return true
            if (name in containers) {
                hasContainer = true
                if (htmlAttribute.findAll(opening.value, name.length + 1).any {
                        val attribute = it.groupValues[1].lowercase()
                        '=' in it.value && (attribute in cardAttributes || isSvg && attribute == "viewbox")
                    }
                ) return true
            }
            if (name in nestedUi) uiCount++
        }
        return hasContainer && uiCount >= 4
    }

    internal fun containsSvgElement(html: String): Boolean {
        var depth = 0
        var hasCompleteSvg = false
        var cursor = 0
        for (match in tag.findAll(html)) {
            if (match.range.first < cursor) continue
            val markup = match.value
            val name = match.name()
            if (name == "svg" && svgOpening.matchAt(markup, 0) != null) {
                if (markup.endsWith("/>")) {
                    if (depth == 0) hasCompleteSvg = true
                } else {
                    depth++
                }
            } else if (svgClosing.matches(markup)) {
                if (depth == 0) return false
                depth--
                if (depth == 0) hasCompleteSvg = true
            } else if (name in rawText && !markup.startsWith("</") && !markup.endsWith("/>")) {
                cursor = rawEnd(html, name, match.range.last + 1) ?: return false
            }
        }
        return hasCompleteSvg && depth == 0
    }

    private fun adjacentTag(content: String, end: Int): MatchResult? {
        var start = end
        while (start < content.length && content[start].isWhitespace()) start++
        return tag.matchAt(content, start)?.takeUnless { it.value.startsWith("</") }
    }

    private data class ElementIndex(
        val ends: Map<Int, Int>,
        val documentElements: Map<Int, Int>,
        val exampleStarts: List<Int>,
    )

    private fun indexElementEnds(content: String, code: List<CodeRange>): ElementIndex {
        val ends = mutableMapOf<Int, Int>()
        val openings = mutableMapOf<String, ArrayDeque<Int>>()
        val documentElements = mutableMapOf<Int, Int>()
        val awaitingBody = mutableListOf<Int>()
        var precedingDoctype: Int? = null
        val codeCursor = CodeRangeCursor(code)
        var cursor = 0
        while (cursor < content.length) {
            val next = marker.find(content, cursor) ?: break
            val start = next.range.first
            cursor = next.range.last + 1
            val protected = codeCursor.at(start)
            if (protected != null) {
                cursor = protected.end
                continue
            }
            if (next.value.startsWith('`') || next.value.startsWith('~')) {
                cursor = skipInlineCode(content, next)
                continue
            }
            if (start > 0 && content[start - 1] == '\\') continue
            if (next.value.equals("&lt;", ignoreCase = true)) continue
            val match = tag.matchAt(content, start) ?: continue
            cursor = match.range.last + 1
            val name = match.name()
            val closing = match.value.startsWith("</")
            precedingDoctype?.let {
                if (name == "html" && !closing) documentElements[it] = start else awaitingBody += it
            }
            precedingDoctype = start.takeIf { match.value.startsWith("<!doctype", ignoreCase = true) }
            if (name == "body" && !closing) {
                for (doctype in awaitingBody) documentElements[doctype] = start
                awaitingBody.clear()
            }
            when {
                name.isEmpty() -> continue
                closing -> openings[name]?.removeLastOrNull()?.let { ends[it] = cursor }
                name in voidTags || match.value.endsWith("/>") -> ends[start] = cursor
                name in rawText -> {
                    cursor = rawEnd(content, name, cursor) ?: break
                    ends[start] = cursor
                }
                else -> openings.getOrPut(name) { ArrayDeque() }.addLast(start)
            }
        }
        return ElementIndex(ends, documentElements, code.filter { it.blocksRawCard }.map { it.start })
    }

    private data class CodeRange(
        val start: Int,
        val end: Int,
        val blocksRawCard: Boolean = false,
        val language: String? = null,
        val collapsed: Boolean = false,
        val bodyStart: Int = 0,
        val bodyEnd: Int = 0,
    )

    private class CodeRangeCursor(private val ranges: List<CodeRange>) {
        private var index = 0

        fun at(offset: Int): CodeRange? {
            while (index < ranges.size && ranges[index].end <= offset) index++
            return ranges.getOrNull(index)?.takeIf { it.start <= offset }
        }
    }

    private data class OpenFence(
        val start: Int,
        val bodyStart: Int,
        val ticks: String,
        val language: String?,
        val collapsed: Boolean,
        val quoteDepth: Int,
        val listIndent: Int,
    )

    private fun protectedCodeRanges(content: String): List<CodeRange> {
        val result = mutableListOf<CodeRange>()
        var opening: OpenFence? = null
        var activeListIndent = 0
        var previousQuoteDepth = 0
        var afterBlank = true
        var start = 0
        while (start < content.length) {
            val lineEnd = content.indexOf('\n', start).let { if (it < 0) content.length else it }
            val nextLine = minOf(lineEnd + 1, content.length)
            val line = content.substring(start, lineEnd).trimEnd('\r')
            var offset = 0
            var quoteDepth = 0
            var listPrefixEnd = 0
            var quotePrefixEnd = 0
            while (true) {
                val indentStart = offset
                while (offset < line.length && (line[offset] == ' ' || line[offset] == '\t')) offset++
                val indentationBase = if (indentStart == quotePrefixEnd && quoteDepth == previousQuoteDepth &&
                    offset - indentStart >= activeListIndent
                ) {
                    indentStart + activeListIndent
                } else {
                    indentStart
                }
                if (offset - indentationBase >= 4 || '\t' in line.substring(indentationBase, offset)) break
                val prefix = blockPrefix.matchAt(line, offset) ?: break
                offset = prefix.range.last + 1
                if (prefix.value.startsWith('>')) {
                    quoteDepth++
                    quotePrefixEnd = offset
                } else {
                    listPrefixEnd = offset
                }
            }
            val indent = offset - quotePrefixEnd
            val blank = offset == line.length
            val ticks = fence.matchAt(line, offset)
            val open = opening
            if (open != null) {
                if (quoteDepth < open.quoteDepth || !blank && indent < open.listIndent) {
                    result += CodeRange(open.start, start, blocksRawCard = true)
                    opening = null
                } else {
                    if (ticks != null) {
                        val markerStr = ticks.groupValues[1]
                        if (markerStr.first() == open.ticks.first() &&
                            markerStr.length >= open.ticks.length &&
                            ticks.groupValues[2].isBlank()
                        ) {
                            result += CodeRange(
                                start = open.start,
                                end = lineEnd,
                                blocksRawCard = true,
                                language = open.language,
                                collapsed = open.collapsed,
                                bodyStart = open.bodyStart,
                                bodyEnd = start,
                            )
                            opening = null
                        }
                    }
                    afterBlank = blank
                    start = nextLine
                    continue
                }
            }
            if (previousQuoteDepth != quoteDepth || !blank && indent < activeListIndent) activeListIndent = 0
            if (listPrefixEnd > quotePrefixEnd) activeListIndent = listPrefixEnd - quotePrefixEnd
            previousQuoteDepth = quoteDepth
            val codeIndent = indent - activeListIndent
            val indented = codeIndent >= 4 ||
                '\t' in line.substring((quotePrefixEnd + activeListIndent).coerceAtMost(offset), offset)
            if (!blank && indented) {
                result += CodeRange(start, nextLine, blocksRawCard = afterBlank || quoteDepth > 0)
            } else if (ticks != null) {
                val markerStr = ticks.groupValues[1]
                val info = ticks.groupValues[2].trim()
                if (markerStr.first() != '`' || '`' !in info) {
                    val tokens = if (info.isEmpty()) emptyList() else info.split(Regex("""\s+"""))
                    val language = tokens.firstOrNull()?.lowercase()?.takeIf { quoteDepth == 0 && activeListIndent == 0 }
                    val collapsed = tokens.drop(1).any { it.equals("collapsed", ignoreCase = true) }
                    opening = OpenFence(start, nextLine, markerStr, language, collapsed, quoteDepth, activeListIndent)
                }
            }
            afterBlank = blank
            start = nextLine
        }
        opening?.let { result += CodeRange(it.start, content.length, blocksRawCard = true) }
        return result
    }

    private fun skipInlineCode(content: String, marker: MatchResult): Int {
        val end = marker.range.last + 1
        if (!marker.value.startsWith('`')) return end
        return Regex("(?<!`)" + marker.value + "(?!`)").find(content, end)?.range?.last?.plus(1) ?: end
    }

    private fun rawEnd(content: String, name: String, start: Int): Int? =
        Regex("</$name\\s*>", RegexOption.IGNORE_CASE).find(content, start)?.range?.last?.plus(1)

    private fun MatchResult.name(): String = groupValues[1].lowercase()

    private fun card(
        html: String,
        isSvg: Boolean,
        collapsedByDefault: Boolean = false,
    ) = MessagePiece.HtmlCard(
        html = html,
        title = extractTitle(html),
        collapsedByDefault = collapsedByDefault,
        sourceLanguage = if (isSvg) "svg" else "html",
    )

    internal fun extractTitle(html: String): String? =
        titlePatterns.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1)?.let(::readableTitle) }

    private fun readableTitle(html: String): String? = entity.replace(tag.replace(html, "")) {
        decodeEntity(it.value).toString()
    }.replace(Regex("""\s+"""), " ").trim().take(80).trim().takeIf { it.isNotEmpty() }

    private fun decodeWithOffsets(content: String): Pair<String, IntArray> {
        val offsets = IntArray(content.length + 1)
        var source = 0
        val decoded = buildString {
            for (match in entity.findAll(content)) {
                while (source < match.range.first) {
                    offsets[length] = source
                    append(content[source++])
                }
                offsets[length] = source
                append(decodeEntity(match.value))
                source = match.range.last + 1
            }
            while (source < content.length) {
                offsets[length] = source
                append(content[source++])
            }
        }
        offsets[decoded.length] = content.length
        return decoded to offsets.copyOf(decoded.length + 1)
    }

    private fun decodeEntity(value: String): Char = when (value.lowercase()) {
        "&lt;" -> '<'
        "&gt;" -> '>'
        "&quot;" -> '"'
        "&apos;", "&#39;" -> '\''
        "&nbsp;" -> ' '
        else -> '&'
    }
}
