package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.rikkahub.utils.SimpleCache
import java.util.concurrent.TimeUnit

data class ParsedRegexPattern(
    val body: String,
    val rawFlags: String?,
    val isSlashDelimited: Boolean,
)

private data class CompileCacheKey(
    val body: String,
    val rawFlags: String?,
    val isSlashDelimited: Boolean,
    val defaultReplaceAll: Boolean,
)

private val SUPPORTED_FLAGS = setOf('g', 'i', 'm', 's', 'u')
private val UNSUPPORTED_JS_FLAGS = setOf('y', 'd', 'v')

// 流式输出与重复评估期间会高频调用同一模式，成功与失败均缓存 10 分钟，避免反复构造异常。
private val compileCache = SimpleCache.builder<CompileCacheKey, RegexCompileResult>()
    .expireAfterWrite(10, TimeUnit.MINUTES)
    .build()

/**
 * 解析 `/pattern/flags` 形式；末尾非纯字母或缺少闭合 `/` 时按裸模式处理。
 */
fun splitSlashPattern(rawPattern: String): ParsedRegexPattern {
    if (rawPattern.length >= 3 && rawPattern[0] == '/') {
        val lastSlash = rawPattern.lastIndexOf('/')
        // 对齐 ST `^\/([\w\W]+?)\/([gimsuy]*)$`：定界斜杠之间至少有 1 个字符，避免把 `//g` 当成空正则
        if (lastSlash > 1) {
            val tail = rawPattern.substring(lastSlash + 1)
            if (tail.all { it in 'a'..'z' || it in 'A'..'Z' }) {
                return ParsedRegexPattern(
                    body = rawPattern.substring(1, lastSlash),
                    rawFlags = tail,
                    isSlashDelimited = true,
                )
            }
        }
    }
    return ParsedRegexPattern(
        body = rawPattern,
        rawFlags = null,
        isSlashDelimited = false,
    )
}

/**
 * 若 [rawPattern] 为 `/pattern/flags` 形态，将其中的 `g` 标志同步为 [replaceAll]；
 * 裸模式保持原样（裸模式由 `replaceAll` 字段直接控制）。
 */
fun syncSlashPatternGlobalFlag(rawPattern: String, replaceAll: Boolean): String {
    val parsed = splitSlashPattern(rawPattern)
    if (!parsed.isSlashDelimited) return rawPattern
    val rawFlags = parsed.rawFlags.orEmpty()
    val updatedFlags = if (replaceAll) {
        if ('g' in rawFlags) rawFlags else "g$rawFlags"
    } else {
        rawFlags.filter { it != 'g' }
    }
    return "/${parsed.body}/$updatedFlags"
}

/**
 * 去掉 `/pattern/flags` 中用于转义定界符的 `\/`（仅当 `/` 前有奇数个连续 `\` 时剥除一个 `\`）。
 */
internal fun unescapeForwardSlashes(body: String): String {
    if ('/' !in body || '\\' !in body) return body
    val sb = StringBuilder(body.length)
    var backslashes = 0
    for (ch in body) {
        if (ch == '\\') {
            backslashes++
            sb.append(ch)
        } else {
            if (ch == '/' && (backslashes and 1) == 1) {
                sb.setLength(sb.length - 1)
            }
            backslashes = 0
            sb.append(ch)
        }
    }
    return sb.toString()
}

/**
 * 仅在启用 `/u` 时把 JS Unicode 码点转义 `\u{1F600}` 重写为 Java/ICU `Pattern` 语法 `\x{1F600}`。
 * 非法的 `\u{...}` 保持原样，交由 `Regex` 编译阶段报错。
 */
internal fun rewriteUnicodeBracedEscapes(pattern: String): String {
    if ("\\u{" !in pattern) return pattern
    val len = pattern.length
    val sb = StringBuilder(len)
    var i = 0
    var backslashes = 0

    while (i < len) {
        val ch = pattern[i]
        if (ch == '\\') {
            backslashes++
            sb.append(ch)
            i++
            continue
        }

        // `\` 后紧跟 `u{...}` 且前面连续反斜杠为奇数（即当前 `\` 未被转义）
        if (ch == 'u' && (backslashes and 1) == 1 && i + 1 < len && pattern[i + 1] == '{') {
            val closeIdx = pattern.indexOf('}', startIndex = i + 2)
            if (closeIdx > i + 2) {
                val hex = pattern.substring(i + 2, closeIdx)
                val codePoint = if (hex.length in 1..6 && hex.all(::isHexDigit)) {
                    hex.toIntOrNull(16)
                } else {
                    null
                }
                if (codePoint != null && codePoint <= 0x10FFFF) {
                    sb.append("x{").append(hex).append('}')
                    backslashes = 0
                    i = closeIdx + 1
                    continue
                }
            }
        }

        backslashes = 0
        sb.append(ch)
        i++
    }
    return sb.toString()
}

