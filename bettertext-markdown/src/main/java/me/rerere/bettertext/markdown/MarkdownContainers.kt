package me.rerere.bettertext.markdown

import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

enum class CalloutKind(vararg val aliases: String) {
    NOTE("info", "todo"), TIP("hint"), IMPORTANT, WARNING("warn", "attention"), CAUTION("danger"),
    SUCCESS("check", "done"), ERROR("failure", "fail", "missing"), QUESTION("faq", "help"), EXAMPLE,
    QUOTE("cite"), SUMMARY("abstract", "tldr"), BUG;

    companion object {
        private val names = entries.flatMap { kind ->
            (kind.aliases.toList() + kind.name.lowercase()).map { it to kind }
        }.toMap()

        fun of(name: String) = names[name.lowercase()]
    }
}

/** Source offsets belong to the input, never to the projected Markdown. */
data class ContainerProjection(val markdown: String, val ranges: List<IntRange>)

data class ContainerHeader(
    val name: String,
    val fold: Char?,
    val hideTitle: Boolean,
    val closed: Boolean,
) {
    val kind get() = CalloutKind.of(name)
}

/**
 * Normalize explicitly marked containers to a quoted header paragraph plus quoted body.
 * Ordinary GFM handles nesting, reference definitions, inline formatting and streaming chunks.
 * No HTML or user-supplied attributes are generated. Unregistered names stay ordinary Markdown.
 */
class MarkdownContainers(private val extraNames: Set<String> = emptySet()) {
    private val normalizedExtra = extraNames.map { it.lowercase() }.toSet()

    private fun isCallout(name: String) = CalloutKind.of(name) != null

    private fun isColonAllowed(name: String, parentName: String?): Boolean {
        val lower = name.lowercase()
        return isCallout(lower) ||
            lower in BLOCK_CONTAINERS ||
            lower in normalizedExtra ||
            (parentName != null && lower in CHILD_CONTAINERS[parentName.lowercase()].orEmpty())
    }

    private fun isHeaderAllowed(name: String): Boolean {
        val lower = name.lowercase()
        return isCallout(lower) ||
            lower in BLOCK_CONTAINERS ||
            lower in ALL_CHILD_CONTAINERS ||
            lower in normalizedExtra
    }

    /** Called on a freshly parsed DOM, before soft line breaks can become spaces. */
    fun takeHeader(quote: Element): ContainerHeader? {
        val paragraph = quote.firstElementChild()?.takeIf { it.normalName() == "p" } ?: return null
        val node = paragraph.firstChild() as? TextNode ?: return null
        val match = header.find(node.wholeText) ?: return null
        val name = match.groupValues[1].lowercase()
        if (!isHeaderAllowed(name)) return null
        val rest = node.wholeText.substring(match.value.length)
        val hidden = rest == "\"\"" && paragraph.childNodeSize() == 1
        node.text(if (hidden) "" else rest)
        return ContainerHeader(name, match.groupValues[3].singleOrNull(), hidden, closed = match.groupValues[2] == "!")
    }

    fun project(source: String, streaming: Boolean = false): ContainerProjection =
        scan(source, streaming, 0, parentName = null)

