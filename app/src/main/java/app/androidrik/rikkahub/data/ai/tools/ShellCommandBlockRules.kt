package app.androidrik.rikkahub.data.ai.tools

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
enum class ShellBlockRuleKind {
    GLOB,
    REGEX,
}

/**
 * 工作区级 Shell 命令拦截规则（glob 或 regex）。
 *
 * 命中后在审批前直接硬拒绝，不向用户弹窗、不启动进程，并将命中原因返回给模型。
 */
@Serializable
data class ShellCommandBlockRule(
    val id: String = Uuid.random().toString(),
    val pattern: String,
    val kind: ShellBlockRuleKind = ShellBlockRuleKind.GLOB,
    val enabled: Boolean = true,
    val note: String = "",
)

internal data class ShellCommandBlockMatch(
    val rule: ShellCommandBlockRule,
    val matchedSegment: String,
)

internal const val MAX_BLOCK_RULE_PATTERN_LENGTH = 512

/** 一键屏蔽常见外网 CLI 的预设规则（替代高兼容风险的内核 seccomp 方案）。 */
val NETWORK_BLOCK_RULE_PRESET = ShellCommandBlockRule(
    id = "preset-block-network",
    pattern = """(^|[\s/])(curl|wget|nc|ncat|netcat|socat|ssh|scp|sftp|ftp|telnet|ping|dig|nslookup)\b""",
    kind = ShellBlockRuleKind.REGEX,
    enabled = true,
    note = "Block outbound network CLI tools",
)

/** 校验拦截规则合法性；合法返回 null，不合法返回可读错误原因。 */
fun validateShellBlockRule(pattern: String, kind: ShellBlockRuleKind): String? {
    val trimmed = pattern.trim()
    if (trimmed.isEmpty()) return "Pattern must not be blank"
    if (trimmed.length > MAX_BLOCK_RULE_PATTERN_LENGTH) {
        return "Pattern exceeds $MAX_BLOCK_RULE_PATTERN_LENGTH characters"
    }
    if (kind == ShellBlockRuleKind.REGEX) {
        try {
            Regex(trimmed)
        } catch (e: Exception) {
            return "Invalid regex: ${e.message ?: "syntax error"}"
        }
    }
    return null
}

/**
 * 将 shell glob 模式转换为全串匹配正则：
 * `*` 匹配任意字符序列（含空白与换行），`?` 匹配任意单字符，其余元字符均转义。
 */
internal fun globToRegex(glob: String): Regex {
    val sb = StringBuilder(glob.length * 2 + 2)
    sb.append('^')
    for (ch in glob) {
        when (ch) {
            '*' -> sb.append(".*")
            '?' -> sb.append('.')
            '\\', '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|' -> {
                sb.append('\\').append(ch)
            }
            else -> sb.append(ch)
        }
    }
    sb.append('$')
    return Regex(sb.toString(), setOf(RegexOption.DOT_MATCHES_ALL))
}

/**
 * 按规则列表检查命令是否被拦截：同时对整条命令及拆解出的各子段、命令替换与 `sh -c` 脚本匹配，
 * 防止通过 `echo ok && curl ...` 或 `$(curl ...)` 绕过前缀 glob 规则。
 */
internal fun matchShellBlockRule(
    command: String?,
    rules: List<ShellCommandBlockRule>,
): ShellCommandBlockMatch? {
    if (command.isNullOrBlank() || rules.isEmpty()) return null
    val activeRules = rules.filter { it.enabled && it.pattern.isNotBlank() }
    if (activeRules.isEmpty()) return null

    val candidates = extractShellCommandSegments(command)
    if (candidates.isEmpty()) return null

    for (rule in activeRules) {
        val pattern = rule.pattern.trim()
        if (pattern.length > MAX_BLOCK_RULE_PATTERN_LENGTH) continue
        val compiled = when (rule.kind) {
            ShellBlockRuleKind.GLOB -> globToRegex(pattern)
            ShellBlockRuleKind.REGEX -> runCatching { Regex(pattern) }.getOrNull() ?: continue
        }
        for (segment in candidates) {
            val matched = when (rule.kind) {
                ShellBlockRuleKind.GLOB -> compiled.matches(segment)
                ShellBlockRuleKind.REGEX -> compiled.containsMatchIn(segment)
            }
            if (matched) {
                return ShellCommandBlockMatch(rule = rule, matchedSegment = segment)
            }
        }
    }
    return null
}

internal fun formatBlockedCommandMessage(match: ShellCommandBlockMatch): String {
    val noteSuffix = match.rule.note.trim().takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
    return "Command blocked by workspace rule [${match.rule.kind.name.lowercase()}: ${match.rule.pattern}]$noteSuffix"
}

/** A call denied before approval stays denied even if settings change before execution.
 * Newly added rules apply immediately; removals apply when tools are rebuilt. */
internal fun matchShellBlockRuleAtExecution(
    command: String?,
    capturedRules: List<ShellCommandBlockRule>,
    currentRules: List<ShellCommandBlockRule>,
): ShellCommandBlockMatch? =
    matchShellBlockRule(command, capturedRules) ?: matchShellBlockRule(command, currentRules)
