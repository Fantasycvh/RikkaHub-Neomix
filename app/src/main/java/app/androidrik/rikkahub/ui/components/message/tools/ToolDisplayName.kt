package app.androidrik.rikkahub.ui.components.message.tools

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R

/**
 * 统一的工具友好显示名解析结果（仅用于 UI 展示，不影响发给模型的工具名）。
 *
 * 拆分纯数据解析（[resolveToolDisplayName]）与资源读取（[localizedToolDisplayName]），
 * 便于无 Robolectric 单元测试直接覆盖所有内置工具、服务端工具与 MCP 名称格式。
 */
internal sealed interface ToolDisplayNameSpec {
    data class Resource(@StringRes val resId: Int) : ToolDisplayNameSpec
    data class Mcp(
        val server: String?,
        val rawTool: String,
        @StringRes val toolResId: Int? = null,
        val disambiguator: String? = null,
    ) : ToolDisplayNameSpec {
        fun label(toolLabel: String = rawTool): String = buildString {
            if (server != null) append("$server / ")
            append(toolLabel)
            if (disambiguator != null) append(" [$disambiguator]")
        }
    }

    data class Raw(val label: String) : ToolDisplayNameSpec
}

private val GROUP_MCP_SUFFIX_RE = Regex("_[0-9a-f]{6,}$")

private val TOOL_DISPLAY_NAME_RES: Map<String, Int> = mapOf(
    // 联网与抓取（含各供应商 ServerTool 名）
    "search_web" to R.string.tool_display_name_web_search,
    "search_image" to R.string.tool_display_name_image_search,
    "web_search" to R.string.tool_display_name_web_search,
    "deepseek_web_search" to R.string.tool_display_name_web_search,
    "google_search" to R.string.tool_display_name_web_search,
    "internet_search" to R.string.tool_display_name_web_search,
    "online_search" to R.string.tool_display_name_web_search,
    "scrape_web" to R.string.tool_display_name_web_fetch,
    "web_fetch" to R.string.tool_display_name_web_fetch,
    "fetch_url" to R.string.tool_display_name_web_fetch,
    "fetch_web" to R.string.tool_display_name_web_fetch,
    "read_url" to R.string.tool_display_name_web_fetch,
    "deepseek_read_url" to R.string.tool_display_name_web_fetch,
    "url_context" to R.string.tool_display_name_web_fetch,
    // 记忆与对话检索
    "memory_tool" to R.string.tool_display_name_memory,
    "file_memory" to R.string.chat_message_tool_file_memory,
    "file_memory_organize" to R.string.chat_message_tool_file_memory,
    "recent_chats" to R.string.chat_message_tool_recent_chats,
    "conversation_search" to R.string.tool_display_name_conversation_search,
    "read_conversation" to R.string.tool_display_name_read_conversation,
    "search_knowledge_base" to R.string.tool_display_name_search_knowledge_base,
    "file_search" to R.string.tool_display_name_search_knowledge_base,
    // 本地与交互工具
    "search_tools" to R.string.tool_display_name_search_tools,
    "todo_write" to R.string.tool_display_name_todo_write,
    "get_time_info" to R.string.chat_message_tool_get_time,
    "clipboard_tool" to R.string.tool_display_name_clipboard,
    "text_to_speech" to R.string.tool_display_name_tts,
    "get_screen_time" to R.string.chat_message_tool_screen_time,
    "calendar_query" to R.string.chat_message_tool_calendar_query,
    "calendar_create" to R.string.tool_display_name_calendar_create,
    "chart_display" to R.string.chat_message_tool_chart_display,
    "ask_user" to R.string.tool_display_name_ask_user,
    "generate_image" to R.string.tool_display_name_generate_image,
    "image_generation" to R.string.tool_display_name_generate_image,
    "view_image" to R.string.tool_display_name_view_image,
    "phone_use" to R.string.tool_display_name_phone_use,
    "computer_use" to R.string.tool_display_name_phone_use,
    // 代码、技能、任务与子代理
    "eval_javascript" to R.string.tool_display_name_eval_javascript,
    "code_execution" to R.string.tool_display_name_code_execution,
    "code_interpreter" to R.string.tool_display_name_code_execution,
    "execute_python" to R.string.tool_display_name_code_execution,
    "use_skill" to R.string.tool_display_name_use_skill,
    "install_skill" to R.string.tool_display_name_install_skill,
    "save_skill" to R.string.tool_display_name_save_skill,
    "dispatch_subagent" to R.string.tool_display_name_dispatch_subagent,
    "task_manage" to R.string.tool_display_name_task_manage,
    "await_background_tasks" to R.string.tool_display_name_await_background_tasks,
    "goal_set" to R.string.tool_display_name_goal_set,
    "goal_complete" to R.string.tool_display_name_goal_complete,
    "get_tool_map" to R.string.tool_display_name_get_tool_map,
    "mcp_tool_call" to R.string.tool_display_name_mcp_tool_call,
    "mcp" to R.string.tool_display_name_mcp_tool_call,
    // 工作区工具
    "workspace_read_file" to R.string.tool_display_name_workspace_read_file,
    "workspace_write_file" to R.string.tool_display_name_workspace_write_file,
    "workspace_edit_file" to R.string.tool_display_name_workspace_edit_file,
    "workspace_glob" to R.string.tool_display_name_workspace_glob,
    "workspace_grep" to R.string.tool_display_name_workspace_grep,
    "workspace_present_file" to R.string.tool_display_name_workspace_present_file,
    "workspace_stage_skill" to R.string.tool_display_name_workspace_stage_skill,
    "workspace_shell" to R.string.tool_display_name_workspace_shell,
    "bash" to R.string.tool_display_name_workspace_shell,
    "workspace_run_background" to R.string.tool_display_name_workspace_run_background,
    "workspace_task_status" to R.string.tool_display_name_workspace_task_status,
    "workspace_kill_task" to R.string.tool_display_name_workspace_kill_task,
    "workspace_isolation" to R.string.tool_display_name_workspace_isolation,
    // 群聊工具
    "group_memory" to R.string.tool_display_name_group_memory,
    "group_shell" to R.string.tool_display_name_group_shell,
    "group_linux" to R.string.tool_display_name_group_linux,
    "group_workspace" to R.string.tool_display_name_group_workspace,
    "group_use_skill" to R.string.tool_display_name_group_use_skill,
)