private fun isHexDigit(ch: Char): Boolean =
    ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

fun compileTavernRegex(
    rawPattern: String,
    defaultReplaceAll: Boolean = true,
): RegexCompileResult {
    val parsed = splitSlashPattern(rawPattern)
    return compileParsed(
        body = parsed.body,
        rawFlags = parsed.rawFlags,
        isSlashDelimited = parsed.isSlashDelimited,
        defaultReplaceAll = defaultReplaceAll,
    )
}

fun compileTavernRegexWithMacros(
    rawPattern: String,
    substituteRegex: RegexSubstitute,
    defaultReplaceAll: Boolean = true,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
): RegexCompileResult {
    if (substituteRegex == RegexSubstitute.NONE) {
        return compileTavernRegex(rawPattern, defaultReplaceAll)
    }
    val parsed = splitSlashPattern(rawPattern)
    val transformValue: (String) -> String = when (substituteRegex) {
        RegexSubstitute.RAW -> { value -> value }
        RegexSubstitute.ESCAPED -> ::sanitizeRegexMacro
        RegexSubstitute.NONE -> { value -> value }
    }
    val resolvedBody = macroResolver.resolve(parsed.body, transformValue)
    return if (parsed.isSlashDelimited) {
        compileParsed(
            body = resolvedBody,
            rawFlags = parsed.rawFlags,
            isSlashDelimited = true,
            defaultReplaceAll = defaultReplaceAll,
        )
    } else {
        // 裸模式若通过 RAW 宏展开成了 `/pattern/flags`，允许再走一次定界符解析
        compileTavernRegex(resolvedBody, defaultReplaceAll)
    }
}

private fun compileParsed(
    body: String,
    rawFlags: String?,
    isSlashDelimited: Boolean,
    defaultReplaceAll: Boolean,
): RegexCompileResult {
    val key = CompileCacheKey(
        body = body,
        rawFlags = rawFlags,
        isSlashDelimited = isSlashDelimited,
        defaultReplaceAll = defaultReplaceAll,
    )
    compileCache.getIfPresent(key)?.let { return it }
    val result = compileParsedUncached(body, rawFlags, isSlashDelimited, defaultReplaceAll)
    compileCache.put(key, result)
    return result
}

private fun compileParsedUncached(
    body: String,
    rawFlags: String?,
    isSlashDelimited: Boolean,
    defaultReplaceAll: Boolean,
): RegexCompileResult {
    if (!isSlashDelimited) {
        // 裸模式不默认开启 MULTILINE（对齐 ST `new RegExp(pattern)`，不照抄 MineChat 默认 MULTILINE）
        return runCatching {
            RegexCompileResult.Success(
                CompiledRegexScript(
                    regex = Regex(body),
                    replaceAll = defaultReplaceAll,
                    flags = emptySet(),
                    isSlashDelimited = false,
                )
            )
        }.getOrElse { error ->
            RegexCompileResult.CompileError(error.message)
        }
    }

    val seenFlags = mutableSetOf<Char>()
    val duplicateFlags = mutableSetOf<Char>()
    val unsupportedFlags = mutableSetOf<Char>()
    val invalidFlags = mutableSetOf<Char>()

    for (flag in rawFlags.orEmpty()) {
        if (!seenFlags.add(flag)) {
            duplicateFlags += flag
        }
        when {
            flag in SUPPORTED_FLAGS -> Unit
            flag in UNSUPPORTED_JS_FLAGS -> unsupportedFlags += flag
            else -> invalidFlags += flag
        }
    }

    if (duplicateFlags.isNotEmpty() || unsupportedFlags.isNotEmpty() || invalidFlags.isNotEmpty()) {
        return RegexCompileResult.InvalidFlags(
            invalidFlags = invalidFlags,
            unsupportedFlags = unsupportedFlags,
            duplicateFlags = duplicateFlags,
        )
    }

    val options = mutableSetOf<RegexOption>()
    if ('i' in seenFlags) options += RegexOption.IGNORE_CASE
    if ('m' in seenFlags) options += RegexOption.MULTILINE
    if ('s' in seenFlags) options += RegexOption.DOT_MATCHES_ALL

    val unescaped = unescapeForwardSlashes(body)
    val effectiveBody = if ('u' in seenFlags) rewriteUnicodeBracedEscapes(unescaped) else unescaped

    return runCatching {
        RegexCompileResult.Success(
            CompiledRegexScript(
                regex = Regex(effectiveBody, options),
                replaceAll = 'g' in seenFlags,
                flags = seenFlags.toSet(),
                isSlashDelimited = true,
            )
        )
    }.getOrElse { error ->
        RegexCompileResult.CompileError(error.message)
    }
}
