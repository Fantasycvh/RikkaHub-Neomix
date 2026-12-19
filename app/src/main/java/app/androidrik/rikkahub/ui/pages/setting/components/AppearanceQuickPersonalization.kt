package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import app.androidrik.rikkahub.ui.components.ui.AppSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.builtinSkinChatLink
import app.androidrik.rikkahub.data.model.AppSkinMotion
import app.androidrik.rikkahub.data.model.AppSkinSpacing
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.theme.AppSkinPreset
import app.androidrik.rikkahub.ui.theme.ChatAppearancePreset
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.effectiveChatPresetId

private val COMPACT_DENSITY_SPACING = AppSkinSpacing(
    pageDp = 6f,
    sectionDp = 10f,
    groupItemDp = 1f,
    formHorizontalDp = 12f,
    formVerticalDp = 8f,
    formGapDp = 8f,
)

private val STANDARD_DENSITY_SPACING = AppSkinSpacing()

private val SPACIOUS_DENSITY_SPACING = AppSkinSpacing(
    pageDp = 14f,
    sectionDp = 24f,
    groupItemDp = 4f,
    formHorizontalDp = 18f,
    formVerticalDp = 16f,
    formGapDp = 14f,
)

private enum class DensityPresetOption { FOLLOW, COMPACT, STANDARD, SPACIOUS }
private enum class MotionPresetOption { FOLLOW, STANDARD, EXPRESSIVE, REDUCED }

