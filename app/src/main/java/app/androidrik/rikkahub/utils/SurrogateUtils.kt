package app.androidrik.rikkahub.utils

/**
 * 把未配对的 UTF-16 代理字符替换成 U+FFFD。
 *
 * SQLite 把 UTF-16 文本转成 UTF-8 时不校验代理对：落单的代理字符会和紧跟的下一个字符拼成一个
 * 补充平面字符，把那个字符吞掉。在 JSON 里被吞掉的是 `\` 或 `"` 时，存进去的 JSON 就坏了，
 * 所以写入数据库前要先替换掉。
 */
fun String.replaceLoneSurrogates(): String {
    var builder: StringBuilder? = null
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            builder?.append(c)?.append(this[i + 1])
            i += 2
            continue
        }
        if (c.isSurrogate()) {
            if (builder == null) builder = StringBuilder(length).append(this, 0, i)
            builder.append('\uFFFD')
        } else {
            builder?.append(c)
        }
        i++
    }
    return builder?.toString() ?: this
}

internal inline fun <reified T> encodeSqliteJson(value: T): String =
    JsonInstant.encodeToString(value).replaceLoneSurrogates()

/**
 * Retry malformed legacy rows with the fewest possible restored delimiters.
 * A valid emoji can encode the same low bits. Reject ambiguous repairs and bound decoding work.
 */
internal fun <T : Any> String.decodeSqliteJson(decode: (String) -> T): T {
    val original = try {
        return decode(this)
    } catch (e: kotlinx.serialization.SerializationException) {
        e
    }
    val offsets = indices.asSequence().filter { i ->
        i + 1 < length && this[i].isHighSurrogate() && this[i + 1].isLowSurrogate() &&
            (this[i + 1].code and 0x3ff) in sqliteDelimiters
    }.take(9).toList()
    if (offsets.isEmpty() || offsets.size > 8) throw original
    val limit = 1 shl offsets.size
    var attempts = 0
    for (changes in 1..offsets.size) {
        var match: T? = null
        for (mask in 1 until limit) {
            if (Integer.bitCount(mask) != changes) continue
            if (++attempts > 128 || attempts.toLong() * length > 16_000_000L) throw original
            val repaired = StringBuilder(this)
            offsets.forEachIndexed { bit, offset ->
                if (mask and (1 shl bit) != 0) {
                    repaired[offset] = '\uFFFD'
                    repaired[offset + 1] = (this[offset + 1].code and 0x3ff).toChar()
                }
            }
            val value = try {
                decode(repaired.toString())
            } catch (_: kotlinx.serialization.SerializationException) {
                continue
            }
            if (match != null) throw original
            match = value
        }
        if (match != null) return match
    }
    throw original
}

private val sqliteDelimiters = setOf('"'.code, '\\'.code)
