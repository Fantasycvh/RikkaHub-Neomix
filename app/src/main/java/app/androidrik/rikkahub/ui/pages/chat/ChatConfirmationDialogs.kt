package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.ComposerCredentialDetector
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton

@Composable
internal fun ChatBranchDeleteDialog(
    pruneCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_page_delete)) },
        text = {
            Text(stringResource(R.string.chat_delete_branch_confirm, pruneCount))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun ChatCredentialConfirmationDialog(
    warning: ComposerCredentialDetector.Warning,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val kindLabels = warning.kinds.map { kind ->
        stringResource(
            when (kind) {
                ComposerCredentialDetector.Kind.PRIVATE_KEY -> R.string.chat_credential_kind_private_key
                ComposerCredentialDetector.Kind.REGISTERED_CREDENTIAL -> R.string.chat_credential_kind_registered
                ComposerCredentialDetector.Kind.API_KEY -> R.string.chat_credential_kind_api_key
                ComposerCredentialDetector.Kind.TOKEN -> R.string.chat_credential_kind_token
                ComposerCredentialDetector.Kind.BEARER_TOKEN -> R.string.chat_credential_kind_bearer
            }
        )
    }.joinToString(", ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_credential_warning_title)) },
        text = {
            Text(
                stringResource(
                    R.string.chat_credential_warning_desc,
                    warning.totalCount,
                    kindLabels,
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.chat_credential_warning_send_anyway),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
