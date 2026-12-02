package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.parseContextLengthInput

/** Edits the provider page's local draft; its Save action persists the provider default. */
@Composable
internal fun ProviderContextLengthQuickConfig(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FormItem(
                label = { Text(stringResource(R.string.setting_context_quick_title)) },
                description = {
                    Text(stringResource(R.string.setting_context_quick_provider_desc))
                },
            )
            Text(
                text = when {
                    provider.contextLengthOverride != null -> stringResource(
                        R.string.setting_context_quick_provider_current_override,
                        formatContextLength(provider.contextLengthOverride),
                    )
                    else -> stringResource(R.string.setting_context_quick_provider_current_default)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            key(provider.id) {
                ContextLengthQuickConfigEditor(
                    value = provider.contextLengthOverride,
                    applyLabel = stringResource(R.string.setting_context_quick_apply_provider),
                    resetLabel = stringResource(R.string.setting_context_quick_reset_model_builtin),
                    applyOnEdit = true,
                    onApply = { tokens ->
                        onEdit(provider.copyProvider(contextLengthOverride = tokens))
                    },
                )
            }
        }
    }
}

@Composable
internal fun ModelContextLengthQuickConfigSheet(
    model: Model,
    globalDefault: Int?,
    providerDefault: Int?,
    onDismiss: () -> Unit,
    onApply: (Int?) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FormItem(
                label = { Text(stringResource(R.string.setting_context_quick_title)) },
                description = { Text(model.displayName) },
            )
            Text(
                stringResource(
                    R.string.setting_context_quick_default_window,
                    formatContextLength(model.copy(customContextLength = null).effectiveContextLength(globalDefault, providerDefault)),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            ContextLengthQuickConfigEditor(
                value = model.customContextLength,
                applyLabel = stringResource(R.string.confirm),
                resetLabel = stringResource(R.string.setting_context_quick_reset_provider_or_model),
                onApply = {
                    onApply(it)
                    onDismiss()
                },
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun ContextLengthQuickConfigEditor(
    value: Int?,
    applyLabel: String,
    resetLabel: String,
    onApply: (Int?) -> Unit,
    applyOnEdit: Boolean = false,
) {
    // The local draft owns editing; applying a value must not reformat active input.
    var contextLengthText by rememberSaveable { mutableStateOf(value?.toString() ?: "") }
    val parsed = parseContextLengthInput(contextLengthText)
    val invalid = contextLengthText.isNotBlank() && parsed == null

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(32_000, 64_000, 128_000, 256_000, 512_000, 1_000_000).forEach { tokens ->
            FilterChip(
                selected = value == tokens,
                onClick = {
                    contextLengthText = formatContextLength(tokens)
                    onApply(tokens)
                },
                label = { Text(formatContextLength(tokens)) },
            )
        }
    }
    OutlinedTextField(
        value = contextLengthText,
        onValueChange = { input ->
            contextLengthText = input
            if (applyOnEdit) {
                val tokens = parseContextLengthInput(input)
                if (input.isBlank() || tokens != null) onApply(tokens)
            }
        },
        label = { Text(stringResource(R.string.setting_provider_page_context_length)) },
        placeholder = { Text(stringResource(R.string.setting_context_quick_placeholder)) },
        supportingText = {
            Text(
                stringResource(
                    when {
                        invalid -> R.string.setting_context_quick_invalid
                        applyOnEdit -> R.string.setting_context_quick_clear_save_hint
                        else -> R.string.setting_context_quick_clear_confirm_hint
                    }
                ),
            )
        },
        isError = invalid,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!applyOnEdit) {
            TextButton(
                enabled = !invalid,
                onClick = { onApply(parsed) },
            ) {
                Text(applyLabel)
            }
        }
        TextButton(
            enabled = value != null,
            onClick = {
                contextLengthText = ""
                onApply(null)
            },
        ) {
            Text(resetLabel)
        }
    }
}
