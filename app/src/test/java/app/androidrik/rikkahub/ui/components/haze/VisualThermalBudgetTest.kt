package app.androidrik.rikkahub.ui.components.haze

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualThermalBudgetTest {

    @Test
    fun `resolves thermal tier from thermal status and power save mode`() {
        assertEquals(
            DeviceThermalTier.NORMAL,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_NONE, powerSaveMode = false),
        )
        assertEquals(
            DeviceThermalTier.NORMAL,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_LIGHT, powerSaveMode = false),
        )
        assertEquals(
            DeviceThermalTier.ELEVATED,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_NONE, powerSaveMode = true),
        )
        assertEquals(
            DeviceThermalTier.ELEVATED,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_MODERATE, powerSaveMode = false),
        )
        assertEquals(
            DeviceThermalTier.CRITICAL,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_SEVERE, powerSaveMode = false),
        )
        assertEquals(
            DeviceThermalTier.CRITICAL,
            resolveDeviceThermalTier(PowerManager.THERMAL_STATUS_CRITICAL, powerSaveMode = true),
        )
    }

    @Test
    fun `tier policies downgrade glass on elevated and disable live blur on critical`() {
        assertFalse(shouldDowngradeGlassToBlur(DeviceThermalTier.NORMAL))
        assertFalse(shouldDisableLiveBlur(DeviceThermalTier.NORMAL))

        assertTrue(shouldDowngradeGlassToBlur(DeviceThermalTier.ELEVATED))
        assertFalse(shouldDisableLiveBlur(DeviceThermalTier.ELEVATED))

        assertTrue(shouldDowngradeGlassToBlur(DeviceThermalTier.CRITICAL))
        assertTrue(shouldDisableLiveBlur(DeviceThermalTier.CRITICAL))
    }

    @Test
    fun `bubble glass backend steps down cleanly under thermal tiers`() {
        assertEquals(BubbleGlassBackend.GLASS, bubbleGlassBackend(33, true, DeviceThermalTier.NORMAL))
        assertEquals(BubbleGlassBackend.BLUR, bubbleGlassBackend(33, true, DeviceThermalTier.ELEVATED))
        assertEquals(BubbleGlassBackend.STATIC, bubbleGlassBackend(33, true, DeviceThermalTier.CRITICAL))

        assertEquals(BubbleGlassBackend.BLUR, bubbleGlassBackend(31, true, DeviceThermalTier.NORMAL))
        assertEquals(BubbleGlassBackend.BLUR, bubbleGlassBackend(31, true, DeviceThermalTier.ELEVATED))
        assertEquals(BubbleGlassBackend.STATIC, bubbleGlassBackend(31, true, DeviceThermalTier.CRITICAL))

        assertEquals(BubbleGlassBackend.STATIC, bubbleGlassBackend(30, true, DeviceThermalTier.NORMAL))
        assertEquals(BubbleGlassBackend.STATIC, bubbleGlassBackend(33, false, DeviceThermalTier.NORMAL))
    }
}
