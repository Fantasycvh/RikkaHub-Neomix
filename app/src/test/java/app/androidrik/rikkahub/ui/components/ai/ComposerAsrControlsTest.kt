package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import app.androidrik.asr.ASRState
import app.androidrik.asr.ASRStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerAsrControlsTest {
    @Test
    fun `audio samples invalidate the waveform but not the composer controls`() {
        val raw = mutableStateOf(ASRState(status = ASRStatus.Listening, isAvailable = true))
        val controls = raw.composerAsrControls()
        val changed = mutableSetOf<String>()
        val observer = SnapshotStateObserver { it() }
        val invalidate: (String) -> Unit = { changed.add(it) }
        observer.start()
        try {
            observer.observeReads("composer", invalidate) { assertTrue(controls.value.isRecording) }
            observer.observeReads("waveform", invalidate) { raw.value.amplitudes }
            Snapshot.withMutableSnapshot {
                raw.value = raw.value.copy(amplitudes = listOf(0.2f, 0.5f), transcript = "draft")
            }
            assertEquals(setOf("waveform"), changed)
            Snapshot.withMutableSnapshot {
                raw.value = raw.value.copy(status = ASRStatus.Error, isAvailable = false, errorMessage = "offline")
            }
            assertTrue("composer" in changed)
            assertEquals(ASRState(status = ASRStatus.Error, errorMessage = "offline"), controls.value)
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}
