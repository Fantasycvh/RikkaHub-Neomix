package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.AppSkinRegistry
import app.androidrik.rikkahub.ui.theme.SkinTrialController

/** Show reversible palette controls for the applied selection once any trial has ended. */
@Composable
internal fun SkinPaletteOverrideBanner(
    settings: Settings,
    onDisableSkinPalette: () -> Unit,
    onRestoreSkinPalette: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trial by SkinTrialController.shared.trial.collectAsState()
    if (trial != null) return
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    val basePreset = skins.firstOrNull { it.id == settings.displaySetting.appSkinId }
    val skinName = basePreset?.localizedName() ?: stringResource(R.string.setting_chat_appearance_custom)

    val overrides = settings.displaySetting.appSkinOverrides
    val hasPalette = overrides.palette != null || basePreset?.skin?.palette != null
    if (hasPalette && !overrides.ignoreSkinPalette) {
        Surface(
            shape = appSkinRoundedShape(16f),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_theme_skin_palette_banner_title, skinName),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.setting_theme_skin_palette_banner_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                AppButton(onClick = onDisableSkinPalette) {
                    Text(stringResource(R.string.setting_theme_skin_palette_use_theme_action))
                }
            }
        }
    } else if (hasPalette && overrides.ignoreSkinPalette) {
        Surface(
            shape = appSkinRoundedShape(14f),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_theme_skin_palette_disabled_notice, skinName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                AppTextButton(onClick = onRestoreSkinPalette) {
                    Text(stringResource(R.string.setting_theme_skin_palette_restore_action))
                }
            }
        }
    }
}
