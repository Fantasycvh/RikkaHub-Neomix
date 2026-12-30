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
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@Composable
internal fun GroupToolCapability.label(): String = when (this) {
    GroupToolCapability.WEB_SEARCH -> stringResource(R.string.grp_cap_cap_web)
    GroupToolCapability.TIME -> stringResource(R.string.grp_cap_cap_time)
    GroupToolCapability.MEMORY_WRITE -> stringResource(R.string.grp_cap_cap_memory_write)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupCapabilitiesSheet(
    group: GroupChatConfig, assistants: List<Assistant>, onDismiss: () -> Unit,
    onSave: suspend (Boolean, Set<GroupToolCapability>, Map<Uuid, Set<GroupToolCapability>>) -> Unit,
    onOpenMcp: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
) {
    var memoryEnabled by remember { mutableStateOf(group.memory.enabled) }
    var allowed by remember { mutableStateOf(group.allowedTools) }
    var memberTools by remember { mutableStateOf(group.members.associate { it.assistantId to it.allowedTools }) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun save(after: () -> Unit) {
        saving = true
        scope.launch {
            try { onSave(memoryEnabled, allowed, memberTools); after() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: context.getString(R.string.grp_cap_save_failed) }
            finally { saving = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_capabilities_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.grp_cap_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_cap_intro))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.grp_cap_enable_memory), Modifier.weight(1f).padding(vertical = 12.dp))
                Switch(checked = memoryEnabled, enabled = !saving, onCheckedChange = { memoryEnabled = it },
                    modifier = Modifier.testTag("group_memory_enabled"))
            }
            Text(stringResource(R.string.grp_cap_memory_note), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.grp_cap_tools_note), style = MaterialTheme.typography.bodySmall)
            GroupToolCapability.entries.forEach { capability ->
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(capability.label(), Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
                    Switch(checked = capability in allowed, enabled = !saving,
                        modifier = Modifier.testTag("group_allow_${capability.name}"),
                        onCheckedChange = { allowed = if (it) allowed + capability else allowed - capability })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.members.forEach { member ->
                        val actual = assistants.find { it.id == member.assistantId }
                        val tools = memberTools[member.assistantId].orEmpty()
                        FilterChip(selected = capability in tools, enabled = !saving && actual != null,
                            modifier = Modifier.testTag("group_member_${member.assistantId}_${capability.name}"),
                            onClick = { memberTools = memberTools + (member.assistantId to if (capability in tools) tools - capability else tools + capability) },
                            label = {
                            Text(actual?.name?.ifBlank { member.name } ?: stringResource(R.string.group_member_deleted, member.name))
                        })
                    }
                }
            }
            Text(stringResource(R.string.grp_cap_search_note), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_capabilities_save"), onClick = {
                save(onDismiss)
            }) { Text(if (saving) stringResource(R.string.grp_mem_saving) else stringResource(R.string.grp_cap_save)) }
            TextButton(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_mcp_open"), onClick = { save(onOpenMcp) }) {
                Text(stringResource(R.string.grp_cap_save_and_mcp))
            }
            TextButton(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_skills_open"), onClick = { save(onOpenSkills) }) {
                Text(stringResource(R.string.grp_cap_save_and_skills))
            }
            Text(
                text = stringResource(R.string.group_capabilities_other_entry_note),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
