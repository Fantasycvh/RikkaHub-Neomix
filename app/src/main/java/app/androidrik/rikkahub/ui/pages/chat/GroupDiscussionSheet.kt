package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.*
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupDiscussionSheet(
    group: GroupChatConfig,
    assistants: List<Assistant>,
    initialMode: GroupReplyMode,
    onDismiss: () -> Unit,
    onSave: (GroupReplyMode, GroupDiscussionConfig) -> Unit,
    locked: Boolean,
) {
    val startMode = if (initialMode == GroupReplyMode.MODERATED) GroupReplyMode.MODERATED else GroupReplyMode.ROUND_ROBIN
    var mode by rememberSaveable { mutableStateOf(startMode) }
    val initialDiscussion = group.discussion
    val defaultModerator = initialDiscussion.moderatorId
        ?.takeIf { id -> group.members.any { it.assistantId == id } && assistants.any { it.id == id } }
        ?: group.members.firstOrNull { member -> assistants.any { it.id == member.assistantId } }?.assistantId
        ?: group.members.first().assistantId
    var moderatorIdText by rememberSaveable { mutableStateOf(defaultModerator.toString()) }
    var moderatorCanSpeak by rememberSaveable { mutableStateOf(initialDiscussion.moderatorCanSpeak) }
    var moderatorClosingSummary by rememberSaveable { mutableStateOf(initialDiscussion.moderatorClosingSummary) }
    var participants by rememberSaveable {
        mutableStateOf(
            initialDiscussion.participants.ifEmpty { group.members.map { it.assistantId } }
                .map { it.toString() }
        )
    }

    val cyclesState = rememberTextFieldState(initialDiscussion.roundRobinCycles.toString())
    val maxTurnsState = rememberTextFieldState(initialDiscussion.budget.maxTurns.toString())
    val maxRequestsState = rememberTextFieldState(initialDiscussion.budget.maxRequests.toString())
    val maxTokensState = rememberTextFieldState(initialDiscussion.budget.maxTotalTokens.toString())
    val maxDurationState = rememberTextFieldState(initialDiscussion.budget.maxDurationSeconds.toString())

    val parsedModeratorId = runCatching { Uuid.parse(moderatorIdText) }.getOrNull()
    val parsedParticipants = participants.mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
    val allMemberIds = group.members.map { it.assistantId }
    val effectiveParticipantsToSave = if (parsedParticipants == allMemberIds) emptyList() else parsedParticipants

    val cycles = cyclesState.text.toString().trim().toIntOrNull()
    val maxTurns = maxTurnsState.text.toString().trim().toIntOrNull()
    val maxRequests = maxRequestsState.text.toString().trim().toIntOrNull()
    val maxTokens = maxTokensState.text.toString().trim().toIntOrNull()
    val maxDuration = maxDurationState.text.toString().trim().toIntOrNull()

    val candidateConfig = if (cycles != null && maxTurns != null && maxRequests != null && maxTokens != null && maxDuration != null) {
        GroupDiscussionConfig(
            moderatorId = if (mode == GroupReplyMode.MODERATED) parsedModeratorId else initialDiscussion.moderatorId,
            moderatorCanSpeak = moderatorCanSpeak,
            moderatorClosingSummary = moderatorClosingSummary,
            roundRobinCycles = cycles,
            participants = effectiveParticipantsToSave,
            maxConsecutiveSameSpeaker = initialDiscussion.maxConsecutiveSameSpeaker,
            budget = GroupDiscussionBudget(
                maxTurns = maxTurns,
                maxRequests = maxRequests,
                maxTotalTokens = maxTokens,
                maxDurationSeconds = maxDuration,
            ),
        )
    } else null

    val validationError = when {
        cycles == null -> stringResource(R.string.grp_disc_error_cycles, GROUP_DISCUSSION_MIN_CYCLES, GROUP_DISCUSSION_MAX_CYCLES)
        maxTurns == null -> stringResource(R.string.grp_disc_error_turns, GROUP_DISCUSSION_MIN_TURNS, GROUP_DISCUSSION_MAX_TURNS)
        maxRequests == null -> stringResource(R.string.grp_disc_error_requests, GROUP_DISCUSSION_MIN_REQUESTS, GROUP_DISCUSSION_MAX_REQUESTS)
        maxTokens == null -> stringResource(R.string.grp_disc_error_tokens, GROUP_DISCUSSION_MIN_TOKENS, GROUP_DISCUSSION_MAX_TOKENS)
        maxDuration == null -> stringResource(
            R.string.grp_disc_error_duration,
            GROUP_DISCUSSION_MIN_DURATION_SECONDS,
            GROUP_DISCUSSION_MAX_DURATION_SECONDS,
        )
        parsedParticipants.isEmpty() -> stringResource(R.string.grp_disc_error_no_members)
        parsedParticipants.any { id -> assistants.none { it.id == id } } -> stringResource(R.string.grp_disc_error_deleted_members)
        mode == GroupReplyMode.MODERATED && (parsedModeratorId == null || assistants.none { it.id == parsedModeratorId }) ->
            stringResource(R.string.grp_disc_error_moderator)
        else -> candidateConfig?.validationError(group.members, mode)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .testTag("group_discussion_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.grp_disc_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.grp_disc_intro),
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = mode == GroupReplyMode.ROUND_ROBIN,
                    enabled = !locked,
                    onClick = { mode = GroupReplyMode.ROUND_ROBIN },
                    label = { Text(stringResource(R.string.grp_disc_mode_round_robin)) },
                    modifier = Modifier.testTag("group_discussion_mode_round_robin"),
                )
                FilterChip(
                    selected = mode == GroupReplyMode.MODERATED,
                    enabled = !locked,
                    onClick = { mode = GroupReplyMode.MODERATED },
                    label = { Text(stringResource(R.string.grp_disc_mode_moderated)) },
                    modifier = Modifier.testTag("group_discussion_mode_moderated"),
                )
            }

            if (mode == GroupReplyMode.ROUND_ROBIN) {
                Text(
                    stringResource(R.string.grp_disc_round_robin_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    state = cyclesState,
                    enabled = !locked,
                    label = { Text(stringResource(R.string.grp_disc_cycles_label, GROUP_DISCUSSION_MIN_CYCLES, GROUP_DISCUSSION_MAX_CYCLES)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("group_discussion_cycles"),
                )
            } else {
                Text(
                    stringResource(R.string.grp_disc_moderated_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(stringResource(R.string.grp_disc_moderator_label), style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    group.members.forEach { member ->
                        val actual = assistants.find { it.id == member.assistantId }
                        FilterChip(
                            selected = parsedModeratorId == member.assistantId,
                            enabled = !locked && actual != null,
                            onClick = { moderatorIdText = member.assistantId.toString() },
                            label = {
                                Text(actual?.name?.ifBlank { member.name } ?: stringResource(R.string.group_member_deleted, member.name))
                            },
                            modifier = Modifier.testTag("group_discussion_mod_${member.assistantId}"),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.grp_disc_moderator_can_speak), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.grp_disc_moderator_can_speak_desc), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = moderatorCanSpeak,
                        enabled = !locked,
                        onCheckedChange = { moderatorCanSpeak = it },
                        modifier = Modifier.testTag("group_discussion_mod_can_speak"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.grp_disc_moderator_summary), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.grp_disc_moderator_summary_desc), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = moderatorClosingSummary,
                        enabled = !locked,
                        onCheckedChange = { moderatorClosingSummary = it },
                        modifier = Modifier.testTag("group_discussion_mod_summary"),
                    )
                }
            }

            HorizontalDivider()
            Text(
                if (mode == GroupReplyMode.ROUND_ROBIN) stringResource(R.string.grp_disc_participants_rr)
                else stringResource(R.string.grp_disc_participants_candidates),
                style = MaterialTheme.typography.titleSmall,
            )
            participants.forEachIndexed { index, raw ->
                key(raw) {
                    val id = Uuid.parse(raw)
                    val member = group.members.find { it.assistantId == id }
                    val actual = assistants.find { it.id == id }
                    val name = actual?.name?.ifBlank { stringResource(R.string.group_unnamed_assistant) }
                        ?: stringResource(
                            R.string.group_member_deleted,
                            member?.name ?: stringResource(R.string.group_removed_member),
                        )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("${index + 1}. $name", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (mode == GroupReplyMode.ROUND_ROBIN) {
                            TextButton(enabled = !locked && index > 0, onClick = {
                                participants = participants.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }) { Text(stringResource(R.string.grp_reply_move_up)) }
                            TextButton(enabled = !locked && index < participants.lastIndex, onClick = {
                                participants = participants.toMutableList().apply { add(index + 1, removeAt(index)) }
                            }) { Text(stringResource(R.string.grp_reply_move_down)) }
                        }
                        TextButton(enabled = !locked, onClick = { participants = participants - raw }) { Text(stringResource(R.string.grp_reply_remove)) }
                    }
                }
            }
            group.members.filter { it.assistantId !in parsedParticipants }.forEach { member ->
                val actual = assistants.find { it.id == member.assistantId }
                TextButton(
                    enabled = !locked && actual != null,
                    onClick = { participants = participants + member.assistantId.toString() },
                ) {
                    Text(
                    actual?.name?.ifBlank { member.name }
                        ?.let { stringResource(R.string.grp_disc_add_member, it) }
                        ?: stringResource(R.string.group_member_deleted, member.name)
                )
                }
            }

            HorizontalDivider()
            Text(stringResource(R.string.grp_disc_budget_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.grp_disc_budget_desc),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state = maxTurnsState,
                    enabled = !locked,
                    label = { Text(stringResource(R.string.grp_disc_turns_label, GROUP_DISCUSSION_MIN_TURNS, GROUP_DISCUSSION_MAX_TURNS)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_turns"),
                )
                OutlinedTextField(
                    state = maxRequestsState,
                    enabled = !locked,
                    label = { Text(stringResource(R.string.grp_disc_requests_label, GROUP_DISCUSSION_MIN_REQUESTS, GROUP_DISCUSSION_MAX_REQUESTS)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_requests"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state = maxTokensState,
                    enabled = !locked,
                    label = { Text(stringResource(R.string.grp_disc_tokens_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_tokens"),
                )
                OutlinedTextField(
                    state = maxDurationState,
                    enabled = !locked,
                    label = { Text(stringResource(R.string.grp_disc_duration_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_duration"),
                )
            }

            validationError?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                enabled = !locked && validationError == null && candidateConfig != null,
                onClick = {
                    if (candidateConfig != null) {
                        onSave(mode, candidateConfig)
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("group_discussion_save"),
            ) {
                Text(stringResource(R.string.grp_disc_apply))
            }
        }
    }
}
