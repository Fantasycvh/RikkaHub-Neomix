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
 * - 按 innermost-first 交替展开双花括号静态占位符 `{{key}}` 与动态宏（`random`/`roll`/`setvar`/`getvar`/`addvar`），
 *   确保 `{{random::{{user}}::{{char}}}}` 或 `{{setvar::who::{{char}}}}` 等嵌套组合能完整求值；
 * - 仅在最外层宏落定时执行 [transformValue]（防止 `substituteRegex = ESCAPED` 在嵌套求值中发生二次转义）；
 * - 不碰单花括号 `{key}`，避免破坏 `{1,3}` 等正则量词；静态键名大小写不敏感。
 */
class MapRegexMacroResolver(
    staticValues: Map<String, () -> String> = emptyMap(),
    private val dynamicVars: MutableMap<String, String>? = null,
) : RegexMacroResolver {
    private val staticLookup: Map<String, () -> String> =
        staticValues.entries.associate { (k, v) -> k.lowercase() to v }

    override fun resolve(text: String, transformValue: (String) -> String): String {
        if ("{{" !in text) return text
        if (staticLookup.isEmpty() && dynamicVars == null) return text

        var result = text
        val cachedStatic = HashMap<String, String>()

        repeat(TavernMacroSemantics.MAX_ITERATIONS) {
            if ("{{" !in result) return result
            var targetMatch: MatchResult? = null
            var rawReplacement: String? = null

            for (candidate in INNERMOST_DOUBLE_BRACE_RE.findAll(result)) {
                val innerKey = candidate.groupValues[1].lowercase()
                val staticProvider = staticLookup[innerKey]
                if (staticProvider != null) {
                    targetMatch = candidate
                    rawReplacement = cachedStatic.getOrPut(innerKey) { staticProvider() }
                    break
                }
                if (dynamicVars != null) {
                    val dynamicEvaluated = TavernMacroSemantics.evaluateSingleDynamicMacro(
                        macroText = candidate.value,
                        vars = dynamicVars,
                    )
                    if (dynamicEvaluated != null) {
                        targetMatch = candidate
                        rawReplacement = dynamicEvaluated
                        break
                    }
                }
            }

            val matched = targetMatch ?: return result
            val resolvedValue = rawReplacement ?: return result
            val finalReplacement = if (
                dynamicVars != null && TavernMacroSemantics.isInsideEnclosingMacro(result, matched.range)
            ) {
                resolvedValue
            } else {
                transformValue(resolvedValue)
            }
            result = result.replaceRange(matched.range, finalReplacement)
        }
        return result
    }

    private companion object {
        val INNERMOST_DOUBLE_BRACE_RE = Regex("""\{\{([^{}]*)\}\}""")
    }
}
