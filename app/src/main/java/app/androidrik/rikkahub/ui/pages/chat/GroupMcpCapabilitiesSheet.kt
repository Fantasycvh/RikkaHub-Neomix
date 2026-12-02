package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.ai.mcp.McpServerConfig
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupMcpCapabilitiesSheet(group: GroupChatConfig, assistants: List<Assistant>, servers: List<McpServerConfig>,
    onDismiss: () -> Unit, onSave: suspend (Set<GroupMcpGrant>, Map<Uuid, Set<GroupMcpGrant>>) -> Unit,
) {
    var grants by remember { mutableStateOf(group.mcpGrants) }
    var members by remember { mutableStateOf(group.members.associate { it.assistantId to it.mcpGrants }) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val choices = remember(servers) {
        val possible = servers.flatMap { server -> server.commonOptions.tools.filter { it.name.isNotBlank() && it.name.length <= 512 }
            .map { server.groupGrant(it) } }.toSet()
        availableGroupMcpTools(servers, possible).map { (server, tool) -> Triple(server, tool, server.groupGrant(tool)) }
    }
    val active = choices.map { it.third }.toSet()
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_mcp_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本群 MCP 工具", style = MaterialTheme.typography.titleLarge)
            Text("选择的工具可把调用参数发送到对应 MCP 服务，并可能执行外部写操作。必须同时获得群和成员授权，每次调用仍需批准；不会继承助手私聊授权。")
            Text("新增工具、服务地址或工具定义变化后需重新授权。这里只显示设置中已启用并同步过的工具；连接及登录仍在 MCP 设置管理。每层最多授权 $GROUP_MCP_MAX_GRANTS 个工具。", style = MaterialTheme.typography.bodySmall)
            if (choices.isEmpty()) Text("没有可授权的 MCP 工具，请先在设置中配置、启用并同步 MCP 服务。")
            choices.forEach { (server, tool, grant) -> key(grant) {
                HorizontalDivider()
                Text(server.commonOptions.name.ifBlank { "未命名 MCP 服务" }, style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(tool.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(checked = grant in grants, enabled = !saving && (grant in grants || grants.size < GROUP_MCP_MAX_GRANTS),
                        modifier = Modifier.testTag("group_mcp_allow_${grant.functionName()}"),
                        onCheckedChange = { grants = if (it) grants + grant else grants - grant })
                }
                tool.description?.takeIf { it.isNotBlank() }?.let { Text(it.take(500), style = MaterialTheme.typography.bodySmall) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.members.forEach { member ->
                        val person = assistants.find { it.id == member.assistantId }
                        val selected = members[member.assistantId].orEmpty()
                        FilterChip(selected = grant in selected,
                            enabled = !saving && person != null && (grant in selected || selected.size < GROUP_MCP_MAX_GRANTS),
                            modifier = Modifier.testTag("group_mcp_member_${member.assistantId}_${grant.functionName()}"),
                            onClick = { members = members + (member.assistantId to if (grant in selected) selected - grant else selected + grant) },
                            label = { Text(person?.name?.ifBlank { member.name } ?: "${member.name}（已删除）") })
                    }
                }
            } }
            ((grants + members.values.flatten()) - active).forEach { old -> key(old) {
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    val name = servers.find { it.id == old.serverId }?.commonOptions?.name ?: old.serverId.toString().take(8)
                    Text("旧授权已不可用 · $name · ${old.toolName}")
                    Text("服务已移除、关闭或工具定义发生变化。旧授权不会自动转给新定义。", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !saving, onClick = {
                        grants = grants - old; members = members.mapValues { it.value - old }
                    }) { Text("移除旧授权") }
                } }
            } }
            Text("工具调用按序执行；停止会取消本轮后续调用，但不能撤销服务端已经发生的外部操作。技能、群工作区和设备操作继续关闭。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_mcp_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(grants, members); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "保存 MCP 授权失败" }
                    finally { saving = false }
                }
            }) { Text(if (saving) "正在保存" else "保存 MCP 授权") }
        }
    }
}
