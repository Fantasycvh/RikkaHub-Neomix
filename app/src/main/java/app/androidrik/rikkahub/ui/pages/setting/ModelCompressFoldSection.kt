package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_RETAIN_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_THRESHOLD_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS_RANGE
import app.androidrik.rikkahub.data.datastore.CONTEXT_IMAGE_LIMIT_RANGE
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ai.CompressPresetSelector
import app.androidrik.rikkahub.ui.components.ai.ModelListState
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.utils.parseContextLengthInput

/** SPEC IA-RoundA §2.4 折叠 5「压缩与上下文窗口细节」成员行。 */
internal fun CardGroupScope.compressContextFoldItems(
    settings: Settings,
    vm: SettingVM,
    compressModelState: ModelListState,
    onManagePresets: () -> Unit,
    onRequestPrune: () -> Unit,
    onEditPrompt: () -> Unit,
) {
    compactModelRow(
        anchorId = "model.compress_model",
        titleRes = R.string.setting_model_page_compress_model,
        state = compressModelState,
        onClear = { vm.updateSettings { current -> current.copy(compressModelId = null) } },
        emptyTextRes = R.string.setting_model_page_compress_model_follow,
    )
    promptRow(
        anchorId = "model.compress_prompt",
        titleRes = R.string.setting_prompt_row_compress,
        isDefault = settings.compressPrompt == app.androidrik.rikkahub.data.ai.prompts.DEFAULT_COMPRESS_PROMPT,
        onClick = onEditPrompt,
    )
    formItem(anchorId = "model.compress_threshold") {
        SliderSettingField(
            label = stringResource(R.string.setting_model_page_auto_compress_threshold),
            value = settings.autoCompressThresholdPercent,
            range = AUTO_COMPRESS_THRESHOLD_PERCENT_RANGE,
            resetKey = settings.init,
            onValueChange = { threshold ->
                vm.updateSettings { current -> current.copy(autoCompressThresholdPercent = threshold) }
            },
        )
    }
    formItem {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CompressPresetSelector(
                selectedRetainPercent = settings.autoCompressRetainPercent,
                selectedTargetTokens = settings.autoCompressTargetTokens,
                customPresets = settings.compressPresets,
                onApply = { retain, target ->
                    vm.updateSettings { current ->
                        current.copy(
                            autoCompressRetainPercent = retain,
                            autoCompressTargetTokens = target,
                        )
                    }
                },
                onManage = onManagePresets,
            )
            Text(
                text = stringResource(R.string.setting_model_page_auto_compress_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    formItem(anchorId = "model.auto_compress_retain") {
        NumericSettingField(
            label = stringResource(R.string.setting_model_page_auto_compress_retain),
            value = settings.autoCompressRetainPercent,
            range = AUTO_COMPRESS_RETAIN_PERCENT_RANGE,
            resetKey = settings.init,
            onValueChange = { retain ->
                vm.updateSettings { current -> current.copy(autoCompressRetainPercent = retain) }
            },
        )
    }
    formItem(anchorId = "model.auto_compress_target") {
        NumericSettingField(
            label = stringResource(R.string.setting_model_page_auto_compress_target),
            value = settings.autoCompressTargetTokens,
            range = COMPRESS_TARGET_TOKENS_RANGE,
            resetKey = settings.init,
            onValueChange = { target ->
                vm.updateSettings { current -> current.copy(autoCompressTargetTokens = target) }
            },
        )
    }
    formItem(
        anchorId = "model.context_image_limit",
        supportingContent = { Text(stringResource(R.string.setting_model_context_images_limit_desc)) },
    ) {
        NumericSettingField(
            label = stringResource(R.string.setting_model_context_images_limit_label),
            value = settings.contextImageLimit,
            range = CONTEXT_IMAGE_LIMIT_RANGE,
            resetKey = settings.init,
            onValueChange = { limit ->
                vm.updateSettings { current -> current.copy(contextImageLimit = limit) }
            },
        )
    }
    formItem(
        anchorId = "model.context_length_override",
        headlineContent = { Text(stringResource(R.string.setting_model_page_context_length_override)) },
    ) {
        val inputState = rememberPersistedTextFieldState(
            externalValue = settings.contextLengthOverride?.let(::formatContextLength) ?: "",
            resetKey = settings.init,
            onCommit = { text ->
                val trimmed = text.trim()
                if (trimmed.isEmpty()) {
                    vm.updateSettings { it.copy(contextLengthOverride = null) }
                } else {
                    val parsed = parseContextLengthInput(trimmed)
                    if (parsed != null) {
                        vm.updateSettings { it.copy(contextLengthOverride = parsed) }
                    }
                }
            },
        )
        val typedText = inputState.text.toString()
        val isInvalid = typedText.isNotBlank() && parseContextLengthInput(typedText) == null
        OutlinedTextField(
            state = inputState,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.setting_model_page_context_length_override_placeholder)) },
            isError = isInvalid,
            supportingText = {
                Text(
                    text = stringResource(R.string.setting_model_page_context_length_override_hint),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
    }
    item(
        anchorId = "model.prune_compressed_prefix",
        headlineContent = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix)) },
        supportingContent = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_desc)) },
        trailingContent = {
            Switch(
                checked = settings.pruneCompressedPrefix,
                onCheckedChange = { enabled ->
                    if (enabled) onRequestPrune() else vm.updateSettings { current -> current.copy(pruneCompressedPrefix = false) }
                },
            )
        },
    )
}
