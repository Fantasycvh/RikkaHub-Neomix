package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ui.*
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.data.files.SkinFontStore
import app.androidrik.rikkahub.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppSkinSettings(
    display: DisplaySetting,
    onSelect: (String?) -> Unit,
    onEdit: (AppSkin, AppSkin) -> Unit,
    onReset: () -> Unit,
    onClearOverrides: () -> Unit,
    settings: Settings = LocalSettings.current,
    onApplyRecommended: (String?) -> Unit = onSelect,
    onUpdateDisplay: ((DisplaySetting) -> DisplaySetting) -> Unit = {},
) {
    val presets by AppSkinRegistry.shared.skins.collectAsState()
    val chatPresets by ChatAppearanceRegistry.shared.presets.collectAsState()
    val resolved = rememberAppSkin(display)
    var editing by remember { mutableStateOf<AppSkin?>(null) }
    var packages by remember { mutableStateOf(false) }
    var showMorePresets by remember { mutableStateOf(false) }
    var candidate by remember(display.appSkinId) { mutableStateOf(display.appSkinId) }
    val trialFullLabel = stringResource(R.string.setting_skin_trial_full_label)
    val trialInstalledLabel = stringResource(R.string.setting_skin_trial_installed_label)
    val trialEditingLabel = stringResource(R.string.setting_skin_trial_editing_label)
    CardGroup(
        modifier = Modifier.padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_design_language_title)) },
    ) {
        formItem(
            headlineContent = { Text(stringResource(R.string.setting_skin_global_preset_title)) },
            supportingContent = { Text(stringResource(R.string.setting_design_language_desc)) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DesignLanguageCardGrid(
                    settings = settings,
                    presets = presets,
                    activeSkinId = display.appSkinId,
                    candidateSkinId = candidate,
                    ignoreSkinPalette = display.appSkinOverrides.ignoreSkinPalette,
                    onSelectCandidate = { candidate = it },
                )
                DesignLanguageMultiSurfacePreview(
                    settings = settings,
                    display = display,
                    candidateSkinId = candidate,
                    presets = presets,
                    chatPresets = chatPresets,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppButton(onClick = { onApplyRecommended(candidate) }) {
                        Text(stringResource(R.string.setting_design_language_apply_recommended))
                    }
                    AppOutlinedButton(onClick = {
                        val target = SkinSelection(candidate, display.appSkinOverrides.keepPersonalization())
                        SkinTrialController.shared.start(
                            display,
                            target,
                            resolveAppSkin(target.applyTo(display)).skin,
                            trialFullLabel,
                        )
                    }) {
                        Text(stringResource(R.string.setting_skin_try_full))
                    }
                }
                AppearanceQuickPersonalizationSection(
                    settings = settings,
                    display = display,
                    resolved = resolved,
                    presets = presets,
                    chatPresets = chatPresets,
                    onUpdateDisplay = onUpdateDisplay,
                )
                AppTextButton(onClick = { showMorePresets = !showMorePresets }) {
                    Text(stringResource(R.string.setting_design_language_more_presets))
                }
                if (showMorePresets) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Select(
                            options = listOf<String?>(null) + presets.map { it.id },
                            selectedOption = candidate,
                            onOptionSelected = { candidate = it },
                            optionToString = { id ->
                                presets.firstOrNull { it.id == id }?.localizedName()
                                    ?: stringResource(
                                        if (id == null) R.string.setting_skin_follow_default
                                        else R.string.setting_skin_unavailable_fallback
                                    )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.setting_skin_global_desc_1),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.setting_skin_global_desc_2),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AppTextButton(onClick = { onSelect(candidate) }) {
                                Text(stringResource(R.string.setting_skin_apply_keep_overrides))
                            }
                            AppTextButton(onClick = { editing = resolved.skin }) {
                                Text(stringResource(R.string.setting_skin_edit_global))
                            }
                            AppTextButton(
                                onClick = onClearOverrides,
                                enabled = display.appSkinOverrides != AppSkinOverrides(),
                            ) {
                                Text(stringResource(R.string.setting_design_language_restore_recommended))
                            }
                            AppTextButton(onClick = { packages = true }) {
                                Text(stringResource(R.string.setting_skin_packages))
                            }
                            AppTextButton(onClick = onReset) {
                                Text(stringResource(R.string.setting_skin_reset_default))
                            }
                        }
                    }
                }
            }
        }
    }
    if (packages) SkinPackageManager(resolved.skin, display.appSkinId, { onSelect(it) }, { packages = false }, onTry = { id ->
        val target = SkinSelection(id, AppSkinOverrides())
        SkinTrialController.shared.start(display, target, resolveAppSkin(target.applyTo(display)).skin, trialInstalledLabel)
        packages = false
    })
    editing?.let { initial -> AppSkinEditor(initial, onTry = { value ->
        val controller = SkinTrialController.shared
        val selection = controller.trial.value?.target ?: SkinSelection.from(display)
        val available = selection.id == null || presets.any { it.id == selection.id }
        val target = if (available && resolveAppSkin(selection.applyTo(display)).skin == initial) {
            selection.copy(overrides = selection.overrides.withEdits(initial, value))
        } else {
            SkinSelection(null, AppSkinOverrides.from(value))
        }
        controller.start(display, target, resolveAppSkin(target.applyTo(display)).skin, trialEditingLabel)
        editing = null
    }, onSave = { value ->
        onEdit(initial, value); editing = null
    }, onDismiss = { editing = null }) }
}

