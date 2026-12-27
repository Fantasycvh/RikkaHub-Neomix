package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.tikz.TikzCardConversion
import kotlin.uuid.Uuid

internal data class ChatPageTikzBackfillSession(
    val tikzCode: String,
    val baselineAssistantIds: Set<Uuid>,
    val applied: ChatVM.AppliedTikzBackfill? = null,
)

/**
 * 历史 TikZ「转为卡片」的回填提示条（显示在输入栏上方）。
 *
 * 只在用户确认点击「回填替换」后才写回历史消息；「撤销」仅在替换后该段正文未被二次改动时恢复。
 */
@Composable
internal fun TikzBackfillBanner(
    session: ChatPageTikzBackfillSession,
    messages: List<UIMessage>,
    isGenerating: Boolean,
    onApply: (String) -> Unit,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val candidateFence = remember(messages, session.tikzCode, session.applied != null) {
        if (session.applied != null) null
        else {
            messages.asReversed().asSequence()
                .filter { it.role == MessageRole.ASSISTANT && it.id !in session.baselineAssistantIds }
                .map { msg ->
                    val text = msg.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                    TikzCardConversion.findBackfillFence(text)
                }
                .firstOrNull { !it.isNullOrBlank() }
        }
    }
    val hasNewAssistantReply = remember(messages, session.baselineAssistantIds) {
        messages.any { it.role == MessageRole.ASSISTANT && it.id !in session.baselineAssistantIds }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(
                        if (session.applied != null) R.string.tikz_backfill_title_done
                        else R.string.tikz_backfill_title_pending,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(
                        when {
                            session.applied != null -> R.string.tikz_backfill_hint_done
                            isGenerating -> R.string.tikz_backfill_hint_generating
                            candidateFence != null -> R.string.tikz_backfill_hint_ready
                            hasNewAssistantReply -> R.string.tikz_backfill_hint_not_found
                            else -> R.string.tikz_backfill_hint_waiting
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (session.applied != null) {
                    TextButton(onClick = onUndo) {
                        Text(stringResource(R.string.tikz_backfill_undo))
                    }
                } else if (candidateFence != null && !isGenerating) {
                    TextButton(onClick = { onApply(candidateFence) }) {
                        Text(
                            stringResource(R.string.tikz_backfill_apply),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.close))
                }
            }
        }
    }
}
