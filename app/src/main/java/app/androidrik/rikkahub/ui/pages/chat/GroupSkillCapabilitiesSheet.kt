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
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.files.GroupSkillPackage
import app.androidrik.rikkahub.data.files.groupPackage
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.*
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupSkillCapabilitiesSheet(group: GroupChatConfig, assistants: List<Assistant>, manager: SkillManager,
    onDismiss: () -> Unit, onSave: suspend (Set<GroupSkillGrant>, Map<Uuid, Set<GroupSkillGrant>>) -> Unit,
) {
    var grants by remember { mutableStateOf(group.skillGrants) }
    var members by remember { mutableStateOf(group.members.associate { it.assistantId to it.skillGrants }) }
    var packages by remember { mutableStateOf<List<GroupSkillPackage>?>(null) }
    var rejected by remember { mutableStateOf(emptyList<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { manager.listSkills().map { skill -> skill.name to runCatching { skill.groupPackage() } } }
        packages = result.mapNotNull { it.second.getOrNull() }
        rejected = result.filter { it.second.isFailure }.map { it.first }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_skills_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.grp_skill_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_skill_intro))
            Text(stringResource(R.string.grp_skill_rules, GROUP_SKILL_MAX_GRANTS), style = MaterialTheme.typography.bodySmall)
            if (packages == null) Text(stringResource(R.string.grp_skill_loading))
            packages.orEmpty().forEach { item -> key(item.grant) {
                HorizontalDivider()
                val grant = item.grant
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(grant.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(checked = grant in grants, enabled = !saving && (grant in grants || grants.size < GROUP_SKILL_MAX_GRANTS),
                        modifier = Modifier.testTag("group_skill_allow_${grant.name}"), onCheckedChange = {
                            grants = if (it) grants.filterNot { old -> old.name == grant.name }.toSet() + grant else grants - grant
                        })
                }
                Text(item.description.take(500), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.members.forEach { member ->
                        val person = assistants.find { it.id == member.assistantId }; val selected = members[member.assistantId].orEmpty()
                        FilterChip(selected = grant in selected, enabled = !saving && person != null && (grant in selected || selected.size < GROUP_SKILL_MAX_GRANTS),
                            modifier = Modifier.testTag("group_skill_member_${member.assistantId}_${grant.name}"),
                            onClick = { members = members + (member.assistantId to if (grant in selected) selected - grant else selected.filterNot { it.name == grant.name }.toSet() + grant) },
                            label = {
                            Text(person?.name?.ifBlank { member.name } ?: stringResource(R.string.group_member_deleted, member.name))
                        })
                    }
                }
            } }
            val active = packages.orEmpty().map { it.grant }.toSet()
            if (packages != null) ((grants + members.values.flatten()) - active).forEach { old ->
                Text(stringResource(R.string.grp_skill_stale, old.name))
                TextButton(enabled = !saving, onClick = { grants = grants - old; members = members.mapValues { it.value - old } }) { Text(stringResource(R.string.grp_mcp_stale_remove)) }
            }
            if (rejected.isNotEmpty()) Text(stringResource(R.string.grp_skill_rejected, rejected.joinToString()), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving && packages != null, modifier = Modifier.fillMaxWidth().testTag("group_skills_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(grants, members); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: context.getString(R.string.grp_skill_save_failed) }
                    finally { saving = false }
                }
            }) { Text(if (saving) stringResource(R.string.grp_mem_saving) else stringResource(R.string.grp_skill_save)) }
        }
    }
}
