package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ui.*
import app.androidrik.rikkahub.ui.theme.AppSkinTheme
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.resolveColors
import app.androidrik.rikkahub.ui.theme.JetbrainsMono

@Composable
fun EmbeddedSkinControls(draft: AppSkin, onChange: (AppSkin) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    AppOutlinedButton(onClick = { editing = true }, modifier = Modifier.testTag("embedded_skin_open")) {
        Text(stringResource(R.string.setting_embedded_skin_title))
    }
    if (editing) EmbeddedSkinEditor(draft, onSave = { onChange(draft.copy(embedded = it)); editing = false },
        onDismiss = { editing = false })
}

@Composable
internal fun EmbeddedSkinEditor(skin: AppSkin, onSave: (AppSkinEmbedded) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(skin.embedded) }
    val web = draft.web
    val terminal = draft.terminal
    val canvas = draft.canvas
    val valid = listOf(web.backgroundHex, web.foregroundHex, web.accentHex, terminal.foregroundHex,
        terminal.backgroundHex, terminal.cursorHex, canvas.workspaceHex, canvas.selectionHex, canvas.newPaperHex)
        .all { isSkinEmbeddedColor(it.orEmpty()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_embedded_skin_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.setting_embedded_skin_intro))
            Row { Text(stringResource(R.string.setting_embedded_web_follow), Modifier.weight(1f)); Switch(web.enabled,
                { draft = draft.copy(web = web.copy(enabled = it)) }) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_web_bg), stringResource(R.string.embedded_hint_web_bg), web.backgroundHex) { draft = draft.copy(web = web.copy(backgroundHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_web_fg), stringResource(R.string.embedded_hint_web_fg), web.foregroundHex) { draft = draft.copy(web = web.copy(foregroundHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_web_accent), stringResource(R.string.embedded_hint_web_accent), web.accentHex) { draft = draft.copy(web = web.copy(accentHex = it)) }
            Text(stringResource(R.string.setting_embedded_web_hint))
            HorizontalDivider()
            Row { Text(stringResource(R.string.setting_embedded_terminal_follow), Modifier.weight(1f)); Switch(terminal.followAppColors,
                { draft = draft.copy(terminal = terminal.copy(followAppColors = it)) }) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_terminal_fg), stringResource(R.string.embedded_hint_terminal_fg), terminal.foregroundHex) { draft = draft.copy(terminal = terminal.copy(foregroundHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_terminal_bg), stringResource(R.string.embedded_hint_terminal_bg), terminal.backgroundHex) { draft = draft.copy(terminal = terminal.copy(backgroundHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_terminal_cursor), stringResource(R.string.embedded_hint_terminal_cursor), terminal.cursorHex) { draft = draft.copy(terminal = terminal.copy(cursorHex = it)) }
            val termSizeLabel = stringResource(R.string.setting_embedded_terminal_font_size, terminal.fontSizeSp.toInt())
            Text(termSizeLabel)
            Slider(terminal.fontSizeSp, { draft = draft.copy(terminal = terminal.copy(fontSizeSp = it)) }, valueRange = 8f..24f,
                modifier = Modifier.semantics { contentDescription = termSizeLabel })
            Text(stringResource(R.string.setting_embedded_terminal_hint))
            HorizontalDivider()
            EmbeddedColorField(stringResource(R.string.setting_embedded_canvas_workspace), stringResource(R.string.embedded_hint_canvas_workspace), canvas.workspaceHex) { draft = draft.copy(canvas = canvas.copy(workspaceHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_canvas_selection), stringResource(R.string.embedded_hint_canvas_selection), canvas.selectionHex) { draft = draft.copy(canvas = canvas.copy(selectionHex = it)) }
            EmbeddedColorField(stringResource(R.string.setting_embedded_canvas_paper), stringResource(R.string.embedded_hint_canvas_paper), canvas.newPaperHex) { draft = draft.copy(canvas = canvas.copy(newPaperHex = it)) }
            Text(stringResource(R.string.setting_embedded_canvas_hint))
            if (valid) AppSkinTheme(ResolvedAppSkin(skin.copy(embedded = draft.normalized())), MaterialTheme.colorScheme) {
                val colors = terminal.normalized().resolveColors(MaterialTheme.colorScheme)
                Surface(color = androidx.compose.ui.graphics.Color(colors.background), shape = MaterialTheme.shapes.medium) {
                    Text("$ echo skin\nskin", Modifier.fillMaxWidth().padding(16.dp),
                        color = androidx.compose.ui.graphics.Color(colors.foreground),
                        fontFamily = JetbrainsMono, fontSize = appSkinTextSize(terminal.fontSizeSp.sp))
                }
            }
            Row {
                AppTextButton(onClick = { draft = AppSkinEmbedded() }) { Text(stringResource(R.string.setting_embedded_reset_group)) }
                AppTextButton(onClick = onDismiss, modifier = Modifier.testTag("embedded_skin_cancel")) { Text(stringResource(R.string.common_cancel)) }
                AppButton(enabled = valid, onClick = { onSave(draft.normalized()) },
                    modifier = Modifier.testTag("embedded_skin_save")) { Text(stringResource(R.string.setting_embedded_apply_draft)) }
            }
        }
    }
}

@Composable
private fun EmbeddedColorField(label: String, tagSuffix: String, value: String?, onChange: (String?) -> Unit) {
    AppOutlinedTextField(value.orEmpty(), { onChange(it.takeUnless(String::isEmpty)) },
        label = { Text(label) }, placeholder = { Text(stringResource(R.string.setting_embedded_inherit_placeholder)) }, singleLine = true,
        isError = !isSkinEmbeddedColor(value.orEmpty()), modifier = Modifier.fillMaxWidth().testTag("embedded_$tagSuffix"))
}
