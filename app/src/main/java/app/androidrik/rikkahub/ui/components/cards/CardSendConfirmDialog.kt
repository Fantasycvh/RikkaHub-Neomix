package app.androidrik.rikkahub.ui.components.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R

/**
 * Confirmation sheet for `window.RikkaCard.requestSend(...)` / `/send` (package 4 §7.2).
 *
 * The card never sends on its own: the user sees the source card, the full (scrollable) text
 * and chooses cancel / fill the input / send. Sending without this confirmation is impossible
 * by construction — the dispatcher only forwards the request here.
 */
@Composable
internal fun CardSendConfirmDialog(
    cardTitle: String,
    text: String,
    onDismiss: () -> Unit,
    onFillInput: () -> Unit,
    onConfirmSend: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.card_send_confirm_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.card_send_confirm_source, cardTitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = text, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = stringResource(R.string.card_send_confirm_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirmSend) {
                Text(stringResource(R.string.card_send_confirm_send))
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = onFillInput) {
                    Text(stringResource(R.string.card_send_confirm_fill_input))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
