package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.rikkahub.data.ai.transformers.TavernMacroSemantics

/**
 * 正则引擎专用的宏解析抽象层：解耦静态占位符、动态宏与 Android Context。
 */
interface RegexMacroResolver {
    fun resolve(text: String, transformValue: (String) -> String = { it }): String

    companion object {
        val NONE: RegexMacroResolver = object : RegexMacroResolver {
            override fun resolve(text: String, transformValue: (String) -> String): String = text
        }
    }
}

/**
 * 对齐 ST `sanitizeRegexMacro`：仅对宏展开后的值转义正则元字符与控制字符，
 * 不改动正则模板自身的语法结构。
 *
 * 注意：JVM/Android `java.util.regex.Pattern` 不支持 `\0`，且 `\v` 在 Java Pattern 中
 * 表示任意垂直空白符，因此控制字符分别映射为 `\x00` 与 `\x0B`。
 */
fun sanitizeRegexMacro(value: String): String {
    if (value.isEmpty()) return value
    val sb = StringBuilder(value.length + 8)
    for (ch in value) {
        when (ch) {
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\u000B' -> sb.append("\\x0B")
            '\u000C' -> sb.append("\\f")
            '\u0000' -> sb.append("\\x00")
            '.', '^', '$', '*', '+', '?', '{', '}', '[', ']', '\\', '/', '|', '(', ')' -> {
                sb.append('\\').append(ch)
            }
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

/**
 * 基于映射表的轻量宏解析器：
 * 1. 若提供 [dynamicVars]，先运行 [TavernMacroSemantics.resolve] 展开动态宏；
 * 2. 仅展开双花括号 `{{key}}`（不碰单花括号 `{key}`，避免破坏 `{1,3}` 等正则量词），键名大小写不敏感。
 */
class MapRegexMacroResolver(
    staticValues: Map<String, () -> String> = emptyMap(),
    private val dynamicVars: MutableMap<String, String>? = null,
) : RegexMacroResolver {
    private val staticLookup: Map<String, () -> String> =
        staticValues.entries.associate { (k, v) -> k.lowercase() to v }

    override fun resolve(text: String, transformValue: (String) -> String): String {
        if ('{' !in text) return text
        val afterDynamic = if (dynamicVars != null) {
            TavernMacroSemantics.resolve(text, dynamicVars, transformValue)
        } else {
            text
        }
        if (staticLookup.isEmpty() || "{{" !in afterDynamic) return afterDynamic
        return replaceDoubleBracePlaceholders(afterDynamic, transformValue)
    }

    private fun replaceDoubleBracePlaceholders(
        text: String,
        transformValue: (String) -> String,
    ): String {
        val len = text.length
        var i = 0
        var sb: StringBuilder? = null
        val cachedValues = HashMap<String, String>()

        while (i < len) {
            if (i + 3 < len && text[i] == '{' && text[i + 1] == '{') {
                val closeIdx = text.indexOf("}}", startIndex = i + 2)
                if (closeIdx > i + 2) {
                    val key = text.substring(i + 2, closeIdx)
                    // 含空白或嵌套大括号时不是简单静态 key（动态宏已提前处理过）
                    val lookupKey = key.lowercase()
                    val provider = staticLookup[lookupKey]
                    if (provider != null) {
                        val out = sb ?: StringBuilder(len).also {
                            it.append(text, 0, i)
                            sb = it
                        }
                        val resolved = cachedValues.getOrPut(lookupKey) { provider() }
                        out.append(transformValue(resolved))
                        i = closeIdx + 2
                        continue
                    }
                }
            }
            sb?.append(text[i])
            i++
        }
        return sb?.toString() ?: text
    }
}
