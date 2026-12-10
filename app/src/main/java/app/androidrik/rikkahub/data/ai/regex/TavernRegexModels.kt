package app.androidrik.rikkahub.data.ai.regex

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/**
 * SillyTavern 正则脚本作用位置枚举。
 *
 * 与 ST `regex_placement` 对齐：
 * - 1: [USER_INPUT]
 * - 2: [AI_OUTPUT]
 * - 3: [SLASH_COMMAND]（D4：本仓保留枚举，解析后标记 inert，不建执行点）
 * - 5: [WORLD_INFO]（D2：允许默认脚本与 promptOnly 执行）
 * - 6: [REASONING]
 */
@Serializable
enum class RegexPlacement {
    USER_INPUT,
    AI_OUTPUT,
    REASONING,
    WORLD_INFO,
    SLASH_COMMAND,
}

/**
 * ST `substituteRegex` 模式（决定 findRegex 中宏替换的方式）：
 * - 0: [NONE] 不替换
 * - 1: [RAW] 直接替换宏文本
 * - 2: [ESCAPED] 替换宏后再对宏结果转义正则元字符
 */
@Serializable
enum class RegexSubstitute {
    NONE,
    RAW,
    ESCAPED,
}

/**
 * 独立于持久化壳的 ST 兼容正则脚本模型，供 P0 引擎、编解码器与诊断使用。
 */
data class TavernRegexScript(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val enabled: Boolean = true,
    val findRegex: String = "",
    val replaceString: String = "",
    val trimStrings: List<String> = emptyList(),
    val placement: Set<RegexPlacement> = emptySet(),
    val markdownOnly: Boolean = false,
    val promptOnly: Boolean = false,
    val substituteRegex: RegexSubstitute = RegexSubstitute.NONE,
    val runOnEdit: Boolean = false,
    val minDepth: Int? = null,
    val maxDepth: Int? = null,
    val replaceAll: Boolean = true,
    val legacyJavaReplacement: Boolean = false,
)

/**
 * 单次运行上下文，决定规则是否命中当前挂点与目的地。
 */
data class RegexRunContext(
    val placement: RegexPlacement,
    val isMarkdown: Boolean = false,
    val isPrompt: Boolean = false,
    val isEdit: Boolean = false,
    val depth: Int? = null,
    val macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
)

/**
 * 编译完成的正则产物与执行元信息。
 */
data class CompiledRegexScript(
    val regex: Regex,
    val replaceAll: Boolean,
    val flags: Set<Char>,
    val isSlashDelimited: Boolean,
)

/**
 * 正则编译结果（显式区分非法 flags 与语法编译失败，便于缓存与诊断）。
 */
sealed interface RegexCompileResult {
    data class Success(val compiled: CompiledRegexScript) : RegexCompileResult

    data class InvalidFlags(
        val invalidFlags: Set<Char>,
        val unsupportedFlags: Set<Char>,
        val duplicateFlags: Set<Char>,
    ) : RegexCompileResult

    data class CompileError(val message: String?) : RegexCompileResult
}
