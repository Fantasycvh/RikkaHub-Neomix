package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.coerceUiScale
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.hooks.rememberColorMode
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.theme.AppSkinRegistry
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.hugeicons.stroke.TextFont
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt
import androidx.compose.runtime.CompositionLocalProvider
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

/**
 * Unified Appearance Hub (Round 5 §4.1):
 * consolidates ColorMode, Theme, Skin/Messages, Typography/Scale/Code, and Glass/Interaction.
 */
@Composable
fun SettingAppearancePage(vm: SettingVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val displaySetting = settings.displaySetting
    val appearance = rememberChatAppearance(displaySetting)
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    val skinName = skins.firstOrNull { it.id == displaySetting.appSkinId }?.localizedName()
        ?: stringResource(R.string.app_skin_builtin_default)
    val uiScalePercent = (coerceUiScale(displaySetting.uiScale) * 100f).roundToInt()
    val fontLabel = appearance.typography.family.labelUI()
    var colorMode by rememberColorMode()
    val imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)

    val handle = rememberSettingRevealHost(spec = appearanceHubPageSpec, settings = settings, onSelectTab = { }, onExpandFold = { }, pageTopAnchorId = appearanceHubPageSpec.pageTopAnchorId)
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(
            displaySetting = displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.setting_appearance_title)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { contentPadding ->
            LazyColumn(
                modifier = (Modifier.fillMaxSize()).settingAnchor("SettingAppearance.top"),
                contentPadding = contentPadding + appSkinPagePadding(),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                item(key = "appearance_hero") {
                    CardGroup(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = { Text(stringResource(R.string.setting_page_color_mode)) },
                    ) {
                        item {
                            Column(modifier = Modifier.settingAnchor("appearance_hub.color_mode"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SegmentedPill(
                                    options = ColorMode.entries,
                                    selectedOption = colorMode,
                                    onOptionSelected = { colorMode = it },
                                    optionToString = { mode ->
                                        when (mode) {
                                            ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
                                            ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
                                            ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                AppearanceMiniPreview(
                                    skinName = skinName,
                                    bubbleOpacity = appearance.userBubble.opacity,
                                    assistantBubbleVisible = appearance.assistantBubble.visible,
                                    uiScalePercent = uiScalePercent,
                                )
                            }
                        }
                    }
                }

                item(key = "appearance_subpages") {
                    CardGroup(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = { Text(stringResource(R.string.setting_appearance_section_customize)) },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.SettingTheme) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.Sun01, null) },
                            headlineContent = { Text(stringResource(R.string.setting_appearance_theme_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_page_preferences_theme_desc)) },
                            trailingValue = {
                                CardGroupValueChip(
                                    stringResource(
                                        if (settings.dynamicColor) R.string.setting_preferences_chip_dynamic_color
                                        else R.string.setting_preferences_chip_fixed_theme
                                    ),
                                )
                            },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingAppearanceMessage) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.PaintBoard, null) },
                            headlineContent = { Text(stringResource(R.string.setting_appearance_message_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_appearance_message_desc)) },
                            trailingValue = { CardGroupValueChip(skinName) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingAppearanceTypography) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.TextFont, null) },
                            headlineContent = { Text(stringResource(R.string.setting_appearance_typography_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_appearance_typography_desc)) },
                            trailingValue = { CardGroupValueChip("$fontLabel · $uiScalePercent%") },
                        )
                        item(
                            onClick = { navController.navigate(Screen.SettingAppearanceInteraction) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.Layers01, null) },
                            headlineContent = { Text(stringResource(R.string.setting_appearance_interaction_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_appearance_interaction_desc)) },
                            trailingValue = {
                                CardGroupValueChip(
                                    stringResource(
                                        if (imMode) R.string.setting_appearance_shell_im else R.string.setting_appearance_shell_classic
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceMiniPreview(
    skinName: String,
    bubbleOpacity: Float,
    assistantBubbleVisible: Boolean,
    uiScalePercent: Int,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(appSkinRoundedShape(16f))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.setting_appearance_preview_label, skinName),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$uiScalePercent%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                shape = appSkinRoundedShape(12f),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.alpha(bubbleOpacity.coerceIn(0.35f, 1f)),
            ) {
                Text(
                    text = stringResource(R.string.setting_appearance_preview_user),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (assistantBubbleVisible) {
                Surface(
                    shape = appSkinRoundedShape(12f),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.alpha(bubbleOpacity.coerceIn(0.35f, 1f)),
                ) {
                    Text(
                        text = stringResource(R.string.setting_appearance_preview_assistant),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.setting_appearance_preview_assistant),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}
