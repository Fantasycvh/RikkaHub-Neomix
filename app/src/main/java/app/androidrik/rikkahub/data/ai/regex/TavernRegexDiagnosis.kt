package app.androidrik.rikkahub.data.ai.regex

enum class TavernRegexDiagnosisIssue {
    /** 正则本身编译不过，运行时会单条跳过。 */
    INVALID_PATTERN,

    /** 使用了未知、重复或不支持的 JS flag（如 y / d / v）。 */
    INVALID_FLAGS,

    /** 使用了不受支持的 JS 独有语法（如替换串中的 $& / $' / $` 或未加 /u 的 \u{...}）。 */
    UNSUPPORTED_JS_SYNTAX,

    /** placement 为空，规则永远不会命中。 */
    NO_SCOPE,

    /** minDepth > maxDepth，深度窗口永远不可能命中。 */
    INVALID_DEPTH_RANGE,

    /** 非视觉/非 promptOnly 的 AI_OUTPUT / REASONING 规则在替换自身时结果继续增长。 */
    AMPLIFIES_OUTPUT,

    /** placement 仅含 SLASH_COMMAND（本仓无 slash 命令面，标记为 inert）。 */
    INERT_SLASH_COMMAND,
}

data class TavernRegexDiagnostic(
    val issue: TavernRegexDiagnosisIssue,
    val detail: String? = null,
)

private val MACRO_PLACEHOLDER_RE = Regex("""\{\{[^{}]*\}\}""")

/**
 * 对单条 ST 兼容正则脚本进行编辑期体检（纯函数，不修改运行时行为）。
 *
 * 注：已按 D2 放宽 `WORLD_INFO`，默认脚本与 `promptOnly` 在世界书中均生效，
 * 不再提示「必须勾选 promptOnly」。
 */
