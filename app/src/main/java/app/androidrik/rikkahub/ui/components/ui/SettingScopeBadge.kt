package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.ConfigValueSource

/** SPEC IA-RoundA §1.3：统一作用域徽标枚举（只说明“改谁”，不重复 Switch 的开/关状态）。 */
enum class SettingScopeKind(val labelRes: Int) {
    INHERITED(R.string.session_control_source_inherited),
    SESSION_OVERRIDE(R.string.session_control_source_override),
    SESSION_LOCAL(R.string.setting_scope_session_local),
    ASSISTANT(R.string.chat_config_sheet_scope_assistant),
    GLOBAL(R.string.setting_scope_global),
    MODEL_BUILTIN_GLOBAL(R.string.setting_scope_model_builtin_global),
    ;

    companion object {
        fun fromConfigSource(source: ConfigValueSource): SettingScopeKind = when (source) {
            ConfigValueSource.INHERITED -> INHERITED
            ConfigValueSource.OVERRIDE -> SESSION_OVERRIDE
        }
    }
}

/**
 * 非点击徽标：非 FilterChip（避免读屏播报为可切换控件），单行省略，
 * 放在 `supportingContent` 的 Column/Row 内使用。
 */
@Composable
fun SettingScopeBadge(kind: SettingScopeKind, modifier: Modifier = Modifier) {
    Surface(
        shape = appSkinRoundedShape(8f),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(kind.labelRes),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
