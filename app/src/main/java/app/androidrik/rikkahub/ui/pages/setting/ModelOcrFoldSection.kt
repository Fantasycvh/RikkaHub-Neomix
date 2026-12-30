package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.OcrBackend
import app.androidrik.rikkahub.data.datastore.OcrDeepSeekPurpose
import app.androidrik.rikkahub.ui.components.ai.ModelListState
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import kotlin.uuid.Uuid

/** SPEC IA-RoundA §2.4 折叠 4「OCR 识别」成员行（原生行承载，避免嵌套 advancedGroup）。 */
internal fun CardGroupScope.ocrFoldItems(
    settings: Settings,
    vm: SettingVM,
    ocrModelState: ModelListState,
    onShowProviderPicker: () -> Unit,
    onShowBaseUrlEditor: () -> Unit,
    onShowMaxPagesEditor: () -> Unit,
    onEditPrompt: () -> Unit,
) {
    compactModelRow("model.ocr_model", R.string.setting_model_page_ocr_model, ocrModelState)
    formItem(
        anchorId = "model.ocr.backend",
        headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_backend)) },
        supportingContent = { Text(stringResource(R.string.setting_model_page_ocr_backend_desc)) },
    ) {
        SegmentedPill(
            options = listOf(OcrBackend.MODEL, OcrBackend.DEEPSEEK),
            selectedOption = settings.ocrBackend,
            onOptionSelected = { backend ->
                vm.updateSettings { it.copy(ocrBackend = backend) }
            },
            optionToString = { backend ->
                when (backend) {
                    OcrBackend.MODEL -> stringResource(R.string.setting_model_page_ocr_backend_model)
                    OcrBackend.DEEPSEEK -> stringResource(R.string.setting_model_page_ocr_backend_deepseek)
                }
            },
        )
    }
    if (settings.ocrBackend == OcrBackend.DEEPSEEK) {
        val selectedProvider = settings.ocrDeepSeekProviderId?.let { id ->
            settings.providers.find { it.id == id }
        }
        formItem(
            anchorId = "model.ocr.deepseek_purpose",
            headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_purpose)) },
            supportingContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_purpose_desc)) },
        ) {
            SegmentedPill(
                options = listOf(OcrDeepSeekPurpose.TEXT, OcrDeepSeekPurpose.RICH_LAYOUT),
                selectedOption = settings.ocrDeepSeekPurpose,
                onOptionSelected = { purpose ->
                    vm.updateSettings { it.copy(ocrDeepSeekPurpose = purpose) }
                },
                optionToString = { purpose ->
                    when (purpose) {
                        OcrDeepSeekPurpose.TEXT -> stringResource(R.string.setting_model_page_ocr_deepseek_purpose_text)
                        OcrDeepSeekPurpose.RICH_LAYOUT -> stringResource(R.string.setting_model_page_ocr_deepseek_purpose_rich)
                    }
                },
            )
        }
        item(
            anchorId = "model.ocr.deepseek_include_layout",
            headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_include_layout)) },
            supportingContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_include_layout_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.ocrDeepSeekIncludeLayout,
                    onCheckedChange = { checked ->
                        vm.updateSettings { it.copy(ocrDeepSeekIncludeLayout = checked) }
                    },
                )
            },
        )
        item(
            anchorId = "model.ocr.deepseek_provider",
            onClick = onShowProviderPicker,
            headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_provider)) },
            supportingContent = {
                Text(text = selectedProvider?.name ?: stringResource(R.string.setting_model_page_ocr_deepseek_provider_builtin))
            },
        )
        item(
            anchorId = "model.ocr.deepseek_base_url",
            onClick = onShowBaseUrlEditor,
            headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_base_url)) },
            supportingContent = { Text(settings.ocrDeepSeekBaseUrl, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        item(
            anchorId = "model.ocr.deepseek_max_pages",
            onClick = onShowMaxPagesEditor,
            headlineContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_max_pages)) },
            supportingContent = { Text(stringResource(R.string.setting_model_page_ocr_deepseek_max_pages_desc)) },
            trailingContent = { Text("${settings.ocrDeepSeekMaxPages}") },
        )
        item(
            headlineContent = {
                Text(
                    text = stringResource(R.string.setting_model_page_ocr_deepseek_privacy_notice),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
    }
    promptRow(
        anchorId = "model.ocr_prompt",
        titleRes = R.string.setting_prompt_row_ocr,
        isDefault = settings.ocrPrompt == app.androidrik.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT,
        onClick = onEditPrompt,
    )
}

@Composable
internal fun OcrDeepSeekProviderPickerSheet(
    providers: List<ProviderSetting.OpenAI>,
    selectedId: Uuid?,
    onSelect: (Uuid?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_model_page_ocr_deepseek_provider),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Text(
                text = stringResource(R.string.setting_model_page_ocr_deepseek_provider_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onSelect(null)
                        onDismiss()
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selectedId == null, onClick = null)
                Text(
                    text = stringResource(R.string.setting_model_page_ocr_deepseek_provider_builtin),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            providers.forEach { provider ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelect(provider.id)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedId == provider.id, onClick = null)
                    Column(modifier = Modifier.padding(start = 8.dp)) {
                        Text(text = provider.name.ifBlank { provider.id.toString() })
                        Text(
                            text = provider.baseUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun OcrDeepSeekTextEditSheet(
    title: String,
    description: String,
    current: String,
    onCommit: (String) -> Unit,
    onDismiss: () -> Unit,
    numberOnly: Boolean = false,
) {
    val state = rememberPersistedTextFieldState(
        externalValue = current,
        onCommit = onCommit,
    )
    ModalBottomSheet(
        onDismissRequest = {
            onCommit(state.text.toString())
            onDismiss()
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            OutlinedTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numberOnly) KeyboardType.Number else KeyboardType.Uri,
                ),
            )
        }
    }
}
