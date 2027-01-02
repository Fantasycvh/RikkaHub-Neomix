package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.data.scheduled.canReceiveNaturalContact
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import app.androidrik.rikkahub.ui.context.*
import kotlinx.coroutines.*

@Composable
internal fun FollowUpTaskActions(entry: FollowUpTaskEntry, vm: ScheduledTasksVM) {
    FollowUpTaskActions(entry, vm::conversationById, vm::changeFollowUp, vm::postponeFollowUp)
}

@Composable
internal fun FollowUpTaskActions(
    entry: FollowUpTaskEntry,
    conversationById: suspend (String) -> Conversation?,
    change: suspend (ScheduledTaskEntity, FollowUpAction) -> Unit,
    postpone: (suspend (ScheduledTaskEntity) -> Unit)? = null,
) {
    val binding = entry.binding ?: return
    val settings = LocalSettings.current
    val nav = LocalNavController.current
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(entry.task.id) { mutableStateOf(false) }
    val assistant = settings.assistants.firstOrNull { it.id.toString() == binding.assistantId }
    val sourceAvailable = assistant?.memoryMode == MemoryMode.ENTRIES && assistant.memoryId() == binding.storeId
    fun run(action: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                val message = (error as? FollowUpOperationException)?.let { context.getString(it.messageRes) }
                    ?: error.message
                    ?: context.getString(R.string.follow_up_action_failed)
                toaster.show(message)
            }
            finally { busy = false }
        }
    }
    Text(followUpStatusText(app.androidrik.rikkahub.data.scheduled.followUpStatus(entry.task)),
        style = MaterialTheme.typography.labelMedium)
    val contact = binding.natural
    val available = contact == null || (assistant?.canReceiveNaturalContact() == true &&
        !settings.pureRequestEnabled && sourceAvailable)
    if (contact != null) {
        Text(
            stringResource(R.string.follow_up_natural_badge, contact.style.label()),
            style = MaterialTheme.typography.labelMedium,
        )
        if (!available) Text(
            stringResource(R.string.follow_up_natural_unavailable_hint),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    FollowUpPolicyControls(entry.task, binding, busy) { action ->
        if (action == FollowUpAction.RESUME && !available) {
            toaster.show(context.getString(R.string.follow_up_natural_resume_blocked))
            return@FollowUpPolicyControls
        }
        run { change(entry.task, action) }
    }
    if (contact == null && !sourceAvailable) {
        Text(stringResource(R.string.follow_up_source_missing), style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_target_${entry.task.id}"), onClick = { run {
            val target = requireNotNull(conversationById(entry.task.conversationId)) {
                context.getString(R.string.follow_up_target_missing)
            }
            require(target.assistantId.toString() == binding.assistantId && !target.hidden &&
                !target.memoryDisabled && target.upstreamConfig?.groupChat == null) {
                context.getString(R.string.follow_up_target_changed)
            }
            navigateToChatPage(nav, chatId = target.id)
        } }) { Text(stringResource(R.string.follow_up_target_open)) }
        if (contact == null) {
            TextButton(enabled = !busy && sourceAvailable,
                modifier = Modifier.testTag("follow_up_source_${entry.task.id}"),
                onClick = {
                    nav.navigate(Screen.AssistantMemory(binding.assistantId, binding.memoryId, binding.storeId))
                }) { Text(stringResource(R.string.follow_up_source_open)) }
        }
        // The detail page has its own full history row. The list also offers quick postponement.
        if (postpone != null) {
            TextButton(onClick = { nav.navigate(Screen.SettingScheduledTaskRuns(entry.task.id)) }) {
                Text(stringResource(R.string.follow_up_runs))
            }
            val now = System.currentTimeMillis()
            val mayPostpone = if (binding.policy == null && contact == null) {
                now < binding.expiresAt && entry.canToggle
            } else maxOf(now, entry.task.nextRunAt) < binding.expiresAt - 3_600_000L
            if (entry.task.enabled && mayPostpone) {
                TextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_postpone_${entry.task.id}"),
                    onClick = { run {
                        postpone(entry.task)
                        toaster.show(context.getString(R.string.follow_up_postponed))
                    } }) { Text(stringResource(R.string.follow_up_postpone)) }
            }
        }
    }
}

@Composable
internal fun followUpStatusText(status: app.androidrik.rikkahub.data.scheduled.FollowUpStatus): String = when (status) {
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PENDING -> stringResource(R.string.follow_up_status_pending)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PAUSED -> stringResource(R.string.follow_up_status_paused)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.STOPPED -> stringResource(R.string.follow_up_status_stopped)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.ASKED -> stringResource(R.string.follow_up_status_asked)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.SKIPPED -> stringResource(R.string.follow_up_status_skipped)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.DEFERRED -> stringResource(R.string.follow_up_status_deferred)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.RUNNING -> stringResource(R.string.follow_up_status_running)
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.FAILED -> stringResource(R.string.follow_up_status_failed)
}
