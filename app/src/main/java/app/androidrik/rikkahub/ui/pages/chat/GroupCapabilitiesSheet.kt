package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

internal fun GroupToolCapability.label(): String = when (this) {
    GroupToolCapability.WEB_SEARCH -> "网络搜索与网页抓取"
    GroupToolCapability.TIME -> "时间与时区"
    GroupToolCapability.MEMORY_WRITE -> "群记忆写入（逐次审批）"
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
    fun save(after: () -> Unit) {
        saving = true
        scope.launch {
            try { onSave(memoryEnabled, allowed, memberTools); after() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "保存失败" }
            finally { saving = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_capabilities_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("群记忆与工具权限", style = MaterialTheme.typography.titleLarge)
            Text("群记忆面向本群所有当前及后来加入的成员，历史与来源一并公开。退出成员不删除记录；删除群会一并删除。不会读取或复制任何私聊记忆。")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("启用本群公开记忆", Modifier.weight(1f).padding(vertical = 12.dp))
                Switch(checked = memoryEnabled, enabled = !saving, onCheckedChange = { memoryEnabled = it },
                    modifier = Modifier.testTag("group_memory_enabled"))
            }
            Text("群记忆开启后，各成员可读取本群记录。自动提取不在后台运行；可手动摘录，或让获授权成员引用公开来源申请写入。", style = MaterialTheme.typography.bodySmall)
            Text("工具须同时获得群授权与成员授权。默认全部关闭，不继承助手私聊权限；撤权会在执行前再次核查。", style = MaterialTheme.typography.bodySmall)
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
                            label = { Text(actual?.name?.ifBlank { member.name } ?: "${member.name}（已删除）") })
                    }
                }
            }
            Text("搜索使用已配置的搜索服务；不可用时不提供工具。每位成员每次续跑最多 8 步；写入按序执行。技能需另行授权，不继承工作区或设备操作。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_capabilities_save"), onClick = {
                save(onDismiss)
            }) { Text(if (saving) "正在保存" else "保存群权限") }
            TextButton(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_mcp_open"), onClick = { save(onOpenMcp) }) {
                Text("保存并管理 MCP 工具授权")
            }
            TextButton(enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("group_skills_open"), onClick = { save(onOpenSkills) }) {
                Text("保存并管理群技能")
            }
        }
    }
}