@Composable
internal fun AppearanceQuickPersonalizationSection(
    settings: Settings,
    display: DisplaySetting,
    resolved: ResolvedAppSkin,
    presets: List<AppSkinPreset>,
    chatPresets: List<ChatAppearancePreset>,
    onUpdateDisplay: ((DisplaySetting) -> DisplaySetting) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = LocalNavController.current
    val skinName = presets.firstOrNull { it.id == display.appSkinId }?.localizedName()
        ?: stringResource(R.string.app_skin_builtin_default)
    val hasChatLink = builtinSkinChatLink.containsKey(display.appSkinId)
    val effectiveChatId = effectiveChatPresetId(display)
    val chatSchemeName = chatPresets.firstOrNull { it.id == effectiveChatId }?.localizedName()

    val colorStatus = when {
        resolved.skin.palette != null && !display.appSkinOverrides.ignoreSkinPalette ->
            resolved.skin.palette.name.ifBlank { skinName }
        settings.dynamicColor && settings.dynamicColorSeedColor != null ->
            stringResource(R.string.setting_personalization_color_custom_seed)
        settings.dynamicColor ->
            stringResource(R.string.setting_personalization_color_dynamic)
        else ->
            stringResource(R.string.setting_personalization_color_preset)
    }

    val selectedDensity = when (display.appSkinOverrides.spacing) {
        null -> DensityPresetOption.FOLLOW
        COMPACT_DENSITY_SPACING -> DensityPresetOption.COMPACT
        STANDARD_DENSITY_SPACING -> DensityPresetOption.STANDARD
        SPACIOUS_DENSITY_SPACING -> DensityPresetOption.SPACIOUS
        else -> null
    }
    val selectedMotion = when (display.appSkinOverrides.motion) {
        null -> MotionPresetOption.FOLLOW
        AppSkinMotion.STANDARD -> MotionPresetOption.STANDARD
        AppSkinMotion.EXPRESSIVE -> MotionPresetOption.EXPRESSIVE
        AppSkinMotion.REDUCED -> MotionPresetOption.REDUCED
        AppSkinMotion.TOKENS -> null
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_personalization_dimensions_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )

        // Dimension 2: Color Theme
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setting_personalization_color_title),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = colorStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppTextButton(onClick = { navController.navigate(Screen.SettingTheme) }) {
                Text(stringResource(R.string.setting_personalization_color_manage))
            }
        }

        val hasPalette = display.appSkinOverrides.palette != null ||
            presets.any { it.id == display.appSkinId && it.skin.palette != null }
        if (hasPalette) {
            val active = !display.appSkinOverrides.ignoreSkinPalette
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    value = active,
                    role = Role.Switch,
                    onValueChange = { enabled ->
                        onUpdateDisplay { current ->
                            current.copy(appSkinOverrides = current.appSkinOverrides.copy(ignoreSkinPalette = !enabled))
                        }
                    },
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_personalization_color_skin_palette),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                AppSwitch(checked = active, onCheckedChange = null)
            }
        }

        // Dimension 3: Layout Density
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.setting_personalization_density_title),
                style = MaterialTheme.typography.bodyMedium,
            )
            SegmentedPill(
                options = DensityPresetOption.entries,
                selectedOption = selectedDensity,
                onOptionSelected = { option ->
                    val spacing = when (option) {
                        DensityPresetOption.FOLLOW -> null
                        DensityPresetOption.COMPACT -> COMPACT_DENSITY_SPACING
                        DensityPresetOption.STANDARD -> STANDARD_DENSITY_SPACING
                        DensityPresetOption.SPACIOUS -> SPACIOUS_DENSITY_SPACING
                    }
                    onUpdateDisplay { current ->
                        current.copy(appSkinOverrides = current.appSkinOverrides.copy(spacing = spacing))
                    }
                },
                optionToString = { option ->
                    stringResource(
                        when (option) {
                            DensityPresetOption.FOLLOW -> R.string.setting_personalization_density_follow
                            DensityPresetOption.COMPACT -> R.string.setting_personalization_density_compact
                            DensityPresetOption.STANDARD -> R.string.setting_personalization_density_standard
                            DensityPresetOption.SPACIOUS -> R.string.setting_personalization_density_spacious
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Dimension 4: Motion Preference
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.setting_personalization_motion_title),
                style = MaterialTheme.typography.bodyMedium,
            )
            SegmentedPill(
                options = MotionPresetOption.entries,
                selectedOption = selectedMotion,
                onOptionSelected = { option ->
                    val motion = when (option) {
                        MotionPresetOption.FOLLOW -> null
                        MotionPresetOption.STANDARD -> AppSkinMotion.STANDARD
                        MotionPresetOption.EXPRESSIVE -> AppSkinMotion.EXPRESSIVE
                        MotionPresetOption.REDUCED -> AppSkinMotion.REDUCED
                    }
                    onUpdateDisplay { current ->
                        current.copy(appSkinOverrides = current.appSkinOverrides.copy(motion = motion))
                    }
                },
                optionToString = { option ->
                    stringResource(
                        when (option) {
                            MotionPresetOption.FOLLOW -> R.string.setting_personalization_motion_follow
                            MotionPresetOption.STANDARD -> R.string.setting_personalization_motion_standard
                            MotionPresetOption.EXPRESSIVE -> R.string.setting_personalization_motion_expressive
                            MotionPresetOption.REDUCED -> R.string.setting_personalization_motion_reduced
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Dimension 5: Chat Appearance
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setting_personalization_chat_title),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val summary = when {
                    hasChatLink && !display.chatAppearanceDetached ->
                        stringResource(R.string.setting_personalization_chat_following) +
                            (chatSchemeName?.let { " · $it" } ?: " ($skinName)")
                    else ->
                        stringResource(R.string.setting_personalization_chat_independent) +
                            (chatSchemeName?.let { " · $it" } ?: "")
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (hasChatLink) {
                AppTextButton(
                    onClick = {
                        onUpdateDisplay { current ->
                            if (current.chatAppearanceDetached) {
                                current.copy(chatAppearanceDetached = false)
                            } else {
                                current.copy(
                                    chatAppearanceDetached = true,
                                    chatAppearancePresetId = effectiveChatId ?: current.chatAppearancePresetId,
                                )
                            }
                        }
                    }
                ) {
                    Text(
                        stringResource(
                            if (display.chatAppearanceDetached) R.string.setting_chat_appearance_follow_skin
                            else R.string.setting_chat_appearance_detach_skin
                        )
                    )
                }
            }
        }
    }
}
