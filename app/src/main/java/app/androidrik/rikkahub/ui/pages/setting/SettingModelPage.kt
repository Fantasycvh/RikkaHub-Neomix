package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.compression.MAX_COMPRESS_PRESETS
import app.androidrik.rikkahub.data.ai.compression.clamped
import app.androidrik.rikkahub.data.ai.compression.isCompressPresetNameAvailable
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_COMPRESS_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import app.androidrik.rikkahub.data.datastore.DEFAULT_OCR_DEEPSEEK_BASE_URL
import app.androidrik.rikkahub.data.datastore.OCR_DEEPSEEK_MAX_PAGES_LIMIT
import app.androidrik.rikkahub.data.datastore.OcrBackend
import app.androidrik.rikkahub.ui.components.ai.CompressPresetManageDialog
import app.androidrik.rikkahub.ui.components.ai.ModelListSheet
import app.androidrik.rikkahub.ui.components.ai.builtInCompressPresetNames
import app.androidrik.rikkahub.ui.components.ai.rememberModelListState
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.components.TaskPromptEditorSheet
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

private const val PROMPT_EDITOR_TITLE = "title"
private const val PROMPT_EDITOR_SUGGESTION = "suggestion"
private const val PROMPT_EDITOR_TRANSLATE = "translate"
private const val PROMPT_EDITOR_OCR = "ocr"
private const val PROMPT_EDITOR_COMPRESS = "compress"

