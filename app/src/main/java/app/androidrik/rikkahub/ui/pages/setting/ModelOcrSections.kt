package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import kotlin.math.roundToInt
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.AiEditing
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Clock02
import me.rerere.hugeicons.stroke.Cancel01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.pages.setting.components.MemoryConsolidationBudgetSettingsCard
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.OcrBackend
import app.androidrik.rikkahub.data.datastore.OcrDeepSeekPurpose
import app.androidrik.rikkahub.data.datastore.DEFAULT_OCR_DEEPSEEK_BASE_URL
import app.androidrik.rikkahub.data.datastore.OCR_DEEPSEEK_MAX_PAGES_LIMIT
import app.androidrik.rikkahub.ui.components.ai.ModelListSheet
import app.androidrik.rikkahub.ui.components.ai.ReasoningButton
import app.androidrik.rikkahub.ui.components.ai.rememberModelListState
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.rememberSyncedPersistedTextFieldState
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_RETAIN_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.AUTO_COMPRESS_THRESHOLD_PERCENT_RANGE
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS_RANGE
import app.androidrik.rikkahub.data.datastore.CONTEXT_IMAGE_LIMIT_RANGE
import app.androidrik.rikkahub.data.ai.compression.clamped
import app.androidrik.rikkahub.ui.components.ai.CompressPresetManageDialog
import app.androidrik.rikkahub.ui.components.ai.CompressPresetSelector
import app.androidrik.rikkahub.ui.components.ai.builtInCompressPresetNames
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import app.androidrik.rikkahub.ui.pages.setting.search.rememberAdvancedRevealHighlight
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.utils.parseContextLengthInput
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

/**
 * OCR 后端选择（DeepSeek 适配备料 03 §2.2）。
 *
 * CardGroup 是 Column 实现（AGENTS.md TextField 宿主规范）。providerId/baseUrl/maxPages
 * 三个高级字段的**编辑器都进 ModalBottomSheet**（整个区块在页面的 Lazy item 里，内联
 * TextField 会踩「键盘收缩裁剪视口 → item 销毁重建」坑）；sheet 内用
 * `rememberPersistedTextFieldState` 本地权威 + 去抖单向写出，关闭时补写一次防丢；
 * 全部走字段级 `vm.updateSettings { }` transform，不走「读 settings.value 改整对象写回」。
 */
@Composable
internal fun OcrBackendSettingItem(
    settings: Settings,
    vm: SettingVM,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    highlighted: Boolean = false,
) {
    Column {
        val ocrTitle = stringResource(R.string.setting_model_page_ocr_backend)
        val ocrHint = when (settings.ocrBackend) {
            OcrBackend.MODEL -> stringResource(R.string.setting_model_page_ocr_backend_model)
            OcrBackend.DEEPSEEK -> stringResource(R.string.setting_model_page_ocr_backend_deepseek)
        }
        CardGroup {
            // 低频项收「高级」折叠段；收起时用 hint 显示当前后端
            advancedGroup(
                title = ocrTitle,
                hint = ocrHint,
                expanded = expanded,
                onToggle = onExpandedChange,
                highlighted = highlighted,
            ) {
                item(
                    headlineContent = {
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
                    },
                )
        }
        }
        Text(
            text = stringResource(R.string.setting_model_page_ocr_backend_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )

        if (expanded && settings.ocrBackend == OcrBackend.DEEPSEEK) {
            val selectedProvider = settings.ocrDeepSeekProviderId?.let { id ->
                settings.providers.find { it.id == id }
            }
            var showProviderPicker by remember { mutableStateOf(false) }
            var showBaseUrlEditor by remember { mutableStateOf(false) }
            var showMaxPagesEditor by remember { mutableStateOf(false) }
            CardGroup {
                item(
                    headlineContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.setting_model_page_ocr_deepseek_purpose))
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
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.setting_model_page_ocr_deepseek_purpose_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                item(
                    headlineContent = {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Text(stringResource(R.string.setting_model_page_ocr_deepseek_include_layout))
                                Text(
                                    text = stringResource(R.string.setting_model_page_ocr_deepseek_include_layout_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.ocrDeepSeekIncludeLayout,
                                onCheckedChange = { checked ->
                                    vm.updateSettings { it.copy(ocrDeepSeekIncludeLayout = checked) }
                                },
                            )
                        }
                    },
                )
                item(
                    onClick = { showProviderPicker = true },
                    headlineContent = {
                        Text(stringResource(R.string.setting_model_page_ocr_deepseek_provider))
                    },
                    supportingContent = {
                        Text(
                            text = selectedProvider?.name
                                ?: stringResource(R.string.setting_model_page_ocr_deepseek_provider_builtin),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                item(
                    onClick = { showBaseUrlEditor = true },
                    headlineContent = {
                        Text(stringResource(R.string.setting_model_page_ocr_deepseek_base_url))
                    },
                    supportingContent = {
                        Text(
                            text = settings.ocrDeepSeekBaseUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                item(
                    onClick = { showMaxPagesEditor = true },
                    headlineContent = {
                        Text(stringResource(R.string.setting_model_page_ocr_deepseek_max_pages))
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.setting_model_page_ocr_deepseek_max_pages_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = { Text("${settings.ocrDeepSeekMaxPages}") },
                )
            }
            Text(
                text = stringResource(R.string.setting_model_page_ocr_deepseek_privacy_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )

            if (showProviderPicker) {
                OcrDeepSeekProviderPickerSheet(
                    // 只有 OpenAI 型提供商有 baseUrl/apiKey 语义（DeepSeek 内置 provider 同型）
                    providers = settings.providers.filterIsInstance<ProviderSetting.OpenAI>(),
                    selectedId = settings.ocrDeepSeekProviderId,
                    onSelect = { id ->
                        vm.updateSettings { it.copy(ocrDeepSeekProviderId = id) }
                    },
                    onDismiss = { showProviderPicker = false },
                )
            }
            if (showBaseUrlEditor) {
                OcrDeepSeekTextEditSheet(
                    title = stringResource(R.string.setting_model_page_ocr_deepseek_base_url),
                    description = stringResource(R.string.setting_model_page_ocr_deepseek_base_url_desc),
                    current = settings.ocrDeepSeekBaseUrl,
                    onCommit = { text ->
                        val normalized = text.trim().ifBlank { DEFAULT_OCR_DEEPSEEK_BASE_URL }
                        vm.updateSettings { it.copy(ocrDeepSeekBaseUrl = normalized) }
                    },
                    onDismiss = { showBaseUrlEditor = false },
                )
            }
            if (showMaxPagesEditor) {
                OcrDeepSeekTextEditSheet(
                    title = stringResource(R.string.setting_model_page_ocr_deepseek_max_pages),
                    description = stringResource(R.string.setting_model_page_ocr_deepseek_max_pages_desc),
                    current = "${settings.ocrDeepSeekMaxPages}",
                    numberOnly = true,
                    onCommit = { text ->
                        text.toIntOrNull()?.let { pages ->
                            vm.updateSettings {
                                it.copy(ocrDeepSeekMaxPages = pages.coerceIn(1, OCR_DEEPSEEK_MAX_PAGES_LIMIT))
                            }
                        }
                    },
                    onDismiss = { showMaxPagesEditor = false },
                )
            }
        }
    }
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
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
