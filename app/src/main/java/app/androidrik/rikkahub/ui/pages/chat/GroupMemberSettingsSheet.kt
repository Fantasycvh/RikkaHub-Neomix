package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.reasoningPresets
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.util.reasoningOverrideKeys
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ai.ModelSelector
import app.androidrik.rikkahub.ui.components.ai.label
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
    val saveFailedMsg = stringResource(R.string.group_member_params_save_failed)
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_member_parameters"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.group_member_params_title, assistant?.name ?: member.name), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.group_member_params_desc))
            Text(stringResource(R.string.group_member_params_model_section), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = overrides.model == null, enabled = !saving,
                    onClick = { overrides = overrides.copy(model = null) }, label = { Text(stringResource(R.string.group_member_params_model_inherit)) }, modifier = Modifier.testTag("group_model_inherit"))
                FilterChip(selected = overrides.model != null && overrides.model?.modelId == null, enabled = !saving,
                    onClick = { overrides = overrides.copy(model = GroupModelOverride()) }, label = { Text(stringResource(R.string.group_member_params_model_global)) }, modifier = Modifier.testTag("group_model_global"))
            }
            ModelSelector(modelId = parameters.modelId, providers = lock?.filterProviders(settings.providers) ?: settings.providers, type = ModelType.CHAT,
                notice = stringResource(if (lock != null) R.string.group_member_params_model_notice_locked else R.string.group_member_params_model_notice_group),
                onSelect = { if (!saving) overrides = overrides.copy(model = GroupModelOverride(it.id)) })
            Text(
                stringResource(
                    when {
                        overrides.model == null -> R.string.group_member_params_scope_inherit
                        overrides.model?.modelId == null -> R.string.group_member_params_scope_global
                        else -> R.string.group_member_params_scope_group
                    }
                )
            )
            Text(stringResource(R.string.group_member_params_reasoning_section), style = MaterialTheme.typography.titleMedium)
            if ((assistant?.customBodies.orEmpty() + model?.customBodies.orEmpty()).reasoningOverrideKeys().isNotEmpty()) {
                Text(stringResource(R.string.group_member_params_reasoning_body_warn), color = MaterialTheme.colorScheme.tertiary)
            }
            FilterChip(selected = overrides.reasoning == null, enabled = !saving,
                onClick = { overrides = overrides.copy(reasoning = null) }, label = { Text(stringResource(R.string.group_member_params_reasoning_inherit)) }, modifier = Modifier.testTag("group_reasoning_inherit"))
            Text(
                stringResource(
                    R.string.group_member_params_reasoning_status_line,
                    stringResource(if (overrides.reasoning == null) R.string.group_member_params_reasoning_status_inherit else R.string.group_controls_scope_group_only),
                    parameters.reasoningLevel.label(),
                    if (parameters.reasoningPresetId == null) stringResource(R.string.group_member_params_preset_none)
                    else parameters.reasoningPreset?.name ?: stringResource(R.string.group_member_params_preset_deleted),
                )
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReasoningLevel.entries.filter { model?.abilities?.contains(ModelAbility.REASONING) == true || it in listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF) }.forEach { level ->
                    FilterChip(selected = overrides.reasoning?.level == level && overrides.reasoning?.presetId == null, enabled = !saving,
                        onClick = { overrides = overrides.copy(reasoning = GroupReasoningOverride(level)) }, label = { Text(level.label()) },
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
            TextButton(enabled = !saving, onClick = { overrides = GroupMemberOverrides(); failure = null }) { Text(stringResource(R.string.group_member_params_reset_all)) }
            Button(enabled = !saving && problem == null, modifier = Modifier.fillMaxWidth().testTag("group_parameters_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(overrides); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { failure = error.message ?: saveFailedMsg }
                    finally { saving = false }
                }
            }) { Text(stringResource(if (saving) R.string.group_sheet_saving else R.string.group_member_params_save_button)) }
        }
    }
}
