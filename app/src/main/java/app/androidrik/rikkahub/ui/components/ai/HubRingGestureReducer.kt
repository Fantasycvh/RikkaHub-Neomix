package app.androidrik.rikkahub.ui.components.ai

import kotlin.math.atan2
import kotlin.math.hypot

internal const val HUB_RING_DOUBLE_TAP_WINDOW_MS = 220L
internal const val HUB_RING_LONG_PRESS_MS = 320L
internal const val HUB_RING_SLIDE_ACTIVATE_RADIUS_DP = 38f
internal const val HUB_RING_SLIDE_CANCEL_RADIUS_DP = 24f
internal const val HUB_RING_SLIDE_MAX_RADIUS_DP = 165f

internal enum class HubRingSector {
    CONFIG,
    VOICE,
    RUNTIME,
}

/**
 * Pure radial sector hit-testing for the HUB_RING menu (screen coords: negative dy = upward).
 * Applies inner hysteresis so slight finger jitter near the threshold does not flicker sectors.
 */
internal fun resolveHubRingSector(
    dxPx: Float,
    dyPx: Float,
    activateRadiusPx: Float,
    cancelRadiusPx: Float,
    maxRadiusPx: Float,
    currentSector: HubRingSector?,
): HubRingSector? {
    val radius = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
    if (radius > maxRadiusPx) return null
    if (currentSector != null && radius < cancelRadiusPx) return null
    if (currentSector == null && radius < activateRadiusPx) return null
    if (dyPx > activateRadiusPx * 0.35f) return null

    val angleDeg = Math.toDegrees(atan2(-dyPx.toDouble(), dxPx.toDouble()))
    return when {
        angleDeg > 60.0 && angleDeg < 120.0 -> HubRingSector.VOICE
        angleDeg in 120.0..195.0 || (dxPx < 0f && angleDeg >= 120.0) -> HubRingSector.CONFIG
        angleDeg in -15.0..60.0 || (dxPx > 0f && angleDeg <= 60.0) -> HubRingSector.RUNTIME
        else -> null
    }
}

internal sealed interface HubRingPhase {
    data object Idle : HubRingPhase
    data object PendingTap : HubRingPhase
    data class Pressing(val isSecondTap: Boolean = false) : HubRingPhase
    data class RadialDragging(
        val activeSector: HubRingSector? = null,
        val hasMovedOutOfCenter: Boolean = false,
        val voiceRecordingStarted: Boolean = false,
    ) : HubRingPhase
    data object RadialPinned : HubRingPhase
}

internal sealed interface HubRingEvent {
    data object PressDown : HubRingEvent
    data object LongPressElapsed : HubRingEvent
    data class DragUpdate(val sector: HubRingSector?, val outsideCenter: Boolean) : HubRingEvent
    data class PointerUp(val doubleTapEnabled: Boolean) : HubRingEvent
    data object PointerCancel : HubRingEvent
    data object DoubleTapWindowElapsed : HubRingEvent
    data class PinnedSectorClick(val sector: HubRingSector) : HubRingEvent
    data object DismissRadial : HubRingEvent
}

internal sealed interface HubRingEffect {
    data object OpenAttachments : HubRingEffect
    data object TriggerSpaceReturn : HubRingEffect
    data object HapticTick : HubRingEffect
    data object StartVoiceRecording : HubRingEffect
    data object FinishVoiceRecording : HubRingEffect
    data object CancelVoiceRecording : HubRingEffect
    data object OpenConfig : HubRingEffect
    data object OpenRuntimeConsole : HubRingEffect
}

internal data class HubRingTransition(
    val phase: HubRingPhase,
    val effects: List<HubRingEffect> = emptyList(),
)

/**
 * Pure state machine governing tap, double-tap, long-press drag, and pinned-click fallback.
 */