@Composable
internal fun AppSkinEditor(initial: AppSkin, onSave: (AppSkin) -> Unit, onDismiss: () -> Unit, onTry: ((AppSkin) -> Unit)? = null) {
    var draft by remember { mutableStateOf(initial.normalized()) }
    var importing by remember { mutableStateOf(false) }
    val canApply = !importing && draft.hero.isValidForEditor()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                val imported = withContext(Dispatchers.IO) { SkinFontStore(context).importFont(uri) }
                draft = draft.copy(typography = draft.typography.copy(family = ChatFontFamily.CUSTOM,
                    customFontPath = imported.relativePath, customFontName = imported.displayName))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { toaster.show(context.getString(R.string.setting_skin_font_import_failed, failure.message.orEmpty())) }
            finally { importing = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!importing) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_skin_edit_global), style = MaterialTheme.typography.titleLarge)
            AppSkinTheme(ResolvedAppSkin(skin = draft), MaterialTheme.colorScheme) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(draft.spacing.groupItemDp.dp)) {
                    CardGroup {
                        item(headlineContent = { Text(stringResource(R.string.setting_skin_preview_title)) }, supportingContent = { Text(stringResource(R.string.setting_skin_preview_desc)) })
                        formItem {
                            AppOutlinedTextField(stringResource(R.string.setting_skin_preview_input), {}, readOnly = true, modifier = Modifier.fillMaxWidth())
                            AppButton(onClick = {}) { Text(stringResource(R.string.setting_skin_preview_button)) }
                        }
                    }
                }
            }
            Text(stringResource(R.string.setting_skin_design_language_label), style = MaterialTheme.typography.titleMedium)
            Select(
                options = UiDesignLanguage.entries,
                selectedOption = draft.designLanguage,
                onOptionSelected = { draft = draft.copy(designLanguage = it) },
                optionToString = { designLanguageLabel(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            SkinComponentOverridesControls(draft.components) { draft = draft.copy(components = it) }
            SkinIconTileControls(draft.shapes) { draft = draft.copy(shapes = it) }
            SkinHeroControls(draft.hero, draft.shapes.continuous) { draft = draft.copy(hero = it) }
            // 一项一家：全局字体族在这里，聊天正文的字体族在「显示设置 · 聊天字体族」，同名区分
            Text(stringResource(R.string.setting_skin_font_family))
            Select(options = ChatFontFamily.entries.filter { it != ChatFontFamily.CUSTOM || draft.typography.customFontPath.isNotBlank() },
                selectedOption = draft.typography.family, onOptionSelected = { draft = draft.copy(typography = draft.typography.copy(family = it)) },
                optionToString = { when (it) {
                    ChatFontFamily.DEFAULT -> stringResource(R.string.setting_skin_font_system)
                    ChatFontFamily.SERIF -> stringResource(R.string.setting_skin_font_serif)
                    ChatFontFamily.MONOSPACE -> stringResource(R.string.setting_skin_font_monospace)
                    ChatFontFamily.CUSTOM -> stringResource(R.string.setting_skin_font_custom, draft.typography.customFontName)
                } })
            AppTextButton(enabled = !importing, onClick = { fontPicker.launch(arrayOf("font/*", "application/octet-stream", "application/x-font-ttf", "application/x-font-opentype")) }) { Text(stringResource(R.string.setting_skin_import_font)) }
            Text(stringResource(R.string.setting_skin_import_font_desc))
            Row {
                Text(stringResource(R.string.setting_skin_expressive_typography))
                Switch(draft.typography.expressive, onCheckedChange = { value ->
                    draft = draft.copy(typography = draft.typography.copy(expressive = value))
                }) }
            Text(stringResource(R.string.setting_skin_expressive_typography_desc))
            SkinSlider(stringResource(R.string.setting_skin_size_ratio), draft.typography.sizeRatio, 0.75f..1.5f) { value -> draft = draft.copy(typography = draft.typography.copy(sizeRatio = value)) }
            SkinSlider(stringResource(R.string.setting_skin_letter_spacing), draft.typography.letterSpacingSp, -0.5f..1f) { value -> draft = draft.copy(typography = draft.typography.copy(letterSpacingSp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_weight_delta), draft.typography.weightDelta.toFloat(), -200f..200f) { value -> draft = draft.copy(typography = draft.typography.copy(weightDelta = value.toInt())) }
            Row { Text(stringResource(R.string.setting_skin_tabular_numerals)); Switch(draft.typography.tabularNumerals, onCheckedChange = { value ->
                draft = draft.copy(typography = draft.typography.copy(tabularNumerals = value)) }) }
            Row { Text(stringResource(R.string.setting_skin_mono_labels)); Switch(draft.typography.monoLabels, onCheckedChange = { value ->
                draft = draft.copy(typography = draft.typography.copy(monoLabels = value)) }) }
            Text(stringResource(R.string.setting_skin_mono_labels_desc))
            SkinSlider(stringResource(R.string.setting_skin_global_radius), draft.shapes.largeDp, 0f..32f) { value -> draft = draft.copy(shapes = draft.shapes.copy(
                extraSmallDp = value / 4, smallDp = value / 2, mediumDp = value * 0.75f, largeDp = value, extraLargeDp = value * 1.75f)) }
            SkinSlider(stringResource(R.string.setting_skin_card_outer_radius), draft.shapes.cardGroupOuterDp, 0f..48f) { value -> draft = draft.copy(shapes = draft.shapes.copy(cardGroupOuterDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_card_inner_radius), draft.shapes.cardGroupInnerDp, 0f..24f) { value -> draft = draft.copy(shapes = draft.shapes.copy(cardGroupInnerDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_input_radius), draft.shapes.inputDp, 0f..48f) { value -> draft = draft.copy(shapes = draft.shapes.copy(inputDp = value)) }
            Row { Text(stringResource(R.string.setting_skin_pill_buttons)); Switch(draft.shapes.buttonDp == null, onCheckedChange = { value ->
                draft = draft.copy(shapes = draft.shapes.copy(buttonDp = if (value) null else 16f))
            }) }
            draft.shapes.buttonDp?.let { radius -> SkinSlider(stringResource(R.string.setting_skin_button_radius), radius, 0f..48f) { value -> draft = draft.copy(shapes = draft.shapes.copy(buttonDp = value)) } }
            SkinSlider(stringResource(R.string.setting_skin_page_padding), draft.spacing.pageDp, 0f..32f) { value -> draft = draft.copy(spacing = draft.spacing.copy(pageDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_section_spacing), draft.spacing.sectionDp, 0f..40f) { value -> draft = draft.copy(spacing = draft.spacing.copy(sectionDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_card_spacing), draft.spacing.groupItemDp, 0f..16f) { value -> draft = draft.copy(spacing = draft.spacing.copy(groupItemDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_form_horizontal_padding), draft.spacing.formHorizontalDp, 8f..32f) { value -> draft = draft.copy(spacing = draft.spacing.copy(formHorizontalDp = value)) }
            SkinSlider(stringResource(R.string.setting_skin_form_vertical_padding), draft.spacing.formVerticalDp, 4f..24f) { value -> draft = draft.copy(spacing = draft.spacing.copy(formVerticalDp = value, formGapDp = value)) }
            SkinGroupControls(draft) { draft = it }
            Select(options = AppSkinMotion.entries, selectedOption = draft.motion,
                onOptionSelected = { draft = draft.copy(motion = it) }, optionToString = { when (it) {
                    AppSkinMotion.EXPRESSIVE -> stringResource(R.string.setting_skin_motion_expressive)
                    AppSkinMotion.STANDARD -> stringResource(R.string.setting_skin_motion_standard)
                    AppSkinMotion.TOKENS -> stringResource(R.string.setting_skin_motion_tokens)
                    AppSkinMotion.REDUCED -> stringResource(R.string.setting_skin_motion_reduced)
                } })
            SkinPanelsControls(draft) { draft = it }
            EmbeddedSkinControls(draft) { draft = it }
            SkinResourceControls(draft, { draft = it }, { importing = it }, enabled = !importing)
            if (importing) AppLinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onTry != null) AppOutlinedButton(enabled = canApply, onClick = { onTry(draft.normalized()) }) { Text(stringResource(R.string.setting_skin_try_across_pages)) }
                AppTextButton(enabled = !importing, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                AppButton(enabled = canApply, onClick = { onSave(draft.normalized()) }) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
}

@Composable
internal fun SkinSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val sliderDesc = stringResource(R.string.setting_skin_slider_a11y, label)
    Text("$label: ${"%.2f".format(value)}")
    Slider(value, onValueChange = onChange, valueRange = range,
        modifier = Modifier.semantics { contentDescription = sliderDesc })
}

@Composable
private fun SkinGroupControls(draft: AppSkin, onChange: (AppSkin) -> Unit) {
    val groups = draft.groups
    Text(stringResource(R.string.setting_skin_group_container))
    Select(options = AppSkinGroupStyle.entries, selectedOption = groups.style,
        onOptionSelected = { onChange(draft.copy(groups = groups.copy(style = it))) },
        optionToString = { when (it) {
            AppSkinGroupStyle.FLAT -> stringResource(R.string.setting_skin_group_flat)
            AppSkinGroupStyle.OUTLINED -> stringResource(R.string.setting_skin_group_outlined)
            AppSkinGroupStyle.INSET -> stringResource(R.string.setting_skin_group_inset)
        } })
    if (groups.style == AppSkinGroupStyle.FLAT) {
        Text(stringResource(R.string.setting_skin_group_flat_hint))
        return
    }
    Select(options = AppSkinDividerStyle.entries, selectedOption = groups.divider,
        onOptionSelected = { onChange(draft.copy(groups = groups.copy(divider = it))) },
        optionToString = { when (it) {
            AppSkinDividerStyle.NONE -> stringResource(R.string.setting_skin_divider_none)
            AppSkinDividerStyle.FULL -> stringResource(R.string.setting_skin_divider_full)
            AppSkinDividerStyle.INSET -> stringResource(R.string.setting_skin_divider_inset)
        } })
    if (groups.divider == AppSkinDividerStyle.INSET) {
        SkinSlider(stringResource(R.string.setting_skin_divider_inset_dp), groups.dividerInsetDp, 0f..72f) { onChange(draft.copy(groups = groups.copy(dividerInsetDp = it))) }
    }
    if (groups.divider != AppSkinDividerStyle.NONE) {
        SkinSlider(stringResource(R.string.setting_skin_divider_width), groups.dividerWidthDp, 0f..3f) { onChange(draft.copy(groups = groups.copy(dividerWidthDp = it))) }
    }
    SkinSlider(stringResource(R.string.setting_skin_container_border), groups.borderWidthDp, 0f..3f) { onChange(draft.copy(groups = groups.copy(borderWidthDp = it))) }
    SkinSlider(stringResource(R.string.setting_skin_container_padding), groups.containerPaddingDp, 0f..16f) { onChange(draft.copy(groups = groups.copy(containerPaddingDp = it))) }
    AppOutlinedTextField(value = groups.containerColorHex.orEmpty(), onValueChange = { raw ->
        onChange(draft.copy(groups = groups.copy(containerColorHex = raw.ifBlank { null })))
    }, label = { Text(stringResource(R.string.setting_skin_container_color_label)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
}

@Composable
private fun designLanguageLabel(language: UiDesignLanguage): String = stringResource(
    when (language) {
        UiDesignLanguage.LEGACY -> R.string.setting_skin_design_language_legacy
        UiDesignLanguage.MATERIAL_YOU -> R.string.setting_skin_design_language_material_you
        UiDesignLanguage.MATERIAL_EXPRESSIVE -> R.string.setting_skin_design_language_material_expressive
        UiDesignLanguage.HYPER_OS -> R.string.setting_skin_design_language_hyper_os
        UiDesignLanguage.IOS -> R.string.setting_skin_design_language_ios
        UiDesignLanguage.MINIMAL -> R.string.setting_skin_design_language_minimal
        UiDesignLanguage.ENGINEERING -> R.string.setting_skin_design_language_engineering
    }
)

@Composable
private fun SkinComponentOverridesControls(
    components: AppSkinComponentOverrides,
    onChange: (AppSkinComponentOverrides) -> Unit,
) {
    Text(stringResource(R.string.setting_skin_components_title), style = MaterialTheme.typography.titleMedium)
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_progress),
        options = ProgressStyle.entries,
        selected = components.progress,
        onSelect = { onChange(components.copy(progress = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ProgressStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ProgressStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ProgressStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_loading),
        options = LoadingStyle.entries,
        selected = components.loading,
        onSelect = { onChange(components.copy(loading = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    LoadingStyle.CLASSIC -> R.string.setting_skin_style_classic
                    LoadingStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    LoadingStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_button),
        options = ButtonStyle.entries,
        selected = components.button,
        onSelect = { onChange(components.copy(button = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ButtonStyle.STANDARD -> R.string.setting_skin_style_standard
                    ButtonStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ButtonStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_segmented),
        options = SegmentedStyle.entries,
        selected = components.segmented,
        onSelect = { onChange(components.copy(segmented = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    SegmentedStyle.CLASSIC -> R.string.setting_skin_style_classic
                    SegmentedStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    SegmentedStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_menu),
        options = MenuStyle.entries,
        selected = components.menu,
        onSelect = { onChange(components.copy(menu = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    MenuStyle.CLASSIC -> R.string.setting_skin_style_classic
                    MenuStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    MenuStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_toolbar),
        options = ToolbarStyle.entries,
        selected = components.toolbar,
        onSelect = { onChange(components.copy(toolbar = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ToolbarStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ToolbarStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ToolbarStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_icon_badge),
        options = IconBadgeStyle.entries,
        selected = components.iconBadge,
        onSelect = { onChange(components.copy(iconBadge = it)) },
        optionLabel = {
            stringResource(
                when (it) {
                    IconBadgeStyle.NONE -> R.string.setting_skin_icon_badge_none
                    IconBadgeStyle.TONAL_TILE -> R.string.setting_skin_icon_badge_tonal_tile
                    IconBadgeStyle.EXPRESSIVE_SHAPE -> R.string.setting_skin_icon_badge_expressive
                }
            )
        },
    )
}

@Composable
private fun <T> ComponentOverrideSelect(
    label: String,
    options: List<T>,
    selected: T?,
    onSelect: (T?) -> Unit,
    optionLabel: @Composable (T) -> String,
) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Select(
        options = listOf<T?>(null) + options,
        selectedOption = selected,
        onOptionSelected = onSelect,
        optionToString = { item ->
            if (item == null) stringResource(R.string.setting_skin_component_follow)
            else optionLabel(item)
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
