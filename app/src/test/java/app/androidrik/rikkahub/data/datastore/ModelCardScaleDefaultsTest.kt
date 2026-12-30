package app.androidrik.rikkahub.data.datastore

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

class ModelCardScaleDefaultsTest {

    @Test
    fun `all four model and provider card scales default to 81 percent`() {
        val defaults = DisplaySetting()
        assertEquals(DEFAULT_MODEL_CARD_SCALE, defaults.modelPickerCardScale, 0f)
        assertEquals(DEFAULT_MODEL_CARD_SCALE, defaults.modelManageCardScale, 0f)
        assertEquals(DEFAULT_MODEL_CARD_SCALE, defaults.modelAddCardScale, 0f)
        assertEquals(DEFAULT_MODEL_CARD_SCALE, defaults.providerCardScale, 0f)
        assertEquals(81, (defaults.modelPickerCardScale * 100).roundToInt())
        assertEquals(81, (defaults.modelManageCardScale * 100).roundToInt())
        assertEquals(81, (defaults.modelAddCardScale * 100).roundToInt())
        assertEquals(81, (defaults.providerCardScale * 100).roundToInt())
    }

    @Test
    fun `legacy json without card scale fields decodes to 81 percent and custom scales round-trip`() {
        val decoded = Json.decodeFromString<DisplaySetting>("{}")
        assertEquals(0.81f, decoded.modelPickerCardScale, 0f)
        assertEquals(0.81f, decoded.modelManageCardScale, 0f)
        assertEquals(0.81f, decoded.modelAddCardScale, 0f)
        assertEquals(0.81f, decoded.providerCardScale, 0f)

        val custom = DisplaySetting(
            modelPickerCardScale = 0.92f,
            modelManageCardScale = 1.05f,
            modelAddCardScale = 0.75f,
            providerCardScale = 1.2f,
        )
        val roundTripped = Json.decodeFromString<DisplaySetting>(Json.encodeToString(custom))
        assertEquals(0.92f, roundTripped.modelPickerCardScale, 0f)
        assertEquals(1.05f, roundTripped.modelManageCardScale, 0f)
        assertEquals(0.75f, roundTripped.modelAddCardScale, 0f)
        assertEquals(1.2f, roundTripped.providerCardScale, 0f)
    }
}
