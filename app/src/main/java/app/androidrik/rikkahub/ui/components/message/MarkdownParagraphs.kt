package app.androidrik.rikkahub.ui.components.message

import me.rerere.bettertext.markdown.MarkdownContainers
import me.rerere.bettertext.markdown.MarkdownFootnotes

private val ListMarkerRegex = Regex("^ {0,3}([-*+]|\\d{1,9}[.)])\\s")
private val FenceRegex = Regex("^ {0,3}(`{3,}|~{3,})")

/**
 * 把 Markdown 按空行拆成段落，用于把一条助手回复拆成多个气泡显示（上游 `cfb7d9613`，#2330）。
 *
 * 代码块、`$$`/`\[` 公式块、容器块及脚注定义块里的空行不拆；空行后缩进的内容是上一个列表项的延续，并回上一段。
 * 每段内容原样保留。
 */
fun splitMarkdownParagraphs(text: String, streaming: Boolean = false): List<String> {
    val chunks = mutableListOf<MutableList<String>>()
    var current: MutableList<String>? = null
    // 当前所在代码块的围栏，比如 ``` 或 ~~~~
    var fence: String? = null
    var mathEnd: String? = null

    val containers = (
        MarkdownContainers.Default.project(text, streaming).ranges +
            MarkdownFootnotes.definitionRanges(text)
        ).sortedBy { it.first }
    var next = 0
    var offset = 0
    for (line in text.lines()) {
        while (next < containers.size && containers[next].last < offset) next++
        val inside = next < containers.size && offset in containers[next]
        offset += line.length
        offset += if (text.startsWith("\r\n", offset)) 2 else 1
        val trimmed = line.trim()
        when {
            inside -> Unit
            fence != null -> {
                if (trimmed.startsWith(fence) && trimmed.all { it == fence[0] }) fence = null
            }

            mathEnd != null -> {
                if (trimmed == mathEnd) mathEnd = null
            }

            trimmed.isEmpty() -> {
                current = null
                continue
            }

            else -> {
                FenceRegex.find(line)?.let { fence = it.groupValues[1] }
                when (trimmed) {
                    "$$" -> mathEnd = "$$"
                    "\\[" -> mathEnd = "\\]"
                }
            }
        }

        val chunk = current ?: run {
            val previous = chunks.lastOrNull()
            val continuesList = previous != null &&
                (line.startsWith(" ") || line.startsWith("\t")) &&
                previous.any { ListMarkerRegex.containsMatchIn(it) }
            if (continuesList) {
                previous.add("")
                previous
            } else {
                mutableListOf<String>().also { chunks.add(it) }
            }
        }
        chunk.add(line)
        current = chunk
    }
    return chunks.map { it.joinToString("\n") }
}
