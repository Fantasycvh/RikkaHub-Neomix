package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.GroupChatConfig
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupReplyOrderSheet(
    group: GroupChatConfig, assistants: List<Assistant>, onDismiss: () -> Unit,
    onSave: (List<Uuid>) -> Unit, locked: Boolean,
) {
    var selected by rememberSaveable { mutableStateOf(group.replyOrder.ifEmpty { group.replyPlan() }.map { it.toString() }) }
    val ids = selected.map { Uuid.parse(it) }
    val valid = ids.isNotEmpty() && ids.all { id -> group.members.any { it.assistantId == id } && assistants.any { it.id == id } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_reply_order_sheet"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.grp_reply_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_reply_desc))
            selected.forEachIndexed { index, raw ->
                key(raw) {
                    val id = Uuid.parse(raw)
                    val member = group.members.find { it.assistantId == id }
                    val actual = assistants.find { it.id == id }
                    val name = actual?.name?.ifBlank { stringResource(R.string.group_unnamed_assistant) }
                        ?: stringResource(
                            R.string.group_member_deleted,
                            member?.name ?: stringResource(R.string.group_removed_member),
                        )
                    Column(Modifier.fillMaxWidth()) {
                        Text("${index + 1}. $name", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(enabled = !locked && index > 0, modifier = Modifier.testTag("group_order_up_$id"), onClick = {
                                selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }) { Text(stringResource(R.string.grp_reply_move_up)) }
                            TextButton(enabled = !locked && index < selected.lastIndex, modifier = Modifier.testTag("group_order_down_$id"), onClick = {
                                selected = selected.toMutableList().apply { add(index + 1, removeAt(index)) }
                            }) { Text(stringResource(R.string.grp_reply_move_down)) }
                            TextButton(enabled = !locked, modifier = Modifier.testTag("group_order_remove_$id"), onClick = { selected = selected - raw }) { Text(stringResource(R.string.grp_reply_remove)) }
                        }
                    }
                }
            }
            group.members.filter { it.assistantId !in ids }.forEach { member ->
                val actual = assistants.find { it.id == member.assistantId }
                TextButton(enabled = !locked && actual != null, modifier = Modifier.testTag("group_order_add_${member.assistantId}"),
                    onClick = { selected = selected + member.assistantId.toString() }) {
                    val name = actual?.name?.ifBlank { member.name }
                        ?: stringResource(R.string.group_member_deleted, member.name)
                    Text("＋ $name")
                }
            }
            if (!valid) Text(stringResource(R.string.grp_reply_empty_error), color = MaterialTheme.colorScheme.error)
            Button(enabled = !locked && valid, onClick = { onSave(ids) },
                modifier = Modifier.fillMaxWidth().testTag("group_order_save")) { Text(stringResource(R.string.grp_reply_apply)) }
        }
    }
}
