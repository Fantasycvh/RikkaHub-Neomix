package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.FollowUpInbox
import app.androidrik.rikkahub.data.scheduled.FollowUpSuggestion
import app.androidrik.rikkahub.data.scheduled.canDraftFollowUp
import app.androidrik.rikkahub.data.scheduled.canSuggestFollowUps
import app.androidrik.rikkahub.data.scheduled.suggestFollowUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

internal class SuggestionHost(
    val suggestion: FollowUpSuggestion,
    val global: Boolean,
    val fromCenter: Boolean = false,
    val dismiss: () -> Unit,
)

internal val LocalFollowUpSuggestion = compositionLocalOf<SuggestionHost?> { null }

/** Never mine history on page entry, branch change or opt-in. Only watch a live generation finish. */
@Composable
internal fun followUpSuggestionHost(
    conversation: Conversation,
    assistant: Assistant,
    generating: Boolean,
    preview: Boolean,
): SuggestionHost? {
    if (preview || conversation.hidden || !assistant.canSuggestFollowUps() ||
        !conversation.canDraftFollowUp(assistant)
    ) return null
    val inbox = koinInject<FollowUpInbox>()
    var observed by remember(conversation.id, assistant.id) { mutableStateOf(false) }
    var candidate by remember(conversation.id, assistant.id) { mutableStateOf<FollowUpSuggestion?>(null) }
    LaunchedEffect(generating, conversation.id, assistant.id) {
        if (generating) {
            observed = true
            candidate = null
        } else if (observed) {
            observed = false
            candidate = conversation.suggestFollowUp(assistant)?.takeIf {
                findPendingInteractionSummary(conversation).first == 0 && inbox.offer(it)
            }
        }
    }
    val current = candidate ?: return null
    if (generating) return null
    val valid = remember(conversation, current, assistant) {
        conversation.currentMessages.lastOrNull()?.id == current.replyId &&
            current.draft.stillValid(conversation, assistant)
    }
    if (!valid) return null
    return SuggestionHost(current, assistant.useGlobalMemory) { candidate = null }
}

@Composable
internal fun FollowUpSuggestionCard(replyId: Uuid) {
    val host = LocalFollowUpSuggestion.current ?: return
    if (host.suggestion.replyId != replyId) return
    key(host.suggestion) { SuggestionBubble(host) }
}

@Composable
internal fun PendingFollowUpCard(suggestion: FollowUpSuggestion) {
    val global = suggestion.draft.storeId == MemoryRepository.GLOBAL_MEMORY_ID
    key(suggestion) { SuggestionBubble(SuggestionHost(suggestion, global, fromCenter = true) {}) }
}

@Composable
private fun SuggestionBubble(host: SuggestionHost) {
    val draft = host.suggestion.draft
    val scope = rememberCoroutineScope()
    val inbox = koinInject<FollowUpInbox>()
    var editing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var accepted by remember { mutableStateOf(false) }
    var ignored by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    val indexed by remember(host.suggestion) { inbox.contains(host.suggestion) }.collectAsState(initial = true)
    LaunchedEffect(indexed, saving, accepted, ignored) {
        if (!indexed && !saving && !accepted && !ignored) host.dismiss()
    }
    val shape = RoundedCornerShape(11.dp)
    val accent = if (accepted) Color(0xff238454) else MaterialTheme.colorScheme.primary
    val shadow = accent.copy(alpha = .14f)
    val ease = CubicBezierEasing(.3f, .9f, .3f, 1f)
    val stamp = Instant.ofEpochMilli(draft.runAt).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
    LaunchedEffect(accepted, ignored) {
        if (accepted || ignored) {
            delay(if (accepted) 600 else 420)
            visible = false
            delay(340)
            host.dismiss()
        }
    }
    AnimatedVisibility(visible, exit = shrinkVertically(tween(340, easing = ease)) + fadeOut(tween(300))) {
        val alpha by androidx.compose.animation.core.animateFloatAsState(if (ignored) 0f else 1f, tween(300))
        val slide by androidx.compose.animation.core.animateDpAsState(if (ignored) 44.dp else 0.dp, tween(340, easing = ease))
        Column(
            Modifier.padding(vertical = 8.dp).offset(x = slide).alpha(alpha)
                .testTag("follow_up_suggestion").semantics { liveRegion = LiveRegionMode.Polite }
                .shadow(8.dp, shape, ambientColor = shadow, spotColor = shadow)
                .background(lerp(MaterialTheme.colorScheme.surface, accent, if (accepted) .08f else .05f), shape)
                .border(1.dp, accent.copy(alpha = if (accepted) .42f else .30f), shape)
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).background(accent.copy(alpha = .14f), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center) {
                    if (accepted) Canvas(Modifier.size(14.dp)) {
                        val u = size.width / 24f
                        drawPath(Path().apply {
                            moveTo(5.5f * u, 12.5f * u)
                            lineTo(9.7f * u, 16.6f * u)
                            lineTo(18.5f * u, 7f * u)
                        }, accent, style = Stroke(2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    } else Icon(Lucide.Sparkles, null, Modifier.size(13.dp), tint = accent)
                }
                Text(if (accepted) "已安排一次跟进" else "建议跟进", style = MaterialTheme.typography.titleSmall)
            }
            if (!accepted) {
                Text(draft.topic, style = MaterialTheme.typography.bodyMedium)
                Text("要不要到时聊聊进展？", style = MaterialTheme.typography.bodyMedium)
                val origin = if (host.fromCenter) "原私聊 · 来源：对话建议" else "当前会话 · 来源：刚才的对话"
                Text("$stamp · $origin", style = MaterialTheme.typography.bodySmall)
                Text(if (host.global) "确认后保存到全局待办，使用全局库的其他助手也可读取。"
                    else "确认后保存为此助手的待办，只跟进一次。", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                FlowRow {
                    Button(enabled = !saving && !ignored, onClick = {
                        saving = true
                        scope.launch {
                            try {
                                inbox.confirm(draft, host.suggestion, host.fromCenter)
                                accepted = true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "安排失败，请调整后重试"
                            } finally {
                                saving = false
                            }
                        }
                    }) { Text("安排跟进") }
                    TextButton(enabled = !saving && !ignored, onClick = { editing = true }) { Text("调整") }
                    TextButton(enabled = !saving && !ignored, onClick = {
                        ignored = true
                        inbox.ignore(host.suggestion)
                    }) { Text("忽略") }
                }
            }
        }
    }
    if (editing) ChatFollowUpSheet(
        draft, host.global, onDismiss = { editing = false },
        suggestion = host.suggestion, fromCenter = host.fromCenter,
    ) {
        editing = false
        accepted = true
    }
}
