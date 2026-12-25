package app.androidrik.rikkahub.ui.pages.setting

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.AvatarFrameParams
import app.androidrik.rikkahub.data.datastore.AvatarFrameStyle
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtCustomStyle
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtStyle
import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.data.files.FileUtils
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.drawAvatarFrameParams
import app.androidrik.rikkahub.ui.theme.toComposeColorOrNull
import java.io.File

@Composable
internal fun SchemeDeleteDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setting_personalization_scheme_delete_title)) },
        text = { Text(stringResource(R.string.setting_personalization_scheme_delete_message, name)) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringResource(R.string.setting_personalization_scheme_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
internal fun AvatarFrameSchemePreview(params: AvatarFrameParams) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Canvas(modifier = Modifier.size(32.dp)) {
        drawAvatarFrameParams(params, primary, tertiary)
    }
}

@Composable
internal fun CotSchemePreview(style: ChainOfThoughtCustomStyle) {
    val container = style.containerColorHex.toComposeColorOrNull()
        ?: MaterialTheme.colorScheme.surfaceContainerLow
    val accent = style.accentColorHex.toComposeColorOrNull() ?: MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.size(32.dp)) {
        drawRoundRect(color = container, size = size, cornerRadius = CornerRadius(6.dp.toPx()))
        drawLine(
            color = accent,
            start = Offset(7.dp.toPx(), 7.dp.toPx()),
            end = Offset(7.dp.toPx(), size.height - 7.dp.toPx()),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

internal val CustomFontMimeTypesUI = arrayOf(
    "font/*",
    "application/x-font-ttf",
    "application/x-font-otf",
    "application/vnd.ms-opentype",
    "application/octet-stream",
    "*/*",
)

private val CustomFontExtensionsUI = setOf("ttf", "otf", "ttc")

internal data class ImportedChatFontUI(
    val relativePath: String,
    val displayName: String,
)

@Composable
internal fun ChatFontFamily.labelUI(): String = when (this) {
    ChatFontFamily.DEFAULT -> stringResource(R.string.setting_display_page_chat_font_family_default)
    ChatFontFamily.SERIF -> stringResource(R.string.setting_display_page_chat_font_family_serif)
    ChatFontFamily.MONOSPACE -> stringResource(R.string.setting_display_page_chat_font_family_monospace)
    ChatFontFamily.CUSTOM -> stringResource(R.string.setting_display_page_chat_font_family_custom)
}

internal fun ChatFontFamily.toFontFamilyUI(customFontFamily: FontFamily): FontFamily = when (this) {
    ChatFontFamily.DEFAULT -> FontFamily.Default
    ChatFontFamily.SERIF -> FontFamily.Serif
    ChatFontFamily.MONOSPACE -> FontFamily.Monospace
    ChatFontFamily.CUSTOM -> customFontFamily
}

internal fun importCustomChatFontInternal(context: Context, uri: Uri): ImportedChatFontUI {
    val displayName = FileUtils.getFileNameFromUri(context, uri)?.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.setting_display_page_custom_font_title)
    val extension = displayName.substringAfterLast('.', "")
        .lowercase()
        .takeIf { it in CustomFontExtensionsUI }
        ?: "ttf"
    val fontDir = File(context.filesDir, FileFolders.FONTS).apply { mkdirs() }
    val targetFile = File(fontDir, "chat_font.${System.currentTimeMillis()}.$extension")
    val tempFile = File(fontDir, "chat_font_import.tmp")

    try {
        tempFile.delete()
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: error(context.getString(R.string.setting_font_open_failed))

        runCatching {
            Typeface.createFromFile(tempFile)
        }.onFailure { error ->
            throw IllegalArgumentException(context.getString(R.string.setting_font_invalid), error)
        }

        replaceCustomChatFontInternal(context, fontDir, tempFile, targetFile)
    } catch (error: Throwable) {
        tempFile.delete()
        throw error
    }

    val relativePath = FileUtils.getRelativePathInFilesDir(context.filesDir, targetFile)
        ?: "${FileFolders.FONTS}/${targetFile.name}"
    return ImportedChatFontUI(relativePath = relativePath, displayName = displayName)
}

private fun replaceCustomChatFontInternal(context: Context, fontDir: File, tempFile: File, targetFile: File) {
    val existingFiles = fontDir.listFiles { file ->
        file.isFile && file.name.startsWith("chat_font.") && file != tempFile
    }?.toList().orEmpty()
    val backups = existingFiles.map { file ->
        file to File(fontDir, "previous_${file.name}").also { it.delete() }
    }

    try {
        backups.forEach { (file, backup) ->
            check(file.renameTo(backup)) { context.getString(R.string.setting_font_replace_failed) }
        }
        check(tempFile.renameTo(targetFile)) { context.getString(R.string.setting_font_save_failed) }
        backups.forEach { (_, backup) -> backup.delete() }
    } catch (error: Throwable) {
        tempFile.delete()
        backups.forEach { (file, backup) ->
            if (!file.exists() && backup.exists()) {
                backup.renameTo(file)
            }
        }
        throw error
    }
}

internal fun deleteCustomChatFontInternal(context: Context, relativePath: String) {
    val filesDir = runCatching { context.filesDir.canonicalFile }.getOrNull() ?: return
    val fontFile = runCatching { File(filesDir, relativePath).canonicalFile }.getOrNull() ?: return
    if (fontFile.path.startsWith("${filesDir.path}${File.separator}")) {
        fontFile.delete()
    }
}

@Composable
internal fun avatarFrameLabel(style: AvatarFrameStyle): String = stringResource(
    when (style) {
        AvatarFrameStyle.NONE -> R.string.setting_display_page_avatar_frame_none
        AvatarFrameStyle.RING -> R.string.setting_display_page_avatar_frame_ring
        AvatarFrameStyle.GRADIENT -> R.string.setting_display_page_avatar_frame_gradient
        AvatarFrameStyle.DOUBLE -> R.string.setting_display_page_avatar_frame_double
        AvatarFrameStyle.DASHED -> R.string.setting_display_page_avatar_frame_dashed
        AvatarFrameStyle.GLOW -> R.string.setting_display_page_avatar_frame_glow
        AvatarFrameStyle.CUSTOM_IMAGE -> R.string.setting_display_page_avatar_frame_image
        AvatarFrameStyle.CUSTOM_PARAMS -> R.string.setting_display_page_avatar_frame_custom
    }
)

@Composable
internal fun cotStyleLabel(style: ChainOfThoughtStyle): String = stringResource(
    when (style) {
        ChainOfThoughtStyle.CARD -> R.string.setting_display_page_cot_style_card
        ChainOfThoughtStyle.QUOTE -> R.string.setting_display_page_cot_style_quote
        ChainOfThoughtStyle.MINIMAL -> R.string.setting_display_page_cot_style_minimal
        ChainOfThoughtStyle.CUSTOM -> R.string.setting_display_page_cot_style_custom
    }
)
