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
 * 自动压缩：占用达到阈值时自动把早期历史摘要为检查点（design-auto-compaction Phase 2）。
 * 默认关闭——保持发送行为可预期；开启后阈值/保留比/目标 token 可调。
 */
@Composable
internal fun AutoCompressSetting(
    settings: Settings,
    vm: SettingVM,
) {
    val builtInNames = builtInCompressPresetNames()
    var showPresetManager by remember { mutableStateOf(false) }
    var showPruneConfirm by remember { mutableStateOf(false) }

    if (showPruneConfirm) {
        AlertDialog(
            onDismissRequest = { showPruneConfirm = false },
            title = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_confirm_title)) },
            text = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.updateSettings(settings.copy(pruneCompressedPrefix = true))
                        showPruneConfirm = false
                    }
                ) { Text(stringResource(R.string.common_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPruneConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showPresetManager) {
        CompressPresetManageDialog(
            customPresets = settings.compressPresets,
            builtInNames = builtInNames,
            onDismiss = { showPresetManager = false },
            onSavePreset = { index, preset ->
                val clamped = preset.clamped()
                val updated = if (index == null) {
                    settings.compressPresets + clamped
                } else {
                    settings.compressPresets.toMutableList().also { it[index] = clamped }
                }
                vm.updateSettings(settings.copy(compressPresets = updated))
            },
            onDeletePreset = { index ->
                // 删除是纯 UI 操作：真相源是数值，删档不改变当前压缩行为
                vm.updateSettings(
                    settings.copy(
                        compressPresets = settings.compressPresets.filterIndexed { i, _ -> i != index },
                    )
                )
            },
        )
    }

    CardGroup(title = { Text(stringResource(R.string.setting_model_page_auto_compress)) }) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_model_page_auto_compress_enable)) },
            supportingContent = { Text(stringResource(R.string.setting_model_page_auto_compress_enable_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.autoCompressEnabled,
                    onCheckedChange = { vm.updateSettings(settings.copy(autoCompressEnabled = it)) },
                )
            },
        )
        if (settings.autoCompressEnabled) {
            item {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 触发阈值：**只属自动压缩**（手动由用户自己判断何时压，无此参数）。
                    // 滑杆拖拽即时预览、松手落库；数值框可填任意值，提交时按范围钳制。
                    SliderSettingField(
                        label = stringResource(R.string.setting_model_page_auto_compress_threshold),
                        value = settings.autoCompressThresholdPercent,
                        range = AUTO_COMPRESS_THRESHOLD_PERCENT_RANGE,
                        resetKey = settings.init,
                        onValueChange = { threshold ->
                            vm.updateSettings { current -> current.copy(autoCompressThresholdPercent = threshold) }
                        },
                    )

                    // 保留比例 + 摘要目标：由「压缩配置档」一键填入，也可自填（= 自定义）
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
                        onManage = { showPresetManager = true },
                    )

                    NumericSettingField(
                        label = stringResource(R.string.setting_model_page_auto_compress_retain),
                        value = settings.autoCompressRetainPercent,
                        range = AUTO_COMPRESS_RETAIN_PERCENT_RANGE,
                        resetKey = settings.init,
                        onValueChange = { retain ->
                            vm.updateSettings { current -> current.copy(autoCompressRetainPercent = retain) }
                        },
                    )
                    NumericSettingField(
                        label = stringResource(R.string.setting_model_page_auto_compress_target),
                        value = settings.autoCompressTargetTokens,
                        range = COMPRESS_TARGET_TOKENS_RANGE,
                        resetKey = settings.init,
                        onValueChange = { target ->
                            vm.updateSettings { current -> current.copy(autoCompressTargetTokens = target) }
                        },
                    )

                    Text(
                        text = stringResource(R.string.setting_model_page_auto_compress_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // 与自动压缩开关独立：手动压缩同样生效；开启需二次确认（不可回溯）。
        item(
            headlineContent = {
                Text(stringResource(R.string.setting_model_page_prune_compressed_prefix))
            },
            supportingContent = {
                Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_desc))
            },
            trailingContent = {
                Switch(
                    checked = settings.pruneCompressedPrefix,
                    onCheckedChange = { enabled ->
                        if (enabled) showPruneConfirm = true
                        else vm.updateSettings(settings.copy(pruneCompressedPrefix = false))
                    },
                )
            },
        )
    }
}

/**
 * 数值设置项：文本输入 + 提交时按 [range] 钳制落库。
 *
 * 为什么用文本而非 slider/分段：用户要能填**任意**值（设计稿 §五），但越界值必须钳制——
 * 阈值/保留比例的合法范围是压缩正确性的一部分（如保留比例过低保不住近期细节）。
 * 输入过程中允许中间态（如空串、超范围）不落库，只在解析成功且非空时提交。
 */
