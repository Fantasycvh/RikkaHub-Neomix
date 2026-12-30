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

@Composable
internal fun ModelCoreSelectionSection(settings: Settings, vm: SettingVM) {
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_chat_model),
            description = stringResource(R.string.setting_model_page_chat_model_desc),
            modelId = settings.chatModelId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(chatModelId = it.id)) },
        )
        // 全局默认备用模型：助手未配置 fallback 时生效（优先级 助手 > 全局）
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_fallback_model),
            description = stringResource(R.string.setting_model_page_fallback_model_desc),
            modelId = settings.fallbackChatModelId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(fallbackChatModelId = it.id)) },
            onClear = { vm.updateSettings(settings.copy(fallbackChatModelId = null)) },
        )
        ModelSettingItem(
            title = stringResource(R.string.setting_model_page_fast_model),
            description = stringResource(R.string.setting_model_page_fast_model_desc),
            modelId = settings.fastModelId,
            providers = settings.providers,
            onSelect = { vm.updateSettings(settings.copy(fastModelId = it.id)) },
            onClear = { vm.updateSettings(settings.copy(fastModelId = null)) },
        )
}

@Composable
internal fun ModelToolAutoApprovalSection(settings: Settings, vm: SettingVM) {
        // 自动审批工具调用（上游 4da52bd79；默认关闭，附明确隐私/注入风险说明，需配快速模型且仅在 GUARDED 档生效）
        CardGroup(title = { Text(stringResource(R.string.setting_model_page_tool_auto_approval_title)) }) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_model_page_tool_auto_approval_title)) },
                supportingContent = { Text(stringResource(R.string.setting_model_page_tool_auto_approval_desc)) },
                trailingContent = {
                    Switch(
                        checked = settings.enableToolAutoApproval,
                        onCheckedChange = { enabled ->
                            vm.updateSettings(settings.copy(enableToolAutoApproval = enabled))
                        },
                    )
                },
            )
        }
}

@Composable
internal fun ModelMemorySection(settings: Settings, vm: SettingVM) {
    val navController = LocalNavController.current
        Column {
            CardGroup(title = { Text(stringResource(R.string.setting_memory_inject_budget_title)) }) {
                formItem {
                    PersistedIntSetting(
                        label = stringResource(R.string.setting_model_memory_inject_budget_label),
                        value = settings.memoryInjectBudgetTokens,
                        range = 0..262144,
                        resetKey = settings.init,
                        onCommit = { value -> vm.updateSettings { it.copy(memoryInjectBudgetTokens = value) } },
                        description = stringResource(R.string.setting_model_memory_inject_budget_desc),
                    )
                }
            }
            MemoryConsolidationBudgetSettingsCard(settings, vm)
            CardGroup(title = { Text(stringResource(R.string.setting_model_memory_extraction_title)) }) {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_model_memory_extraction_idle_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_model_memory_extraction_idle_desc)) },
                    trailingContent = {
                        Switch(settings.memoryExtraction.enabled, { enabled ->
                            vm.updateSettings { current -> current.copy(memoryExtraction = current.memoryExtraction.copy(enabled = enabled)) }
                        })
                    },
                )
                if (settings.memoryExtraction.enabled) {
                    item {
                        ModelSettingItem(
                            title = stringResource(R.string.setting_model_memory_extraction_model_title),
                            description = stringResource(R.string.setting_model_memory_extraction_model_desc),
                            modelId = settings.memoryExtraction.modelId,
                            providers = settings.providers,
                            emptyText = stringResource(R.string.setting_model_memory_extraction_model_empty),
                            onSelect = { model -> vm.updateSettings { current -> current.copy(memoryExtraction = current.memoryExtraction.copy(modelId = model.id)) } },
                            onClear = { vm.updateSettings { current -> current.copy(memoryExtraction = current.memoryExtraction.copy(modelId = null)) } },
                        )
                    }
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_model_memory_extraction_cache_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_model_memory_extraction_cache_desc)) },
                        trailingContent = {
                            Switch(settings.memoryExtraction.reusePromptCache, { enabled ->
                                vm.updateSettings { current -> current.copy(memoryExtraction = current.memoryExtraction.copy(reusePromptCache = enabled)) }
                            })
                        },
                    )
                }
            }
            ModelSettingItem(
                title = stringResource(R.string.setting_model_page_memory_consolidation_model),
                description = stringResource(R.string.setting_model_page_memory_consolidation_model_desc),
                modelId = settings.memoryConsolidationModelId,
                providers = settings.providers,
                onSelect = { vm.updateSettings(settings.copy(memoryConsolidationModelId = it.id)) },
                onClear = { vm.updateSettings(settings.copy(memoryConsolidationModelId = null)) },
                emptyText = stringResource(R.string.setting_model_page_memory_consolidation_empty),
            )
            // 整理任务的推理强度（上游 72d419171 增量移植）：仅配置了做梦模型时展示，
            // 对整理实际用上的模型生效；选「自动」= 原行为
            if (settings.memoryConsolidationModelId != null) {
                FormItem(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    label = { Text(stringResource(R.string.setting_model_page_memory_consolidation_reasoning)) },
                    description = { Text(stringResource(R.string.setting_model_page_memory_consolidation_reasoning_desc)) },
                ) {
                    ReasoningButton(
                        reasoningLevel = settings.memoryConsolidationReasoningLevel
                            ?: ReasoningLevel.AUTO,
                        onUpdateReasoningLevel = { level ->
                            vm.updateSettings(
                                settings.copy(memoryConsolidationReasoningLevel = level)
                            )
                        }
                    )
                }
            }
            // 全局整理触发（设计稿 C3.2）：原先只能从助手记忆页深处进入（5 跳），这里补一条直达入口
            // 并显式标注「全局」与当前触发方式；助手页 `AssistantMemoryPage` 的原入口保留作快捷跳转。
            CardGroup {
                item(
                    onClick = { navController.navigate(Screen.SettingMemoryTrigger) },
                    leadingContent = { AppSkinListItemIcon(HugeIcons.Clock02, null) },
                    headlineContent = { Text(stringResource(R.string.memory_trigger_page_title)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                R.string.setting_model_page_memory_trigger_desc,
                                stringResource(settings.memoryTriggerConfig.mode.titleRes()),
                            )
                        )
                    },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
            }
        }
}

