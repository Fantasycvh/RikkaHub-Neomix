package app.androidrik.rikkahub.ui.components.richtext

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FullscreenReaderLogicTest {

    @Test
    fun `stepCodeReaderFontSizeSp clamps bounds and ignores invalid input`() {
        assertEquals(13f, stepCodeReaderFontSizeSp(12f, 1f), 0.0001f)
        assertEquals(MIN_CODE_READER_FONT_SP, stepCodeReaderFontSizeSp(8f, -2f), 0.0001f)
        assertEquals(MAX_CODE_READER_FONT_SP, stepCodeReaderFontSizeSp(31f, 5f), 0.0001f)
        assertEquals(13f, stepCodeReaderFontSizeSp(Float.NaN, 1f), 0.0001f)
        assertEquals(14f, stepCodeReaderFontSizeSp(14f, Float.NaN), 0.0001f)
    }

    @Test
    fun `stepTableReaderScale clamps bounds and handles non-finite input`() {
        assertEquals(1.15f, stepTableReaderScale(1f, TABLE_READER_STEP), 0.0001f)
        assertEquals(MIN_TABLE_READER_SCALE, stepTableReaderScale(0.65f, -0.2f), 0.0001f)
        assertEquals(MAX_TABLE_READER_SCALE, stepTableReaderScale(2.15f, 0.2f), 0.0001f)
        assertEquals(1.1f, stepTableReaderScale(Float.POSITIVE_INFINITY, 0.1f), 0.0001f)
    }

    @Test
    fun `applyPinchZoom multiplies and clamps safely`() {
        assertEquals(15f, applyPinchZoom(12f, 1.25f, 8f, 32f), 0.0001f)
        assertEquals(32f, applyPinchZoom(28f, 1.5f, 8f, 32f), 0.0001f)
        assertEquals(8f, applyPinchZoom(9f, 0.5f, 8f, 32f), 0.0001f)
        assertEquals(12f, applyPinchZoom(12f, Float.NaN, 8f, 32f), 0.0001f)
        assertEquals(12f, applyPinchZoom(12f, 0f, 8f, 32f), 0.0001f)
    }

    @Test
    fun `toggleReaderOrientationOverride switches to opposite orientation then resets`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            toggleReaderOrientationOverride(currentOverride = null, isCurrentlyLandscape = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            toggleReaderOrientationOverride(currentOverride = null, isCurrentlyLandscape = true),
        )
        assertNull(
            toggleReaderOrientationOverride(
                currentOverride = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                isCurrentlyLandscape = true,
            )
        )
    }

    @Test
    fun `buildLineNumbersText formats right-aligned multiline gutter`() {
        assertEquals("", buildLineNumbersText(0, 1))
        assertEquals("1", buildLineNumbersText(1, 1))
        assertEquals(
            " 1\n 2\n 3\n 4\n 5\n 6\n 7\n 8\n 9\n10",
            buildLineNumbersText(10, 2),
        )
    }
}
