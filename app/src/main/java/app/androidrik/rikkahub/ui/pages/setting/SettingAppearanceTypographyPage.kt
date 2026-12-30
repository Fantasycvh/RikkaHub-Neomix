package app.androidrik.rikkahub.ui.pages.setting

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.ui.components.charts.ChartDiagnostics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import app.androidrik.rikkahub.data.datastore.DEFAULT_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.MAX_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.datastore.MAX_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MAX_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MAX_UI_SCALE
import app.androidrik.rikkahub.data.datastore.MIN_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.datastore.MIN_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MIN_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MIN_UI_SCALE
import app.androidrik.rikkahub.data.datastore.codeLineHeightSp
import app.androidrik.rikkahub.data.datastore.coerceCodeFontSizeSp
import app.androidrik.rikkahub.data.datastore.coerceTerminalFontSizeSp
import app.androidrik.rikkahub.data.datastore.coerceUiScale
import app.androidrik.rikkahub.data.datastore.resolveTerminalEffectiveFontSizeSp
import app.androidrik.rikkahub.data.export.EXPORT_LABEL_SAMPLE_DATETIME
import app.androidrik.rikkahub.data.export.ExportDisplayScheme
import app.androidrik.rikkahub.data.export.ExportTimestampMode
import app.androidrik.rikkahub.data.export.previewExportModelLabel
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.withChatAppearance
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.richtext.CODE_FONT_FEATURES
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.setting.components.VisualGuidanceSheet
import app.androidrik.rikkahub.ui.pages.setting.components.CalloutStyleCustomSheet
import app.androidrik.rikkahub.ui.pages.setting.components.ExportDisplaySchemeSheet
import app.androidrik.rikkahub.ui.pages.setting.components.VisualCapabilityCatalogSheet
import app.androidrik.rikkahub.ui.pages.setting.components.label
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import app.androidrik.rikkahub.ui.pages.setting.search.rememberRevealTokenHighlight
import app.androidrik.rikkahub.ui.theme.ChatAppearanceRegistry
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.rememberChatFontFamily
import app.androidrik.rikkahub.ui.theme.resolveChatAppearance
import app.androidrik.rikkahub.ui.theme.resolveColors
import app.androidrik.rikkahub.utils.plus
import com.dokar.sonner.ToastType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.FileImport
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

