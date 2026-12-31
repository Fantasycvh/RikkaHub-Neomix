package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.mcp.MCP_OUTER_TIMEOUT_GRACE_MILLIS
import kotlinx.coroutines.withTimeoutOrNull
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal typealias GroupMcpInvoker = suspend (GroupMcpGrant, JsonObject, suspend () -> Unit) -> List<UIMessagePart>

internal fun createGroupMcpSegments(settings: Settings, context: GroupChatContext, access: GroupToolAccess?,
    call: GroupMcpInvoker?): List<ToolSegment> = availableGroupMcpTools(settings.mcpServers, context.mcpGrants)
    .groupBy { it.first.id }.values.map { entries ->
        ToolSegment(ToolSource.McpServer(entries.first().first.commonOptions.name), entries.map { (server, definition) ->
            val grant = server.groupGrant(definition)
            val authorize: suspend () -> Unit = {
                val current = requireGroupToolAccess(context, access)
                require(grant in context.mcpGrants && grant in current.mcpFor(context.speaker.assistantId)) { "本群或此成员的 MCP 授权已撤销" }
                val live = requireNotNull(access?.settings) { "MCP 调用缺少实时配置" }.invoke()
                require(availableGroupMcpTools(live.mcpServers, setOf(grant)).size == 1) { "MCP 工具或服务已变化/关闭，请重新授权" }
            }
            Tool(name = grant.functionName(), description = "MCP · ${server.commonOptions.name} · ${definition.name}\n" +
                "Only for this group and this speaker; every call requires user approval.\n${definition.description.orEmpty()}",
                parameters = { definition.inputSchema }, needsApproval = { true },
                concurrentSafe = false, resourceAccess = null,
                executionTimeoutMillis = null, // McpManager 按实际调用时的配置统一计时。
                execute = { arguments ->
                    withTimeoutOrNull(MCP_OUTER_TIMEOUT_GRACE_MILLIS) { authorize() }
                        ?: error("MCP group authorization timed out")
                    requireNotNull(call) { "MCP 只能在绑定群聊中执行" }(grant, arguments.jsonObject, authorize)
                })
        })
    }