fun diagnoseTavernRegex(script: TavernRegexScript): List<TavernRegexDiagnostic> {
    if (script.findRegex.isBlank()) return emptyList()

    val diagnostics = mutableListOf<TavernRegexDiagnostic>()
    val parsed = splitSlashPattern(script.findRegex)
    val hasUFlag = parsed.isSlashDelimited && 'u' in parsed.rawFlags.orEmpty()

    // 若启用了 substituteRegex，先用合法占位字面量代换 {{...}} 再检查外围正则语法，
    // 避免 `{{user}}` 被 java.util.regex 当成非法重复量词误报。
    val patternForCompile = if (script.substituteRegex != RegexSubstitute.NONE) {
        var bodyReplaced = parsed.body
        repeat(10) {
            val next = MACRO_PLACEHOLDER_RE.replace(bodyReplaced, "macro")
            if (next == bodyReplaced) return@repeat
            bodyReplaced = next
        }
        if (parsed.isSlashDelimited) {
            "/$bodyReplaced/${parsed.rawFlags.orEmpty()}"
        } else {
            bodyReplaced
        }
    } else {
        script.findRegex
    }

    when (val compiled = compileTavernRegex(patternForCompile, script.replaceAll)) {
        is RegexCompileResult.InvalidFlags -> {
            val parts = buildList {
                if (compiled.unsupportedFlags.isNotEmpty()) {
                    val flags = compiled.unsupportedFlags.sorted().joinToString(",")
                    val extra = if ('v' in compiled.unsupportedFlags) "（不支持 JS v 集合运算）" else ""
                    add("不支持的 flag: $flags$extra")
                }
                if (compiled.invalidFlags.isNotEmpty()) {
                    add("未知 flag: ${compiled.invalidFlags.sorted().joinToString(",")}")
                }
                if (compiled.duplicateFlags.isNotEmpty()) {
                    add("重复 flag: ${compiled.duplicateFlags.sorted().joinToString(",")}")
                }
            }
            diagnostics += TavernRegexDiagnostic(
                issue = TavernRegexDiagnosisIssue.INVALID_FLAGS,
                detail = parts.joinToString("；").ifEmpty { null },
            )
            return diagnostics
        }

        is RegexCompileResult.CompileError -> {
            if (!hasUFlag && hasUnescapedUnicodeBracedEscape(parsed.body)) {
                diagnostics += TavernRegexDiagnostic(
                    issue = TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX,
                    detail = "\\u{...} 需要配合 /u flag 或改写为 \\x{...}",
                )
            }
            findUnsupportedReplacementTokens(script.replaceString)?.let { token ->
                diagnostics += TavernRegexDiagnostic(
                    issue = TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX,
                    detail = "替换串中的 $token 不受支持，请改用 {{match}} 或 \$0",
                )
            }
            diagnostics += TavernRegexDiagnostic(
                issue = TavernRegexDiagnosisIssue.INVALID_PATTERN,
                detail = compiled.message,
            )
            return diagnostics
        }

        is RegexCompileResult.Success -> {
            if (!hasUFlag && hasUnescapedUnicodeBracedEscape(parsed.body)) {
                diagnostics += TavernRegexDiagnostic(
                    issue = TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX,
                    detail = "\\u{...} 需要配合 /u flag 或改写为 \\x{...}",
                )
            }
            findUnsupportedReplacementTokens(script.replaceString)?.let { token ->
                diagnostics += TavernRegexDiagnostic(
                    issue = TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX,
                    detail = "替换串中的 $token 不受支持，请改用 {{match}} 或 \$0",
                )
            }
            if (script.placement.isEmpty()) {
                diagnostics += TavernRegexDiagnostic(TavernRegexDiagnosisIssue.NO_SCOPE)
            } else if (script.placement == setOf(RegexPlacement.SLASH_COMMAND)) {
                diagnostics += TavernRegexDiagnostic(TavernRegexDiagnosisIssue.INERT_SLASH_COMMAND)
            }
            val minD = script.minDepth
            val maxD = script.maxDepth
            if (minD != null && maxD != null && minD >= 0 && maxD >= 0 && minD > maxD) {
                diagnostics += TavernRegexDiagnostic(
                    issue = TavernRegexDiagnosisIssue.INVALID_DEPTH_RANGE,
                    detail = "minDepth ($minD) > maxDepth ($maxD)",
                )
            }
            if (!script.markdownOnly &&
                !script.promptOnly &&
                (RegexPlacement.AI_OUTPUT in script.placement || RegexPlacement.REASONING in script.placement) &&
                amplifiesOutput(compiled.compiled, script)
            ) {
                diagnostics += TavernRegexDiagnostic(TavernRegexDiagnosisIssue.AMPLIFIES_OUTPUT)
            }
        }
    }

    return diagnostics
}

private fun amplifiesOutput(compiled: CompiledRegexScript, script: TavernRegexScript): Boolean {
    val sample = script.replaceString
    return runCatching {
        fun applyOnce(input: String): String = if (compiled.replaceAll) {
            compiled.regex.replace(input) { match ->
                expandTavernReplacement(match, script.replaceString, script.trimStrings)
            }
        } else {
            val first = compiled.regex.find(input) ?: return input
            val replacement = expandTavernReplacement(first, script.replaceString, script.trimStrings)
            input.replaceRange(first.range, replacement)
        }
        val pass1 = applyOnce(sample)
        if (pass1 == sample) return@runCatching false
        val pass2 = applyOnce(pass1)
        pass2 != pass1
    }.getOrDefault(false)
}

private fun findUnsupportedReplacementTokens(replaceString: String): String? {
    var i = 0
    val len = replaceString.length
    while (i < len) {
        val ch = replaceString[i]
        if (ch == '\\') {
            i += if (i + 1 < len) 2 else 1
            continue
        }
        if (ch == '$' && i + 1 < len) {
            val next = replaceString[i + 1]
            if (next == '&' || next == '\'' || next == '`') {
                return "$$next"
            }
        }
        i++
    }
    return null
}

private fun hasUnescapedUnicodeBracedEscape(body: String): Boolean {
    if ("\\u{" !in body) return false
    var backslashes = 0
    for (i in body.indices) {
        val ch = body[i]
        if (ch == '\\') {
            backslashes++
        } else {
            if (ch == 'u' && (backslashes and 1) == 1 && i + 1 < body.length && body[i + 1] == '{') {
                return true
            }
            backslashes = 0
        }
    }
    return false
}
