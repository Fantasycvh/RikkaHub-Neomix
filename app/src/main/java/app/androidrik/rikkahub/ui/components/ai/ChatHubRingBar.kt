package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.androidrik.asr.ASRState
import app.androidrik.asr.ASRStatus
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import app.androidrik.rikkahub.utils.CONTEXT_USAGE_WARNING_RATIO
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.hugeicons.stroke.Voice
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

/**
 * Parameters bundled for the `HUB_RING` composer bar so `ChatInput` stays lean.
 */
data class ChatHubRingBindings(
    val conversationId: Uuid,
    val modelLabel: String,
    val permissionMode: SessionPermissionMode,
    val hasSessionOverrides: Boolean,
    val hasActiveRuntimeTasks: Boolean,
    val groupChat: Boolean,
    val isReturnToHome: Boolean,
    val doubleTapEnabled: Boolean,
    val showFirstRunHint: Boolean,
    val onDismissFirstRunHint: () -> Unit,
    val onOpenIdentitySwitcher: () -> Unit,
    val onOpenConfig: () -> Unit,
    val onOpenRuntimeConsole: () -> Unit,
    val onSpaceReturn: () -> Unit,
    val onOpenSpeechSettings: () -> Unit,
)

private enum class PressOutcome { UP, CANCELLED, LONG_PRESS }

/**
 * Dispatches between the legacy `STANDARD` action row and `HUB_RING` without bloating `ChatInput.kt`.
 */
@Composable
internal fun ChatComposerActionBar(
    interactionMode: ChatInputInteractionMode,
    hubRingBindings: ChatHubRingBindings?,
    inputFadeItems: List<@Composable () -> Unit>,
    inputAlwaysItems: List<@Composable () -> Unit>,
    iconFadeAlpha: Float,
    iconFadeHidden: Boolean,
    contextUsage: ContextUsage?,
    asrState: ASRState,
    loading: Boolean,
    hasPendingInteraction: Boolean,
    canSend: Boolean,
    onMoreClick: () -> Unit,
    onStartAsr: () -> Unit,
    onStopAsr: () -> Unit,
    onCancelAsrSlide: () -> Unit,
    onAsrNotConfigured: () -> Unit,
    onInterruptSendClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
) {
    if (interactionMode == ChatInputInteractionMode.HUB_RING && hubRingBindings != null) {
        ChatHubRingBar(
            bindings = hubRingBindings,
            contextUsage = contextUsage,
            asrState = asrState,
            loading = loading,
            hasPendingInteraction = hasPendingInteraction,
            canSend = canSend,
            onMoreClick = onMoreClick,
            onStartVoiceSlide = {
                if (!asrState.isAvailable && !asrState.isRecording) {
                    onAsrNotConfigured()
                    hubRingBindings.onOpenSpeechSettings()
                } else {
                    onStartAsr()
                }
            },
            onFinishVoiceSlide = onStopAsr,
            onCancelVoiceSlide = onCancelAsrSlide,
            onStopRecordingTap = onStopAsr,
            onInterruptSendClick = onInterruptSendClick,
            onSendClick = onSendClick,
            onLongSendClick = onLongSendClick,
        )
    } else {
        ChatInputActionRow(
            inputFadeItems = inputFadeItems,
            inputAlwaysItems = inputAlwaysItems,
            iconFadeAlpha = iconFadeAlpha,
            iconFadeHidden = iconFadeHidden,
            asrState = asrState,
            loading = loading,
            hasPendingInteraction = hasPendingInteraction,
            canSend = canSend,
            onMoreClick = onMoreClick,
            onAsrClick = {
                when (asrState.status) {
                    ASRStatus.Listening -> onStopAsr()
                    ASRStatus.Idle, ASRStatus.Error -> onStartAsr()
                    ASRStatus.Connecting, ASRStatus.Stopping -> {}
                }
            },
            onInterruptSendClick = onInterruptSendClick,
            onSendClick = onSendClick,
            onLongSendClick = onLongSendClick,
        )
    }
}

/**
 * Symmetric three-segment bottom action bar for `ChatInputInteractionMode.HUB_RING`:
 * left compact model chip, center context/tool hub ring, right shared send/stop controls.
 */
