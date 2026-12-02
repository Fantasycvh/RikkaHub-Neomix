package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { manager.listSkills().map { skill -> skill.name to runCatching { skill.groupPackage() } } }
        packages = result.mapNotNull { it.second.getOrNull() }
        rejected = result.filter { it.second.isFailure }.map { it.first }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_skills_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本群技能", style = MaterialTheme.typography.titleLarge)
            Text("技能指令及公开参考文件仅向获授权成员提供，并可用于本群回复。群与成员需分别选择；不继承私聊技能，也不自动开放技能提到的任何工具、安装或执行能力。")
            Text("更新技能内容后需重新授权。每层最多 $GROUP_SKILL_MAX_GRANTS 个；只读包最多 128 个文件、4 MiB，单文件最多 256 KiB，不接受符号链接。", style = MaterialTheme.typography.bodySmall)
            if (packages == null) Text("正在读取技能…")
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
                            label = { Text(person?.name?.ifBlank { member.name } ?: "${member.name}（已删除）") })
                    }
                }
            } }
            val active = packages.orEmpty().map { it.grant }.toSet()
            if (packages != null) ((grants + members.values.flatten()) - active).forEach { old ->
                Text("旧授权已失效 · ${old.name}")
                TextButton(enabled = !saving, onClick = { grants = grants - old; members = members.mapValues { it.value - old } }) { Text("移除旧授权") }
            }
            if (rejected.isNotEmpty()) Text("以下技能超过群只读包限制或不可安全读取：${rejected.joinToString()}", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving && packages != null, modifier = Modifier.fillMaxWidth().testTag("group_skills_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(grants, members); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "保存技能授权失败" }
                    finally { saving = false }
                }
            }) { Text(if (saving) "正在保存" else "保存技能授权") }
        }
    }
}
