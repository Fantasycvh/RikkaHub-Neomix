package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.reasoningPresets
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.util.reasoningOverrideKeys
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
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
    var temperatureMode by rememberSaveable(memberId) { mutableStateOf(parameterMode(member.overrides.temperature, member.overrides.temperature?.value)) }
    var topPMode by rememberSaveable(memberId) { mutableStateOf(parameterMode(member.overrides.topP, member.overrides.topP?.value)) }
    var maxTokensMode by rememberSaveable(memberId) { mutableStateOf(parameterMode(member.overrides.maxTokens, member.overrides.maxTokens?.value)) }
    val temperatureText = rememberTextFieldState((member.overrides.temperature?.value ?: assistant?.temperature)?.toString().orEmpty())
    val topPText = rememberTextFieldState((member.overrides.topP?.value ?: assistant?.topP)?.toString().orEmpty())
    val maxTokensText = rememberTextFieldState((member.overrides.maxTokens?.value ?: assistant?.maxTokens)?.toString().orEmpty())
    val temperature = temperatureText.text.toString().toFloatOrNull()
    val topP = topPText.text.toString().toFloatOrNull()
    val maxTokens = maxTokensText.text.toString().toIntOrNull()
    val inputProblem = when {
        temperatureMode == GroupParameterMode.VALUE && temperature == null -> stringResource(R.string.grp_member_error_temp)
        topPMode == GroupParameterMode.VALUE && topP == null -> stringResource(R.string.grp_member_error_topp)
        maxTokensMode == GroupParameterMode.VALUE && maxTokens == null -> stringResource(R.string.grp_member_error_max)
        else -> null
    }
    val draftOverrides = overrides.copy(
        temperature = when (temperatureMode) {
            GroupParameterMode.INHERIT -> null
            GroupParameterMode.DEFAULT -> GroupFloatOverride()
            GroupParameterMode.VALUE -> GroupFloatOverride(temperature)
        },
        topP = when (topPMode) {
            GroupParameterMode.INHERIT -> null
            GroupParameterMode.DEFAULT -> GroupFloatOverride()
            GroupParameterMode.VALUE -> GroupFloatOverride(topP)
        },
        maxTokens = when (maxTokensMode) {
            GroupParameterMode.INHERIT -> null
            GroupParameterMode.DEFAULT -> GroupTokenLimitOverride()
            GroupParameterMode.VALUE -> GroupTokenLimitOverride(maxTokens)
        },
    )
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val edited = group.copy(members = group.members.map { if (it.assistantId == memberId) it.copy(overrides = draftOverrides) else it })
    val parameters = edited.captureParameters(settings, memberId)
    val model = settings.findModelById(parameters.modelId)
    val lock = conversation.groupProviderLock(settings, memberId)
    val problem = inputProblem ?: runCatching { conversation.copy(upstreamConfig = requireNotNull(conversation.upstreamConfig).copy(groupChat = edited))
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
            Text(stringResource(R.string.grp_member_params_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.grp_member_params_desc), style = MaterialTheme.typography.bodySmall)
            GroupParameterEditor(stringResource(R.string.grp_member_temp_label), "temperature", temperatureMode, { temperatureMode = it },
                temperatureText, assistant?.temperature?.toString(), saving)
            GroupParameterEditor(stringResource(R.string.grp_member_topp_label), "top_p", topPMode, { topPMode = it },
                topPText, assistant?.topP?.toString(), saving)
            GroupParameterEditor(stringResource(R.string.grp_member_max_label), "max_tokens", maxTokensMode, { maxTokensMode = it },
                maxTokensText, assistant?.maxTokens?.toString(), saving, integer = true)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(enabled = !saving, onClick = {
                overrides = GroupMemberOverrides()
                temperatureMode = GroupParameterMode.INHERIT
                topPMode = GroupParameterMode.INHERIT
                maxTokensMode = GroupParameterMode.INHERIT
                failure = null
            }) { Text(stringResource(R.string.group_member_params_reset_all)) }
            Button(enabled = !saving && problem == null, modifier = Modifier.fillMaxWidth().testTag("group_parameters_save"), onClick = {
                saving = true
                scope.launch {
                    try { onSave(draftOverrides); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { failure = error.message ?: saveFailedMsg }
                    finally { saving = false }
                }
            }) { Text(stringResource(if (saving) R.string.group_sheet_saving else R.string.group_member_params_save_button)) }
        }
    }
}

private enum class GroupParameterMode { INHERIT, DEFAULT, VALUE }

private fun parameterMode(wrapper: Any?, value: Any?): GroupParameterMode = when {
    wrapper == null -> GroupParameterMode.INHERIT
    value == null -> GroupParameterMode.DEFAULT
    else -> GroupParameterMode.VALUE
}

/** All text editors remain mounted in the sheet's scrolling Column and own their editing state. */
@Composable
private fun GroupParameterEditor(
    label: String, tag: String, mode: GroupParameterMode, onMode: (GroupParameterMode) -> Unit,
    state: TextFieldState, inherited: String?, saving: Boolean, integer: Boolean = false,
) {
    Text(label, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupParameterMode.entries.forEach { choice ->
            FilterChip(selected = mode == choice, enabled = !saving, onClick = { onMode(choice) },
                modifier = Modifier.testTag("group_${tag}_${choice.name.lowercase()}_mode"), label = { Text(when (choice) {
                    GroupParameterMode.INHERIT -> stringResource(R.string.grp_member_inherit)
                    GroupParameterMode.DEFAULT -> stringResource(R.string.grp_member_provider_default)
                    GroupParameterMode.VALUE -> stringResource(R.string.grp_member_group_value)
                }) })
        }
    }
    OutlinedTextField(state = state, enabled = !saving && mode == GroupParameterMode.VALUE,
        label = { Text(label) }, lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("group_${tag}_value"))
    Text(when (mode) {
        GroupParameterMode.INHERIT -> stringResource(
            R.string.grp_member_inherited_current,
            inherited ?: stringResource(R.string.grp_member_provider_default),
        )
        GroupParameterMode.DEFAULT -> if (integer) stringResource(R.string.grp_member_none_note) else stringResource(R.string.grp_member_not_sent)
        GroupParameterMode.VALUE -> stringResource(R.string.grp_member_scope_note)
    }, style = MaterialTheme.typography.bodySmall)
}
