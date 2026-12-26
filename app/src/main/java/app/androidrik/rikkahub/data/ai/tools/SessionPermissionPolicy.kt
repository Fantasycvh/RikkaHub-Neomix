package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.TOOL_NO_APPROVAL
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.local.GOAL_COMPLETE_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.GOAL_SET_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.TODO_TOOL_NAME
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * PLAN 档排除的工作区写/执行类工具（穷举守卫见 `PermissionModeGuardTest`）。
 *
 * 新增工作区写类工具若出现在 `WorkspaceToolDefaultApprovals` 却漏进本集合，单测失败。
 */
internal val planModeExcludedWorkspaceTools: Set<String> = setOf(
    "workspace_write_file",
    "workspace_edit_file",
    "workspace_shell",
    "workspace_run_background",
    "workspace_kill_task",
    "workspace_present_file",
    STAGE_SKILL_TOOL,
)

/** PLAN 档排除的其他写/设备控制/任务变更类工具。 */
internal val planModeExcludedOtherTools: Set<String> = setOf(
    "phone_use",
    "calendar_create",
    "install_skill",
    "save_skill",
    "task_manage",
    TODO_TOOL_NAME,
    "text_to_speech",
    GOAL_SET_TOOL_NAME,
    GOAL_COMPLETE_TOOL_NAME,
    IMAGE_TOOL_NAME,
)

/** PLAN 档不注册的工具全集（模型看不见，而非调用后再拒绝）。 */
internal val planModeExcludedTools: Set<String> =
    planModeExcludedWorkspaceTools + planModeExcludedOtherTools

internal const val PLAN_MODE_READ_ONLY_ERROR_CODE = "PLAN_MODE_READ_ONLY"

/** PLAN 档追加在系统提示尾部的只读引导（不覆盖既有系统提示）。 */
internal const val PLAN_MODE_SYSTEM_NOTE =
    "Current session permission mode is PLAN (read-only research). " +
        "File writes, shell commands, device control, task mutations, and memory edits are disabled. " +
        "Provide analysis, evidence, and actionable recommendations instead of attempting mutations."

/** 记忆工具的写 action 判定：PLAN 档下闭包级拒绝，读/检索/list/no_candidate 照常放行。 */
internal fun isMemoryWriteAction(action: String): Boolean =
    action !in setOf("read", "search", "list", "no_candidate")

internal fun planModeMemoryRefusalJson(action: String): String = buildJsonObject {
    put("ok", false)
    put("code", PLAN_MODE_READ_ONLY_ERROR_CODE)
    put("action", action)
    put("error", "PLAN mode is read-only; memory mutations are disabled.")
}.toString()

/**
 * 按会话级权限档位裁剪/重写工具段（装配点收口，不改动 `markPendingApprovals` 本体）：
 * - `GUARDED`：原样返回，保持现行审批基线零差异；
 * - `FULL`：动态审批闭包统一短路为 [TOOL_NO_APPROVAL]（不变守卫如可写根/超时/预算仍生效）；
 * - `PLAN`：移除 [planModeExcludedTools] 并丢弃空段。
 */
internal fun applyPermissionModeToSegments(
    segments: List<ToolSegment>,
    mode: SessionPermissionMode,
): List<ToolSegment> = when (mode) {
    SessionPermissionMode.GUARDED -> segments
    SessionPermissionMode.FULL -> segments.map { segment ->
        segment.copy(tools = segment.tools.map { it.copy(needsApproval = TOOL_NO_APPROVAL) })
    }
    SessionPermissionMode.PLAN -> segments.mapNotNull { segment ->
        // MCP（含折叠桥）与插件没有可验证的只读契约，不能以「无需审批」代替只读。
        when (segment.source) {
            is ToolSource.McpServer, ToolSource.McpDynamic, is ToolSource.Plugin -> return@mapNotNull null
            else -> Unit
        }
        val filtered = segment.tools.mapNotNull { tool ->
            when (tool.name) {
                in planModeExcludedTools -> null
                "clipboard_tool" -> tool.readOnlyActions("Read plain text from the clipboard.", "read")
                "workspace_isolation" -> tool.readOnlyActions(
                    "List isolated tasks or inspect changes with diff(task_id).", "list", "diff",
                )
                else -> tool
            }
        }
        if (filtered.isEmpty()) null else segment.copy(tools = filtered)
    }
}

// 同时约束下发的 schema 和实际执行，旧消息恢复、模型传错参数都不能进入写分支。
private fun Tool.readOnlyActions(summary: String, vararg allowed: String): Tool = copy(
    description = summary,
    parameters = {
        val schema = parameters() as InputSchema.Obj
        val action = buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(allowed.map { JsonPrimitive(it) }))
        }
        schema.copy(properties = JsonObject((schema.properties - "text" - "name") + ("action" to action)))
    },
    needsApproval = TOOL_NO_APPROVAL,
    execute = { args ->
        val action = ((args as? JsonObject)?.get("action") as? JsonPrimitive)?.content
        if (action != null && action in allowed) execute(args)
        else listOf(UIMessagePart.Text(PLAN_MODE_READ_ONLY_ERROR_CODE))
    },
)

/** 子代理继承规则：PLAN 只读边界严格下传；FULL 不跨层覆盖子代理预设审批策略。 */
internal fun effectiveSubagentPermissionMode(
    parentMode: SessionPermissionMode,
): SessionPermissionMode = if (parentMode == SessionPermissionMode.PLAN) {
    SessionPermissionMode.PLAN
} else {
    SessionPermissionMode.GUARDED
}
