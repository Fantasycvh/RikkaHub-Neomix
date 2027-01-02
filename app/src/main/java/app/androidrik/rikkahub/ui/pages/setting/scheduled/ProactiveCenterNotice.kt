package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private suspend fun ConversationRepository.loadReply(notice: CenterNotice): CenterReply? =
    getConversationForAssistant(notice.chatId, notice.owner.id)?.let(notice::replyIn)

/** Read bodies only for visible rows. Navigation always rechecks the current grant, owner and active branch. */
@Composable
internal fun CenterNoticeRow(notice: CenterNotice, unread: Boolean, onRead: () -> Unit) {
    val context = LocalContext.current
    val settings = koinInject<SettingsStore>()
    val chats = koinInject<ConversationRepository>()
    val tasks = koinInject<ScheduledTaskRepository>()
    val nav = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var opening by remember(notice) { mutableStateOf(false) }
    val unavailableText = stringResource(R.string.proactive_notice_unavailable)
    val loadFailedText = stringResource(R.string.proactive_notice_load_failed)
    val loadingText = stringResource(R.string.proactive_notice_loading)
    val previewFlow = remember(chats, notice, unavailableText, loadFailedText) {
        chats.observeConversationSummary(notice.chatId).mapLatest { summary ->
            val reply = if (summary != null && !summary.hidden && !summary.memoryDisabled &&
                summary.assistantId == notice.owner.id) chats.loadReply(notice) else null
            reply?.text ?: unavailableText
        }.flowOn(Dispatchers.IO).catch { emit(loadFailedText) }
    }
    val preview by previewFlow.collectAsStateWithLifecycle(initialValue = loadingText)
    fun open() {
        if (opening) return
        opening = true
        scope.launch {
            try {
                val reply = withContext(Dispatchers.IO) {
                    val task = tasks.byId(notice.run.taskId) ?: return@withContext null
                    val current = centerLedger(listOf(task), listOf(notice.run), settings.settingsFlow.value.assistants)
                        .notices.singleOrNull() ?: return@withContext null
                    chats.loadReply(current)
                }
                if (reply == null) {
                    toaster.show(context.getString(R.string.proactive_notice_locate_failed))
                } else {
                    onRead()
                    navigateToChatPage(nav, chatId = notice.chatId, nodeId = reply.nodeId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toaster.show(context.getString(R.string.proactive_notice_open_failed))
            } finally {
                opening = false
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val dot by animateFloatAsState(if (unread) 1f else 0f, tween(220, easing = FastOutLinearInEasing))
    val readStateDesc = stringResource(if (unread) R.string.proactive_notice_unread else R.string.proactive_notice_read)
    val markReadLabel = stringResource(R.string.proactive_notice_mark_read)
    val modifier = Modifier.fillMaxWidth().testTag("proactive_run_${notice.run.id}")
        .semantics { stateDescription = readStateDesc }
    Column {
        Row(
            modifier.then(if (unread) Modifier.clickable(onClickLabel = markReadLabel, onClick = onRead) else Modifier)
                .padding(horizontal = 13.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val label = notice.owner.centerLabel() +
                    if (notice.natural) " · " + stringResource(R.string.proactive_center_filter_natural) else ""
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, color = colors.primary)
                Text(preview, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (unread) colors.onSurface else colors.onSurfaceVariant)
                Text(formatDateTime(notice.run.startedAt), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            AppTextButton(enabled = !opening, modifier = Modifier.testTag("proactive_open_${notice.run.id}"),
                onClick = ::open) { Text(stringResource(R.string.proactive_notice_open_chat)) }
            Spacer(Modifier.size(6.dp).graphicsLayer {
                alpha = dot
                scaleX = dot
                scaleY = dot
            }.background(colors.primary, CircleShape))
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
    }
}
