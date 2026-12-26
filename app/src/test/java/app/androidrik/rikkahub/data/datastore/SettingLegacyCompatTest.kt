package app.androidrik.rikkahub.data.datastore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1（包 5）legacy settings contract (design §8.4 invariant 4): the retired
 * `enableDiagramRendering` flag must still deserialize from old JSON/backups and re-serialize
 * unchanged, even though nothing reads it for rendering or prompt assembly any more.
 */
@Suppress("DEPRECATION")
class SettingLegacyCompatTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `old json without the flag keeps the legacy default`() {
        val decoded = json.decodeFromString(DisplaySetting.serializer(), "{}")
        assertTrue(decoded.enableDiagramRendering)
    }

    @Test
    fun `explicitly disabled flag survives a backup round trip`() {
        val decoded = json.decodeFromString(
            DisplaySetting.serializer(),
            """{"enableDiagramRendering":false}""",
        )
        assertFalse(decoded.enableDiagramRendering)

        val encoded = json.encodeToString(DisplaySetting.serializer(), decoded)
        val tree = json.parseToJsonElement(encoded).jsonObject
        assertFalse(tree.getValue("enableDiagramRendering").jsonPrimitive.boolean)
    }

    @Test
    fun `unknown future keys do not break legacy restoration`() {
        val decoded = json.decodeFromString(
            DisplaySetting.serializer(),
            """{"enableDiagramRendering":true,"someFutureFlag":42}""",
        )
        assertTrue(decoded.enableDiagramRendering)
        assertEquals(true, decoded.enableHtmlCards)
    }

    @Test
    fun `rendering still keys off latex and card switches only`() {
        val decoded = json.decodeFromString(
            DisplaySetting.serializer(),
            """{"enableLatexRendering":false,"enableHtmlCards":false,"enableDiagramRendering":true}""",
        )
        assertFalse(decoded.enableLatexRendering)
        assertFalse(decoded.enableHtmlCards)
    }
}
