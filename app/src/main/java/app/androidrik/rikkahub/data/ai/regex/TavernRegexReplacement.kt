package app.androidrik.rikkahub.data.ai.regex

/**
 * 按 SillyTavern 语义单遍展开替换串（不使用 Kotlin 字符串版 `Regex.replace`，避免 `$` / `\` 陷阱）：
 *
 * - `{{match}}`（大小写不敏感）与 `$0` → 完整匹配
 * - `$1`…`$n` → 第 n 个捕获组；越界或未命中可选组 → 空串
 * - `$<name>` / 兼容别名 `${name}` → 命名组；不存在 → 空串，永不抛异常
 * - 其它 `${...}`（如 JS 模板串 `${i + 4}`）→ 原样保留
 * - `\$` / `\\` → 字面 `$` / `\`；其它 `\X` 原样保留
 * - `$&` / `$'` / `` $` `` / `$$` → 字面 `$` 后接原字符（不特殊展开）
 * - `trimStrings` 仅作用于捕获组的值（trim 串自身先解析宏），最后整体再走一遍宏解析
 */
fun expandTavernReplacement(
    match: MatchResult,
    replaceTemplate: String,
    trimStrings: List<String> = emptyList(),
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
): String {
    val resolvedTrims = if (trimStrings.isEmpty()) {
        emptyList()
    } else {
        trimStrings.mapNotNull { trim ->
            macroResolver.resolve(trim).takeIf { it.isNotEmpty() }
        }
    }

    val len = replaceTemplate.length
    val sb = StringBuilder(len)
    var i = 0

    while (i < len) {
        val ch = replaceTemplate[i]
        when {
            ch == '\\' -> {
                if (i + 1 < len) {
                    when (val next = replaceTemplate[i + 1]) {
                        '$' -> sb.append('$')
                        '\\' -> sb.append('\\')
                        else -> sb.append('\\').append(next)
                    }
                    i += 2
                } else {
                    sb.append('\\')
                    i += 1
                }
            }

            replaceTemplate.regionMatches(i, "{{match}}", 0, 9, ignoreCase = true) -> {
                sb.append(applyTrimStrings(match.value, resolvedTrims))
                i += 9
            }

            ch == '$' && i + 1 < len -> {
                val next = replaceTemplate[i + 1]
                when {
                    next in '0'..'9' -> {
                        var end = i + 2
                        while (end < len && replaceTemplate[end] in '0'..'9') {
                            end++
                        }
                        val groupIdx = replaceTemplate.substring(i + 1, end).toIntOrNull()
                        val rawValue = if (groupIdx != null && groupIdx in match.groupValues.indices) {
                            match.groupValues[groupIdx]
                        } else {
                            ""
                        }
                        sb.append(applyTrimStrings(rawValue, resolvedTrims))
                        i = end
                    }

                    next == '<' -> {
                        val closeIdx = replaceTemplate.indexOf('>', startIndex = i + 2)
                        if (closeIdx > i + 2) {
                            val groupName = replaceTemplate.substring(i + 2, closeIdx)
                            val rawValue = lookupNamedGroup(match, groupName)
                            sb.append(applyTrimStrings(rawValue, resolvedTrims))
                            i = closeIdx + 1
                        } else {
                            sb.append('$')
                            i += 1
                        }
                    }

                    next == '{' -> {
                        val closeIdx = replaceTemplate.indexOf('}', startIndex = i + 2)
                        if (closeIdx > i + 2) {
                            val candidate = replaceTemplate.substring(i + 2, closeIdx)
                            if (isJavaNamedGroupIdentifier(candidate)) {
                                val rawValue = lookupNamedGroup(match, candidate)
                                sb.append(applyTrimStrings(rawValue, resolvedTrims))
                                i = closeIdx + 1
                            } else {
                                sb.append('$')
                                i += 1
                            }
                        } else {
                            sb.append('$')
                            i += 1
                        }
                    }

                    else -> {
                        sb.append('$')
                        i += 1
                    }
                }
            }

            else -> {
                sb.append(ch)
                i += 1
            }
        }
    }

    return macroResolver.resolve(sb.toString())
}

private fun applyTrimStrings(value: String, resolvedTrims: List<String>): String {
    if (value.isEmpty() || resolvedTrims.isEmpty()) return value
    var result = value
    for (needle in resolvedTrims) {
        result = result.replace(needle, "")
    }
    return result
}

private fun lookupNamedGroup(match: MatchResult, groupName: String): String =
    runCatching { match.groups[groupName]?.value }.getOrNull().orEmpty()

private fun isJavaNamedGroupIdentifier(name: String): Boolean {
    if (name.isEmpty()) return false
    val first = name[0]
    if (first !in 'A'..'Z' && first !in 'a'..'z') return false
    for (idx in 1 until name.length) {
        val c = name[idx]
        if (c !in 'A'..'Z' && c !in 'a'..'z' && c !in '0'..'9') return false
    }
    return true
}