private fun lookupDisplayNameRes(normalized: String): Int? {
    TOOL_DISPLAY_NAME_RES[normalized]?.let { return it }
    if (normalized.endsWith("_call")) {
        TOOL_DISPLAY_NAME_RES[normalized.removeSuffix("_call")]?.let { return it }
    }
    return null
}

internal fun resolveToolDisplayName(toolName: String): ToolDisplayNameSpec {
    val trimmed = toolName.trim()
    if (trimmed.isEmpty()) return ToolDisplayNameSpec.Raw(toolName)

    val lower = trimmed.lowercase()
    lookupDisplayNameRes(lower)?.let { return ToolDisplayNameSpec.Resource(it) }

    // MCP 原生工具名：mcp__{server}__{tool}
    if (trimmed.startsWith("mcp__")) {
        val rest = trimmed.removePrefix("mcp__")
        val sep = rest.indexOf("__")
        if (sep > 0 && sep + 2 < rest.length) {
            val server = rest.substring(0, sep)
            val rawTool = rest.substring(sep + 2)
            // 编码也代表来源身份。无法可靠反解时保留，避免同名工具的审批混淆。
            val mappedRes = lookupDisplayNameRes(rawTool.lowercase())
            return ToolDisplayNameSpec.Mcp(
                server = server,
                rawTool = rawTool,
                toolResId = mappedRes,
            )
        }
    }

    // 群聊 MCP 工具名：gmcp_{tool}_{hash}
    if (trimmed.startsWith("gmcp_")) {
        val suffix = GROUP_MCP_SUFFIX_RE.find(trimmed)?.value
        val stripped = trimmed.removePrefix("gmcp_").removeSuffix(suffix.orEmpty())
        if (stripped.isNotEmpty()) {
            val mappedRes = lookupDisplayNameRes(stripped.lowercase())
            return ToolDisplayNameSpec.Mcp(
                server = null,
                rawTool = stripped,
                toolResId = mappedRes,
                // hash 同时绑定服务器、工具和授权版本，不能仅按前几个字符截短。
                disambiguator = suffix?.removePrefix("_"),
            )
        }
    }

    return ToolDisplayNameSpec.Raw(trimmed)
}

/**
 * 在 Compose UI 中把内部工具名（内置 / ServerTool / MCP）映射为当前语言的友好名称。
 */
@Composable
fun localizedToolDisplayName(toolName: String): String = when (val spec = resolveToolDisplayName(toolName)) {
    is ToolDisplayNameSpec.Resource -> stringResource(spec.resId)
    is ToolDisplayNameSpec.Mcp -> {
        val toolLabel = spec.toolResId?.let { stringResource(it) } ?: spec.rawTool
        spec.label(toolLabel)
    }
    is ToolDisplayNameSpec.Raw -> spec.label
}

/**
 * 非 Compose 场景下的工具友好名称解析。
 */
fun Context.localizedToolDisplayName(toolName: String): String = when (val spec = resolveToolDisplayName(toolName)) {
    is ToolDisplayNameSpec.Resource -> getString(spec.resId)
    is ToolDisplayNameSpec.Mcp -> {
        val toolLabel = spec.toolResId?.let { getString(it) } ?: spec.rawTool
        spec.label(toolLabel)
    }
    is ToolDisplayNameSpec.Raw -> spec.label
}
