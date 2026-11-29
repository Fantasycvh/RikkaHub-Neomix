package app.androidrik.common.tokenizer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.security.MessageDigest
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream

/** Official API offline tokenizer, with no automatically inserted BOS/EOS or chat template. */
class DeepSeekTokenizer private constructor(
    private val merges: Map<Long, Merge>,
    private val bytesToIds: IntArray,
    private val decodeTable: Array<ByteArray?>?,
    private val specials: SpecialNode,
    override val vocabSize: Int,
    override val cacheKey: String,
) : TextTokenizer {
    private data class Merge(val rank: Int, val id: Int)
    private class SpecialNode {
        val children = HashMap<Char, SpecialNode>()
        var id: Int? = null
    }
    private data class Candidate(val left: Int, val right: Int, val merge: Merge)
    private val pieceCounts = ThreadLocal.withInitial { HashMap<String, Int>(1024) }

    override fun count(text: String): Int {
        val cache = checkNotNull(pieceCounts.get())
        var total = 0
        forEachPiece(text) { start, end ->
            val piece = text.substring(start, end)
            total += cache[piece] ?: encodePiece(piece).size.also {
                if (cache.size >= 16_384) cache.clear()
                // Do not retain arbitrarily large CJK runs in each worker's cache.
                if (piece.length <= 4096) cache[piece] = it
            }
        }
        return total
    }

    override fun encode(text: String): IntArray {
        val ids = ArrayList<Int>()
        forEachPiece(text) { start, end -> ids.addAll(encodePiece(text.substring(start, end))) }
        return ids.toIntArray()
    }

    override fun decode(ids: IntArray): String {
        val table = checkNotNull(decodeTable) { "load with keepDecodeTable=true to decode" }
        val out = java.io.ByteArrayOutputStream()
        ids.forEach { id -> out.write(table.getOrNull(id) ?: error("unknown token id: $id")) }
        return out.toByteArray().toString(Charsets.UTF_8)
    }

    private fun specialEnd(text: String, start: Int): Int {
        var node = specials
        var index = start
        var end = start
        while (index < text.length) {
            node = node.children[text[index]] ?: break
            index++
            if (node.id != null) end = index
        }
        return end
    }

    override fun forEachPiece(text: String, consume: (Int, Int) -> Unit) {
        var start = 0
        var index = 0
        while (index < text.length) {
            if (text[index] in specials.children) {
                val end = specialEnd(text, index)
                if (end > index) {
                    ordinaryPieces(text, start, index, consume)
                    consume(index, end)
                    index = end
                    start = end
                    continue
                }
            }
            index += Character.charCount(text.codePointAt(index))
        }
        ordinaryPieces(text, start, text.length, consume)
    }

    /** The JSON's sequential isolated splits: N{1,3}, CJK runs, then the language regex. */
    private fun ordinaryPieces(text: String, from: Int, until: Int, consume: (Int, Int) -> Unit) {
        var start = from
        while (start < until) {
            val first = text.codePointAt(start)
            var end = start + Character.charCount(first)
            if (number(first)) {
                var digits = 1
                while (end < until && digits < 3 && number(text.codePointAt(end))) {
                    end += Character.charCount(text.codePointAt(end))
                    digits++
                }
                consume(start, end)
            } else if (cjk(first)) {
                while (end < until && cjk(text.codePointAt(end))) end += Character.charCount(text.codePointAt(end))
                languagePieces(text, start, end, consume)
            } else {
                while (end < until && !number(text.codePointAt(end)) && !cjk(text.codePointAt(end))) {
                    end += Character.charCount(text.codePointAt(end))
                }
                languagePieces(text, start, end, consume)
            }
            start = end
        }
    }

    private fun languagePieces(text: String, from: Int, end: Int, consume: (Int, Int) -> Unit) {
        var cursor = from
        while (cursor < end) {
            var next = languageMatchEnd(text, cursor, end)
            if (next == cursor) {
                // Split(Isolated) also preserves unmatched spans, e.g. format characters.
                next += Character.charCount(text.codePointAt(next))
                while (next < end && languageMatchEnd(text, next, end) == next) {
                    next += Character.charCount(text.codePointAt(next))
                }
            }
            consume(cursor, next)
            cursor = next
        }
    }

    private fun languageMatchEnd(text: String, start: Int, end: Int): Int {
        val cp = text.codePointAt(start)
        var index = start + Character.charCount(cp)
        // ASCII punctuation followed by ASCII letters precedes all Unicode branches.
        if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) {
            val letters = index
            while (index < end && (text[index] in 'a'..'z' || text[index] in 'A'..'Z')) index++
            if (index > letters) return index
        }
        index = start
        if (!letterOrMark(cp) && cp != 13 && cp != 10 && !punctuationOrSymbol(cp)) {
            index += Character.charCount(cp)
        }
        val letters = index
        while (index < end && letterOrMark(text.codePointAt(index))) index += Character.charCount(text.codePointAt(index))
        if (index > letters) return index

        index = start + if (cp == 32) 1 else 0
        val symbols = index
        while (index < end && punctuationOrSymbol(text.codePointAt(index))) index += Character.charCount(text.codePointAt(index))
        if (index > symbols) {
            while (index < end && (text[index] == '\r' || text[index] == '\n')) index++
            return index
        }
        index = start
        var lastBreak = -1
        while (index < end && whitespace(text.codePointAt(index))) {
            if (text[index] == '\r' || text[index] == '\n') lastBreak = index
            index += Character.charCount(text.codePointAt(index))
        }
        if (lastBreak >= 0) return lastBreak + 1
        if (index == end) return index
        if (index > start && index - Character.charCount(text.codePointBefore(index)) > start) {
            return index - Character.charCount(text.codePointBefore(index))
        }
        return index
    }

    /** HF BPE orders explicit pairs by merge rank, then leftmost occurrence; IDs are independent. */
    private fun encodePiece(piece: String): List<Int> {
        var node: SpecialNode? = specials
        for (char in piece) node = node?.children?.get(char)
        node?.id?.let { return listOf(it) }
        val bytes = piece.toByteArray(Charsets.UTF_8)
        val ids = IntArray(bytes.size) { bytesToIds[bytes[it].toInt() and 255] }
        val previous = IntArray(ids.size) { it - 1 }
        val next = IntArray(ids.size) { if (it + 1 < ids.size) it + 1 else -1 }
        val alive = BooleanArray(ids.size) { true }
        val queue = PriorityQueue<Candidate>(compareBy<Candidate> { it.merge.rank }.thenBy { it.left })
        fun offer(left: Int) {
            if (left < 0) return
            val right = next[left]
            if (right < 0) return
            merges[pair(ids[left], ids[right])]?.let { queue.add(Candidate(left, right, it)) }
        }
        for (i in 0 until ids.lastIndex) offer(i)
        while (queue.isNotEmpty()) {
            val candidate = queue.remove()
            val left = candidate.left
            val right = candidate.right
            if (!alive[left] || !alive[right] || next[left] != right ||
                merges[pair(ids[left], ids[right])] != candidate.merge) continue
            ids[left] = candidate.merge.id
            alive[right] = false
            next[left] = next[right]
            if (next[right] >= 0) previous[next[right]] = left
            offer(previous[left])
            offer(left)
        }
        return ids.indices.filter { alive[it] }.map { ids[it] }
    }

    companion object {
        const val SOURCE_SHA256 = "89085f12ef79460ac5f66d1119325ddfc694b4ab209d80bbd81d35f081dc9614"
        private fun pair(left: Int, right: Int): Long = (left.toLong() shl 32) or (right.toLong() and 0xffffffffL)
        private fun cjk(cp: Int) = cp in 0x4e00..0x9fa5 || cp in 0x3040..0x309f || cp in 0x30a0..0x30ff
        private fun number(cp: Int) = Character.getType(cp) in 9..11
        private fun letterOrMark(cp: Int) = Character.isLetter(cp) || Character.getType(cp) in 6..8
        private fun punctuationOrSymbol(cp: Int) = Character.getType(cp) in 20..30
        // Unicode White_Space, as used by the official regex (not Python's extra U+001C..001F).
        private fun whitespace(cp: Int) = cp in 9..13 || cp == 32 || cp == 0x85 || cp == 0xa0 || cp == 0x1680 ||
            cp in 0x2000..0x200a || cp == 0x2028 || cp == 0x2029 || cp == 0x202f || cp == 0x205f || cp == 0x3000

        /** Load an unchanged, gzip-compressed tokenizer.json from the pinned official offline ZIP. */
        fun load(input: InputStream, keepDecodeTable: Boolean = false): DeepSeekTokenizer {
            val raw = GZIPInputStream(input).use { it.readBytes() }
            val digest = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
            require(digest == SOURCE_SHA256) { "unverified DeepSeek tokenizer.json; update adapter and reference vectors together" }
            val root = Json.parseToJsonElement(raw.toString(Charsets.UTF_8)).jsonObject
            val model = root.getValue("model").jsonObject
            require(model.getValue("type").jsonPrimitive.content == "BPE")
            val vocabulary = model.getValue("vocab").jsonObject.mapValues { it.value.jsonPrimitive.content.toInt() }
            val direct = (33..126) + (161..172) + (174..255)
            var extra = 0
            val chars = Array(256) { b -> if (b in direct) b.toChar() else (256 + extra++).toChar() }
            val reverse = chars.withIndex().associate { it.value to it.index.toByte() }
            val byteIds = IntArray(256) { vocabulary.getValue(chars[it].toString()) }
            val merges = HashMap<Long, Merge>(170_000)
            model.getValue("merges").jsonArray.forEachIndexed { rank, element ->
                val parts = element.jsonPrimitive.content.split(' ')
                require(parts.size == 2)
                merges[pair(vocabulary.getValue(parts[0]), vocabulary.getValue(parts[1]))] =
                    Merge(rank, vocabulary.getValue(parts[0] + parts[1]))
            }
            val added = root.getValue("added_tokens").jsonArray
            val size = maxOf(vocabulary.values.max(), added.maxOf { it.jsonObject.getValue("id").jsonPrimitive.content.toInt() }) + 1
            val table = if (keepDecodeTable) arrayOfNulls<ByteArray>(size) else null
            vocabulary.forEach { (token, id) ->
                // IDs 0..2 are special tokens, not byte-level strings.
                if (table != null && token.all { it in reverse }) table[id] = ByteArray(token.length) { reverse.getValue(token[it]) }
            }
            val specials = SpecialNode()
            added.forEach { entry ->
                val token = entry.jsonObject
                // normalized=true is equivalent here: the pinned JSON has an empty normalizer sequence.
                require(listOf("single_word", "lstrip", "rstrip").all { token.getValue(it).jsonPrimitive.content == "false" })
                val content = token.getValue("content").jsonPrimitive.content
                val id = token.getValue("id").jsonPrimitive.content.toInt()
                var node = specials
                content.forEach { char -> node = node.children.getOrPut(char) { SpecialNode() } }
                node.id = id
                table?.set(id, content.toByteArray(Charsets.UTF_8))
            }
            return DeepSeekTokenizer(merges, byteIds, table, specials, size, "deepseek-api-v1:$digest")
        }
    }
}