@Composable
internal fun ChatHubRingBar(
    bindings: ChatHubRingBindings,
    contextUsage: ContextUsage?,
    asrState: ASRState,
    loading: Boolean,
    hasPendingInteraction: Boolean,
    canSend: Boolean,
    onMoreClick: () -> Unit,
    onStartVoiceSlide: () -> Unit,
    onFinishVoiceSlide: () -> Unit,
    onCancelVoiceSlide: () -> Unit,
    onStopRecordingTap: () -> Unit,
    onInterruptSendClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (bindings.showFirstRunHint) {
            HubRingFirstRunHintBanner(onDismiss = bindings.onDismissFirstRunHint)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Surface(
                    onClick = bindings.onOpenIdentitySwitcher,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("hub_ring_model_chip"),
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = bindings.modelLabel.ifBlank { stringResource(R.string.hub_ring_model_unset) },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 112.dp),
                        )
                        Icon(
                            imageVector = Lucide.ChevronDown,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            ChatHubRing(
                bindings = bindings,
                contextUsage = contextUsage,
                asrState = asrState,
                onOpenAttachments = onMoreClick,
                onStartVoiceSlide = onStartVoiceSlide,
                onFinishVoiceSlide = onFinishVoiceSlide,
                onCancelVoiceSlide = onCancelVoiceSlide,
                onStopRecordingTap = onStopRecordingTap,
            )

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd,
            ) {
                ChatSendActionControls(
                    asrRecording = asrState.isRecording,
                    loading = loading,
                    hasPendingInteraction = hasPendingInteraction,
                    canSend = canSend,
                    onInterruptSendClick = onInterruptSendClick,
                    onSendClick = onSendClick,
                    onLongSendClick = onLongSendClick,
                )
            }
        }
    }
}

