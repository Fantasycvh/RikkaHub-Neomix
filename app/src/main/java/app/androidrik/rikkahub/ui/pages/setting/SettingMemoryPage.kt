package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.MEMORY_CONSOLIDATION_SYSTEM_PROMPT
import app.androidrik.rikkahub.data.ai.MemoryConsolidationBudget
import app.androidrik.rikkahub.data.ai.MemoryTriggerMode
import app.androidrik.rikkahub.ui.components.ai.ReasoningButton
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.components.TaskPromptEditorSheet
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import org.koin.androidx.compose.koinViewModel

/**
 * SPEC IA-RoundA §2.5：「记忆与整理」页（唯一新增全局路由 `Screen.SettingMemory`）。
 * 收纳全局记忆注入预算、整理预算、对话后记忆归纳、做梦模型与推理强度、整理提示词与整理触发方式，
 * 并提供共享记忆库带摘要入口；字段写回通道与回调原封不动（沿用原 `vm.updateSettings`）。
 */
@Composable
fun SettingMemoryPage(
    vm: SettingVM = koinViewModel(),
    initialFoldId: String? = null,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    var activeFold by rememberSaveable { mutableStateOf(initialFoldId) }
    var showDreamPromptEditor by rememberSaveable { mutableStateOf(false) }

    val defaultChip = stringResource(R.string.setting_prompt_chip_default)
    val modifiedChip = stringResource(R.string.setting_prompt_chip_modified)
    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)
    val promptTitle = stringResource(R.string.setting_model_page_prompt_memory_consolidation)
    val promptDesc = stringResource(R.string.setting_model_page_prompt_memory_consolidation_desc)
    val isPromptDefault = settings.memoryConsolidationPrompt == MEMORY_CONSOLIDATION_SYSTEM_PROMPT

    val handle = rememberSettingRevealHost(
        spec = settingMemoryPageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = settingMemoryPageSpec.pageTopAnchorId,
    )

    fun updateConsolidationBudget(transform: (MemoryConsolidationBudget) -> MemoryConsolidationBudget) {
        vm.updateSettings { current -> current.copy(memoryConsolidationBudget = transform(current.memoryConsolidationBudget)) }
    }

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_memory_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        CompositionLocalProvider(
            LocalSettingAnchorRegistry provides handle.registry,
            LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding + appSkinPagePadding(extraHorizontal = 8.dp)),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                CardGroup(
                    modifier = Modifier.settingAnchor("SettingMemory.top"),
                    title = { Text(stringResource(R.string.setting_memory_inject_budget_title)) },
                ) {
                    formItem(anchorId = "memory.inject_budget") {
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

                CardGroup(title = { Text(stringResource(R.string.setting_model_memory_extraction_title)) }) {
                    item(
                        anchorId = "memory.extraction_enabled",
                        headlineContent = { Text(stringResource(R.string.setting_model_memory_extraction_idle_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_model_memory_extraction_idle_desc)) },
                        trailingContent = {
                            Switch(
                                settings.memoryExtraction.enabled,
                                { enabled ->
                                    vm.updateSettings { current ->
                                        current.copy(memoryExtraction = current.memoryExtraction.copy(enabled = enabled))
                                    }
                                },
                            )
                        },
                    )
                }

                ModelSettingItem(
                    modifier = Modifier.settingAnchor("memory.consolidation_model"),
                    title = stringResource(R.string.setting_model_page_memory_consolidation_model),
                    description = stringResource(R.string.setting_model_page_memory_consolidation_model_desc),
                    modelId = settings.memoryConsolidationModelId,
                    providers = settings.providers,
                    onSelect = { vm.updateSettings { current -> current.copy(memoryConsolidationModelId = it.id) } },
                    onClear = { vm.updateSettings { current -> current.copy(memoryConsolidationModelId = null) } },
                    emptyText = stringResource(R.string.setting_model_page_memory_consolidation_empty),
                )
                if (settings.memoryConsolidationModelId != null) {
                    FormItem(
                        modifier = Modifier
                            .settingAnchor("memory.consolidation_reasoning")
                            .padding(horizontal = 8.dp),
                        label = { Text(stringResource(R.string.setting_model_page_memory_consolidation_reasoning)) },
                        description = { Text(stringResource(R.string.setting_model_page_memory_consolidation_reasoning_desc)) },
                    ) {
                        ReasoningButton(
                            reasoningLevel = settings.memoryConsolidationReasoningLevel ?: ReasoningLevel.AUTO,
                            onUpdateReasoningLevel = { level ->
                                vm.updateSettings { current -> current.copy(memoryConsolidationReasoningLevel = level) }
                            },
                        )
                    }
                }

                val extractionFoldTitle = stringResource(R.string.setting_model_memory_extraction_title)
                val extractionFoldHint = buildFoldHint(listOf(if (settings.memoryExtraction.enabled) enabledChip else disabledChip))
                val budgetFoldTitle = stringResource(R.string.setting_memory_consolidation_budget_title)
                val budgetFoldHint = buildFoldHint(
                    listOf(
                        settings.memoryConsolidationBudget.autoMaxSteps.toString() + "/" + settings.memoryConsolidationBudget.manualMaxSteps.toString(),
                        settings.memoryConsolidationBudget.transcriptTokens.toString(),
                    ),
                )
                val triggerFoldTitle = stringResource(R.string.memory_trigger_page_title)
                val triggerFoldHint = buildFoldHint(listOf(stringResource(settings.memoryTriggerConfig.mode.titleRes())))

                CardGroup {
                    settingAdvancedGroup(
                        title = extractionFoldTitle,
                        hint = extractionFoldHint,
                        foldId = "memory.extraction_details",
                        expanded = activeFold == "memory.extraction_details",
                        onToggle = { open -> activeFold = if (open) "memory.extraction_details" else null },
                        highlighted = handle.highlightedAnchor.value == "memory.extraction_details",
                    ) {
                        if (settings.memoryExtraction.enabled) {
                            formItem(anchorId = "memory.extraction_model") {
                                ModelSettingItem(
                                    title = stringResource(R.string.setting_model_memory_extraction_model_title),
                                    description = stringResource(R.string.setting_model_memory_extraction_model_desc),
                                    modelId = settings.memoryExtraction.modelId,
                                    providers = settings.providers,
                                    emptyText = stringResource(R.string.setting_model_memory_extraction_model_empty),
                                    onSelect = { model ->
                                        vm.updateSettings { current ->
                                            current.copy(memoryExtraction = current.memoryExtraction.copy(modelId = model.id))
                                        }
                                    },
                                    onClear = {
                                        vm.updateSettings { current ->
                                            current.copy(memoryExtraction = current.memoryExtraction.copy(modelId = null))
                                        }
                                    },
                                )
                            }
                            item(
                                anchorId = "memory.extraction_reuse_cache",
                                headlineContent = { Text(stringResource(R.string.setting_model_memory_extraction_cache_title)) },
                                supportingContent = { Text(stringResource(R.string.setting_model_memory_extraction_cache_desc)) },
                                trailingContent = {
                                    Switch(
                                        checked = settings.memoryExtraction.reusePromptCache,
                                        onCheckedChange = { enabled ->
                                            vm.updateSettings { current ->
                                                current.copy(memoryExtraction = current.memoryExtraction.copy(reusePromptCache = enabled))
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }

                    settingAdvancedGroup(
                        title = promptTitle,
                        hint = if (isPromptDefault) defaultChip else modifiedChip,
                        foldId = "memory.dream_prompt",
                        expanded = activeFold == "memory.dream_prompt",
                        onToggle = { open -> activeFold = if (open) "memory.dream_prompt" else null },
                        highlighted = handle.highlightedAnchor.value == "memory.dream_prompt",
                    ) {
                        item(
                            onClick = { showDreamPromptEditor = true },
                            anchorId = "memory.consolidation_prompt",
                            headlineContent = { Text(promptTitle) },
                            supportingContent = { Text(stringResource(R.string.setting_model_page_prompt)) },
                            trailingContent = { Text(if (isPromptDefault) defaultChip else modifiedChip, style = MaterialTheme.typography.labelMedium) },
                        )
                    }

                    settingAdvancedGroup(
                        title = budgetFoldTitle,
                        hint = budgetFoldHint,
                        foldId = "memory.consolidation_budget",
                        expanded = activeFold == "memory.consolidation_budget",
                        onToggle = { open -> activeFold = if (open) "memory.consolidation_budget" else null },
                        highlighted = handle.highlightedAnchor.value == "memory.consolidation_budget",
                    ) {
                        val budget = settings.memoryConsolidationBudget
                        val resetKey = settings.init
                        formItem(anchorId = "memory.budget_auto_max_steps") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_auto_max_steps), budget.autoMaxSteps, 1..128, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(autoMaxSteps = v) } })
                        }
                        formItem(anchorId = "memory.budget_manual_max_steps") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_max_steps), budget.manualMaxSteps, 1..256, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(manualMaxSteps = v) } })
                        }
                        formItem(anchorId = "memory.budget_transcript_tokens") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_transcript_tokens), budget.transcriptTokens, 512..128000, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(transcriptTokens = v) } })
                        }
                        formItem(anchorId = "memory.budget_library_tokens") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_library_tokens), budget.libraryTokens, 512..128000, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(libraryTokens = v) } })
                        }
                        formItem(anchorId = "memory.budget_manual_input_percent") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_input_percent), budget.manualInputPercent, 10..90, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(manualInputPercent = v) } })
                        }
                        formItem(anchorId = "memory.budget_manual_max_window") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_max_window), budget.manualMaxWindowTokens, 4000..2000000, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(manualMaxWindowTokens = v) } }, description = stringResource(R.string.setting_memory_budget_manual_max_window_desc))
                        }
                        formItem(anchorId = "memory.budget_auto_min_interval") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_auto_min_interval), budget.autoMinIntervalHours, 0..168, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(autoMinIntervalHours = v) } }, description = stringResource(R.string.setting_memory_budget_auto_min_interval_desc))
                        }
                        formItem(anchorId = "memory.budget_file_page_size") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_file_page_size), budget.filePageSize, 1..100, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(filePageSize = v) } })
                        }
                        formItem(anchorId = "memory.budget_file_max_proposals") {
                            PersistedIntSetting(stringResource(R.string.setting_memory_budget_file_max_proposals), budget.fileMaxProposals, 1..100, resetKey, onCommit = { v -> updateConsolidationBudget { b -> b.copy(fileMaxProposals = v) } })
                        }
                    }

                    settingAdvancedGroup(
                        title = triggerFoldTitle,
                        hint = triggerFoldHint,
                        foldId = "memory.trigger",
                        expanded = activeFold == "memory.trigger",
                        onToggle = { open -> activeFold = if (open) "memory.trigger" else null },
                        highlighted = handle.highlightedAnchor.value == "memory.trigger",
                    ) {
                        formItem {
                            MemoryTriggerSettingsSection()
                        }
                    }
                }

                CardGroup {
                    item(anchorId = "memory.shared_library_row", 
                        onClick = { navController.navigate(Screen.SharedMemories()) },
                        headlineContent = { Text(stringResource(R.string.shared_memory_title)) },
                        trailingContent = {
                            Icon(
                                imageVector = HugeIcons.ArrowRight01,
                                contentDescription = null,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        },
                    )
                }
            }
        }
    }

    if (showDreamPromptEditor) {
        TaskPromptEditorSheet(
            title = promptTitle,
            promptDescription = promptDesc,
            promptValue = settings.memoryConsolidationPrompt,
            defaultPrompt = MEMORY_CONSOLIDATION_SYSTEM_PROMPT,
            onPromptChange = { text -> vm.updateSettings { s -> s.copy(memoryConsolidationPrompt = text) } },
            onResetPrompt = { vm.updateSettings { s -> s.copy(memoryConsolidationPrompt = MEMORY_CONSOLIDATION_SYSTEM_PROMPT) } },
            onDismiss = { showDreamPromptEditor = false },
        )
    }
}