/**
 * SPEC IA-RoundA §2.4：「模型与生成」单页手风琴。
 * 去掉底部双 Tab `HorizontalPager`，改常驻 `Column + imePadding + verticalScroll`（非 Lazy）；
 * 6 个同级 `settingAdvancedGroup` 折叠由页内 `activeFold` 单开手风琴控制，模型、提示词与专属参数就近合并。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingModelPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var activeFold by rememberSaveable { mutableStateOf<String?>(null) }
    var editingPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var showPresetManager by rememberSaveable { mutableStateOf(false) }
    var showPruneConfirm by rememberSaveable { mutableStateOf(false) }
    var showOcrProviderPicker by rememberSaveable { mutableStateOf(false) }
    var showOcrBaseUrlEditor by rememberSaveable { mutableStateOf(false) }
    var showOcrMaxPagesEditor by rememberSaveable { mutableStateOf(false) }

    val chatModelState = rememberModelListState(settings.chatModelId, settings.providers, ModelType.CHAT)
    val fallbackModelState = rememberModelListState(settings.fallbackChatModelId, settings.providers, ModelType.CHAT)
    val fastModelState = rememberModelListState(settings.fastModelId, settings.providers, ModelType.CHAT)
    val titleModelState = rememberModelListState(settings.titleModelId, settings.providers, ModelType.CHAT)
    val suggestionModelState = rememberModelListState(settings.suggestionModelId, settings.providers, ModelType.CHAT)
    val translateModelState = rememberModelListState(settings.translateModeId, settings.providers, ModelType.CHAT)
    val ocrModelState = rememberModelListState(settings.ocrModelId, settings.providers, ModelType.CHAT)
    val compressModelState = rememberModelListState(settings.compressModelId, settings.providers, ModelType.CHAT)

    val handle = rememberSettingRevealHost(
        spec = settingModelPageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = settingModelPageSpec.pageTopAnchorId,
    )

    val defaultChip = stringResource(R.string.setting_prompt_chip_default)
    val modifiedChip = stringResource(R.string.setting_prompt_chip_modified)
    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)
    val selectModelText = stringResource(R.string.model_list_select_model)
    val followModelText = stringResource(R.string.setting_model_page_compress_model_follow)

    val titleFoldTitle = stringResource(R.string.setting_model_fold_title_title)
    val titleFoldHint = buildFoldHint(
        listOf(
            if (settings.enableAutoTitle) enabledChip else disabledChip,
            titleModelState.currentModel?.displayName ?: selectModelText,
            if (settings.titlePrompt == DEFAULT_TITLE_PROMPT) defaultChip else modifiedChip,
        )
    )
    val suggestionFoldTitle = stringResource(R.string.setting_model_fold_title_suggestion)
    val suggestionFoldHint = buildFoldHint(
        listOf(
            if (settings.enableSuggestion) enabledChip else disabledChip,
            suggestionModelState.currentModel?.displayName ?: selectModelText,
            if (settings.suggestionPrompt == DEFAULT_SUGGESTION_PROMPT) defaultChip else modifiedChip,
        )
    )
    val translateFoldTitle = stringResource(R.string.setting_model_fold_title_translate)
    val translateFoldHint = buildFoldHint(
        listOf(
            translateModelState.currentModel?.displayName ?: selectModelText,
            if (settings.translatePrompt == DEFAULT_TRANSLATION_PROMPT) defaultChip else modifiedChip,
        )
    )
    val ocrFoldTitle = stringResource(R.string.setting_model_fold_title_ocr)
    val ocrBackendLabel = when (settings.ocrBackend) {
        OcrBackend.MODEL -> stringResource(R.string.setting_model_page_ocr_backend_model)
        OcrBackend.DEEPSEEK -> stringResource(R.string.setting_model_page_ocr_backend_deepseek)
    }
    val ocrFoldHint = buildFoldHint(
        listOf(
            ocrBackendLabel,
            ocrModelState.currentModel?.displayName ?: selectModelText,
            if (settings.ocrPrompt == DEFAULT_OCR_PROMPT) defaultChip else modifiedChip,
        )
    )
    val compressFoldTitle = stringResource(R.string.setting_model_fold_title_compress)
    val compressFoldHint = buildFoldHint(
        listOf(
            compressModelState.currentModel?.displayName ?: followModelText,
            "${settings.autoCompressThresholdPercent}%",
            if (settings.compressPrompt == DEFAULT_COMPRESS_PROMPT) defaultChip else modifiedChip,
        )
    )
    val retryFoldTitle = stringResource(R.string.setting_model_fold_title_retry)
    val retryFoldHint = buildFoldHint(
        listOf(
            if (settings.retrySetting.enabled) enabledChip else disabledChip,
            if (settings.pureRequestEnabled) stringResource(R.string.setting_pure_request) else disabledChip,
        )
    )
    val builtInNames = builtInCompressPresetNames()

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_model_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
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
                    modifier = Modifier.settingAnchor("SettingModels.top"),
                    title = { Text(stringResource(R.string.setting_model_core_models_title)) },
                ) {
                    compactModelRow("model.chat_model", R.string.setting_model_page_chat_model, chatModelState)
                    compactModelRow(
                        anchorId = "model.fallback_chat_model",
                        titleRes = R.string.setting_model_page_fallback_model,
                        state = fallbackModelState,
                        onClear = { vm.updateSettings { current -> current.copy(fallbackChatModelId = null) } },
                    )
                    compactModelRow(
                        anchorId = "model.fast_model",
                        titleRes = R.string.setting_model_page_fast_model,
                        state = fastModelState,
                        onClear = { vm.updateSettings { current -> current.copy(fastModelId = null) } },
                    )
                }

                CardGroup(title = { Text(stringResource(R.string.setting_model_context_compress_title)) }) {
                    item(
                        anchorId = "model.auto_compress_enabled",
                        headlineContent = { Text(stringResource(R.string.setting_model_page_auto_compress_enable)) },
                        supportingContent = { Text(stringResource(R.string.setting_model_page_auto_compress_enable_desc)) },
                        trailingContent = {
                            Switch(
                                checked = settings.autoCompressEnabled,
                                onCheckedChange = { enabled ->
                                    vm.updateSettings { it.copy(autoCompressEnabled = enabled) }
                                },
                            )
                        },
                    )
                    item(
                        anchorId = "model.document_on_demand_read",
                        headlineContent = { Text(stringResource(R.string.setting_model_page_document_on_demand_read)) },
                        supportingContent = { Text(stringResource(R.string.setting_model_page_document_on_demand_read_desc)) },
                        trailingContent = {
                            Switch(
                                checked = settings.documentOnDemandRead,
                                onCheckedChange = { enabled ->
                                    vm.updateSettings { it.copy(documentOnDemandRead = enabled) }
                                },
                            )
                        },
                    )
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = titleFoldTitle,
                        hint = titleFoldHint,
                        foldId = "model.title_generation",
                        expanded = activeFold == "model.title_generation",
                        onToggle = { open -> activeFold = if (open) "model.title_generation" else null },
                        highlighted = handle.highlightedAnchor.value == "model.title_generation",
                    ) {
                        titleGenerationFoldItems(settings, vm, titleModelState) {
                            editingPrompt = PROMPT_EDITOR_TITLE
                        }
                    }
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = suggestionFoldTitle,
                        hint = suggestionFoldHint,
                        foldId = "model.chat_suggestions",
                        expanded = activeFold == "model.chat_suggestions",
                        onToggle = { open -> activeFold = if (open) "model.chat_suggestions" else null },
                        highlighted = handle.highlightedAnchor.value == "model.chat_suggestions",
                    ) {
                        suggestionFoldItems(settings, vm, suggestionModelState) {
                            editingPrompt = PROMPT_EDITOR_SUGGESTION
                        }
                    }
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = translateFoldTitle,
                        hint = translateFoldHint,
                        foldId = "model.translate",
                        expanded = activeFold == "model.translate",
                        onToggle = { open -> activeFold = if (open) "model.translate" else null },
                        highlighted = handle.highlightedAnchor.value == "model.translate",
                    ) {
                        translateFoldItems(settings, vm, translateModelState) {
                            editingPrompt = PROMPT_EDITOR_TRANSLATE
                        }
                    }
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = ocrFoldTitle,
                        hint = ocrFoldHint,
                        foldId = "model.ocr",
                        expanded = activeFold == "model.ocr",
                        onToggle = { open -> activeFold = if (open) "model.ocr" else null },
                        highlighted = handle.highlightedAnchor.value == "model.ocr",
                    ) {
                        ocrFoldItems(
                            settings = settings,
                            vm = vm,
                            ocrModelState = ocrModelState,
                            onShowProviderPicker = { showOcrProviderPicker = true },
                            onShowBaseUrlEditor = { showOcrBaseUrlEditor = true },
                            onShowMaxPagesEditor = { showOcrMaxPagesEditor = true },
                            onEditPrompt = { editingPrompt = PROMPT_EDITOR_OCR },
                        )
                    }
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = compressFoldTitle,
                        hint = compressFoldHint,
                        foldId = "model.compress_context",
                        expanded = activeFold == "model.compress_context",
                        onToggle = { open -> activeFold = if (open) "model.compress_context" else null },
                        highlighted = handle.highlightedAnchor.value == "model.compress_context",
                    ) {
                        compressContextFoldItems(
                            settings = settings,
                            vm = vm,
                            compressModelState = compressModelState,
                            onManagePresets = { showPresetManager = true },
                            onRequestPrune = { showPruneConfirm = true },
                            onEditPrompt = { editingPrompt = PROMPT_EDITOR_COMPRESS },
                        )
                    }
                }

                CardGroup {
                    settingAdvancedGroup(
                        title = retryFoldTitle,
                        hint = retryFoldHint,
                        foldId = "model.retry_request_compat",
                        expanded = activeFold == "model.retry_request_compat",
                        onToggle = { open -> activeFold = if (open) "model.retry_request_compat" else null },
                        highlighted = handle.highlightedAnchor.value == "model.retry_request_compat",
                    ) {
                        retryRequestCompatFoldItems(settings, vm)
                    }
                }
            }
        }

        // 选择器与编辑器 Sheet 统一挂在 Column 之外（页面 Composable 上下文），回调与原实现完全一致
        ModelListSheet(state = chatModelState, onSelect = { vm.updateSettings { current -> current.copy(chatModelId = it.id) } })
        ModelListSheet(state = fallbackModelState, onSelect = { vm.updateSettings { current -> current.copy(fallbackChatModelId = it.id) } })
        ModelListSheet(state = fastModelState, onSelect = { vm.updateSettings { current -> current.copy(fastModelId = it.id) } })
        ModelListSheet(state = titleModelState, onSelect = { vm.updateSettings { current -> current.copy(titleModelId = it.id) } })
        ModelListSheet(state = suggestionModelState, onSelect = { vm.updateSettings { current -> current.copy(suggestionModelId = it.id) } })
        ModelListSheet(state = translateModelState, onSelect = { vm.updateSettings { current -> current.copy(translateModeId = it.id) } })
        ModelListSheet(state = ocrModelState, onSelect = { vm.updateSettings { current -> current.copy(ocrModelId = it.id) } })
        ModelListSheet(state = compressModelState, onSelect = { vm.updateSettings { current -> current.copy(compressModelId = it.id) } })

        when (editingPrompt) {
            PROMPT_EDITOR_TITLE -> TaskPromptEditorSheet(
                title = stringResource(R.string.setting_prompt_row_title),
                promptDescription = stringResource(R.string.setting_model_page_suggestion_prompt_vars),
                promptValue = settings.titlePrompt,
                defaultPrompt = DEFAULT_TITLE_PROMPT,
                onPromptChange = { text -> vm.updateSettings { s -> s.copy(titlePrompt = text) } },
                onResetPrompt = { vm.updateSettings { s -> s.copy(titlePrompt = DEFAULT_TITLE_PROMPT) } },
                onDismiss = { editingPrompt = null },
            )
            PROMPT_EDITOR_SUGGESTION -> TaskPromptEditorSheet(
                title = stringResource(R.string.setting_prompt_row_suggestion),
                promptDescription = stringResource(R.string.setting_model_page_suggestion_prompt_vars),
                promptValue = settings.suggestionPrompt,
                defaultPrompt = DEFAULT_SUGGESTION_PROMPT,
                onPromptChange = { text -> vm.updateSettings { s -> s.copy(suggestionPrompt = text) } },
                onResetPrompt = { vm.updateSettings { s -> s.copy(suggestionPrompt = DEFAULT_SUGGESTION_PROMPT) } },
                onDismiss = { editingPrompt = null },
            )
            PROMPT_EDITOR_TRANSLATE -> TaskPromptEditorSheet(
                title = stringResource(R.string.setting_prompt_row_translate),
                promptDescription = stringResource(R.string.setting_model_page_translate_prompt_vars),
                promptValue = settings.translatePrompt,
                defaultPrompt = DEFAULT_TRANSLATION_PROMPT,
                onPromptChange = { text -> vm.updateSettings { s -> s.copy(translatePrompt = text) } },
                onResetPrompt = { vm.updateSettings { s -> s.copy(translatePrompt = DEFAULT_TRANSLATION_PROMPT) } },
                onDismiss = { editingPrompt = null },
            )
            PROMPT_EDITOR_OCR -> TaskPromptEditorSheet(
                title = stringResource(R.string.setting_prompt_row_ocr),
                promptDescription = stringResource(R.string.setting_model_page_ocr_prompt_vars),
                promptValue = settings.ocrPrompt,
                defaultPrompt = DEFAULT_OCR_PROMPT,
                onPromptChange = { text -> vm.updateSettings { s -> s.copy(ocrPrompt = text) } },
                onResetPrompt = { vm.updateSettings { s -> s.copy(ocrPrompt = DEFAULT_OCR_PROMPT) } },
                onDismiss = { editingPrompt = null },
            )
            PROMPT_EDITOR_COMPRESS -> TaskPromptEditorSheet(
                title = stringResource(R.string.setting_prompt_row_compress),
                promptDescription = stringResource(R.string.setting_model_page_compress_prompt_vars),
                promptValue = settings.compressPrompt,
                defaultPrompt = DEFAULT_COMPRESS_PROMPT,
                onPromptChange = { text -> vm.updateSettings { s -> s.copy(compressPrompt = text) } },
                onResetPrompt = { vm.updateSettings { s -> s.copy(compressPrompt = DEFAULT_COMPRESS_PROMPT) } },
                onDismiss = { editingPrompt = null },
            )
        }

        if (showPresetManager) {
            CompressPresetManageDialog(
                customPresets = settings.compressPresets,
                builtInNames = builtInNames,
                onDismiss = { showPresetManager = false },
                onSavePreset = { index, preset ->
                    val original = index?.let { settings.compressPresets.getOrNull(it) }
                    vm.updateSettings { current ->
                        val presets = current.compressPresets
                        // Another edit can move or remove the preset while the dialog is open.
                        val slot = if (index == null) null else presets.indexOf(original ?: return@updateSettings current)
                        if (slot == -1 || (slot == null && presets.size >= MAX_COMPRESS_PRESETS) ||
                            !isCompressPresetNameAvailable(preset.name, presets, builtInNames, slot)
                        ) return@updateSettings current
                        val clamped = preset.clamped()
                        current.copy(compressPresets = if (slot == null) presets + clamped else {
                            presets.toMutableList().apply { this[slot] = clamped }
                        })
                    }
                },
                onDeletePreset = { index ->
                    val original = settings.compressPresets.getOrNull(index)
                    vm.updateSettings { current ->
                        if (original == null) current else current.copy(compressPresets = current.compressPresets - original)
                    }
                },
            )
        }

        if (showPruneConfirm) {
            AlertDialog(
                onDismissRequest = { showPruneConfirm = false },
                title = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_confirm_title)) },
                text = { Text(stringResource(R.string.setting_model_page_prune_compressed_prefix_confirm_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            vm.updateSettings { current -> current.copy(pruneCompressedPrefix = true) }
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

        if (showOcrProviderPicker) {
            OcrDeepSeekProviderPickerSheet(
                providers = settings.providers.filterIsInstance<ProviderSetting.OpenAI>(),
                selectedId = settings.ocrDeepSeekProviderId,
                onSelect = { id -> vm.updateSettings { it.copy(ocrDeepSeekProviderId = id) } },
                onDismiss = { showOcrProviderPicker = false },
            )
        }
        if (showOcrBaseUrlEditor) {
            OcrDeepSeekTextEditSheet(
                title = stringResource(R.string.setting_model_page_ocr_deepseek_base_url),
                description = stringResource(R.string.setting_model_page_ocr_deepseek_base_url_desc),
                current = settings.ocrDeepSeekBaseUrl,
                onCommit = { text ->
                    val normalized = text.trim().ifBlank { DEFAULT_OCR_DEEPSEEK_BASE_URL }
                    vm.updateSettings { it.copy(ocrDeepSeekBaseUrl = normalized) }
                },
                onDismiss = { showOcrBaseUrlEditor = false },
            )
        }
        if (showOcrMaxPagesEditor) {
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
                onDismiss = { showOcrMaxPagesEditor = false },
            )
        }
    }
}