@Composable
internal fun ModelTitleGenerationSection(settings: Settings, vm: SettingVM) {
        // 自动标题开关 + 标题模型：与下面「建议模型」同形（关掉时隐藏模型选择器）。
        // 开关只关**自动**：会话列表/抽屉里的「重新生成标题」不受影响（force = true）。
        Column {
            CardGroup(title = { Text(stringResource(R.string.setting_model_page_title_model)) }) {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_model_page_enable_auto_title)) },
                    supportingContent = {
                        Text(stringResource(R.string.setting_model_page_enable_auto_title_desc))
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.enableAutoTitle,
                            onCheckedChange = {
                                vm.updateSettings(settings.copy(enableAutoTitle = it))
                            },
                        )
                    },
                )
                if (settings.enableAutoTitle) {
                    item {
                        ModelSettingItem(
                            title = stringResource(R.string.setting_model_page_title_model),
                            description = stringResource(R.string.setting_model_page_title_model_desc),
                            modelId = settings.titleModelId,
                            providers = settings.providers,
                            onSelect = { vm.updateSettings(settings.copy(titleModelId = it.id)) },
                            onClear = { vm.updateSettings(settings.copy(titleModelId = null)) },
                        )
                    }
                }
            }
        }
}

/**
 * 上下文窗口全局默认：模型未内置 contextLength 且未手动指定时的兜底窗口大小。
 * 支持 "256k"/"1M" 格式；留空 = 不覆盖，走 256K 内置兜底。
 */