internal fun reduceHubRingGesture(
    phase: HubRingPhase,
    event: HubRingEvent,
): HubRingTransition = when (phase) {
    HubRingPhase.Idle -> when (event) {
        HubRingEvent.PressDown -> HubRingTransition(HubRingPhase.Pressing(isSecondTap = false))
        else -> HubRingTransition(phase)
    }

    HubRingPhase.PendingTap -> when (event) {
        HubRingEvent.PressDown -> HubRingTransition(HubRingPhase.Pressing(isSecondTap = true))
        HubRingEvent.DoubleTapWindowElapsed -> HubRingTransition(
            phase = HubRingPhase.Idle,
            effects = listOf(HubRingEffect.OpenAttachments),
        )
        HubRingEvent.PointerCancel -> HubRingTransition(HubRingPhase.Idle)
        else -> HubRingTransition(phase)
    }

    is HubRingPhase.Pressing -> when (event) {
        HubRingEvent.LongPressElapsed -> HubRingTransition(
            phase = HubRingPhase.RadialDragging(),
            effects = listOf(HubRingEffect.HapticTick),
        )
        is HubRingEvent.PointerUp -> when {
            phase.isSecondTap -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = listOf(HubRingEffect.TriggerSpaceReturn),
            )
            event.doubleTapEnabled -> HubRingTransition(HubRingPhase.PendingTap)
            else -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = listOf(HubRingEffect.OpenAttachments),
            )
        }
        HubRingEvent.PointerCancel -> HubRingTransition(HubRingPhase.Idle)
        else -> HubRingTransition(phase)
    }

    is HubRingPhase.RadialDragging -> when (event) {
        is HubRingEvent.DragUpdate -> {
            val nextSector = event.sector
            val moved = phase.hasMovedOutOfCenter || event.outsideCenter || nextSector != null
            val effects = mutableListOf<HubRingEffect>()
            var recording = phase.voiceRecordingStarted
            if (nextSector != phase.activeSector) {
                if (nextSector != null) {
                    effects += HubRingEffect.HapticTick
                }
                if (nextSector == HubRingSector.VOICE && !recording) {
                    effects += HubRingEffect.StartVoiceRecording
                    recording = true
                } else if (phase.activeSector == HubRingSector.VOICE && nextSector != HubRingSector.VOICE && recording) {
                    effects += HubRingEffect.CancelVoiceRecording
                    recording = false
                }
            }
            HubRingTransition(
                phase = HubRingPhase.RadialDragging(
                    activeSector = nextSector,
                    hasMovedOutOfCenter = moved,
                    voiceRecordingStarted = recording,
                ),
                effects = effects,
            )
        }
        is HubRingEvent.PointerUp -> when {
            !phase.hasMovedOutOfCenter && phase.activeSector == null -> {
                HubRingTransition(HubRingPhase.RadialPinned)
            }
            phase.activeSector == HubRingSector.CONFIG -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = listOf(HubRingEffect.OpenConfig),
            )
            phase.activeSector == HubRingSector.RUNTIME -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = listOf(HubRingEffect.OpenRuntimeConsole),
            )
            phase.activeSector == HubRingSector.VOICE -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = listOf(
                    if (phase.voiceRecordingStarted) HubRingEffect.FinishVoiceRecording
                    else HubRingEffect.StartVoiceRecording,
                ),
            )
            else -> HubRingTransition(
                phase = HubRingPhase.Idle,
                effects = if (phase.voiceRecordingStarted) listOf(HubRingEffect.CancelVoiceRecording) else emptyList(),
            )
        }
        HubRingEvent.PointerCancel -> HubRingTransition(
            phase = HubRingPhase.Idle,
            effects = if (phase.voiceRecordingStarted) listOf(HubRingEffect.CancelVoiceRecording) else emptyList(),
        )
        else -> HubRingTransition(phase)
    }

    HubRingPhase.RadialPinned -> when (event) {
        is HubRingEvent.PinnedSectorClick -> HubRingTransition(
            phase = HubRingPhase.Idle,
            effects = listOf(
                when (event.sector) {
                    HubRingSector.CONFIG -> HubRingEffect.OpenConfig
                    HubRingSector.VOICE -> HubRingEffect.StartVoiceRecording
                    HubRingSector.RUNTIME -> HubRingEffect.OpenRuntimeConsole
                },
            ),
        )
        HubRingEvent.DismissRadial,
        HubRingEvent.PointerCancel -> HubRingTransition(HubRingPhase.Idle)
        HubRingEvent.PressDown -> HubRingTransition(HubRingPhase.Idle)
        else -> HubRingTransition(phase)
    }
}

/**
 * Tracks a single active voice-slide recording session so slide cancellation only restores
 * the draft when `asr.start` actually began, while keeping `baseText` across `finish()` so
 * final transcripts delivered during `ASRStatus.Stopping` still merge cleanly.
 */
internal class AsrDraftSession {
    private var baseText: String? = null
    private var active: Boolean = false
    private var cancelled: Boolean = false

    val isActive: Boolean get() = active

    fun begin(currentDraft: String) {
        baseText = currentDraft
        active = true
        cancelled = false
    }

    fun applyTranscript(transcript: String): String? {
        val base = baseText ?: return null
        if (cancelled) return null
        val spacer = if (base.isBlank() || transcript.isBlank()) "" else " "
        return base + spacer + transcript
    }

    fun finish() {
        active = false
        cancelled = false
    }

    fun cancel(): String? {
        cancelled = true
        val restore = if (active) baseText else null
        active = false
        baseText = null
        return restore
    }
}
