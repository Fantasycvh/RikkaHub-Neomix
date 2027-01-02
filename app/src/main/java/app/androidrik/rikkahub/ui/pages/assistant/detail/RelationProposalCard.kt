package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun RelationProposalReview(review: ProposalReview, access: MemoryRelationAccess) {
    val context = LocalContext.current
    var index by remember(review) { mutableIntStateOf(0) }
    val suggestion = review.candidates.getOrNull(index)
    if (suggestion == null) {
        Text(
            stringResource(
                if (index == 0) R.string.memory_proposal_none_verifiable
                else R.string.memory_proposal_round_done,
            )
        )
        return
    }
    val edge = suggestion.edge
    val first = review.input.single { it.id == edge.fromId }
    val other = review.input.single { it.id == edge.toId }
    Text(stringResource(R.string.memory_proposal_progress_hint, index + 1, review.candidates.size))
    Text(first.text)
    Text((if (edge.type.symmetric) "↕ " else "↓ ") + edge.type.label(), color = MaterialTheme.colorScheme.primary)
    Text(other.text)
    key(index) {
        var accepted by remember { mutableStateOf(false) }
        var ignored by remember { mutableStateOf(false) }
        var gone by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var quotes by remember { mutableStateOf(false) }
        val textAlpha = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(accepted, ignored) {
            if (!accepted && !ignored) return@LaunchedEffect
            delay(if (accepted) 600L else 420L)
            gone = true
            delay(340)
            index++
        }
        val colors = MaterialTheme.colorScheme
        val ease = CubicBezierEasing(.3f, .9f, .3f, 1f)
        val accent by animateColorAsState(if (accepted) Color(0xff238454) else colors.primary, tween(300))
        val fade by animateFloatAsState(if (ignored) 0f else 1f, tween(300))
        val slide by animateDpAsState(if (ignored) 44.dp else 0.dp, tween(340, easing = ease))
        val shape = RoundedCornerShape(11.dp)
        val shadow = Shadow(radius = 20.dp, offset = DpOffset(0.dp, 8.dp), color = accent.copy(alpha = .14f))
        val cardA11y = stringResource(R.string.memory_proposal_card_a11y)
        AnimatedVisibility(!gone, exit = shrinkVertically(tween(340, easing = ease)) + fadeOut(tween(300))) {
            Column(
                Modifier.fillMaxWidth().testTag("memory_proposal_card").semantics { contentDescription = cardA11y }
                    .offset(x = slide).alpha(fade).dropShadow(shape, shadow)
                    .background(lerp(colors.surface, accent, if (accepted) .08f else .05f), shape)
                    .border(1.dp, accent.copy(alpha = if (accepted) .42f else .3f), shape)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(18.dp).background(accent.copy(alpha = .14f), RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center) {
                        if (accepted) Canvas(Modifier.size(11.dp)) {
                            val u = size.width / 24f
                            drawPath(Path().apply {
                                moveTo(5.5f * u, 12.5f * u)
                                lineTo(9.7f * u, 16.6f * u)
                                lineTo(18.5f * u, 7f * u)
                            }, accent, style = Stroke(2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        } else Icon(Lucide.Sparkles, null, Modifier.size(11.dp), tint = accent)
                    }
                    if (accepted) Text(stringResource(R.string.memory_proposal_accepted), color = accent)
                    else Text(
                        if (quotes) {
                            stringResource(R.string.memory_proposal_quotes, suggestion.fromQuote, suggestion.toQuote)
                        } else {
                            stringResource(R.string.memory_proposal_reason, suggestion.reason)
                        },
                        Modifier.alpha(textAlpha.value),
                    )
                }
                if (!accepted) {
                    error?.let { Text(it, color = colors.error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        AppButton(enabled = !saving && !ignored && error == null,
                            modifier = Modifier.testTag("memory_proposal_accept"), onClick = {
                                if (!saving && !ignored) {
                                    saving = true
                                    scope.launch {
                                        try {
                                            accepted = access.accept(review, suggestion)
                                            if (!accepted) error = context.getString(R.string.memory_proposal_accept_stale)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            error = context.getString(R.string.memory_proposal_accept_failed)
                                        } finally { saving = false }
                                    }
                                }
                            }) { Text(stringResource(R.string.memory_proposal_accept)) }
                        AppTextButton(enabled = !saving && !ignored, onClick = { ignored = true },
                            modifier = Modifier.testTag("memory_proposal_ignore")) {
                            Text(stringResource(R.string.memory_proposal_ignore))
                        }
                        AppTextButton(enabled = !saving && !ignored, onClick = {
                            scope.launch {
                                textAlpha.animateTo(0f, tween(160))
                                quotes = !quotes
                                textAlpha.animateTo(1f, tween(160))
                            }
                        }) {
                            Text(
                                stringResource(
                                    if (quotes) R.string.memory_proposal_show_reason
                                    else R.string.memory_proposal_show_evidence,
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