@Composable
internal fun NumericSettingField(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    resetKey: Any? = Unit,
) {
    val inputState = rememberSyncedPersistedTextFieldState(
        externalValue = value,
        format = { it.toString() },
        parse = { raw -> raw.trim().toIntOrNull()?.takeIf { it in range } },
        onCommit = onValueChange,
        resetKey = resetKey,
    )
    val typedText = inputState.text.toString()
    val parsed = typedText.trim().toIntOrNull()
    val isOutOfRange = typedText.isNotBlank() && (parsed == null || parsed !in range)

    OutlinedTextField(
        state = inputState,
        label = { Text(label) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = isOutOfRange,
        supportingText = {
            Text(stringResource(R.string.compress_preset_range_hint, range.first, range.last))
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 数值设置项（滑杆 + 可填写）：滑杆拖拽即时预览、松手落库；文本框走本地权威 `TextFieldState`
 * 去抖提交并忽略自身写回回声，仅外部滑杆/预设变更时回填。
 */
@Composable
internal fun SliderSettingField(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    resetKey: Any? = Unit,
) {
    var dragValue by remember(value) { mutableStateOf<Int?>(null) }
    val inputState = rememberSyncedPersistedTextFieldState(
        externalValue = value,
        format = { it.toString() },
        parse = { raw -> raw.trim().toIntOrNull()?.takeIf { it in range } },
        onCommit = onValueChange,
        resetKey = resetKey,
    )
    val typedText = inputState.text.toString()
    val parsed = typedText.trim().toIntOrNull()
    val isOutOfRange = typedText.isNotBlank() && (parsed == null || parsed !in range)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${dragValue ?: value}%",
                style = MaterialTheme.typography.labelLarge,
                color = if (dragValue != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Slider(
            value = (dragValue ?: value).toFloat(),
            onValueChange = { dragValue = it.roundToInt().coerceIn(range.first, range.last) },
            onValueChangeFinished = {
                dragValue?.let(onValueChange)
                dragValue = null
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = inputState,
            isError = isOutOfRange,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            suffix = { Text("%") },
            supportingText = {
                Text(stringResource(R.string.compress_preset_range_hint, range.first, range.last))
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 模型卡片大小（design-model-card-scale.md）：四处模型/提供商卡片独立连续缩放，
 * 存储为 Float 比例（默认 81%），滑块用整数百分比换算（75%–150%）；拖动即时预览、松手落库。
 */
private val MODEL_CARD_SCALE_PERCENT_RANGE = 75..150

@Composable
internal fun ModelCardScaleSetting(
    settings: Settings,
    vm: SettingVM,
) {
    CardGroup(title = { Text(stringResource(R.string.setting_model_card_scale_title)) }) {
        item {
            Column(
                modifier = Modifier.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SliderSettingField(
                    label = stringResource(R.string.setting_model_card_scale_picker),
                    value = (settings.displaySetting.modelPickerCardScale * 100).roundToInt(),
                    range = MODEL_CARD_SCALE_PERCENT_RANGE,
                    resetKey = settings.init,
                    onValueChange = { pct ->
                        vm.updateSettings { current ->
                            current.copy(
                                displaySetting = current.displaySetting.copy(
                                    modelPickerCardScale = pct / 100f
                                )
                            )
                        }
                    },
                )
                SliderSettingField(
                    label = stringResource(R.string.setting_model_card_scale_manage),
                    value = (settings.displaySetting.modelManageCardScale * 100).roundToInt(),
                    range = MODEL_CARD_SCALE_PERCENT_RANGE,
                    resetKey = settings.init,
                    onValueChange = { pct ->
                        vm.updateSettings { current ->
                            current.copy(
                                displaySetting = current.displaySetting.copy(
                                    modelManageCardScale = pct / 100f
                                )
                            )
                        }
                    },
                )
                SliderSettingField(
                    label = stringResource(R.string.setting_model_card_scale_add),
                    value = (settings.displaySetting.modelAddCardScale * 100).roundToInt(),
                    range = MODEL_CARD_SCALE_PERCENT_RANGE,
                    resetKey = settings.init,
                    onValueChange = { pct ->
                        vm.updateSettings { current ->
                            current.copy(
                                displaySetting = current.displaySetting.copy(
                                    modelAddCardScale = pct / 100f
                                )
                            )
                        }
                    },
                )
                SliderSettingField(
                    label = stringResource(R.string.setting_model_card_scale_provider),
                    value = (settings.displaySetting.providerCardScale * 100).roundToInt(),
                    range = MODEL_CARD_SCALE_PERCENT_RANGE,
                    resetKey = settings.init,
                    onValueChange = { pct ->
                        vm.updateSettings { current ->
                            current.copy(
                                displaySetting = current.displaySetting.copy(
                                    providerCardScale = pct / 100f
                                )
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun ContextImageLimitSetting(
    settings: Settings,
    vm: SettingVM,
) {
    CardGroup(title = { Text(stringResource(R.string.setting_model_context_images_title)) }) {
        item {
            Column(
                modifier = Modifier.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                Text(
                    text = stringResource(R.string.setting_model_context_images_limit_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
