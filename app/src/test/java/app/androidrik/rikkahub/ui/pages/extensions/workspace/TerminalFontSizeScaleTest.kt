package app.androidrik.rikkahub.ui.pages.extensions.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalFontSizeScaleTest {

    @Test
    fun `evaluateTerminalPinchScale steps up and resets factor at upper threshold`() {
        val result = evaluateTerminalPinchScale(1.12f)
        assertEquals(1, result.deltaSp)
        assertEquals(1f, result.nextScaleFactor, 0.0001f)

        val higher = evaluateTerminalPinchScale(1.4f)
        assertEquals(1, higher.deltaSp)
        assertEquals(1f, higher.nextScaleFactor, 0.0001f)
    }

    @Test
    fun `evaluateTerminalPinchScale steps down and resets factor at lower threshold`() {
        val result = evaluateTerminalPinchScale(0.88f)
        assertEquals(-1, result.deltaSp)
        assertEquals(1f, result.nextScaleFactor, 0.0001f)

        val lower = evaluateTerminalPinchScale(0.6f)
        assertEquals(-1, lower.deltaSp)
        assertEquals(1f, lower.nextScaleFactor, 0.0001f)
    }

    @Test
    fun `evaluateTerminalPinchScale accumulates inside dead zone and resets invalid values`() {
        val inside = evaluateTerminalPinchScale(1.05f)
        assertEquals(0, inside.deltaSp)
        assertEquals(1.05f, inside.nextScaleFactor, 0.0001f)

        val nan = evaluateTerminalPinchScale(Float.NaN)
        assertEquals(0, nan.deltaSp)
        assertEquals(1f, nan.nextScaleFactor, 0.0001f)

        val negative = evaluateTerminalPinchScale(-2f)
        assertEquals(0, negative.deltaSp)
        assertEquals(1f, negative.nextScaleFactor, 0.0001f)
    }
}
