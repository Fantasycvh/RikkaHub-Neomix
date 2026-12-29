package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.context.LocalToaster
import com.dokar.sonner.ToastType
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Comment01
import me.rerere.hugeicons.stroke.SlidersHorizontal

@Composable
internal fun GroupChatControls(
    conversation: Conversation, group: GroupChatConfig, assistants: List<Assistant>, busy: Boolean,
    onChange: (GroupChatConfig) -> Unit, onReply: (Uuid) -> Unit, onManage: () -> Unit,
    onParameters: () -> Unit = {},
    onCompress: () -> Unit = {},
    planLocked: Boolean = false,
    onMemory: () -> Unit = {},
    onCapabilities: () -> Unit = {},
    onWorkspace: () -> Unit = {},
) {
    var choosingReplyOrder by remember { mutableStateOf(false) }
    var discussionSheetMode by remember { mutableStateOf<GroupReplyMode?>(null) }
    var showGroupConfigSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val unnamedAssistant = stringResource(R.string.group_sheet_unnamed_assistant)
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    group.members.forEach { member ->
                        val actual = assistants.find { it.id == member.assistantId }
                        FilterChip(
                            selected = group.selectedSpeakerId == member.assistantId,
                            enabled = !planLocked && actual != null,
                            onClick = { onChange(group.copy(selectedSpeakerId = member.assistantId)) },
                            label = { Text(actual?.name?.ifBlank { member.name } ?: stringResource(R.string.group_chats_member_deleted, member.name)) },
                        )
                    }
                }
                IconButton(
                    enabled = !busy,
                    onClick = { onReply(group.selectedSpeakerId) },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.Comment01,
                        contentDescription = stringResource(R.string.group_controls_prompt_speak),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = group.replyMode == GroupReplyMode.SELECTED,
                        enabled = !planLocked,
                        onClick = { onChange(group.copy(replyMode = GroupReplyMode.SELECTED)) },
                        label = { Text(stringResource(R.string.group_controls_reply_selected)) },
                    )
                    FilterChip(
                        selected = group.replyMode == GroupReplyMode.IN_ORDER,
                        enabled = !planLocked,
                        onClick = { onChange(group.copy(replyMode = GroupReplyMode.IN_ORDER)) },
                        label = { Text(stringResource(R.string.group_controls_reply_in_order)) },
                    )
                    FilterChip(
                        selected = group.replyMode == GroupReplyMode.CUSTOM,
                        enabled = !planLocked,
                        onClick = { choosingReplyOrder = true },
                        label = { Text(stringResource(R.string.group_controls_reply_custom)) },
                        modifier = Modifier.testTag("group_reply_custom"),
                    )
                    FilterChip(
                        selected = group.replyMode == GroupReplyMode.ROUND_ROBIN,
                        enabled = !planLocked,
                        onClick = { discussionSheetMode = GroupReplyMode.ROUND_ROBIN },
                        label = { Text(stringResource(R.string.group_controls_reply_round_robin)) },
                        modifier = Modifier.testTag("group_reply_round_robin"),
                    )
                    FilterChip(
                        selected = group.replyMode == GroupReplyMode.MODERATED,
                        enabled = !planLocked,
                        onClick = { discussionSheetMode = GroupReplyMode.MODERATED },
                        label = { Text(stringResource(R.string.group_controls_reply_moderated)) },
                        modifier = Modifier.testTag("group_reply_moderated"),
                    )
                }
                IconButton(
                    onClick = { showGroupConfigSheet = true },
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("group_config_open"),
                ) {
                    Box {
                        Icon(
                            imageVector = HugeIcons.SlidersHorizontal,
                            contentDescription = stringResource(R.string.group_config_sheet_title),
                            modifier = Modifier.size(20.dp),
                        )
                        if (hasGroupConfigOverrides(group)) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }

            if (group.replyMode == GroupReplyMode.CUSTOM) {
                val planNames = group.replyPlan().joinToString(" → ") { id ->
                    val fallbackName = group.members.first { it.assistantId == id }.name
                    assistants.find { it.id == id }?.name?.ifBlank { unnamedAssistant }
                        ?: context.getString(R.string.group_controls_deleted_member_suffix, fallbackName)
                }
                Text(
                    text = stringResource(R.string.group_controls_next_send_prefix, planNames),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("group_reply_order_summary"),
                )
            }
            if (group.replyMode == GroupReplyMode.ROUND_ROBIN || group.replyMode == GroupReplyMode.MODERATED) {
                val d = group.discussion
                val b = d.budget
                val budgetText = stringResource(
                    R.string.group_controls_budget_summary,
                    b.maxTurns,
                    b.maxRequests,
                    formatCompactTokens(b.maxTotalTokens),
                    b.maxDurationSeconds,
                )
                val summaryText = if (group.replyMode == GroupReplyMode.ROUND_ROBIN) {
                    val names = d.effectiveParticipants(group.members).joinToString(" → ") { id ->
                        val fallbackName = group.members.first { it.assistantId == id }.name
                        assistants.find { it.id == id }?.name?.ifBlank { unnamedAssistant }
                            ?: context.getString(R.string.group_controls_deleted_member_suffix, fallbackName)
                    }
                    stringResource(
                        R.string.group_controls_round_robin_summary,
                        d.roundRobinCycles,
                        names,
                        budgetText,
                    )
                } else {
                    val modId = d.effectiveModeratorId(group.members)
                    val fallbackName = group.members.first { it.assistantId == modId }.name
                    val modName = assistants.find { it.id == modId }?.name?.ifBlank { unnamedAssistant }
                        ?: stringResource(R.string.group_controls_deleted_member_suffix, fallbackName)
                    val modFlags = buildList {
                        add(
                            stringResource(
                                if (d.moderatorCanSpeak) R.string.group_controls_moderator_can_speak
                                else R.string.group_controls_moderator_route_only
                            )
                        )
                        if (d.moderatorClosingSummary) {
                            add(stringResource(R.string.group_controls_moderator_closing_summary))
                        }
                    }.joinToString("·")
                    stringResource(
                        R.string.group_controls_moderated_summary,
                        modName,
                        modFlags,
                        budgetText,
                    )
                }
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("group_discussion_summary"),
                )
            }
            if (busy) {
                Text(
                    text = stringResource(R.string.group_controls_busy_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (showGroupConfigSheet) {
        GroupConfigSheet(
            conversation = conversation,
            group = group,
            assistants = assistants,
            busy = busy,
            onManage = onManage,
            onParameters = onParameters,
            onMemory = onMemory,
            onCapabilities = onCapabilities,
            onWorkspace = onWorkspace,
            onCompress = onCompress,
            onDismiss = { showGroupConfigSheet = false },
        )
    }
    if (choosingReplyOrder) GroupReplyOrderSheet(group, assistants,
        onDismiss = { choosingReplyOrder = false }, onSave = { order ->
            onChange(group.copy(replyMode = GroupReplyMode.CUSTOM, replyOrder = order))
            choosingReplyOrder = false
        }, locked = planLocked)
    discussionSheetMode?.let { targetMode ->
        GroupDiscussionSheet(
            group = group,
            assistants = assistants,
            initialMode = targetMode,
            onDismiss = { discussionSheetMode = null },
            onSave = { mode, discussion ->
                onChange(group.copy(replyMode = mode, discussion = discussion))
                discussionSheetMode = null
            },
            locked = planLocked,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupChatSheet(
    assistants: List<Assistant>, initial: GroupChatConfig?,
    onDismiss: () -> Unit, onSave: suspend (String, GroupChatConfig) -> Unit,
    initialTitle: String = "",
    onDelete: (suspend () -> Unit)? = null,
    templates: List<GroupChatTemplate> = emptyList(),
    onSaveTemplate: (suspend (String, GroupChatConfig) -> Unit)? = null,
    onRenameTemplate: (suspend (Uuid, String) -> Unit)? = null,
    onDeleteTemplate: (suspend (Uuid) -> Unit)? = null,
) {
    val title = rememberTextFieldState(initialTitle)
    var selected by remember { mutableStateOf(initial?.members?.map { it.assistantId }.orEmpty().filter { id -> assistants.any { it.id == id } }) }
    var appliedTemplate by remember { mutableStateOf<GroupChatTemplate?>(null) }
    var showManageTemplates by remember { mutableStateOf(false) }
    var showSaveTemplate by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val unnamedAssistant = stringResource(R.string.group_sheet_unnamed_assistant)
    val deletedAssistant = stringResource(R.string.group_sheet_deleted_assistant)
    val saveFailedMsg = stringResource(R.string.group_sheet_save_failed)
    val deleteFailedMsg = stringResource(R.string.group_chats_action_failed)
    val unnamedGroup = stringResource(R.string.group_chats_unnamed)
    val insufficientMembersMsg = stringResource(R.string.group_template_insufficient_members)
    val templateSavedMsg = stringResource(R.string.group_template_saved_toast)
    if (confirmDelete && onDelete != null) {
        val displayTitle = resolveGroupDeleteConfirmTitle(
            editedTitle = title.text.toString(),
            initialTitle = initialTitle,
            fallbackUnnamed = unnamedGroup,
        )
        AlertDialog(
            onDismissRequest = { if (!saving) confirmDelete = false },
            title = { Text(stringResource(R.string.group_chats_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.group_chats_delete_confirm_message,
                        displayTitle,
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        confirmDelete = false
                        saving = true
                        scope.launch {
                            try {
                                onDelete()
                                onDismiss()
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message ?: deleteFailedMsg
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.chat_page_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (initial == null) R.string.chat_topbar_new_group else R.string.group_sheet_edit_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.group_sheet_desc), style = MaterialTheme.typography.bodySmall)
            if (initial == null) {
                GroupTemplateStrip(
                    templates = templates,
                    enabled = !saving,
                    appliedTemplateName = appliedTemplate?.name,
                    onApply = { template ->
                        val validIds = template.memberIds.distinct().filter { id -> assistants.any { it.id == id } }
                        selected = validIds
                        appliedTemplate = template
                        error = if (validIds.size < 2) insufficientMembersMsg else null
                    },
                    onManage = { showManageTemplates = true },
                )
            }
            OutlinedTextField(state = title, label = { Text(stringResource(if (initial == null) R.string.group_sheet_name_optional else R.string.group_sheet_name_label)) }, modifier = Modifier.fillMaxWidth().testTag("group_title"))
            selected.forEachIndexed { index, id ->
                val member = assistants.find { it.id == id }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}. ${member?.name?.ifBlank { unnamedAssistant } ?: deletedAssistant}", Modifier.weight(1f).padding(vertical = 12.dp))
                    TextButton(enabled = !saving && index > 0, onClick = {
                        selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) }
                    }) { Text(stringResource(R.string.group_sheet_move_up)) }
                    TextButton(enabled = !saving, onClick = { selected = selected - id }) { Text(stringResource(R.string.group_sheet_remove)) }
                }
            }
            assistants.filter { it.id !in selected }.forEach { assistant ->
                TextButton(enabled = !saving && selected.size < 8, onClick = { selected = selected + assistant.id }) {
                    Text("＋ ${assistant.name.ifBlank { unnamedAssistant }}")
                }
            }
            if (assistants.size < 2) Text(stringResource(R.string.group_sheet_need_two_assistants), color = MaterialTheme.colorScheme.tertiary)
            if (initial?.members?.any { member -> assistants.none { it.id == member.assistantId } } == true)
                Text(stringResource(R.string.group_sheet_deleted_member_hint), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving && selected.size in 2..8, onClick = {
                saving = true
                scope.launch {
                    try {
                        val members = selected.map { id ->
                            val name = assistants.first { it.id == id }.name.ifBlank { unnamedAssistant }
                            initial?.members?.find { it.assistantId == id }?.copy(name = name) ?: GroupChatMember(id, name)
                        }
                        val nextConfig = when {
                            initial != null -> initial.withMembers(members)
                            appliedTemplate != null -> appliedTemplate!!.applyToSelection(assistants, selected, unnamedAssistant)
                            else -> GroupChatConfig(members)
                        }
                        onSave(title.text.toString(), nextConfig)
                        onDismiss()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: saveFailedMsg }
                    finally { saving = false }
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(
                        when {
                            saving -> R.string.group_sheet_saving
                            initial == null -> R.string.group_sheet_create_button
                            else -> R.string.common_save
                        }
                    )
                )
            }
            if (initial != null && onSaveTemplate != null) {
                OutlinedButton(
                    enabled = !saving && selected.size in 2..8,
                    onClick = { showSaveTemplate = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.group_template_save_button))
                }
            }
            if (initial != null && onDelete != null) {
                OutlinedButton(
                    enabled = !saving,
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().testTag("group_sheet_delete"),
                ) {
                    Text(stringResource(R.string.group_sheet_delete_button))
                }
            }
        }
    }
    if (showManageTemplates) {
        ManageGroupTemplatesDialog(
            templates = templates,
            onRename = onRenameTemplate,
            onDelete = if (onDeleteTemplate != null) {
                { templateId ->
                    onDeleteTemplate(templateId)
                    if (appliedTemplate?.id == templateId) appliedTemplate = null
                }
            } else null,
            onDismiss = { showManageTemplates = false },
        )
    }
    if (showSaveTemplate && initial != null && onSaveTemplate != null) {
        SaveGroupTemplateDialog(
            initialName = title.text.toString(),
            onSave = { templateName ->
                val members = selected.map { id ->
                    val name = assistants.first { it.id == id }.name.ifBlank { unnamedAssistant }
                    initial.members.find { it.assistantId == id }?.copy(name = name) ?: GroupChatMember(id, name)
                }
                onSaveTemplate(templateName, initial.withMembers(members))
                toaster.show(templateSavedMsg, type = ToastType.Success)
            },
            onDismiss = { showSaveTemplate = false },
        )
    }
}

internal fun resolveGroupDeleteConfirmTitle(
    editedTitle: String,
    initialTitle: String,
    fallbackUnnamed: String,
): String = editedTitle.trim().ifBlank { initialTitle.trim() }.ifBlank { fallbackUnnamed }
