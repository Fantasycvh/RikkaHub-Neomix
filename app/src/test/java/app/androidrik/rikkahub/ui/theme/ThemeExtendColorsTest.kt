package app.androidrik.rikkahub.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemeExtendColorsTest {

    @Test
    fun `deriveExtendGrayScale derives gray steps and preserves semantic colors on light surface`() {
        val base = lightExtendColors()
        val surface = Color(0xFFF3F6FB)
        val onSurface = Color(0xFF181C24)
        val derived = deriveExtendGrayScale(base, surface, onSurface)

        assertNotEquals(base.gray1, derived.gray1)
        assertNotEquals(derived.gray1, derived.gray5)
        assertNotEquals(derived.gray5, derived.gray10)
        assertEquals(base.red8, derived.red8)
        assertEquals(base.orange8, derived.orange8)
        assertEquals(base.green8, derived.green8)
        assertEquals(base.blue8, derived.blue8)
    }

    @Test
    fun `deriveExtendGrayScale derives distinct dark surface tones without collapsing`() {
        val base = darkExtendColors()
        val surface = Color(0xFF11151D)
        val onSurface = Color(0xFFE6ECF5)
        val derived = deriveExtendGrayScale(base, surface, onSurface)

        val steps = listOf(
            derived.gray1,
            derived.gray2,
            derived.gray3,
            derived.gray4,
            derived.gray5,
            derived.gray6,
            derived.gray7,
            derived.gray8,
            derived.gray9,
            derived.gray10,
        )
        assertEquals(10, steps.toSet().size)
        assertEquals(base.green8, derived.green8)
    }
}
