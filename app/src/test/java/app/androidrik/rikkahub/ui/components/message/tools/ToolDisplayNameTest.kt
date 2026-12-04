package app.androidrik.rikkahub.ui.components.message.tools

import app.androidrik.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolDisplayNameTest {

    @Test
    fun `resolves built-in tools without dedicated ToolUIRenderer to localized resources`() {
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_eval_javascript), resolveToolDisplayName("eval_javascript"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_search_knowledge_base), resolveToolDisplayName("search_knowledge_base"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_read_conversation), resolveToolDisplayName("read_conversation"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_task_manage), resolveToolDisplayName("task_manage"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_view_image), resolveToolDisplayName("view_image"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_await_background_tasks), resolveToolDisplayName("await_background_tasks"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_workspace_glob), resolveToolDisplayName("workspace_glob"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_workspace_grep), resolveToolDisplayName("workspace_grep"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_workspace_isolation), resolveToolDisplayName("workspace_isolation"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_install_skill), resolveToolDisplayName("install_skill"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_save_skill), resolveToolDisplayName("save_skill"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_goal_set), resolveToolDisplayName("goal_set"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_goal_complete), resolveToolDisplayName("goal_complete"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_get_tool_map), resolveToolDisplayName("get_tool_map"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_mcp_tool_call), resolveToolDisplayName("mcp_tool_call"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.chat_message_tool_file_memory), resolveToolDisplayName("file_memory"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_group_memory), resolveToolDisplayName("group_memory"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_group_shell), resolveToolDisplayName("group_shell"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_group_linux), resolveToolDisplayName("group_linux"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_group_workspace), resolveToolDisplayName("group_workspace"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_group_use_skill), resolveToolDisplayName("group_use_skill"))
    }

    @Test
    fun `resolves provider ServerTool names and _call suffixes`() {
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_web_search), resolveToolDisplayName("web_search"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_web_search), resolveToolDisplayName("web_search_call"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_web_search), resolveToolDisplayName("deepseek_web_search"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_web_fetch), resolveToolDisplayName("deepseek_read_url"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_code_execution), resolveToolDisplayName("code_execution"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_code_execution), resolveToolDisplayName("code_interpreter_call"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_generate_image), resolveToolDisplayName("image_generation_call"))
        assertEquals(ToolDisplayNameSpec.Resource(R.string.tool_display_name_search_knowledge_base), resolveToolDisplayName("file_search_call"))
    }

    @Test
    fun `formats MCP and group MCP tool names while hiding hex-sanitized server names`() {
        assertEquals(
            ToolDisplayNameSpec.Mcp(server = "github", rawTool = "create_issue", toolResId = null),
            resolveToolDisplayName("mcp__github__create_issue"),
        )
        assertEquals(
            ToolDisplayNameSpec.Mcp(
                server = "exa",
                rawTool = "web_search",
                toolResId = R.string.tool_display_name_web_search,
            ),
            resolveToolDisplayName("mcp__exa__web_search"),
        )
        assertEquals(
            ToolDisplayNameSpec.Mcp(server = null, rawTool = "get_weather", toolResId = null),
            resolveToolDisplayName("mcp__x9ad85fb75730__get_weather"),
        )
        assertEquals(
            ToolDisplayNameSpec.Mcp(server = null, rawTool = "create_issue", toolResId = null),
            resolveToolDisplayName("gmcp_create_issue_a1b2c3d4"),
        )
    }

    @Test
    fun `unknown tool names fall back to raw label`() {
        assertEquals(ToolDisplayNameSpec.Raw("plugin_custom_tool"), resolveToolDisplayName("plugin_custom_tool"))
    }
}
