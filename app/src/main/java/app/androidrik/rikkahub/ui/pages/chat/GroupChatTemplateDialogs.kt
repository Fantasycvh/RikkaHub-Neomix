package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.GroupChatTemplate
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01

@Composable
internal fun GroupTemplateStrip(
    templates: List<GroupChatTemplate>,
    enabled: Boolean,
    appliedTemplateName: String?,
    onApply: (GroupChatTemplate) -> Unit,
    onManage: () -> Unit,
) {
    if (templates.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.group_template_section_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = enabled, onClick = onManage) {
                Text(stringResource(R.string.group_template_manage))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            templates.forEach { template ->
                AssistChip(
                    enabled = enabled,
                    onClick = { onApply(template) },
                    label = { Text(template.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        if (!appliedTemplateName.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.group_template_applied_notice, appliedTemplateName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SaveGroupTemplateDialog(
    initialName: String,
    onSave: suspend (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val nameState = rememberTextFieldState(initialName.trim())
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val saveFailedMsg = stringResource(R.string.group_sheet_save_failed)

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.group_template_save_title)) },
        text = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.group_template_save_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.group_template_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && nameState.text.isNotBlank(),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            onSave(nameState.text.toString().trim())
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: saveFailedMsg
                        } finally {
                            saving = false
                        }
                    }
                },
            ) {
                Text(stringResource(if (saving) R.string.group_sheet_saving else R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun ManageGroupTemplatesDialog(
    templates: List<GroupChatTemplate>,
    onRename: (suspend (Uuid, String) -> Unit)?,
    onDelete: (suspend (Uuid) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var renamingTarget by remember { mutableStateOf<GroupChatTemplate?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val actionFailedMsg = stringResource(R.string.group_chats_action_failed)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.group_template_manage_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (templates.isEmpty()) {
                    Text(
                        text = stringResource(R.string.group_template_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    templates.forEach { template ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = template.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.group_controls_member_count, template.memberIds.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (onRename != null) {
                                IconButton(
                                    enabled = !busy,
                                    onClick = { renamingTarget = template },
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.PencilEdit01,
                                        contentDescription = stringResource(R.string.group_template_rename),
                                    )
                                }
                            }
                            if (onDelete != null) {
                                IconButton(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        error = null
                                        scope.launch {
                                            try {
                                                onDelete(template.id)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                error = failure.message ?: actionFailedMsg
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.Delete01,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.confirm))
            }
        },
    )

    renamingTarget?.let { target ->
        RenameGroupTemplateDialog(
            initialName = target.name,
            onRename = { newName ->
                onRename?.invoke(target.id, newName)
            },
            onDismiss = { renamingTarget = null },
        )
    }
}

@Composable
private fun RenameGroupTemplateDialog(
    initialName: String,
    onRename: suspend (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val nameState = rememberTextFieldState(initialName)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val saveFailedMsg = stringResource(R.string.group_sheet_save_failed)

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.group_template_rename_title)) },
        text = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.group_template_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && nameState.text.isNotBlank(),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            onRename(nameState.text.toString().trim())
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: saveFailedMsg
                        } finally {
                            saving = false
                        }
                    }
                },
            ) {
                Text(stringResource(if (saving) R.string.group_sheet_saving else R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
