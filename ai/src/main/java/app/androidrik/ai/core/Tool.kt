package app.androidrik.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart

/** 工具执行的默认**外层**上限（见 [Tool.executionTimeoutMillis]）。 */
const val DEFAULT_TOOL_EXECUTION_TIMEOUT_MS = 60_000L

/** 客户端延迟加载工具目录检索工具的规范名称。 */
const val DEFERRED_TOOL_SEARCH_TOOL_NAME = "search_tools"

/**
 * 审批「**恒不拦**」的规范实例；[Tool.needsApproval] 的默认值即它。
 *
 * 存在意义是让「这个工具没配审批闭包」变得**机器可判**（按引用比较）——装配诊断
 * （P2a，设计稿 §16.3）要回答「这个工具要不要审批」，而审批闭包无法内省；
 * 约定「未配置 = 引用本实例」后，`tool.needsApproval !== TOOL_NO_APPROVAL` 即「有动态审批」。
 * 逻辑等价的字面量 `{ false }` 不参与该判定（宁可多报 dyn，不漏报）。
 */
val TOOL_NO_APPROVAL: (JsonElement) -> Boolean = { false }

@Serializable
data class Tool(
    val name: String,
    val description: String,
    val parameters: () -> InputSchema? = { null },
    val systemPrompt: (model: Model, messages: List<UIMessage>) -> String = { _, _ -> "" },
    val needsApproval: (JsonElement) -> Boolean = TOOL_NO_APPROVAL,
    /**
     * 本次调用的**外层执行上限**（毫秒）；`null` = 该工具**自管超时**，外层不介入。
     *
     * 存在意义是「不许无限悬挂」：执行方（`GenerationHandler`）用它包一层 `withTimeout`，
     * 超时后把结果变成**工具错误输出**（模型可据此自我纠正），而不是让整轮一直停着。
     *
     * 默认 60s（[DEFAULT_TOOL_EXECUTION_TIMEOUT_MS]）。**自管超时的工具必须显式声明 null
     * 或更大的值**，否则会被外层误杀——已知两类：①`workspace_shell`（命令上限 600s，
     * 故声明 615s = 上限 + 缓冲）；②`dispatch_subagent`（阻塞式等待整轮子代理，预设超时
     * 上限 7200s，且 runner 自带看门狗 ⇒ 声明 null 交它自管）。
     */
    val executionTimeoutMillis: Long? = DEFAULT_TOOL_EXECUTION_TIMEOUT_MS,
    /** Successful runtime control tools may release the parent turn after the whole tool batch commits. */
    val endTurnOnSuccess: Boolean = false,
    /**
     * 只读、无副作用 ⇒ 与同批其他 concurrentSafe 工具**并行执行**（借鉴 NMoi D254「车道并行」，
     * 台账 `docs/references/other-projects/nmoi-agent.md` §13.4 候选 2）。
     *
     * 声明即契约：并发执行时不得读写共享可变状态、结果顺序无关。默认 false（= NMoi 的
     * Workspace 车道，串行防写冲突）——只有显式声明的读类工具才进并行车道。
     */
    val concurrentSafe: Boolean = false,
    /**
     * Explicit file/resource access for this call. Conflicting calls keep their input order;
     * disjoint calls may share a parallel lane. Null/failed resolution is an exclusive barrier.
     * The tool must also coordinate access across turns in its execute implementation.
     */
    val resourceAccess: (suspend (JsonElement) -> ToolResourceAccess?)? = null,
    /** 是否以延迟加载形态声明（仅在目标模型与协议支持时生效；不支持时退回普通工具）。 */
    val deferLoading: Boolean = false,
    /** 是否为延迟加载目录检索元工具（Responses 序列化为 `type="tool_search", execution="client"`）。 */
    val isDeferredToolSearch: Boolean = false,
    /** 审批其实是在等用户本人作答（如 ask_user），只能用户处理，不交给快速模型自动审核（上游 4da52bd79） */
    val requiresUserInput: Boolean = false,
    val execute: suspend (JsonElement) -> List<UIMessagePart>
)

/** Keys are canonical, slash-separated paths. A directory also covers its descendants. */
data class ToolResourceAccess(
    val reads: Set<String> = emptySet(),
    val writes: Set<String> = emptySet(),
) {
    fun conflictsWith(other: ToolResourceAccess): Boolean =
        writes.any { left -> (other.reads + other.writes).any { overlaps(left, it) } } ||
            reads.any { left -> other.writes.any { overlaps(left, it) } }

    private fun overlaps(left: String, right: String): Boolean =
        left == right || left.startsWith("${right.trimEnd('/')}/") ||
            right.startsWith("${left.trimEnd('/')}/")
}

/** A control tool can observe already-completed work and continue normally instead of raising an error. */
fun Tool.shouldEndTurn(result: List<UIMessagePart>): Boolean = endTurnOnSuccess &&
    result.none { it.metadata?.get("runtimeContinueTurn") == JsonPrimitive(true) }

@Serializable
sealed class InputSchema {
    @Serializable
    @SerialName("object")
    data class Obj(
        val properties: JsonObject,
        val required: List<String>? = null,
    ) : InputSchema()
}
