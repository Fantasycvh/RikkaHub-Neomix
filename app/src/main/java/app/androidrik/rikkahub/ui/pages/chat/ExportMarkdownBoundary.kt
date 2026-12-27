package app.androidrik.rikkahub.ui.pages.chat

private val formattingTags = setOf("i", "s", "strike", "del")
private val exportFenceLine = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
private val exportInlineOrTag = Regex(
    """(?<!`)(`++)(?!`).*?(?<!`)\1(?!`)|<!--|<!\[CDATA\[|<\?|</?(?:script|style|textarea|title|xmp|plaintext|iframe|noscript|template|redacted|details|pre|i|s|del|strike)\b""",
    RegexOption.IGNORE_CASE,
)

/**
 * Every text part was rendered separately in chat. A reader opens the exported file as one
 * Markdown document, so an unfinished block must end before the next attachment or message.
 * Keep in sync with web-ui/app/lib/export-markdown.ts.
 */
internal fun boundExportMarkdown(raw: String, quoted: Boolean = false): String {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n')
    if ('`' !in text && "~~~" !in text && '<' !in text && "$$" !in text) return text

    var fence: String? = null
    var math = false
    val containers = mutableListOf<String>()
    return buildString(text.length) {
        text.lineSequence().forEachIndexed { index, line ->
            if (index > 0) append('\n')
            val match = exportFenceLine.matchEntire(line)
            val marker = match?.groupValues?.get(1)
            val info = match?.groupValues?.get(2).orEmpty()
            val open = fence
            when {
                open != null -> {
                    if (marker != null && marker.startsWith(open) && info.isBlank()) fence = null
                    append(line)
                }
                marker != null && (marker[0] != '`' || '`' !in info) -> {
                    fence = marker
                    append(line)
                }
                line.startsWith("    ") || line.startsWith('\t') -> append(line)
                else -> {
                    val trimmed = line.trim()
                    if (math && trimmed.endsWith("$$")) math = false
                    else if (trimmed.startsWith("$$") && !trimmed.drop(2).contains("$$")) math = true
                    if ('<' !in line) append(line) else append(exportInlineOrTag.replace(line) { token ->
                        val value = token.value
                        when {
                            value.startsWith('`') -> value
                            // Reasoning often discusses literal tag names. Don't let them style the rest of the file.
                            quoted -> "&lt;" + value.drop(1)
                            value.trimStart('<', '/').lowercase() in formattingTags -> value
                            value.equals("<details", true) || value.equals("<pre", true) -> {
                                containers.add(value.drop(1).lowercase())
                                value
                            }
                            value.equals("</details", true) || value.equals("</pre", true) -> {
                                val index = containers.lastIndexOf(value.drop(2).lowercase())
                                if (index >= 0) containers.removeAt(index)
                                value
                            }
                            else -> "&lt;" + value.drop(1)
                        }
                    })
                }
            }
        }
        fence?.let {
            if (!endsWith('\n')) append('\n')
            append(it)
        }
        if (math) append("\n$$")
        containers.asReversed().forEach { append("\n\n</").append(it).append('>') }
    }
}

internal fun markdownExportLabel(value: String): String =
    value.replace('\r', ' ').replace('\n', ' ').replace("<", "&lt;")