@Composable
private fun HubRingFirstRunHintBanner(onDismiss: () -> Unit) {
    Surface(
        shape = appSkinRoundedShape(14f),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .testTag("hub_ring_first_run_hint"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.hub_ring_first_run_hint),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = stringResource(R.string.cancel),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
internal fun ChatHubRing(
    bindings: ChatHubRingBindings,
    contextUsage: ContextUsage?,
    asrState: ASRState,
    onOpenAttachments: () -> Unit,
    onStartVoiceSlide: () -> Unit,
    onFinishVoiceSlide: () -> Unit,
    onCancelVoiceSlide: () -> Unit,
    onStopRecordingTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val motion = LocalMotionTokens.current
    val reduced = motion.isReduced

    var phase by remember(bindings.conversationId) { mutableStateOf<HubRingPhase>(HubRingPhase.Idle) }

    val latestBindings = rememberUpdatedState(bindings)
    val latestAsrRecording = rememberUpdatedState(asrState.isRecording)
    val latestOnOpenAttachments = rememberUpdatedState(onOpenAttachments)
    val latestOnStartVoice = rememberUpdatedState(onStartVoiceSlide)
    val latestOnFinishVoice = rememberUpdatedState(onFinishVoiceSlide)
    val latestOnCancelVoice = rememberUpdatedState(onCancelVoiceSlide)
    val latestOnStopRecording = rememberUpdatedState(onStopRecordingTap)

    val dispatch: (HubRingEvent) -> Unit = { event ->
        // 松手会同步派发 DragUpdate 和 PointerUp。直接读取同一份状态，不等下一帧重组。
        val transition = reduceHubRingGesture(phase, event)
        phase = transition.phase
        transition.effects.forEach { effect ->
            when (effect) {
                HubRingEffect.OpenAttachments -> latestOnOpenAttachments.value()
                HubRingEffect.TriggerSpaceReturn -> latestBindings.value.onSpaceReturn()
                HubRingEffect.HapticTick -> haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                HubRingEffect.StartVoiceRecording -> latestOnStartVoice.value()
                HubRingEffect.FinishVoiceRecording -> latestOnFinishVoice.value()
                HubRingEffect.CancelVoiceRecording -> latestOnCancelVoice.value()
                HubRingEffect.OpenConfig -> latestBindings.value.onOpenConfig()
                HubRingEffect.OpenRuntimeConsole -> latestBindings.value.onOpenRuntimeConsole()
            }
        }
    }
    val latestDispatch = rememberUpdatedState(dispatch)

    LaunchedEffect(phase) {
        if (phase == HubRingPhase.PendingTap) {
            delay(HUB_RING_DOUBLE_TAP_WINDOW_MS)
            latestDispatch.value(HubRingEvent.DoubleTapWindowElapsed)
        }
    }

    val activatePx = with(density) { HUB_RING_SLIDE_ACTIVATE_RADIUS_DP.dp.toPx() }
    val cancelPx = with(density) { HUB_RING_SLIDE_CANCEL_RADIUS_DP.dp.toPx() }
    val maxPx = with(density) { HUB_RING_SLIDE_MAX_RADIUS_DP.dp.toPx() }

    val fraction = contextUsage?.let {
        if (it.windowTokens > 0) (it.usedTokens.toFloat() / it.windowTokens).coerceIn(0f, 1f) else 0f
    } ?: 0f
    val isWarning = (contextUsage?.windowTokens ?: 0) > 0 && fraction >= CONTEXT_USAGE_WARNING_RATIO
    val permissionDeviated = !bindings.groupChat && bindings.permissionMode != SessionPermissionMode.GUARDED
    val showStatusDot = bindings.hasSessionOverrides || permissionDeviated || bindings.hasActiveRuntimeTasks
    val ringColor = when {
        isWarning -> MaterialTheme.colorScheme.error
        !bindings.groupChat && bindings.permissionMode == SessionPermissionMode.FULL -> MaterialTheme.colorScheme.error
        !bindings.groupChat && bindings.permissionMode == SessionPermissionMode.PLAN -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
    }
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val dotColor = when {
        !bindings.groupChat && bindings.permissionMode == SessionPermissionMode.FULL -> MaterialTheme.colorScheme.error
        !bindings.groupChat && bindings.permissionMode == SessionPermissionMode.PLAN -> MaterialTheme.colorScheme.primary
        bindings.hasActiveRuntimeTasks -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = if (reduced) snap() else tween(motion.emphasizedMs),
        label = "hub_ring_context_fraction",
    )
    val dotPulseAlpha = if (bindings.hasActiveRuntimeTasks && !reduced) {
        val transition = rememberInfiniteTransition(label = "hub_ring_task_pulse")
        val value by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "hub_ring_dot_alpha",
        )
        value
    } else {
        1f
    }

    val a11yLabel = stringResource(R.string.hub_ring_a11y_label)
    val a11yAttachments = stringResource(R.string.hub_ring_a11y_attachments)
    val a11ySpaceReturn = stringResource(
        if (bindings.isReturnToHome) R.string.hub_ring_a11y_return_home
        else R.string.hub_ring_a11y_open_drawer,
    )
    val a11yConfig = stringResource(if (bindings.groupChat) R.string.grp_cap_title else R.string.hub_ring_a11y_config)
    val a11yVoice = stringResource(R.string.hub_ring_a11y_voice)
    val a11yRuntime = stringResource(R.string.hub_ring_a11y_runtime)

    val radialOpen = phase is HubRingPhase.RadialDragging || phase is HubRingPhase.RadialPinned
    val activeSector = (phase as? HubRingPhase.RadialDragging)?.activeSector
    val isPinned = phase is HubRingPhase.RadialPinned

    Box(
        modifier = modifier
            .width(52.dp)
            .height(48.dp)
            .testTag("chat_hub_ring")
            .semantics {
                contentDescription = a11yLabel
                customActions = listOf(
                    CustomAccessibilityAction(a11yAttachments) { onOpenAttachments(); true },
                    CustomAccessibilityAction(a11ySpaceReturn) { bindings.onSpaceReturn(); true },
                    CustomAccessibilityAction(a11yConfig) { bindings.onOpenConfig(); true },
                    CustomAccessibilityAction(a11yVoice) { onStartVoiceSlide(); true },
                    CustomAccessibilityAction(a11yRuntime) { bindings.onOpenRuntimeConsole(); true },
                )
            }
            // Key strictly on conversationId so starting ASR or updating phase never cancels the gesture stream.
            .pointerInput(bindings.conversationId) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val origin = down.position
                    if (latestAsrRecording.value) {
                        var released = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = !change.isConsumed
                                change.consume()
                                break
                            }
                        }
                        if (released) latestOnStopRecording.value()
                        return@awaitEachGesture
                    }
                    if (phase is HubRingPhase.RadialPinned) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                        }
                        latestDispatch.value(HubRingEvent.DismissRadial)
                        return@awaitEachGesture
                    }
                    if (latestBindings.value.showFirstRunHint) {
                        latestBindings.value.onDismissFirstRunHint()
                    }
                    latestDispatch.value(HubRingEvent.PressDown)
                    val deadline = System.currentTimeMillis() + HUB_RING_LONG_PRESS_MS
                    var outcome = PressOutcome.LONG_PRESS
                    while (true) {
                        val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                        val event = withTimeoutOrNull(remaining) {
                            awaitPointerEvent(PointerEventPass.Main)
                        } ?: break
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            outcome = PressOutcome.CANCELLED
                            break
                        }
                        if (!change.pressed) {
                            outcome = if (change.isConsumed) PressOutcome.CANCELLED else PressOutcome.UP
                            change.consume()
                            break
                        }
                    }
                    when (outcome) {
                        PressOutcome.UP -> latestDispatch.value(
                            HubRingEvent.PointerUp(latestBindings.value.doubleTapEnabled),
                        )
                        PressOutcome.CANCELLED -> latestDispatch.value(HubRingEvent.PointerCancel)
                        PressOutcome.LONG_PRESS -> {
                            latestDispatch.value(HubRingEvent.LongPressElapsed)
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    latestDispatch.value(HubRingEvent.PointerCancel)
                                    break
                                }
                                change.consume()
                                val dx = change.position.x - origin.x
                                val dy = change.position.y - origin.y
                                val currentSector = (phase as? HubRingPhase.RadialDragging)?.activeSector
                                val sector = resolveHubRingSector(dx, dy, activatePx, cancelPx, maxPx, currentSector)
                                val outsideCenter = hypot(dx.toDouble(), dy.toDouble()).toFloat() >= activatePx
                                if (!change.pressed) {
                                    latestDispatch.value(HubRingEvent.DragUpdate(sector, outsideCenter))
                                    latestDispatch.value(HubRingEvent.PointerUp(latestBindings.value.doubleTapEnabled))
                                    break
                                } else {
                                    latestDispatch.value(HubRingEvent.DragUpdate(sector, outsideCenter))
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (radialOpen) {
            HubRingRadialPopup(
                activeSector = activeSector,
                isPinned = isPinned,
                isRecording = asrState.isRecording,
                reduced = reduced,
                onSelectSector = { dispatch(HubRingEvent.PinnedSectorClick(it)) },
                onDismiss = { dispatch(HubRingEvent.DismissRadial) },
            )
        }

        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(44.dp)) {
                val stroke = 3.dp.toPx()
                val inset = stroke / 2f
                drawArc(
                    color = trackColor,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (animatedFraction > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedFraction,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }

            if (showStatusDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer { alpha = dotPulseAlpha }
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }

            when {
                asrState.isRecording -> Icon(
                    imageVector = HugeIcons.Voice,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                isPinned -> Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                contextUsage != null && fraction >= 0.70f -> Text(
                    text = "${(fraction * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = appSkinTextSize(10.sp),
                        lineHeight = appSkinTextSize(11.sp),
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                else -> Icon(
                    imageVector = HugeIcons.Add01,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun HubRingRadialPopup(
    activeSector: HubRingSector?,
    isPinned: Boolean,
    isRecording: Boolean,
    reduced: Boolean,
    onSelectSector: (HubRingSector) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val popupOffsetY = with(density) { (-54).dp.roundToPx() }
    val motion = LocalMotionTokens.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val spread by animateFloatAsState(
        targetValue = if (visible) 1f else 0.7f,
        animationSpec = if (reduced) snap() else tween(motion.quickMs),
        label = "hub_ring_radial_spread",
    )

    Popup(
        alignment = Alignment.BottomCenter,
        offset = IntOffset(0, popupOffsetY),
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = isPinned,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .graphicsLayer {
                    alpha = if (visible || reduced) 1f else 0f
                    scaleX = if (reduced) 1f else spread
                    scaleY = if (reduced) 1f else spread
                    translationY = if (reduced) 0f else (1f - spread) * 20f
                },
        ) {
            if (isRecording) {
                Surface(
                    shape = appSkinRoundedShape(12f),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    tonalElevation = 2.dp,
                ) {
                    Text(
                        text = stringResource(R.string.hub_ring_voice_slide_hint),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                HubRingSectorChip(
                    icon = HugeIcons.SlidersHorizontal,
                    label = stringResource(R.string.hub_ring_sector_config),
                    selected = activeSector == HubRingSector.CONFIG,
                    liftDp = 0f,
                    reduced = reduced,
                    tag = "hub_ring_sector_config",
                    clickable = isPinned,
                    onClick = { onSelectSector(HubRingSector.CONFIG) },
                )
                HubRingSectorChip(
                    icon = HugeIcons.Voice,
                    label = stringResource(R.string.hub_ring_sector_voice),
                    selected = activeSector == HubRingSector.VOICE,
                    liftDp = -16f,
                    reduced = reduced,
                    tag = "hub_ring_sector_voice",
                    clickable = isPinned,
                    onClick = { onSelectSector(HubRingSector.VOICE) },
                )
                HubRingSectorChip(
                    icon = HugeIcons.CheckList,
                    label = stringResource(R.string.hub_ring_sector_runtime),
                    selected = activeSector == HubRingSector.RUNTIME,
                    liftDp = 0f,
                    reduced = reduced,
                    tag = "hub_ring_sector_runtime",
                    clickable = isPinned,
                    onClick = { onSelectSector(HubRingSector.RUNTIME) },
                )
            }
        }
    }
}

@Composable
private fun HubRingSectorChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    liftDp: Float,
    reduced: Boolean,
    tag: String,
    clickable: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val liftPx = with(density) { liftDp.dp.toPx() }
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = if (reduced) snap() else tween(110),
        label = "hub_ring_sector_scale",
    )
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val shape = appSkinRoundedShape(18f)
    val chipModifier = Modifier
        .testTag(tag)
        .graphicsLayer {
            translationY = liftPx
            scaleX = if (reduced) 1f else scale
            scaleY = if (reduced) 1f else scale
        }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .widthIn(min = 68.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (clickable) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            shadowElevation = 4.dp,
            modifier = chipModifier,
            content = content,
        )
    } else {
        Surface(
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            shadowElevation = 4.dp,
            modifier = chipModifier,
            content = content,
        )
    }
}
