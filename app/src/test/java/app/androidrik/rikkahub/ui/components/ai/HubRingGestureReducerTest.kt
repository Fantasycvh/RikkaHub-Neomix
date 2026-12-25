package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubRingGestureReducerTest {

    @Test
    fun `single tap opens immediately when double tap disabled`() {
        val down = reduceHubRingGesture(HubRingPhase.Idle, HubRingEvent.PressDown)
        assertEquals(HubRingPhase.Pressing(isSecondTap = false), down.phase)
        assertTrue(down.effects.isEmpty())

        val up = reduceHubRingGesture(down.phase, HubRingEvent.PointerUp(doubleTapEnabled = false))
        assertEquals(HubRingPhase.Idle, up.phase)
        assertEquals(listOf(HubRingEffect.OpenAttachments), up.effects)
    }

    @Test
    fun `single tap waits for double tap window and opens attachments on expiry`() {
        val down = reduceHubRingGesture(HubRingPhase.Idle, HubRingEvent.PressDown)
        val up = reduceHubRingGesture(down.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.PendingTap, up.phase)
        assertTrue(up.effects.isEmpty())

        val expired = reduceHubRingGesture(up.phase, HubRingEvent.DoubleTapWindowElapsed)
        assertEquals(HubRingPhase.Idle, expired.phase)
        assertEquals(listOf(HubRingEffect.OpenAttachments), expired.effects)
    }

    @Test
    fun `double tap triggers space return and second long press switches to radial menu`() {
        val firstTapUp = HubRingPhase.PendingTap
        val secondDown = reduceHubRingGesture(firstTapUp, HubRingEvent.PressDown)
        assertEquals(HubRingPhase.Pressing(isSecondTap = true), secondDown.phase)

        val secondUp = reduceHubRingGesture(secondDown.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.Idle, secondUp.phase)
        assertEquals(listOf(HubRingEffect.TriggerSpaceReturn), secondUp.effects)

        val secondLong = reduceHubRingGesture(secondDown.phase, HubRingEvent.LongPressElapsed)
        assertEquals(HubRingPhase.RadialDragging(), secondLong.phase)
        assertEquals(listOf(HubRingEffect.HapticTick), secondLong.effects)
    }

    @Test
    fun `long press release in place enters pinned mode and supports click actions`() {
        val drag = reduceHubRingGesture(HubRingPhase.Pressing(), HubRingEvent.LongPressElapsed)
        assertEquals(HubRingPhase.RadialDragging(), drag.phase)
        assertEquals(listOf(HubRingEffect.HapticTick), drag.effects)

        val pinned = reduceHubRingGesture(drag.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.RadialPinned, pinned.phase)
        assertTrue(pinned.effects.isEmpty())

        assertEquals(
            HubRingTransition(HubRingPhase.Idle, listOf(HubRingEffect.OpenConfig)),
            reduceHubRingGesture(HubRingPhase.RadialPinned, HubRingEvent.PinnedSectorClick(HubRingSector.CONFIG)),
        )
        assertEquals(
            HubRingTransition(HubRingPhase.Idle, listOf(HubRingEffect.StartVoiceRecording)),
            reduceHubRingGesture(HubRingPhase.RadialPinned, HubRingEvent.PinnedSectorClick(HubRingSector.VOICE)),
        )
        assertEquals(
            HubRingTransition(HubRingPhase.Idle, listOf(HubRingEffect.OpenRuntimeConsole)),
            reduceHubRingGesture(HubRingPhase.RadialPinned, HubRingEvent.PinnedSectorClick(HubRingSector.RUNTIME)),
        )
        assertEquals(
            HubRingTransition(HubRingPhase.Idle, emptyList()),
            reduceHubRingGesture(HubRingPhase.RadialPinned, HubRingEvent.DismissRadial),
        )
    }

    @Test
    fun `sliding into config or runtime opens target on release`() {
        val start = HubRingPhase.RadialDragging()
        val toConfig = reduceHubRingGesture(start, HubRingEvent.DragUpdate(HubRingSector.CONFIG, outsideCenter = true))
        assertEquals(listOf(HubRingEffect.HapticTick), toConfig.effects)
        val openConfig = reduceHubRingGesture(toConfig.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.Idle, openConfig.phase)
        assertEquals(listOf(HubRingEffect.OpenConfig), openConfig.effects)

        val toRuntime = reduceHubRingGesture(start, HubRingEvent.DragUpdate(HubRingSector.RUNTIME, outsideCenter = true))
        assertEquals(listOf(HubRingEffect.HapticTick), toRuntime.effects)
        val openRuntime = reduceHubRingGesture(toRuntime.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.Idle, openRuntime.phase)
        assertEquals(listOf(HubRingEffect.OpenRuntimeConsole), openRuntime.effects)
    }

    @Test
    fun `sliding into voice starts immediately, finishes on release, and cancels on return or abort`() {
        val start = HubRingPhase.RadialDragging()
        val enterVoice = reduceHubRingGesture(start, HubRingEvent.DragUpdate(HubRingSector.VOICE, outsideCenter = true))
        assertEquals(listOf(HubRingEffect.HapticTick, HubRingEffect.StartVoiceRecording), enterVoice.effects)

        val finish = reduceHubRingGesture(enterVoice.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.Idle, finish.phase)
        assertEquals(listOf(HubRingEffect.FinishVoiceRecording), finish.effects)

        val backCenter = reduceHubRingGesture(enterVoice.phase, HubRingEvent.DragUpdate(null, outsideCenter = false))
        assertEquals(listOf(HubRingEffect.CancelVoiceRecording), backCenter.effects)
        val releaseAfterReturn = reduceHubRingGesture(backCenter.phase, HubRingEvent.PointerUp(doubleTapEnabled = true))
        assertEquals(HubRingPhase.Idle, releaseAfterReturn.phase)
        assertTrue(releaseAfterReturn.effects.isEmpty())

        val slideToOther = reduceHubRingGesture(enterVoice.phase, HubRingEvent.DragUpdate(HubRingSector.CONFIG, outsideCenter = true))
        assertEquals(listOf(HubRingEffect.HapticTick, HubRingEffect.CancelVoiceRecording), slideToOther.effects)

        val cancelled = reduceHubRingGesture(enterVoice.phase, HubRingEvent.PointerCancel)
        assertEquals(HubRingPhase.Idle, cancelled.phase)
        assertEquals(listOf(HubRingEffect.CancelVoiceRecording), cancelled.effects)
    }

    @Test
    fun `sector geometry resolves left center right hysteresis and cancel boundaries`() {
        val activate = 40f
        val cancel = 24f
        val max = 160f

        assertNull(resolveHubRingSector(0f, -20f, activate, cancel, max, currentSector = null))
        assertEquals(HubRingSector.VOICE, resolveHubRingSector(0f, -60f, activate, cancel, max, currentSector = null))
        assertEquals(HubRingSector.CONFIG, resolveHubRingSector(-60f, -30f, activate, cancel, max, currentSector = null))
        assertEquals(HubRingSector.RUNTIME, resolveHubRingSector(60f, -30f, activate, cancel, max, currentSector = null))

        // Hysteresis keeps current sector between cancel and activate radius.
        assertEquals(
            HubRingSector.VOICE,
            resolveHubRingSector(0f, -30f, activate, cancel, max, currentSector = HubRingSector.VOICE),
        )
        assertNull(resolveHubRingSector(0f, -18f, activate, cancel, max, currentSector = HubRingSector.VOICE))
        // Beyond max radius or clearly downward cancels.
        assertNull(resolveHubRingSector(0f, -200f, activate, cancel, max, currentSector = HubRingSector.VOICE))
        assertNull(resolveHubRingSector(40f, 30f, activate, cancel, max, currentSector = null))
    }

    @Test
    fun `display setting defaults to standard and round trips hub ring`() {
        val defaultDecoded = JsonInstant.decodeFromString<DisplaySetting>("{}")
        assertEquals(ChatInputInteractionMode.STANDARD, defaultDecoded.chatInputInteractionMode)
        assertTrue(defaultDecoded.hubRingDoubleTapEnabled)

        val hubRing = DisplaySetting(
            chatInputInteractionMode = ChatInputInteractionMode.HUB_RING,
            hubRingDoubleTapEnabled = false,
            hubRingFirstRunHintShown = true,
        )
        val decoded = JsonInstant.decodeFromString<DisplaySetting>(JsonInstant.encodeToString(hubRing))
        assertEquals(ChatInputInteractionMode.HUB_RING, decoded.chatInputInteractionMode)
        assertEquals(false, decoded.hubRingDoubleTapEnabled)
        assertEquals(true, decoded.hubRingFirstRunHintShown)
    }

    @Test
    fun `asr draft session preserves user draft when cancel occurs without starting recording`() {
        val session = AsrDraftSession()
        assertFalse(session.isActive)
        // Unconfigured ASR or missing permission -> cancel must not clear or overwrite existing draft
        assertNull(session.cancel())

        // Previous completed recording keeps trailing Stopping transcript delivery, then clears active flag
        session.begin("draft 1")
        assertTrue(session.isActive)
        session.finish()
        assertFalse(session.isActive)
        assertEquals("draft 1 final", session.applyTranscript("final"))
        // Later cancel without a new begin() must not roll back newer edits to "draft 1"
        assertNull(session.cancel())

        // Active recording cancel restores original draft and ignores late callbacks
        session.begin("draft 2")
        assertEquals("draft 2 voice", session.applyTranscript("voice"))
        assertEquals("draft 2", session.cancel())
        assertFalse(session.isActive)
        assertNull(session.applyTranscript("late"))
    }
}
