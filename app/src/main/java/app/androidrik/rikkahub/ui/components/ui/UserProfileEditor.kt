package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01

/** Trims surrounding whitespace so blank nicknames collapse to empty and use the localized default. */
fun normalizeUserNicknameInput(raw: String): String = raw.trim()

/** Resolves the display label for the user identity, falling back to [defaultName] when blank. */
fun resolveDisplayUserNickname(userNickname: String, defaultName: String): String =
    userNickname.trim().ifEmpty { defaultName }

/** List-item leading avatar matching [AppSkinListItemIcon] sizing inside settings groups. */
@Composable
fun UserProfileLeadingAvatar(
    name: String,
    avatar: Avatar,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tile = LocalAppSkin.current.skin.shapes.iconTile
    val sizeDp = if (tile != null || LocalComponentStyle.current.iconBadge != IconBadgeStyle.NONE) {
        (tile?.sizeDp ?: 40f).dp
    } else {
        28.dp
    }
    UIAvatar(
        name = name,
        value = avatar,
        onClick = onClick,
        modifier = modifier.size(sizeDp),
    )
}

/**
 * Shared bottom sheet for editing the global user nickname and avatar across Settings and Classic Drawer.
 */
@Composable
fun UserProfileEditSheet(
    visible: Boolean,
    currentNickname: String,
    currentAvatar: Avatar,
    onDismiss: () -> Unit,
    onSaveNickname: (String) -> Unit,
    onUpdateAvatar: (Avatar) -> Unit,
) {
    if (!visible) return

    var draftNickname by remember { mutableStateOf(currentNickname) }
    val defaultName = stringResource(R.string.user_default_name)

    AppModalBottomSheet(onDismissRequest = onDismiss) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.user_profile_edit_title),
                style = MaterialTheme.typography.titleLarge,
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UIAvatar(
                    name = resolveDisplayUserNickname(draftNickname, defaultName),
                    value = currentAvatar,
                    onUpdate = onUpdateAvatar,
                    modifier = Modifier.size(76.dp),
                )
                Text(
                    text = stringResource(R.string.user_profile_avatar_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AppOutlinedTextField(
                value = draftNickname,
                onValueChange = { draftNickname = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.user_profile_nickname_label)) },
                placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) },
                supportingText = { Text(stringResource(R.string.user_profile_nickname_hint)) },
                trailingIcon = if (draftNickname.isNotEmpty()) {
                    {
                        IconButton(onClick = { draftNickname = "" }) {
                            Icon(
                                imageVector = HugeIcons.Cancel01,
                                contentDescription = stringResource(R.string.user_profile_clear_nickname),
                            )
                        }
                    }
                } else {
                    null
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                AppTextButton(onClick = dismiss) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
                Button(
                    onClick = {
                        onSaveNickname(normalizeUserNicknameInput(draftNickname))
                        dismiss()
                    },
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            }
        }
    }
}
