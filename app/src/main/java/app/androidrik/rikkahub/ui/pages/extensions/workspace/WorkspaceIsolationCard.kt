package app.androidrik.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.workspace.IsolatedWorkspaceTask

@Composable
internal fun WorkspaceIsolationCard(
    tasks: List<IsolatedWorkspaceTask>, busy: Boolean, message: String?, preview: String?,
    canCreate: Boolean, onCreate: () -> Unit, onPreview: (String) -> Unit,
    onMerge: (String) -> Unit, onRecover: (String) -> Unit, onDiscard: (String) -> Unit,
    onTerminal: (String) -> Unit, onDismissPreview: () -> Unit,
) {
    var confirmation by remember { mutableStateOf<Pair<IsolatedWorkspaceTask, String>?>(null) }
    Card(modifier = Modifier.fillMaxWidth(), colors = app.androidrik.rikkahub.ui.theme.CustomColors.cardColorsOnSurfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.workspace_isolation_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.workspace_isolation_desc), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.workspace_isolation_no_git), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.workspace_isolation_no_backup), style = MaterialTheme.typography.bodySmall)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onCreate, enabled = canCreate && !busy) { Text(stringResource(R.string.workspace_isolation_create)) }
            if (!canCreate) Text(stringResource(R.string.workspace_isolation_need_rootfs), style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            for (task in tasks) {
                HorizontalDivider()
                val active = task.state == IsolatedWorkspaceTask.ACTIVE
                val recovery = task.state == IsolatedWorkspaceTask.RECOVERY_REQUIRED
                val state = stringResource(when (task.state) {
                    IsolatedWorkspaceTask.ACTIVE -> R.string.workspace_isolation_state_active
                    IsolatedWorkspaceTask.MERGED -> R.string.workspace_isolation_state_merged
                    IsolatedWorkspaceTask.RECOVERY_REQUIRED -> R.string.workspace_isolation_state_recovery
                    else -> R.string.workspace_isolation_state_incomplete
                })
                Text("${task.name} · $state", style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(task.id, style = MaterialTheme.typography.labelSmall) }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onPreview(task.id) }, enabled = !busy && task.state != IsolatedWorkspaceTask.INITIALIZING) { Text(stringResource(R.string.workspace_isolation_view_diff)) }
                    TextButton(onClick = { onTerminal(task.id) }, enabled = active && !busy) { Text(stringResource(R.string.workspace_isolation_terminal)) }
                    TextButton(onClick = { confirmation = task to "merge" }, enabled = active && !busy) { Text(stringResource(R.string.workspace_isolation_merge)) }
                    if (recovery) TextButton(onClick = { confirmation = task to "recover" }, enabled = !busy) { Text(stringResource(R.string.workspace_isolation_recover)) }
                    TextButton(onClick = { confirmation = task to "discard" }, enabled = !busy && !recovery) { Text(stringResource(R.string.workspace_isolation_discard)) }
                }
            }
        }
    }
    confirmation?.let { (task, action) ->
        val title = stringResource(when (action) {
            "merge" -> R.string.workspace_isolation_merge_title
            "recover" -> R.string.workspace_isolation_recover_title
            else -> R.string.workspace_isolation_discard_title
        })
        AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(title) },
            text = { Text(when (action) {
                "merge" -> stringResource(R.string.workspace_isolation_merge_desc, task.name)
                "recover" -> stringResource(R.string.workspace_isolation_recover_desc)
                else -> stringResource(R.string.workspace_isolation_discard_desc, task.name)
            }) },
            confirmButton = { TextButton(onClick = {
                confirmation = null
                when (action) { "merge" -> onMerge(task.id); "recover" -> onRecover(task.id); else -> onDiscard(task.id) }
            }) { Text(stringResource(R.string.confirm)) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.cancel)) } })
    }
    preview?.let {
        AlertDialog(onDismissRequest = onDismissPreview, title = { Text(stringResource(R.string.workspace_isolation_diff_title)) },
            text = { SelectionContainer {
                Text(it, modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = onDismissPreview) { Text(stringResource(R.string.close)) } })
    }
}
