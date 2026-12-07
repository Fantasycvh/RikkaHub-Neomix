package app.androidrik.rikkahub.data.model

import app.androidrik.rikkahub.data.ai.regex.TavernRegexDiagnosisIssue
import app.androidrik.rikkahub.data.ai.regex.TavernRegexDiagnostic
import app.androidrik.rikkahub.data.ai.regex.diagnoseTavernRegex

/**
 * 正则替换规则的**编辑期体检**（纯函数，只出提示，不改运行时行为）。
 *
 * 规则计算已收口至 `data/ai/regex/TavernRegexDiagnosis.kt`；此处负责把模型
 * `AssistantRegex` 映射到引擎侧诊断结果并对外暴露稳定枚举。
 */
enum class RegexDiagnosisIssue {
    /** 正则本身编译不过，运行时会单条跳过。 */
    INVALID_PATTERN,

    /** 使用了未知、重复或不支持的 JS flag（如 y / d / v）。 */
    INVALID_FLAGS,

    /** 使用了不受支持的 JS 独有语法（如替换串中的 $& / $' / $` 或未加 /u 的 \u{...}）。 */
    UNSUPPORTED_JS_SYNTAX,

    /** 没勾任何作用位置（placement 为空），规则永远不会生效。 */
    NO_SCOPE,

    /** minDepth > maxDepth，深度窗口永远不可能命中。 */
    INVALID_DEPTH_RANGE,

    /** 非视觉/非 promptOnly 的 AI_OUTPUT / REASONING 规则在替换自身时结果继续增长。 */
    AMPLIFIES_OUTPUT,

    /** placement 仅含 SLASH_COMMAND（本仓无 slash 命令面，标记为 inert）。 */
    INERT_SLASH_COMMAND,
}

fun diagnoseRegexRuleDetails(regex: AssistantRegex): List<TavernRegexDiagnostic> =
    diagnoseTavernRegex(regex.toTavernScript())

fun diagnoseRegexRule(regex: AssistantRegex): Set<RegexDiagnosisIssue> =
    diagnoseRegexRuleDetails(regex).mapTo(linkedSetOf()) { it.issue.toModelIssue() }

private fun TavernRegexDiagnosisIssue.toModelIssue(): RegexDiagnosisIssue = when (this) {
    TavernRegexDiagnosisIssue.INVALID_PATTERN -> RegexDiagnosisIssue.INVALID_PATTERN
    TavernRegexDiagnosisIssue.INVALID_FLAGS -> RegexDiagnosisIssue.INVALID_FLAGS
    TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX -> RegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX
    TavernRegexDiagnosisIssue.NO_SCOPE -> RegexDiagnosisIssue.NO_SCOPE
    TavernRegexDiagnosisIssue.INVALID_DEPTH_RANGE -> RegexDiagnosisIssue.INVALID_DEPTH_RANGE
    TavernRegexDiagnosisIssue.AMPLIFIES_OUTPUT -> RegexDiagnosisIssue.AMPLIFIES_OUTPUT
    TavernRegexDiagnosisIssue.INERT_SLASH_COMMAND -> RegexDiagnosisIssue.INERT_SLASH_COMMAND
}
