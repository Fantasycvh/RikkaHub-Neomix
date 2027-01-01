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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.AvatarFrameParams
import app.androidrik.rikkahub.data.datastore.AvatarFrameScheme
import app.androidrik.rikkahub.data.datastore.AvatarFrameStyle
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtCustomStyle
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtScheme
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.UsageDisplayMode
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.AssistantRoleplayMode
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.withChatAppearance
import app.androidrik.rikkahub.ui.components.ai.useCropLauncher
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.setting.components.AppSkinSettings
import app.androidrik.rikkahub.ui.pages.setting.components.AvatarFrameParamsSheet
import app.androidrik.rikkahub.ui.pages.setting.components.ChainOfThoughtCustomSheet
import app.androidrik.rikkahub.ui.pages.setting.components.ChatAppearanceSettings
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.ChatAppearanceRegistry
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.SkinSelection
import app.androidrik.rikkahub.ui.theme.SkinTrialController
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.resolveChatAppearance
import app.androidrik.rikkahub.utils.plus
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete02
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Appearance Hub subpage: skin, chat appearance, message display, personalization, and usage display.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingAppearanceMessagePage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    val store = koinInject<SettingsStore>()
    val filesManager: FilesManager = koinInject()
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val appearance = rememberChatAppearance(displaySetting)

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

    val inputBackgroundFailedMsg = stringResource(R.string.setting_display_page_input_background_failed)
    val launchInputBackgroundCrop = useCropLauncher(
        onCroppedImageReady = { croppedUri ->
            val saved = filesManager.createBackgroundImage(croppedUri)
            if (saved != null) {
                updateDisplaySetting { current -> current.copy(chatInputBackgroundImage = saved.toString()) }
            } else {
                toaster.show(inputBackgroundFailedMsg, type = ToastType.Error)
            }
        },
    )
    val inputBackgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        launchInputBackgroundCrop(uri)
    }
    val avatarFrameImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val saved = filesManager.createAvatarFrameImage(uri)
        if (saved != null) {
            updateDisplaySetting { current -> current.copy(avatarFrameImagePath = saved.toString()) }
        } else {
            toaster.show(inputBackgroundFailedMsg, type = ToastType.Error)
        }
    }

    var showFrameParamsSheet by remember { mutableStateOf(false) }
    var showCotCustomSheet by remember { mutableStateOf(false) }
    var deletingFrameScheme by remember { mutableStateOf<AvatarFrameScheme?>(null) }
    var deletingCotScheme by remember { mutableStateOf<ChainOfThoughtScheme?>(null) }
    val schemeSavedMsg = stringResource(R.string.setting_personalization_scheme_saved)
    var activeFold by rememberSaveable { mutableStateOf<String?>(null) }
    val generationMotionFoldTitle = stringResource(R.string.setting_appearance_generation_motion_title)
    val genEnabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val genDisabledChip = stringResource(R.string.setting_preferences_chip_disabled)
    val generationMotionFoldHint = buildFoldHint(
        listOf(
            if (displaySetting.enableGenerationSizeAnimation) genEnabledChip else genDisabledChip,
            if (displaySetting.useAppIconStyleLoadingIndicator) genEnabledChip else genDisabledChip,
            if (displaySetting.enableMessageGenerationHapticEffect) genEnabledChip else genDisabledChip,
        ),
        fallback = generationMotionFoldTitle,
    )
    val handle = rememberSettingRevealHost(
        spec = appearanceMessagePageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = appearanceMessagePageSpec.pageTopAnchorId,
    )
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(
        displaySetting = displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_appearance_message_title)) },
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
            val topAnchorModifier = Modifier.settingAnchor("SettingAppearanceMessage.top")
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding + appSkinPagePadding()),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                Column(modifier = topAnchorModifier) {
                    Column(modifier = Modifier.settingAnchor("appearance.skin_section")) {
                        AppSkinSettings(
                            displaySetting,
                            settings = settings,
                            onApply = { target, preview ->
                                val before = displaySetting
                                scope.launch {
                                    try {
                                        SkinTrialController.shared.applyDirect(before, target, preview, update = { transform ->
                                            store.update { it.copy(displaySetting = transform(it.displaySetting)) }
                                        })
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        toaster.show(failure.message.orEmpty(), type = ToastType.Error)
                                    }
                                }
                            },
                            onEdit = { before, after ->
                                updateDisplaySetting { current ->
                                    SkinSelection.from(current).withEdits(before, after).applyTo(current)
                                }
                            },
                            onUpdateDisplay = ::updateDisplaySetting,
                        )
                    }
                }

                Column(modifier = Modifier.settingAnchor("appearance.chat_appearance_section")) {
                    ChatAppearanceSettings(
                        display = displaySetting,
                        appearance = appearance,
                        onSelectPreset = { id ->
                            displaySetting = displaySetting.copy(chatAppearancePresetId = id, chatAppearanceDetached = true)
                            vm.updateSettings { current ->
                                current.copy(displaySetting = current.displaySetting.copy(chatAppearancePresetId = id, chatAppearanceDetached = true))
                            }
                        },
                        onDetachFromSkin = { linkId ->
                            updateDisplaySetting { current ->
                                current.copy(chatAppearanceDetached = true, chatAppearancePresetId = linkId ?: current.chatAppearancePresetId)
                            }
                        },
                        onFollowSkin = { updateDisplaySetting { it.copy(chatAppearanceDetached = false) } },
                        onChange = ::updateAppearance,
                    )
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_message_display_settings)) },
                ) {
                    item(anchorId = "appearance.show_user_avatar", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_user_avatar_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_user_avatar_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showUserAvatar,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showUserAvatar = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.show_assistant_bubble", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_assistant_bubble_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_assistant_bubble_desc)) },
                        trailingContent = {
                            Switch(
                                checked = appearance.assistantBubble.visible,
                                onCheckedChange = { updateAppearance { a -> a.copy(assistantBubble = a.assistantBubble.copy(visible = it)) } },
                            )
                        },
                    )
                    if (appearance.assistantBubble.visible) {
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_split_assistant_bubble_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_split_assistant_bubble_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.splitAssistantBubbleByParagraph,
                                    onCheckedChange = { updateDisplaySetting { current -> current.copy(splitAssistantBubbleByParagraph = it) } },
                                )
                            },
                        )
                    }
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_roleplay_mode_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_roleplay_mode_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.roleplayModeEnabled,
                                onCheckedChange = { enabled ->
                                    updateDisplaySetting { current -> current.copy(roleplayModeEnabled = enabled) }
                                },
                            )
                        },
                    )
                    if (displaySetting.roleplayModeEnabled ||
                        settings.assistants.any { it.roleplayMode == AssistantRoleplayMode.ENABLED }
                    ) {
                        item(
                            headlineContent = {
                                Text(stringResource(R.string.setting_display_page_roleplay_reasoning_bubbles_title))
                            },
                            supportingContent = {
                                Text(stringResource(R.string.setting_display_page_roleplay_reasoning_bubbles_desc))
                            },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.roleplayReasoningBubbles,
                                    onCheckedChange = { enabled ->
                                        updateDisplaySetting { current ->
                                            current.copy(roleplayReasoningBubbles = enabled)
                                        }
                                    },
                                )
                            },
                        )
                    }
                    item(anchorId = "appearance.bubble_opacity", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_bubble_opacity_title)) },
                        supportingContent = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Slider(
                                    value = appearance.userBubble.opacity,
                                    onValueChange = {
                                        updateAppearance { a ->
                                            a.copy(
                                                userBubble = a.userBubble.copy(opacity = it),
                                                assistantBubble = a.assistantBubble.copy(opacity = it),
                                            )
                                        }
                                    },
                                    valueRange = 0f..1.0f,
                                    steps = 8,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(text = "${(appearance.userBubble.opacity * 100).toInt()}%")
                            }
                        },
                    )
                    item(anchorId = "appearance.model_icon", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_list_model_icon_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_chat_list_model_icon_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showModelIcon,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showModelIcon = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.model_name", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_model_name_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_model_name_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showModelName,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showModelName = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.generation_source", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_generation_source_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_generation_source_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showGenerationSource,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showGenerationSource = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.datetime_in_message", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_datetime_in_message_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_datetime_in_message_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showDateTimeInMessage,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showDateTimeInMessage = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.token_usage", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_token_usage_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_token_usage_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showTokenUsage,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showTokenUsage = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.thinking_content", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_thinking_content_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_thinking_content_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showThinkingContent,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(showThinkingContent = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.whole_turn_folding", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_whole_turn_folding_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_whole_turn_folding_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.wholeTurnFolding,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(wholeTurnFolding = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.auto_collapse_thinking", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_auto_collapse_thinking_title)) },
                        supportingContent = {
                            Text(
                                if (displaySetting.wholeTurnFolding) {
                                    stringResource(R.string.setting_display_page_auto_collapse_thinking_taken_over)
                                } else {
                                    stringResource(R.string.setting_display_page_auto_collapse_thinking_desc)
                                }
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.autoCloseThinking,
                                enabled = !displaySetting.wholeTurnFolding,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(autoCloseThinking = it) } },
                            )
                        },
                    )
                    item(anchorId = "appearance.latex_rendering", 
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_latex_rendering_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_latex_rendering_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.enableLatexRendering,
                                onCheckedChange = { updateDisplaySetting { current -> current.copy(enableLatexRendering = it) } },
                            )
                        },
                    )
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    settingAdvancedGroup(
                        title = generationMotionFoldTitle,
                        hint = generationMotionFoldHint,
                        foldId = "appearance.generation_motion",
                        expanded = activeFold == "appearance.generation_motion",
                        onToggle = { open -> activeFold = if (open) "appearance.generation_motion" else null },
                        highlighted = handle.highlightedAnchor.value == "appearance.generation_motion",
                    ) {
                        appearanceGenerationMotionFoldItems(
                            displaySetting = displaySetting,
                            onUpdateDisplaySetting = ::updateDisplaySetting,
                        )
                    }
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_display_page_personalization_title)) },
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_avatar_frame_title)) },
                        trailingValue = { CardGroupValueChip(avatarFrameLabel(displaySetting.avatarFrameStyle)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AvatarFrameStyle.entries.forEach { style ->
                                        FilterChip(
                                            selected = displaySetting.avatarFrameStyle == style,
                                            onClick = {
                                                updateDisplaySetting { current -> current.copy(avatarFrameStyle = style) }
                                                when (style) {
                                                    AvatarFrameStyle.CUSTOM_PARAMS -> showFrameParamsSheet = true
                                                    AvatarFrameStyle.CUSTOM_IMAGE -> avatarFrameImagePicker.launch("image/*")
                                                    else -> Unit
                                                }
                                            },
                                            label = { Text(avatarFrameLabel(style)) },
                                        )
                                    }
                                }
                                if (displaySetting.avatarFrameStyle == AvatarFrameStyle.CUSTOM_IMAGE) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = displaySetting.avatarFrameImagePath
                                                .ifBlank { stringResource(R.string.setting_display_page_input_background_none) },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = { avatarFrameImagePicker.launch("image/*") }) {
                                            Text(stringResource(R.string.setting_display_page_avatar_frame_pick_image))
                                        }
                                        if (displaySetting.avatarFrameImagePath.isNotBlank()) {
                                            TextButton(onClick = {
                                                updateDisplaySetting { current -> current.copy(avatarFrameImagePath = "") }
                                            }) {
                                                Text(stringResource(R.string.setting_display_page_avatar_frame_clear_image))
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_input_background_title)) },
                        supportingContent = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = displaySetting.chatInputBackgroundImage
                                        .ifBlank { stringResource(R.string.setting_display_page_input_background_none) },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { inputBackgroundPicker.launch("image/*") }) {
                                    Text(stringResource(R.string.setting_display_page_input_background_choose))
                                }
                                if (displaySetting.chatInputBackgroundImage.isNotBlank()) {
                                    TextButton(onClick = {
                                        updateDisplaySetting { current -> current.copy(chatInputBackgroundImage = "") }
                                    }) {
                                        Text(stringResource(R.string.setting_display_page_input_background_clear))
                                    }
                                }
                            }
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_cot_style_title)) },
                        trailingValue = { CardGroupValueChip(cotStyleLabel(displaySetting.chainOfThoughtStyle)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SegmentedPill(
                                    options = ChainOfThoughtStyle.entries.toList(),
                                    selectedOption = displaySetting.chainOfThoughtStyle,
                                    onOptionSelected = {
                                        updateDisplaySetting { current -> current.copy(chainOfThoughtStyle = it) }
                                        if (it == ChainOfThoughtStyle.CUSTOM) showCotCustomSheet = true
                                    },
                                    optionToString = { cotStyleLabel(it) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (displaySetting.chainOfThoughtStyle == ChainOfThoughtStyle.CUSTOM) {
                                    TextButton(onClick = { showCotCustomSheet = true }) {
                                        Text(stringResource(R.string.setting_display_page_avatar_frame_edit_params))
                                    }
                                }
                            }
                        },
                    )
                }

                if (settings.avatarFrameSchemes.isNotEmpty()) {
                    CardGroup(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = { Text(stringResource(R.string.setting_display_page_avatar_frame_schemes_title)) },
                    ) {
                        settings.avatarFrameSchemes.forEach { scheme ->
                            item(
                                onClick = {
                                    updateDisplaySetting { current ->
                                        current.copy(avatarFrameStyle = AvatarFrameStyle.CUSTOM_PARAMS, avatarFrameParams = scheme.params)
                                    }
                                },
                                headlineContent = { Text(scheme.name) },
                                leadingContent = { AvatarFrameSchemePreview(scheme.params) },
                                trailingContent = {
                                    IconButton(onClick = { deletingFrameScheme = scheme }) {
                                        Icon(HugeIcons.Delete02, contentDescription = null)
                                    }
                                },
                            )
                        }
                    }
                }

                if (settings.cotStyleSchemes.isNotEmpty()) {
                    CardGroup(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = { Text(stringResource(R.string.setting_display_page_cot_schemes_title)) },
                    ) {
                        settings.cotStyleSchemes.forEach { scheme ->
                            item(
                                onClick = {
                                    updateDisplaySetting { current ->
                                        current.copy(chainOfThoughtStyle = ChainOfThoughtStyle.CUSTOM, chainOfThoughtCustomStyle = scheme.style)
                                    }
                                },
                                headlineContent = { Text(scheme.name) },
                                leadingContent = { CotSchemePreview(scheme.style) },
                                trailingContent = {
                                    IconButton(onClick = { deletingCotScheme = scheme }) {
                                        Icon(HugeIcons.Delete02, contentDescription = null)
                                    }
                                },
                            )
                        }
                    }
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_usage_display_settings)) },
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_usage_mode_title)) },
                        trailingValue = {
                            CardGroupValueChip(
                                when (settings.usageDisplayMode) {
                                    UsageDisplayMode.USED -> stringResource(R.string.setting_provider_page_usage_used)
                                    UsageDisplayMode.REMAINING -> stringResource(R.string.setting_provider_page_usage_remaining)
                                }
                            )
                        },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.setting_display_page_usage_mode_desc))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UsageDisplayMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = settings.usageDisplayMode == mode,
                                            onClick = { vm.updateSettings(settings.copy(usageDisplayMode = mode)) },
                                            label = {
                                                Text(
                                                    when (mode) {
                                                        UsageDisplayMode.USED -> stringResource(R.string.setting_provider_page_usage_used)
                                                        UsageDisplayMode.REMAINING -> stringResource(R.string.setting_provider_page_usage_remaining)
                                                    }
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
        }
        }
    }

    if (showFrameParamsSheet) {
        AvatarFrameParamsSheet(
            params = displaySetting.avatarFrameParams ?: AvatarFrameParams(),
            onSave = {
                updateDisplaySetting { current -> current.copy(avatarFrameParams = it) }
                showFrameParamsSheet = false
            },
            onSaveScheme = { name, params ->
                vm.updateSettings {
                    it.copy(avatarFrameSchemes = it.avatarFrameSchemes + AvatarFrameScheme(name = name, params = params))
                }
                toaster.show(schemeSavedMsg)
            },
            onDismiss = { showFrameParamsSheet = false },
        )
    }

    if (showCotCustomSheet) {
        ChainOfThoughtCustomSheet(
            style = displaySetting.chainOfThoughtCustomStyle ?: ChainOfThoughtCustomStyle(),
            onSave = {
                updateDisplaySetting { current -> current.copy(chainOfThoughtCustomStyle = it) }
                showCotCustomSheet = false
            },
            onSaveScheme = { name, style ->
                vm.updateSettings {
                    it.copy(cotStyleSchemes = it.cotStyleSchemes + ChainOfThoughtScheme(name = name, style = style))
                }
                toaster.show(schemeSavedMsg)
            },
            onDismiss = { showCotCustomSheet = false },
        )
    }

    deletingFrameScheme?.let { scheme ->
        SchemeDeleteDialog(
            name = scheme.name,
            onConfirm = {
                vm.updateSettings { s -> s.copy(avatarFrameSchemes = s.avatarFrameSchemes.filterNot { it.id == scheme.id }) }
                deletingFrameScheme = null
            },
            onDismiss = { deletingFrameScheme = null },
        )
    }

    deletingCotScheme?.let { scheme ->
        SchemeDeleteDialog(
            name = scheme.name,
            onConfirm = {
                vm.updateSettings { s -> s.copy(cotStyleSchemes = s.cotStyleSchemes.filterNot { it.id == scheme.id }) }
                deletingCotScheme = null
            },
            onDismiss = { deletingCotScheme = null },
        )
    }
}