/**
 * Appearance Hub subpage: typography (with reserved CJK/Latin font slots), global UI scale,
 * code display toggles, and export display settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingAppearanceTypographyPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val appearance = rememberChatAppearance(displaySetting)
    val chatFontFamily = rememberChatFontFamily(displaySetting)

    fun updateAppearance(transform: (ChatAppearance) -> ChatAppearance) {
        displaySetting = displaySetting.withChatAppearance(transform(appearance))
        vm.updateSettings { current ->
            current.copy(
                displaySetting = current.displaySetting.withChatAppearance(
                    transform(resolveChatAppearance(current.displaySetting, ChatAppearanceRegistry.shared.presets.value))
                )
            )
        }
    }

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        displaySetting = transform(displaySetting)
        vm.updateSettings { current -> current.copy(displaySetting = transform(current.displaySetting)) }
    }

    val schemeSavedMsg = stringResource(R.string.setting_personalization_scheme_saved)
    val importSuccessMsg = stringResource(R.string.setting_display_page_custom_font_import_success)
    val importFailedMsg = stringResource(R.string.setting_display_page_custom_font_import_failed)
    val fontPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { importCustomChatFontInternal(context, uri) }
            }.onSuccess { importedFont ->
                updateAppearance { a ->
                    a.copy(
                        typography = a.typography.copy(
                            family = ChatFontFamily.CUSTOM,
                            customFontPath = importedFont.relativePath,
                            customFontName = importedFont.displayName,
                        )
                    )
                }
                toaster.show(importSuccessMsg, type = ToastType.Success)
            }.onFailure { error ->
                toaster.show(importFailedMsg.format(error.message.orEmpty()), type = ToastType.Error)
            }
        }
    }

    var showCalloutSheet by rememberSaveable { mutableStateOf(false) }
    var showGuidance by rememberSaveable { mutableStateOf(false) }
    var showVisualCatalogSheet by rememberSaveable { mutableStateOf(false) }
    var showExportDisplaySheet by remember { mutableStateOf(false) }
    var deletingExportScheme by remember { mutableStateOf<ExportDisplayScheme?>(null) }

    val listState = rememberLazyListState()
    val pendingReveal by SettingSearchReveal.pending.collectAsStateWithLifecycle()
    val initialReveal = remember { SettingSearchReveal.pending.value }
    val initialToken = if (
        initialReveal?.target?.route == Screen.SettingAppearanceTypography &&
        initialReveal.target.foldId == SettingAdvancedSection.UI_CODE_DISPLAY
    ) {
        initialReveal.token
    } else {
        null
    }
    var codeRevealToken by remember { mutableStateOf<Long?>(initialToken) }
    var codeAdvancedExpanded by rememberSaveable {
        mutableStateOf(initialToken != null)
    }
    val codeAdvancedHighlighted = rememberRevealTokenHighlight(codeRevealToken)
    LaunchedEffect(pendingReveal?.token) {
        val req = pendingReveal ?: return@LaunchedEffect
        if (req.target.route == Screen.SettingAppearanceTypography &&
            req.target.foldId == SettingAdvancedSection.UI_CODE_DISPLAY
        ) {
            codeRevealToken = req.token
            codeAdvancedExpanded = true
            listState.animateScrollToItem(2)
            SettingSearchReveal.complete(req.token)
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(
        displaySetting = displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_appearance_typography_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + appSkinPagePadding(),
            verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
        ) {
            item(key = "typography") {
                val persistedCodeSp = coerceCodeFontSizeSp(displaySetting.codeFontSizeSp)
                var draftCodeSp by remember(persistedCodeSp) { mutableStateOf(persistedCodeSp) }
                val terminalSkin = LocalAppSkin.current.skin.embedded.terminal
                val skinTypographyRatio = LocalAppSkin.current.skin.typography.sizeRatio
                val persistedTermOverride = displaySetting.terminalFontSizeSp
                val effectiveTermSp = resolveTerminalEffectiveFontSizeSp(
                    overrideSp = persistedTermOverride,
                    skinFontSizeSp = terminalSkin.fontSizeSp,
                    skinTypographyRatio = skinTypographyRatio,
                ).coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
                var draftTermSp by remember(effectiveTermSp) { mutableStateOf(effectiveTermSp) }
                val terminalPreviewColors = terminalSkin.resolveColors(MaterialTheme.colorScheme)
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_appearance_typography_section)) },
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_font_family_title)) },
                        trailingValue = { CardGroupValueChip(appearance.typography.family.labelUI()) },
                        supportingContent = {
                            Select(
                                options = ChatFontFamily.entries,
                                selectedOption = appearance.typography.family,
                                onOptionSelected = { family ->
                                    if (family == ChatFontFamily.CUSTOM && displaySetting.chatCustomFontPath.isBlank()) {
                                        fontPickerLauncher.launch(CustomFontMimeTypesUI)
                                    } else {
                                        updateAppearance { a -> a.copy(typography = a.typography.copy(family = family)) }
                                    }
                                },
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .fillMaxWidth(),
                                optionToString = { it.labelUI() },
                                optionLeading = { family ->
                                    Text(text = "Aa", fontFamily = family.toFontFamilyUI(chatFontFamily))
                                },
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_custom_font_title)) },
                        supportingContent = {
                            Text(
                                displaySetting.chatCustomFontName
                                    .ifBlank { stringResource(R.string.setting_display_page_custom_font_not_imported) }
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { fontPickerLauncher.launch(CustomFontMimeTypesUI) }) {
                                    Icon(
                                        HugeIcons.FileImport,
                                        contentDescription = stringResource(R.string.setting_display_page_custom_font_import),
                                    )
                                }
                                if (displaySetting.chatCustomFontPath.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            deleteCustomChatFontInternal(context, displaySetting.chatCustomFontPath)
                                            updateAppearance { a ->
                                                a.copy(
                                                    typography = a.typography.copy(
                                                        family = ChatFontFamily.DEFAULT,
                                                        customFontPath = "",
                                                        customFontName = "",
                                                    )
                                                )
                                            }
                                        },
                                    ) {
                                        Icon(
                                            HugeIcons.Delete02,
                                            contentDescription = stringResource(R.string.setting_display_page_custom_font_remove),
                                        )
                                    }
                                }
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_font_split_cjk_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_font_split_slot_desc)) },
                        trailingValue = { CardGroupValueChip(stringResource(R.string.setting_font_split_reserved_chip)) },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_font_split_latin_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_font_split_slot_desc)) },
                        trailingValue = { CardGroupValueChip(stringResource(R.string.setting_font_split_reserved_chip)) },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_font_size_title)) },
                        supportingContent = {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = appearance.typography.sizeRatio,
                                        onValueChange = {
                                            updateAppearance { a -> a.copy(typography = a.typography.copy(sizeRatio = it)) }
                                        },
                                        valueRange = 0.5f..2f,
                                        steps = 11,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(text = "${(appearance.typography.sizeRatio * 100).toInt()}%")
                                }
                                MarkdownBlock(
                                    content = stringResource(R.string.setting_display_page_font_size_preview),
                                    style = LocalTextStyle.current.copy(
                                        fontSize = LocalTextStyle.current.fontSize * appearance.typography.sizeRatio,
                                        lineHeight = LocalTextStyle.current.lineHeight * appearance.typography.sizeRatio,
                                        fontFamily = chatFontFamily,
                                    ),
                                )
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_code_font_size_title)) },
                        trailingValue = { CardGroupValueChip("${draftCodeSp.roundToInt()} sp") },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.setting_display_page_code_font_size_desc))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = draftCodeSp,
                                        onValueChange = { raw ->
                                            draftCodeSp = coerceCodeFontSizeSp(raw.roundToInt().toFloat())
                                        },
                                        onValueChangeFinished = {
                                            val committed = coerceCodeFontSizeSp(draftCodeSp.roundToInt().toFloat())
                                            updateDisplaySetting { current -> current.copy(codeFontSizeSp = committed) }
                                        },
                                        valueRange = MIN_CODE_FONT_SIZE_SP..MAX_CODE_FONT_SIZE_SP,
                                        steps = (MAX_CODE_FONT_SIZE_SP - MIN_CODE_FONT_SIZE_SP).toInt() - 1,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (persistedCodeSp != DEFAULT_CODE_FONT_SIZE_SP) {
                                        TextButton(
                                            onClick = {
                                                draftCodeSp = DEFAULT_CODE_FONT_SIZE_SP
                                                updateDisplaySetting { current ->
                                                    current.copy(codeFontSizeSp = DEFAULT_CODE_FONT_SIZE_SP)
                                                }
                                            },
                                        ) {
                                            Text(stringResource(R.string.setting_ui_scale_reset))
                                        }
                                    }
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "fun greet(name: String) = \"Hi, \$name\"",
                                        style = LocalTextStyle.current.copy(
                                            fontFamily = JetbrainsMono,
                                            fontFeatureSettings = CODE_FONT_FEATURES,
                                            fontSize = draftCodeSp.sp,
                                            lineHeight = codeLineHeightSp(draftCodeSp).sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_terminal_font_size_title)) },
                        trailingValue = {
                            CardGroupValueChip(
                                if (persistedTermOverride == null) {
                                    stringResource(
                                        R.string.setting_display_page_terminal_font_size_follow_skin,
                                        draftTermSp.roundToInt(),
                                    )
                                } else {
                                    "${draftTermSp.roundToInt()} sp"
                                }
                            )
                        },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.setting_display_page_terminal_font_size_desc))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = draftTermSp,
                                        onValueChange = { raw ->
                                            draftTermSp = coerceTerminalFontSizeSp(raw.roundToInt().toFloat())
                                        },
                                        onValueChangeFinished = {
                                            val committed = coerceTerminalFontSizeSp(draftTermSp.roundToInt().toFloat())
                                            updateDisplaySetting { current -> current.copy(terminalFontSizeSp = committed) }
                                        },
                                        valueRange = MIN_TERMINAL_FONT_SIZE_SP..MAX_TERMINAL_FONT_SIZE_SP,
                                        steps = (MAX_TERMINAL_FONT_SIZE_SP - MIN_TERMINAL_FONT_SIZE_SP).toInt() - 1,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (persistedTermOverride != null) {
                                        TextButton(
                                            onClick = {
                                                draftTermSp = resolveTerminalEffectiveFontSizeSp(
                                                    overrideSp = null,
                                                    skinFontSizeSp = terminalSkin.fontSizeSp,
                                                    skinTypographyRatio = skinTypographyRatio,
                                                ).coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
                                                updateDisplaySetting { current -> current.copy(terminalFontSizeSp = null) }
                                            },
                                        ) {
                                            Text(stringResource(R.string.setting_ui_scale_reset))
                                        }
                                    }
                                }
                                Surface(
                                    color = Color(terminalPreviewColors.background),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "$ ls -la --color=auto\nREADME.md  src/",
                                        style = LocalTextStyle.current.copy(
                                            fontFamily = JetbrainsMono,
                                            fontFeatureSettings = CODE_FONT_FEATURES,
                                            fontSize = draftTermSp.sp,
                                            lineHeight = (draftTermSp * 1.35f).sp,
                                            color = Color(terminalPreviewColors.foreground),
                                        ),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        },
                    )
                }
            }

            item(key = "global_ui_scale") {
                val persistedScale = coerceUiScale(displaySetting.uiScale)
                var draftScale by remember(persistedScale) { mutableStateOf(persistedScale) }
                val uiScalePresets = listOf(0.85f, 1.0f, 1.15f, 1.25f)
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_ui_scale_title)) },
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_ui_scale_global)) },
                        trailingValue = { CardGroupValueChip("${(draftScale * 100f).roundToInt()}%") },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.setting_ui_scale_desc))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = draftScale,
                                        onValueChange = { raw ->
                                            draftScale = ((raw * 20f).roundToInt() / 20f).let(::coerceUiScale)
                                        },
                                        onValueChangeFinished = {
                                            val committed = coerceUiScale(draftScale)
                                            updateDisplaySetting { current -> current.copy(uiScale = committed) }
                                        },
                                        valueRange = MIN_UI_SCALE..MAX_UI_SCALE,
                                        steps = 7,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (persistedScale != 1.0f) {
                                        TextButton(
                                            onClick = {
                                                draftScale = 1.0f
                                                updateDisplaySetting { current -> current.copy(uiScale = 1.0f) }
                                            },
                                        ) {
                                            Text(stringResource(R.string.setting_ui_scale_reset))
                                        }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    uiScalePresets.forEach { preset ->
                                        val selected = (draftScale * 100f).roundToInt() == (preset * 100f).roundToInt()
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                draftScale = preset
                                                updateDisplaySetting { current -> current.copy(uiScale = preset) }
                                            },
                                            label = { Text("${(preset * 100f).roundToInt()}%") },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }

            item(key = "code_display") {
                val codeTitle = stringResource(R.string.setting_page_code_display_settings)
                val codeHint = stringResource(R.string.setting_ui_code_display_hint)
                CardGroup(modifier = Modifier.padding(horizontal = 8.dp)) {
                    advancedGroup(
                        title = codeTitle,
                        hint = codeHint,
                        expanded = codeAdvancedExpanded,
                        onToggle = { codeAdvancedExpanded = it },
                        highlighted = codeAdvancedHighlighted,
                    ) {
                        item(
                            headlineContent = { Text(stringResource(R.string.callout_settings)) },
                            supportingContent = { Text(stringResource(R.string.callout_desc)) },
                            onClick = { showCalloutSheet = true },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.visual_guidance_title)) },
                            supportingContent = { Text(stringResource(R.string.visual_guidance_desc)) },
                            onClick = { showGuidance = true },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.visual_catalog_title)) },
                            supportingContent = { Text(stringResource(R.string.visual_catalog_desc)) },
                            onClick = { showVisualCatalogSheet = true },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_html_cards_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_html_cards_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enableHtmlCards,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(enableHtmlCards = it) } },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_preview_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_preview_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.codeBlockAutoPreview,
                                    enabled = displaySetting.enableHtmlCards,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(codeBlockAutoPreview = it) } },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_chart_backend)) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.setting_chart_backend_desc))
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ChartBackendPreference.entries.forEach { option ->
                                            FilterChip(
                                                selected = displaySetting.chartBackend == option,
                                                enabled = displaySetting.enableHtmlCards || option != ChartBackendPreference.WEB,
                                                onClick = {
                                                    updateDisplaySetting { current -> current.copy(chartBackend = option) }
                                                },
                                                label = {
                                                    Text(stringResource(when (option) {
                                                        ChartBackendPreference.FOLLOW_DEFAULT -> if (option.prefersWeb()) {
                                                            R.string.setting_chart_default_web
                                                        } else R.string.setting_chart_default
                                                        ChartBackendPreference.NATIVE -> R.string.setting_chart_native
                                                        ChartBackendPreference.WEB -> R.string.setting_chart_web
                                                    }))
                                                },
                                            )
                                        }
                                    }
                                    val counts = ChartDiagnostics.counts
                                    if (counts.ready + counts.fallback > 0) {
                                        Text(stringResource(R.string.setting_chart_stats, counts.ready, counts.fallback))
                                    }
                                }
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_max_active_html_cards_title)) },
                            supportingContent = {
                                val currentLimit = displaySetting.maxActiveHtmlCards
                                    .coerceIn(MIN_ACTIVE_HTML_CARDS, MAX_ACTIVE_HTML_CARDS)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.setting_display_page_max_active_html_cards_desc))
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        (MIN_ACTIVE_HTML_CARDS..MAX_ACTIVE_HTML_CARDS).forEach { count ->
                                            FilterChip(
                                                selected = currentLimit == count,
                                                enabled = displaySetting.enableHtmlCards,
                                                onClick = {
                                                    updateDisplaySetting { current ->
                                                        current.copy(maxActiveHtmlCards = count)
                                                    }
                                                },
                                                label = { Text(count.toString()) },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_allow_card_external_resources_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_allow_card_external_resources_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.allowHtmlCardExternalResources,
                                    enabled = displaySetting.enableHtmlCards,
                                    onCheckedChange = {
                                        updateDisplaySetting { current ->
                                            current.copy(allowHtmlCardExternalResources = it)
                                        }
                                    },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_card_interaction_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_card_interaction_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enableHtmlCardInteraction,
                                    enabled = displaySetting.enableHtmlCards,
                                    onCheckedChange = {
                                        updateDisplaySetting { current ->
                                            current.copy(enableHtmlCardInteraction = it)
                                        }
                                    },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_card_community_compat_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_card_community_compat_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enableHtmlCardCommunityCompat,
                                    enabled = displaySetting.enableHtmlCards &&
                                        displaySetting.enableHtmlCardInteraction,
                                    onCheckedChange = {
                                        updateDisplaySetting { current ->
                                            current.copy(enableHtmlCardCommunityCompat = it)
                                        }
                                    },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_wrap_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_wrap_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.codeBlockAutoWrap,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(codeBlockAutoWrap = it) } },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_collapse_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_code_block_auto_collapse_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.codeBlockAutoCollapse,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(codeBlockAutoCollapse = it) } },
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_show_line_numbers_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_show_line_numbers_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.showLineNumbers,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(showLineNumbers = it) } },
                                )
                            },
                        )
                    }
                }
            }

            item(key = "export_display") {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_display_page_export_model_title)) },
                ) {
                    item(
                        onClick = { showExportDisplaySheet = true },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_export_model_mode_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(
                                        R.string.setting_display_page_export_model_summary,
                                        settings.exportDisplayConfig.mode.label(),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = previewExportModelLabel(settings.exportDisplayConfig)
                                        .ifBlank { stringResource(R.string.setting_display_page_export_model_preview_hidden) },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (settings.exportDisplayConfig.timestamp == ExportTimestampMode.SHOW) {
                                        stringResource(
                                            R.string.setting_display_page_export_timestamp_summary_on,
                                            EXPORT_LABEL_SAMPLE_DATETIME,
                                        )
                                    } else {
                                        stringResource(R.string.setting_display_page_export_timestamp_summary_off)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(R.string.setting_display_page_export_model_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        trailingContent = {
                            TextButton(onClick = { showExportDisplaySheet = true }) {
                                Text(stringResource(R.string.setting_display_page_export_model_edit))
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_export_redact_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_export_redact_desc)) },
                        trailingContent = {
                            Switch(
                                checked = settings.exportRedactEnabled,
                                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(exportRedactEnabled = enabled) } },
                            )
                        },
                    )
                }
            }

            if (settings.exportDisplaySchemes.isNotEmpty()) {
                item(key = "export_display_schemes") {
                    CardGroup(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = { Text(stringResource(R.string.setting_display_page_export_model_schemes_title)) },
                    ) {
                        settings.exportDisplaySchemes.forEach { scheme ->
                            item(
                                onClick = { vm.updateSettings { it.copy(exportDisplayConfig = scheme.config) } },
                                headlineContent = { Text(scheme.name) },
                                supportingContent = {
                                    Text(
                                        text = previewExportModelLabel(scheme.config)
                                            .ifBlank { stringResource(R.string.setting_display_page_export_model_preview_hidden) },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingContent = {
                                    IconButton(onClick = { deletingExportScheme = scheme }) {
                                        Icon(HugeIcons.Delete02, contentDescription = null)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCalloutSheet) {
        CalloutStyleCustomSheet(displaySetting, onDismiss = { showCalloutSheet = false }) { style, config ->
            updateDisplaySetting { it.copy(calloutStyle = style, calloutConfig = config) }
            showCalloutSheet = false
        }
    }
    if (showGuidance) {
        VisualGuidanceSheet(displaySetting, { showGuidance = false }) { mode, cards, groups ->
            updateDisplaySetting {
                it.copy(markdownVisualGuidanceMode = mode, enableVisualCardGuidance = cards, visualGuidanceGroups = groups)
            }
            showGuidance = false
        }
    }
    if (showVisualCatalogSheet) {
        val currentAssistant = remember(settings.assistants, settings.assistantId) {
            settings.assistants.find { it.id == settings.assistantId }
        }
        VisualCapabilityCatalogSheet(
            displaySetting = displaySetting,
            chartToolEnabled = currentAssistant?.let { LocalToolOption.ChartDisplay in it.localTools },
            onDismiss = { showVisualCatalogSheet = false },
        )
    }
    if (showExportDisplaySheet) {
        ExportDisplaySchemeSheet(
            config = settings.exportDisplayConfig,
            onSave = { config ->
                vm.updateSettings { it.copy(exportDisplayConfig = config) }
                showExportDisplaySheet = false
            },
            onSaveScheme = { name, config ->
                vm.updateSettings {
                    val existing = it.exportDisplaySchemes.find { scheme -> scheme.name == name }
                    if (existing != null) {
                        it.copy(
                            exportDisplaySchemes = it.exportDisplaySchemes.map { scheme ->
                                if (scheme.id == existing.id) scheme.copy(config = config) else scheme
                            }
                        )
                    } else {
                        it.copy(exportDisplaySchemes = it.exportDisplaySchemes + ExportDisplayScheme(name = name, config = config))
                    }
                }
                toaster.show(schemeSavedMsg)
            },
            onDismiss = { showExportDisplaySheet = false },
        )
    }

    deletingExportScheme?.let { scheme ->
        SchemeDeleteDialog(
            name = scheme.name,
            onConfirm = {
                vm.updateSettings { s ->
                    s.copy(exportDisplaySchemes = s.exportDisplaySchemes.filterNot { it.id == scheme.id })
                }
                deletingExportScheme = null
            },
            onDismiss = { deletingExportScheme = null },
        )
    }
}