/** SPEC IA-RoundA §6.4：本页 PageSpec 与 Composable 同文件放置，锚点/折叠/归属由测试对照台账校验。 */
val settingMemoryPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingMemory,
        pageTitleRes = R.string.setting_memory_page_title,
        folds = setOf("memory.extraction_details", "memory.dream_prompt", "memory.consolidation_budget", "memory.trigger"),
        pageTopAnchorId = "SettingMemory.top",
        anchorIds = setOf("SettingMemory.top", "memory.inject_budget", "memory.extraction_enabled", "memory.consolidation_model", "memory.consolidation_reasoning", "memory.budget_auto_max_steps", "memory.budget_manual_max_steps", "memory.budget_transcript_tokens", "memory.budget_library_tokens", "memory.budget_manual_input_percent", "memory.budget_manual_max_window", "memory.budget_auto_min_interval", "memory.budget_file_page_size", "memory.budget_file_max_proposals", "memory.extraction_model", "memory.extraction_reuse_cache", "memory.consolidation_prompt", "memory.trigger_mode", "memory.trigger_idle_delay", "memory.trigger_every_n_turns", "memory.trigger_turn", "memory.trigger_schedule", "memory.trigger_cron", "memory.trigger_scope_assistants", "memory.shared_library_row"),
        items = listOf(
            SettingItemSpec(
                            id = "memory.consolidation_budget.section",
                            title = R.string.setting_memory_consolidation_budget_title,
                            target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_auto_max_steps", fallbackAnchorId = "SettingMemory.top"),
                            keywords = SettingSearchKeywordData.KW_MEMORY_CONSOLIDATION_BUDGET_SECTION,
                        ),
            SettingItemSpec(
                        id = "memory.inject_budget",
                        title = R.string.setting_memory_inject_budget_title,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = null, anchorId = "memory.inject_budget", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryInjectBudgetTokens"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_INJECT_BUDGET,
                        ownershipKey = "memory.inject_budget",
                    ),
            SettingItemSpec(
                        id = "memory.extraction_enabled",
                        title = R.string.setting_model_memory_extraction_idle_title,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = null, anchorId = "memory.extraction_enabled", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryExtraction.enabled"),
                        keywords = emptyList(),
                        ownershipKey = "memory.extraction_enabled",
                    ),
            SettingItemSpec(
                        id = "memory.budget_auto_max_steps",
                        title = R.string.setting_memory_budget_auto_max_steps,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_auto_max_steps", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.autoMaxSteps"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_AUTO_MAX_STEPS,
                        ownershipKey = "memory.budget_auto_max_steps",
                    ),
            SettingItemSpec(
                        id = "memory.budget_manual_max_steps",
                        title = R.string.setting_memory_budget_manual_max_steps,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_manual_max_steps", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.manualMaxSteps"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_MANUAL_MAX_STEPS,
                        ownershipKey = "memory.budget_manual_max_steps",
                    ),
            SettingItemSpec(
                        id = "memory.budget_transcript_tokens",
                        title = R.string.setting_memory_budget_transcript_tokens,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_transcript_tokens", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.transcriptTokens"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_TRANSCRIPT_TOKENS,
                        ownershipKey = "memory.budget_transcript_tokens",
                    ),
            SettingItemSpec(
                        id = "memory.budget_library_tokens",
                        title = R.string.setting_memory_budget_library_tokens,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_library_tokens", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.libraryTokens"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_LIBRARY_TOKENS,
                        ownershipKey = "memory.budget_library_tokens",
                    ),
            SettingItemSpec(
                        id = "memory.budget_manual_input_percent",
                        title = R.string.setting_memory_budget_manual_input_percent,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_manual_input_percent", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.manualInputPercent"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_MANUAL_INPUT_PERCENT,
                        ownershipKey = "memory.budget_manual_input_percent",
                    ),
            SettingItemSpec(
                        id = "memory.budget_manual_max_window",
                        title = R.string.setting_memory_budget_manual_max_window,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_manual_max_window", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.manualMaxWindowTokens"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_MANUAL_MAX_WINDOW,
                        ownershipKey = "memory.budget_manual_max_window",
                    ),
            SettingItemSpec(
                        id = "memory.budget_auto_min_interval",
                        title = R.string.setting_memory_budget_auto_min_interval,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_auto_min_interval", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.autoMinIntervalHours"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_AUTO_MIN_INTERVAL,
                        ownershipKey = "memory.budget_auto_min_interval",
                    ),
            SettingItemSpec(
                        id = "memory.budget_file_page_size",
                        title = R.string.setting_memory_budget_file_page_size,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_file_page_size", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.filePageSize"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_FILE_PAGE_SIZE,
                        ownershipKey = "memory.budget_file_page_size",
                    ),
            SettingItemSpec(
                        id = "memory.budget_file_max_proposals",
                        title = R.string.setting_memory_budget_file_max_proposals,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.consolidation_budget", anchorId = "memory.budget_file_max_proposals", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationBudget.fileMaxProposals"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_BUDGET_FILE_MAX_PROPOSALS,
                        ownershipKey = "memory.budget_file_max_proposals",
                    ),
            SettingItemSpec(
                        id = "memory.extraction_model",
                        title = R.string.setting_model_memory_extraction_model_title,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.extraction_details", anchorId = "memory.extraction_model", fallbackAnchorId = "memory.extraction_enabled"),
                        backingFields = setOf("Settings.memoryExtraction.modelId"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryExtraction.enabled },
                        parentSwitchTitle = R.string.setting_model_memory_extraction_idle_title,
                        ownershipKey = "memory.extraction_model",
                    ),
            SettingItemSpec(
                        id = "memory.extraction_reuse_cache",
                        title = R.string.setting_model_memory_extraction_cache_title,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.extraction_details", anchorId = "memory.extraction_reuse_cache", fallbackAnchorId = "memory.extraction_enabled"),
                        backingFields = setOf("Settings.memoryExtraction.reusePromptCache"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryExtraction.enabled },
                        parentSwitchTitle = R.string.setting_model_memory_extraction_idle_title,
                        ownershipKey = "memory.extraction_reuse_cache",
                    ),
            SettingItemSpec(
                        id = "memory.consolidation_model",
                        title = R.string.setting_model_page_memory_consolidation_model,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = null, anchorId = "memory.consolidation_model", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationModelId"),
                        keywords = emptyList(),
                        ownershipKey = "memory.consolidation_model",
                    ),
            SettingItemSpec(
                        id = "memory.consolidation_reasoning",
                        title = R.string.setting_model_page_memory_consolidation_reasoning,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = null, anchorId = "memory.consolidation_reasoning", fallbackAnchorId = "memory.consolidation_model"),
                        visibleWhen = { it.memoryConsolidationModelId != null },
                        parentSwitchTitle = R.string.setting_model_page_memory_consolidation_model,
                        backingFields = setOf("Settings.memoryConsolidationReasoningLevel"),
                        keywords = emptyList(),
                        ownershipKey = "memory.consolidation_reasoning",
                    ),
            SettingItemSpec(
                        id = "memory.consolidation_prompt",
                        title = R.string.setting_model_page_prompt_memory_consolidation,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.dream_prompt", anchorId = "memory.consolidation_prompt", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryConsolidationPrompt"),
                        keywords = emptyList(),
                        ownershipKey = "memory.consolidation_prompt",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_mode",
                        title = R.string.memory_trigger_page_title,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_mode", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.mode"),
                        keywords = SettingSearchKeywordData.KW_MEMORY_TRIGGER_MODE,
                        ownershipKey = "memory.trigger_mode",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_idle_delay",
                        title = R.string.memory_trigger_param_idle_delay,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_idle_delay", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.idleDelayMinutes"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryTriggerConfig.mode == MemoryTriggerMode.IDLE },
                        ownershipKey = "memory.trigger_idle_delay",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_every_n_turns",
                        title = R.string.memory_trigger_param_every_n,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_every_n_turns", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.everyNTurns"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryTriggerConfig.mode == MemoryTriggerMode.IDLE || it.memoryTriggerConfig.mode == MemoryTriggerMode.EVERY_N_TURNS },
                        ownershipKey = "memory.trigger_every_n_turns",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_turn",
                        title = R.string.memory_trigger_param_turn_n,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_turn", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.triggerTurn"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryTriggerConfig.mode == MemoryTriggerMode.TURN_N },
                        ownershipKey = "memory.trigger_turn",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_schedule",
                        title = R.string.memory_trigger_param_time,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_schedule", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.schedule"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryTriggerConfig.mode in setOf(MemoryTriggerMode.ONCE, MemoryTriggerMode.INTERVAL, MemoryTriggerMode.DAILY, MemoryTriggerMode.WEEKLY) },
                        ownershipKey = "memory.trigger_schedule",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_cron",
                        title = R.string.memory_trigger_param_cron,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_cron", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.cronExpression"),
                        keywords = emptyList(),
                        visibleWhen = { it.memoryTriggerConfig.mode == MemoryTriggerMode.CRON },
                        ownershipKey = "memory.trigger_cron",
                    ),
            SettingItemSpec(
                        id = "memory.trigger_scope_assistants",
                        title = R.string.memory_trigger_scope,
                        target = SettingDestination(route = Screen.SettingMemory, foldId = "memory.trigger", anchorId = "memory.trigger_scope_assistants", fallbackAnchorId = "SettingMemory.top"),
                        backingFields = setOf("Settings.memoryTriggerConfig.scopeAssistantIds"),
                        keywords = emptyList(),
                        ownershipKey = "memory.trigger_scope_assistants",
                    ),
            SettingItemSpec(
                id = "memory.shared_library",
                title = R.string.shared_memory_title,
                keywords = SettingSearchKeywordData.KW_B5_MEMORY_SHARED_LIBRARY,
                target = SettingDestination(
                    route = Screen.SettingMemory,
                    anchorId = "memory.shared_library_row",
                    fallbackAnchorId = "SettingMemory.top",
                ),
            ),
        ),
        ownershipKeys = emptySet(),
    ).let { spec ->
        // ownershipKeys 与 items 的 ownershipKey 保持一致（本页 23 个台账键全部为可全局搜索行）
        spec.copy(
            ownershipKeys = spec.items.mapNotNull { it.ownershipKey }.toSet(),
            anchorIds = (spec.anchorIds + spec.items.flatMap { listOf(it.target.anchorId, it.target.fallbackAnchorId) }).toSet(),
        )
    }
}
