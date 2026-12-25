package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.BackgroundEffectType
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.LiquidGlassReadabilityMode
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.model.AppSkin
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.theme.chatInputFloatingPill
import app.androidrik.rikkahub.ui.theme.topBarMode
import app.androidrik.rikkahub.ui.theme.withChatInputFloatingPill
import app.androidrik.rikkahub.ui.theme.withTopBarMode

/**
 * 模糊、液态玻璃、输入栏浮动胶囊与顶栏样式等纯视觉开关组（自 `SettingPreferencesGeneralPage` 迁至 `SettingPreferencesUIPage`）。
 */
@Composable
internal fun SettingUiGlassSection(
    displaySetting: DisplaySetting,
    skin: AppSkin,
    advancedExpanded: Boolean,
    onAdvancedExpandedChange: (Boolean) -> Unit,
    advancedHighlighted: Boolean,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassAdvancedTitle = stringResource(R.string.setting_general_input_glass_advanced_title)
    val glassAdvancedHint = stringResource(R.string.setting_general_input_glass_advanced_hint)

    CardGroup(
        modifier = modifier.padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_ui_glass_section_title)) },
    ) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_blur_effect_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_blur_effect_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.enableBlurEffect,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { it.copy(enableBlurEffect = enabled) }
                    },
                )
            },
        )
        if (displaySetting.enableBlurEffect) {
            item {
                EffectTypePill(
                    selected = displaySetting.inputEffectType,
                    onSelect = { effectType ->
                        onUpdateDisplaySetting { it.copy(inputEffectType = effectType) }
                    },
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.setting_display_page_chat_input_interaction_mode_title))
                Text(
                    text = stringResource(R.string.setting_display_page_chat_input_interaction_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SegmentedPill(
                    options = ChatInputInteractionMode.entries,
                    selectedOption = displaySetting.chatInputInteractionMode,
                    onOptionSelected = { mode ->
                        onUpdateDisplaySetting { it.copy(chatInputInteractionMode = mode) }
                    },
                    optionToString = { mode ->
                        when (mode) {
                            ChatInputInteractionMode.STANDARD -> stringResource(R.string.setting_display_page_chat_input_mode_standard)
                            ChatInputInteractionMode.HUB_RING -> stringResource(R.string.setting_display_page_chat_input_mode_hub_ring)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_display_page_hub_ring_double_tap_title)) },
                supportingContent = { Text(stringResource(R.string.setting_display_page_hub_ring_double_tap_desc)) },
                trailingContent = {
                    Switch(
                        checked = displaySetting.hubRingDoubleTapEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateDisplaySetting { it.copy(hubRingDoubleTapEnabled = enabled) }
                        },
                    )
                },
            )
        }
        advancedGroup(
            title = glassAdvancedTitle,
            hint = glassAdvancedHint,
            expanded = advancedExpanded,
            onToggle = onAdvancedExpandedChange,
            highlighted = advancedHighlighted,
        ) {
            val floatingPillActive = skin.chatInputFloatingPill(displaySetting)
            item(
                headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_pill_title)) },
                supportingContent = { Text(stringResource(R.string.setting_display_page_chat_input_pill_desc)) },
                trailingContent = {
                    Switch(
                        checked = floatingPillActive,
                        onCheckedChange = { enabled ->
                            onUpdateDisplaySetting { it.withChatInputFloatingPill(enabled) }
                        },
                    )
                },
            )
            if (floatingPillActive) {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_icon_fade_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_chat_input_icon_fade_desc)) },
                    trailingContent = {
                        Switch(
                            checked = displaySetting.chatInputIconFade,
                            onCheckedChange = { enabled ->
                                onUpdateDisplaySetting { it.copy(chatInputIconFade = enabled) }
                            },
                        )
                    },
                )
            }
            item(
                headlineContent = { Text(stringResource(R.string.setting_display_page_enable_glass_theme_title)) },
                supportingContent = { Text(stringResource(R.string.setting_display_page_enable_glass_theme_desc)) },
                trailingContent = {
                    Switch(
                        checked = displaySetting.enableGlassTheme,
                        onCheckedChange = { enabled ->
                            onUpdateDisplaySetting { it.copy(enableGlassTheme = enabled) }
                        },
                    )
                },
            )
            if (displaySetting.enableGlassTheme) {
                item {
                    EffectTypePill(
                        selected = displaySetting.listGlassEffectType,
                        onSelect = { effectType ->
                            onUpdateDisplaySetting { it.copy(listGlassEffectType = effectType) }
                        },
                    )
                }
            }
            item(
                headlineContent = { Text(stringResource(R.string.setting_display_page_enable_top_bar_blur_title)) },
                supportingContent = { Text(stringResource(R.string.setting_display_page_enable_top_bar_blur_desc)) },
                trailingContent = {
                    Switch(
                        checked = displaySetting.enableTopBarBlur,
                        onCheckedChange = { enabled ->
                            onUpdateDisplaySetting { it.copy(enableTopBarBlur = enabled) }
                        },
                    )
                },
            )
            if (displaySetting.enableTopBarBlur) {
                item {
                    EffectTypePill(
                        selected = displaySetting.topBarEffectType,
                        onSelect = { effectType ->
                            onUpdateDisplaySetting { it.copy(topBarEffectType = effectType) }
                        },
                    )
                }
            }
            item(
                headlineContent = { Text(stringResource(R.string.setting_display_page_enable_page_glass_theme_title)) },
                supportingContent = { Text(stringResource(R.string.setting_display_page_enable_page_glass_theme_desc)) },
                trailingContent = {
                    Switch(
                        checked = displaySetting.enablePageGlassTheme,
                        onCheckedChange = { enabled ->
                            onUpdateDisplaySetting { it.copy(enablePageGlassTheme = enabled) }
                        },
                    )
                },
            )
            if (displaySetting.enablePageGlassTheme) {
                item {
                    EffectTypePill(
                        selected = displaySetting.pageGlassEffectType,
                        onSelect = { effectType ->
                            onUpdateDisplaySetting { it.copy(pageGlassEffectType = effectType) }
                        },
                    )
                }
            }
            if (displaySetting.enableTopBarBlur) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.setting_display_page_top_bar_style_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SegmentedPill(
                            options = TopBarChromeStyle.entries,
                            selectedOption = skin.topBarMode(displaySetting),
                            onOptionSelected = { mode ->
                                onUpdateDisplaySetting { it.withTopBarMode(mode) }
                            },
                            optionToString = { style ->
                                when (style) {
                                    TopBarChromeStyle.FULL_BAR -> stringResource(R.string.setting_display_page_top_bar_style_full_bar)
                                    TopBarChromeStyle.CAPSULES -> stringResource(R.string.setting_display_page_top_bar_style_capsules)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (displaySetting.enableBlurEffect || displaySetting.enableGlassTheme || displaySetting.enableTopBarBlur) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.setting_display_page_liquid_glass_readability_title))
                        Text(
                            text = stringResource(R.string.setting_display_page_liquid_glass_readability_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SegmentedPill(
                            options = LiquidGlassReadabilityMode.entries,
                            selectedOption = displaySetting.liquidGlassReadabilityMode,
                            onOptionSelected = { mode ->
                                onUpdateDisplaySetting { it.copy(liquidGlassReadabilityMode = mode) }
                            },
                            optionToString = { mode ->
                                when (mode) {
                                    LiquidGlassReadabilityMode.AUTO -> stringResource(R.string.setting_display_page_liquid_glass_readability_auto)
                                    LiquidGlassReadabilityMode.STABLE_CONTENT -> stringResource(R.string.setting_display_page_liquid_glass_readability_stable)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** 单处消费点（输入栏 / 顶栏 / 列表玻璃层）的方案二选一：模糊 / 液态玻璃。 */
@Composable
private fun EffectTypePill(selected: BackgroundEffectType, onSelect: (BackgroundEffectType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setting_display_page_background_effect_type))
        SegmentedPill(
            options = BackgroundEffectType.entries,
            selectedOption = selected,
            onOptionSelected = onSelect,
            optionToString = { type ->
                when (type) {
                    BackgroundEffectType.BLUR -> stringResource(R.string.setting_display_page_background_effect_blur)
                    BackgroundEffectType.GLASS -> stringResource(R.string.setting_display_page_background_effect_glass)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
