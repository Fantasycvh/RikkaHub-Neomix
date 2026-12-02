package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilterChip
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.ReasoningPreset
import app.androidrik.rikkahub.ui.components.ai.label
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.ReasoningOverride
import app.androidrik.rikkahub.R

/**
 * 思考强度映射覆盖的编辑表单（effort 文本 + budget 数值,均可留空跟随默认）。
 * 模型级（覆盖优先）与提供商级（兜底）共用,只差标题/描述文案。
 */
@Composable
private fun LegacyReasoningOverrideFields(
    title: String,
    description: String,
    override: ReasoningOverride?,
    onUpdate: (ReasoningOverride?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                var effortText by remember { mutableStateOf(override?.effort.orEmpty()) }
                OutlinedTextField(
                    value = effortText,
                    onValueChange = { text ->
                        effortText = text
                        val effort = text.trim().ifBlank { null }
                        onUpdate(
                            if (effort == null && override?.budgetTokens == null && override?.presets.isNullOrEmpty()) null
                            else (override ?: ReasoningOverride()).copy(effort = effort)
                        )
                    },
                    label = { Text(stringResource(R.string.setting_provider_page_reasoning_override_effort)) },
                    placeholder = { Text(stringResource(R.string.setting_provider_page_reasoning_override_follow)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                var budgetText by remember { mutableStateOf(override?.budgetTokens?.toString().orEmpty()) }
                val budgetInvalid = budgetText.isNotBlank() && budgetText.trim().toIntOrNull()?.let { it < 0 } != false
                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { input ->
                        budgetText = input
                        // 清空 = 回落跟随默认；仅合法非负整数提交。0 是合法值（部分私部署用它关预算）
                        val trimmed = input.trim()
                        val budget = if (trimmed.isEmpty()) {
                            null
                        } else {
                            trimmed.toIntOrNull()?.takeIf { it >= 0 } ?: return@OutlinedTextField
                        }
                        onUpdate(
                            if (override?.effort == null && budget == null && override?.presets.isNullOrEmpty()) null
                            else (override ?: ReasoningOverride()).copy(budgetTokens = budget)
                        )
                    },
                    label = { Text(stringResource(R.string.setting_provider_page_reasoning_override_budget)) },
                    placeholder = { Text(stringResource(R.string.setting_provider_page_reasoning_override_follow)) },
                    isError = budgetInvalid,
                    supportingText = {
                        Text(
                            text = stringResource(R.string.setting_provider_page_reasoning_override_budget_hint),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}


/** Keep editable fields in a persistent scrolling sheet, even when the host uses lazy items. */
@Composable
internal fun ReasoningOverrideSettings(
    title: String,
    description: String,
    override: ReasoningOverride?,
    onUpdate: (ReasoningOverride?) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(ReasoningOverride()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = {
            draft = override ?: ReasoningOverride()
            editing = true
        }) { Text(stringResource(R.string.setting_reasoning_presets_button, override?.presets?.size ?: 0)) }
    }
    if (editing) {
        val nextPresetDefaultName = stringResource(R.string.setting_reasoning_preset_default_name, draft.presets.size + 1)
        ModalBottomSheet(onDismissRequest = { editing = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().imePadding()
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                LegacyReasoningOverrideFields(
                    title = stringResource(R.string.setting_reasoning_general_override_title),
                    description = stringResource(R.string.setting_reasoning_general_override_desc),
                    override = draft,
                    onUpdate = { draft = it ?: ReasoningOverride() },
                )
                Text(stringResource(R.string.setting_reasoning_custom_presets_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.setting_reasoning_custom_presets_desc))
                draft.presets.forEach { preset ->
                    key(preset.id) {
                        ReasoningPresetFields(
                            preset = preset,
                            onUpdate = { updated ->
                                draft = draft.copy(presets = draft.presets.map {
                                    if (it.id == updated.id) updated else it
                                })
                            },
                            onDelete = {
                                draft = draft.copy(presets = draft.presets.filterNot { it.id == preset.id })
                            },
                        )
                    }
                }
                OutlinedButton(onClick = {
                    draft = draft.copy(presets = draft.presets + ReasoningPreset(name = nextPresetDefaultName))
                }) { Text(stringResource(R.string.setting_reasoning_preset_add)) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { editing = false }) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = {
                        val saved = draft.copy(presets = draft.presets.map {
                            it.copy(name = it.name.trim(), effort = it.effort?.trim()?.ifBlank { null })
                        })
                        onUpdate(saved.takeUnless { it == ReasoningOverride() })
                        editing = false
                    }, enabled = draft.presets.all { it.name.isNotBlank() }) { Text(stringResource(R.string.common_save)) }
                }
            }
        }
    }
}

@Composable
private fun ReasoningPresetFields(
    preset: ReasoningPreset,
    onUpdate: (ReasoningPreset) -> Unit,
    onDelete: () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = preset.name,
                onValueChange = { onUpdate(preset.copy(name = it)) },
                label = { Text(stringResource(R.string.setting_reasoning_preset_name_label)) },
                isError = preset.name.isBlank(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.setting_reasoning_preset_base_level), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReasoningLevel.entries.filter { it != ReasoningLevel.OFF && it != ReasoningLevel.AUTO }.forEach { level ->
                    FilterChip(selected = preset.level == level,
                        onClick = { onUpdate(preset.copy(level = level)) },
                        label = { Text(level.label()) })
                }
            }
            OutlinedTextField(
                value = preset.effort.orEmpty(),
                onValueChange = { onUpdate(preset.copy(effort = it.takeIf { value -> value.isNotBlank() })) },
                label = { Text(stringResource(R.string.setting_reasoning_preset_effort_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            var presetBudgetText by remember(preset.id) {
                mutableStateOf(preset.budgetTokens?.toString().orEmpty())
            }
            val presetBudgetInvalid = presetBudgetText.isNotBlank() &&
                presetBudgetText.trim().toIntOrNull()?.let { it < 0 } != false
            OutlinedTextField(
                value = presetBudgetText,
                onValueChange = { input ->
                    presetBudgetText = input
                    val trimmed = input.trim()
                    if (trimmed.isEmpty()) {
                        onUpdate(preset.copy(budgetTokens = null))
                    } else {
                        trimmed.toIntOrNull()?.takeIf { it >= 0 }?.let {
                            onUpdate(preset.copy(budgetTokens = it))
                        }
                    }
                },
                label = { Text(stringResource(R.string.setting_reasoning_preset_budget_label)) },
                isError = presetBudgetInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onDelete) { Text(stringResource(R.string.setting_reasoning_preset_delete)) }
        }
    }
}