@Composable
internal fun ContextLengthOverrideSetting(
    settings: Settings,
    vm: SettingVM,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    highlighted: Boolean = false,
) {
    // 本地权威编辑态 + 去抖单向写出（AGENTS「TextField Host Rules」第 4 条；范本 1808d418f）。
    // 旧写法 `remember(settings.contextLengthOverride)`：每次设置回声（含本框自己的逐键提交）
    // 都把缓冲重置成「格式化后的持久值」——既改写用户原文（"256k"/"1M" 被重新格式化），
    // 也逐字符抖动（D2 最易触发）。现在输入过程中保留用户原文，只在去抖提交时解析一次；
    // 解析失败不落库、保留用户输入让他继续改，用 isError 提示。
    // resetKey = settings.init：首帧占位 Settings 加载完成后只重建一次本地态。
    val inputState = rememberPersistedTextFieldState(
        externalValue = settings.contextLengthOverride?.let(::formatContextLength) ?: "",
        resetKey = settings.init,
        onCommit = { text ->
            val trimmed = text.trim()
            if (trimmed.isEmpty()) {
                // 空串 = 不覆盖（走内置 256K 兜底）
                vm.updateSettings { it.copy(contextLengthOverride = null) }
            } else {
                // 非空且无法解析 = 输入中间态：不落库，保留用户原文让他继续改（isError 提示）
                val parsed = parseContextLengthInput(trimmed)
                if (parsed != null) {
                    vm.updateSettings { it.copy(contextLengthOverride = parsed) }
                }
            }
        },
    )
    // isError/supportingText 都从本地权威文本算：不读持久态，避免落盘回声让错误态闪烁。
    val typedText = inputState.text.toString()
    val isInvalid = typedText.isNotBlank() && parseContextLengthInput(typedText) == null
    val overrideTitle = stringResource(R.string.setting_model_page_context_length_override)
    val overrideHint = stringResource(
        if (settings.contextLengthOverride == null) R.string.setting_model_context_override_hint_default
        else R.string.setting_model_context_override_hint_overridden
    )
    CardGroup {
        // 低频项收「高级」折叠段（默认收起；CardGroup 是 Column 实现，无 Lazy IME 坑）
        advancedGroup(
            title = overrideTitle,
            hint = overrideHint,
            expanded = expanded,
            onToggle = onExpandedChange,
            highlighted = highlighted,
        ) {
            item {
                OutlinedTextField(
                    state = inputState,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.setting_model_page_context_length_override_placeholder))
                    },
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
        }
    }
}

@Composable
internal fun SuggestionModelSettingItem(
    settings: Settings,
    vm: SettingVM,
) {
    val title = stringResource(R.string.setting_model_page_suggestion_model)
    val state = rememberModelListState(
        modelId = settings.suggestionModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )

    Column {
        CardGroup(title = { Text(title) }) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_model_page_enable_suggestion)) },
                trailingContent = {
                    Switch(
                        checked = settings.enableSuggestion,
                        onCheckedChange = {
                            vm.updateSettings(settings.copy(enableSuggestion = it))
                        }
                    )
                },
            )
            if (settings.enableSuggestion) {
                item(
                    onClick = { state.open() },
                    headlineContent = { Text(title) },
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = state.currentModel?.displayName
                                    ?: stringResource(R.string.model_list_select_model),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (state.currentModel != null) {
                                IconButton(
                                    onClick = { vm.updateSettings(settings.copy(suggestionModelId = null)) },
                                    modifier = Modifier.size(20.dp),
                                ) {
                                    Icon(HugeIcons.Cancel01, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            } else {
                                Icon(
                                    HugeIcons.ArrowRight01,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    },
                )
            }
        }
        Text(
            text = stringResource(R.string.setting_model_page_suggestion_model_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }

    ModelListSheet(state = state, onSelect = { vm.updateSettings(settings.copy(suggestionModelId = it.id)) })
}

@Composable
internal fun ModelSettingItem(
    title: String,
    description: String,
    modelId: Uuid?,
    providers: List<ProviderSetting>,
    onSelect: (Model) -> Unit,
    onClear: (() -> Unit)? = null,
    /** 未选模型时的右侧文案（默认「请选择模型」；压缩项传「跟随对话模型」） */
    emptyText: String? = null,
) {
    val state = rememberModelListState(
        modelId = modelId,
        providers = providers,
        type = ModelType.CHAT,
    )

    Column {
        CardGroup(title = { Text(title) }) {
            item(
                onClick = { state.open() },
                headlineContent = { Text(title) },
                supportingContent = {
                    Text(
                        text = state.currentModel?.displayName ?: emptyText ?: stringResource(R.string.model_list_select_model),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (onClear != null && state.currentModel != null) {
                            IconButton(onClick = onClear, modifier = Modifier.size(20.dp)) {
                                Icon(HugeIcons.Cancel01, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        } else {
                            Icon(
                                HugeIcons.ArrowRight01,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }

    ModelListSheet(state = state, onSelect = onSelect)
}
