package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.reasoningPresets
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.util.reasoningOverrideKeys
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ai.ModelSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupMemberSettingsSheet(
    settings: Settings,
    conversation: Conversation,
    memberId: Uuid,
    onDismiss: () -> Unit,
    onSave: suspend (GroupMemberOverrides) -> Unit,
) {
    val group = requireNotNull(conversation.groupChat)
    val member = group.members.first { it.assistantId == memberId }
    val assistant = settings.getAssistantById(memberId)
    var overrides by remember(memberId) { mutableStateOf(member.overrides) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val edited = group.copy(members = group.members.map { if (it.assistantId == memberId) it.copy(overrides = overrides) else it })
    val parameters = edited.captureParameters(settings, memberId)
    val model = settings.findModelById(parameters.modelId)
    val lock = conversation.groupProviderLock(settings, memberId)
    val problem = runCatching { conversation.copy(upstreamConfig = requireNotNull(conversation.upstreamConfig).copy(groupChat = edited))
        .resolveGroupMember(settings, memberId) }.exceptionOrNull()?.message
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_member_parameters"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本群参数 · ${assistant?.name ?: member.name}", style = MaterialTheme.typography.titleLarge)
            Text("只影响该成员在本群之后发起的轮次。已排队的轮次保留入队时的模型与思考参数，不修改助手全局设置。")
            Text("模型", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = overrides.model == null, enabled = !saving,
                    onClick = { overrides = overrides.copy(model = null) }, label = { Text("沿用助手模型") }, modifier = Modifier.testTag("group_model_inherit"))
                FilterChip(selected = overrides.model != null && overrides.model?.modelId == null, enabled = !saving,
                    onClick = { overrides = overrides.copy(model = GroupModelOverride()) }, label = { Text("使用全局默认模型") }, modifier = Modifier.testTag("group_model_global"))
            }
            ModelSelector(modelId = parameters.modelId, providers = lock?.filterProviders(settings.providers) ?: settings.providers, type = ModelType.CHAT,
                notice = if (lock != null) "该成员只能选择原订阅提供商内的模型" else "选择模型仅保存到本群的该成员",
                onSelect = { if (!saving) overrides = overrides.copy(model = GroupModelOverride(it.id)) })
            Text(when {
                overrides.model == null -> "模型范围：沿用助手"
                overrides.model?.modelId == null -> "模型范围：全局默认（不跟随助手换模型）"
                else -> "模型范围：仅本群指定模型"
            })
            Text("思考参数", style = MaterialTheme.typography.titleMedium)
            if ((assistant?.customBodies.orEmpty() + model?.customBodies.orEmpty()).reasoningOverrideKeys().isNotEmpty()) {
                Text("助手或模型的自定义请求体含思考字段，可能覆盖档位映射；请在对应设置中核对。", color = MaterialTheme.colorScheme.tertiary)
            }
            FilterChip(selected = overrides.reasoning == null, enabled = !saving,
                onClick = { overrides = overrides.copy(reasoning = null) }, label = { Text("沿用助手思考设置") }, modifier = Modifier.testTag("group_reasoning_inherit"))
            Text("${if (overrides.reasoning == null) "当前沿用" else "仅本群"}：${groupReasoningLabel(parameters.reasoningLevel)}" +
                "（预设：${if (parameters.reasoningPresetId == null) "无" else parameters.reasoningPreset?.name ?: "已删除"}）")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReasoningLevel.entries.filter { model?.abilities?.contains(ModelAbility.REASONING) == true || it in listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF) }.forEach { level ->
                    FilterChip(selected = overrides.reasoning?.level == level && overrides.reasoning?.presetId == null, enabled = !saving,
                        onClick = { overrides = overrides.copy(reasoning = GroupReasoningOverride(level)) }, label = { Text(groupReasoningLabel(level)) },
                        modifier = Modifier.testTag("group_reasoning_${level.name}"))
                }
            }
            model?.let { selected ->
                val presets = reasoningPresets(selected, selected.findProvider(settings.providers))
                if (presets.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset -> FilterChip(selected = overrides.reasoning?.presetId == preset.id, enabled = !saving,
                        onClick = { overrides = overrides.copy(reasoning = GroupReasoningOverride(preset.level, preset.id)) }, label = { Text(preset.name) }) }
                }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(enabled = !saving, onClick = { overrides = GroupMemberOverrides(); failure = null }) { Text("全部恢复沿用助手") }
            Button(enabled = !saving && problem == null, modifier = Modifier.fillMaxWidth().testTag("group_parameters_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(overrides); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { failure = error.message ?: "保存失败，请重试" }
                    finally { saving = false }
                }
            }) { Text(if (saving) "保存中…" else "保存本群参数") }
        }
    }
}

private fun groupReasoningLabel(level: ReasoningLevel): String = when (level) {
    ReasoningLevel.OFF -> "关闭"
    ReasoningLevel.AUTO -> "自动"
    ReasoningLevel.LOW -> "低"
    ReasoningLevel.MEDIUM -> "中"
    ReasoningLevel.HIGH -> "高"
    ReasoningLevel.XHIGH -> "更高"
    ReasoningLevel.MAX -> "最高"
}
