package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.runtime.*
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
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
    val context = LocalContext.current
    val choices = remember(servers) {
        val possible = servers.flatMap { server -> server.commonOptions.tools.filter { it.name.isNotBlank() && it.name.length <= 512 }
            .map { server.groupGrant(it) } }.toSet()
        availableGroupMcpTools(servers, possible).map { (server, tool) -> Triple(server, tool, server.groupGrant(tool)) }
    }
    val active = choices.map { it.third }.toSet()
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_mcp_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.grp_mcp_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_mcp_intro))
            Text(stringResource(R.string.grp_mcp_rules, GROUP_MCP_MAX_GRANTS), style = MaterialTheme.typography.bodySmall)
            if (choices.isEmpty()) Text(stringResource(R.string.grp_mcp_empty))
            choices.forEach { (server, tool, grant) -> key(grant) {
                HorizontalDivider()
                Text(server.commonOptions.name.ifBlank { stringResource(R.string.grp_mcp_unnamed_server) }, style = MaterialTheme.typography.labelLarge)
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
                            label = {
                            Text(person?.name?.ifBlank { member.name } ?: stringResource(R.string.group_member_deleted, member.name))
                        })
                    }
                }
            } }
            ((grants + members.values.flatten()) - active).forEach { old -> key(old) {
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    val name = servers.find { it.id == old.serverId }?.commonOptions?.name ?: old.serverId.toString().take(8)
                    Text(stringResource(R.string.grp_mcp_stale_grant, name, old.toolName))
                    Text(stringResource(R.string.grp_mcp_stale_desc), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !saving, onClick = {
                        grants = grants - old; members = members.mapValues { it.value - old }
                    }) { Text(stringResource(R.string.grp_mcp_stale_remove)) }
                } }
            } }
            Text(stringResource(R.string.grp_mcp_order_note), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_mcp_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(grants, members); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: context.getString(R.string.grp_mcp_save_failed) }
                    finally { saving = false }
                }
            }) { Text(if (saving) stringResource(R.string.grp_mem_saving) else stringResource(R.string.grp_mcp_save)) }
        }
    }
}
