package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Codesandbox
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.androidrik.rikkahub.data.model.withBoundWorkspaces
import app.androidrik.rikkahub.ui.components.ui.AppSwitch
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.boundWorkspaces
import app.androidrik.rikkahub.ui.pages.extensions.workspace.statusLabel

@Composable
internal fun WorkspaceSelectContent(
    assistant: Assistant,
    workspaces: List<WorkspaceEntity>,
    onSelect: (Assistant) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selection by remember(assistant.id, assistant.workspaceId, assistant.extraWorkspaceIds) {
        mutableStateOf(assistant)
    }
    val selected = selection.boundWorkspaces(workspaces)
    val (remotes, locals) = workspaces.partition { it.isRemote() }
    val selectedRemotes = selected.filter { it.isRemote() }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.workspace_local_section), style = MaterialTheme.typography.labelLarge)
            WorkspaceSelectRow(
                title = stringResource(R.string.workspace_no_local),
                selected = selected.none { !it.isRemote() },
                onClick = { selection = assistant.withBoundWorkspaces(selectedRemotes) },
            )
            locals.forEach { workspace ->
                WorkspaceSelectRow(
                    title = workspace.name,
                    status = workspace.statusLabel(),
                    selected = workspace in selected,
                    onClick = { selection = assistant.withBoundWorkspaces(listOf(workspace) + selectedRemotes) },
                )
            }
            if (remotes.isNotEmpty()) {
                Text(stringResource(R.string.workspace_remote_section), style = MaterialTheme.typography.labelLarge)
                remotes.forEach { workspace ->
                    val checked = workspace in selected
                    WorkspaceSelectRow(
                        title = workspace.name,
                        status = if (workspace.id == selection.workspaceId?.toString()) {
                            stringResource(R.string.workspace_primary_label) + " · " + workspace.statusLabel()
                        } else workspace.statusLabel(),
                        selected = checked,
                        remote = true,
                        onClick = {
                            selection = assistant.withBoundWorkspaces(if (checked) selected - workspace else selected + workspace)
                        },
                    )
                }
            }
        }
        Button(
            onClick = { onSelect(assistant.withBoundWorkspaces(selected)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.confirm)) }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        // 管理工作区
        ListItem(
            leadingContent = {
                Icon(HugeIcons.Codesandbox, contentDescription = null)
            },
            headlineContent = {
                Text(stringResource(R.string.workspace_manage))
            },
            trailingContent = {
                Icon(
                    imageVector = HugeIcons.ArrowRight01,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier
                .clip(MaterialTheme.shapes.large)
                .clickable { onManage() },
        )
    }
}

@Composable
internal fun WorkspaceSelectSheet(
    assistant: Assistant,
    workspaces: List<WorkspaceEntity>,
    onSelect: (Assistant) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.workspace_select),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(vertical = 8.dp),
            )

            WorkspaceSelectContent(
                assistant = assistant,
                workspaces = workspaces,
                onSelect = onSelect,
                onManage = onManage,
            )
        }
    }
}

@Composable
private fun WorkspaceSelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    status: String? = null,
    remote: Boolean = false,
) {
    ListItem(
        leadingContent = {
            Icon(HugeIcons.Codesandbox, contentDescription = null)
        },
        headlineContent = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = status?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            if (remote) AppSwitch(checked = selected, onCheckedChange = null)
            else RadioButton(selected = selected, onClick = null)
        },
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                Color.Transparent
            }
        ),
        modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .then(
                if (remote) Modifier.toggleable(selected, role = Role.Switch) { onClick() }
                else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
            ),
    )
}