    private fun scan(source: String, streaming: Boolean, depth: Int, parentName: String?): ContainerProjection {
        if (depth >= 16 || (!source.contains("[!") && !source.contains(":::") &&
                !source.contains("!!!") && !source.contains("???") &&
                !(streaming && partial.containsMatchIn(source.takeLast(80))))) {
            return ContainerProjection(source, emptyList())
        }
        val lines = source.lines()
        val starts = IntArray(lines.size + 1)
        for (i in lines.indices) {
            var end = starts[i] + lines[i].length
            if (source.startsWith("\r\n", end)) end++
            starts[i + 1] = minOf(source.length, end + 1)
        }
        val out = StringBuilder()
        val ranges = mutableListOf<IntRange>()
        var copied = 0
        var i = 0
        val guard = Guard()
        while (i < lines.size) {
            val start = i++
            val line = lines[start]
            if (guard.protected(line)) continue
            val quote = quoted.matchEntire(line)
            val colon = colonOpen.matchEntire(line)
            val admonition = mkDocs.matchEntire(line)
            val opener = quote ?: colon ?: admonition
            if (streaming && start == lines.lastIndex && (opener != null || partial.matches(line))) {
                out.append(source, copied, starts[start])
                copied = source.length
                break
            }
            if (opener == null) continue
            val name = opener.groupValues[2].lowercase()
            val valid = if (colon != null) isColonAllowed(name, parentName) else isCallout(name)
            var fold = opener.groupValues[3]
            var title = opener.groupValues[4].trim()
            val body = ArrayList<String>()
            var closed = true
            when {
                quote != null -> {
                    if (!valid) continue
                    while (i < lines.size) {
                        val next = quoteLine.matchEntire(lines[i]) ?: break
                        body += next.groupValues[1]
                        i++
                    }
                }
                colon != null -> {
                    val fences = mutableListOf(colon.groupValues[1].length)
                    val inner = Guard()
                    while (i < lines.size) {
                        val next = lines[i++]
                        if (!inner.protected(next)) {
                            val nested = colonOpen.matchEntire(next)
                            if (nested != null) fences += nested.groupValues[1].length
                            else if (colonEnd.matches(next) && next.trim().length >= fences.last()) {
                                fences.removeAt(fences.lastIndex)
                                if (fences.isEmpty()) break
                            } else if (streaming && i == lines.size && next.trim().let {
                                    it.isNotEmpty() && it.all { c -> c == ':' } && it.length < fences.last()
                                }) break
                        }
                        body += next
                    }
                    closed = fences.isEmpty()
                    if (!valid || (!streaming && !closed)) continue
                }
                else -> {
                    fold = when (opener.groupValues[1]) {
                        "???" -> "-"
                        "???+" -> "+"
                        else -> ""
                    }
                    title = if (title == "\"\"") title else title.removeSurrounding("\"")
                    while (i < lines.size) {
                        val next = lines[i]
                        body += when {
                            next.isBlank() -> ""
                            next.startsWith("    ") -> next.drop(4)
                            next.startsWith('\t') -> next.drop(1)
                            else -> break
                        }
                        i++
                    }
                    while (body.lastOrNull() == "") {
                        body.removeAt(body.lastIndex)
                        i--
                    }
                    if (!valid) continue
                }
            }
            val end = starts[i]
            ranges += starts[start] until end
            out.append(source, copied, starts[start])
            if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
            // Keep IntelliJ GFM's own alert provider from discarding a titleless marker.
            out.append("> [\\!").append(name).append(if (closed) "!]" else "?]").append(fold)
            if (title.isNotEmpty()) out.append(' ').append(title)
            if (body.isNotEmpty()) {
                out.append("\n>")
                val inner = scan(
                    body.joinToString("\n"),
                    streaming && end == source.length && (colon == null || !closed),
                    depth + 1,
                    parentName = if (colon != null) name else null,
                )
                inner.markdown.lineSequence().forEach { out.append("\n> ").append(it) }
            }
            if (end < source.length) out.append("\n\n")
            copied = end
        }
        if (copied == 0) return ContainerProjection(source, ranges)
        return ContainerProjection(out.append(source, copied, source.length).toString(), ranges)
    }

    /** Track literal regions even inside a colon container so a sample closer is harmless. */
    private class Guard {
        private var fence = ""
        private var math = ""
        private var ticks = 0
        fun protected(line: String): Boolean {
            val trimmed = line.trim()
            if (fence.isNotEmpty()) {
                if (trimmed.startsWith(fence) && trimmed.all { it == fence[0] }) fence = ""
                return true
            }
            if (math.isNotEmpty()) {
                if (math in trimmed) math = ""
                return true
            }
            if (ticks == 0) {
                fenceStart.find(line)?.let { fence = it.groupValues[1]; return true }
                for ((open, close) in delimiters) {
                    if (trimmed.startsWith(open) && trimmed.indexOf(close, open.length) < 0) {
                        math = close
                        return true
                    }
                }
            }
            val inside = ticks != 0
            if ('`' in line) for (run in backticks.findAll(line)) {
                if (ticks == 0) ticks = run.value.length else if (ticks == run.value.length) ticks = 0
            }
            return inside
        }
    }

    companion object {
        private val BLOCK_CONTAINERS = setOf(
            "steps", "timeline", "tabs", "compare", "details", "metrics",
            "progress", "rating", "ranking", "sparkline",
        )
        private val CHILD_CONTAINERS = mapOf(
            "tabs" to setOf("tab"),
            "compare" to setOf("item", "col", "side", "option"),
        )
        private val ALL_CHILD_CONTAINERS = CHILD_CONTAINERS.values.flatten().toSet()

        val Default = MarkdownContainers()
        private val projectedMarker = Regex("""> \[\\!([\w-]+)[!?]]""")
        fun readablePreview(text: String) = projectedMarker.replace(text) { "> [!${it.groupValues[1]}]" }
        private val header = Regex("""^\[!([\w-]+)([!?])]([+-]?)(?:[ \t]+|$)""")
        private val quoted = Regex("""^ {0,3}(>)[ \t]*\[!([\w-]+)]([+-]?)(?:[ \t]+(.*))?$""")
        private val quoteLine = Regex("""^ {0,3}>[ \t]?(.*)$""")
        private val colonOpen = Regex("""^ {0,3}(:{3,})[ \t]*([\w-]+?)([+-]?)(?:[ \t]+(.*))?$""")
        private val colonEnd = Regex("""^ {0,3}:{3,}[ \t]*$""")
        private val mkDocs = Regex("""^ {0,3}(!!!|\?\?\?\+?)[ \t]+([\w-]+)()([ \t]+"[^"]*"[ \t]*|[ \t]*)$""")
        private val partial = Regex("""(?:^|\n) {0,3}(?:>[ \t]*\[(?:![\w-]*)?|:{1,2}|!{1,2}|\?{1,2}|(?::{3,}|!!!|\?\?\?\+?)(?:[ \t]+[^\n]*)?)$""")
        private val fenceStart = Regex("""^ {0,3}(`{3,}|~{3,})""")
        private val backticks = Regex("""(?<!\\)`+""")
        private val delimiters = listOf("$$" to "$$", "\\[" to "\\]", "\\(" to "\\)")
    }
}
