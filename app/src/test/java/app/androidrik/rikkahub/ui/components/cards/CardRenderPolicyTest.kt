package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import kotlinx.serialization.json.Json
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardRenderPolicyTest {
    @Test
    fun oldSettingsFollowTheVersionDefaultAndOnlyExplicitWebOptsIn() {
        val old = Json.decodeFromString<DisplaySetting>("{}")
        assertEquals(ChartBackendPreference.FOLLOW_DEFAULT, old.chartBackend)
        assertFalse(resolveCardRenderConfig(old).useWebCharts)
        for (choice in ChartBackendPreference.entries) {
            val saved = Json.encodeToString(DisplaySetting.serializer(), old.copy(chartBackend = choice))
            val restored = Json.decodeFromString<DisplaySetting>(saved)
            assertEquals(choice, restored.chartBackend)
            assertEquals(choice == ChartBackendPreference.WEB, resolveCardRenderConfig(restored).useWebCharts)
        }
    }

    @Test
    fun typedChartsRespectBothVetoesIndependentlyOfAutoPreviewOrBridge() {
        val optIn = DisplaySetting(
            chartBackend = ChartBackendPreference.WEB, codeBlockAutoPreview = false,
            enableHtmlCardInteraction = false, allowHtmlCardExternalResources = true,
        )
        for (mode in AssistantHtmlCardMode.entries) {
            val assistant = Assistant(htmlCardMode = mode)
            assertEquals(mode != AssistantHtmlCardMode.DISABLED, resolveCardRenderConfig(optIn, assistant).useWebCharts)
            assertFalse(resolveCardRenderConfig(optIn.copy(enableHtmlCards = false), assistant).useWebCharts)
        }
    }

    @Test
    fun `follow global tracks display setting and clamps max active cards`() {
        val base = DisplaySetting(
            enableHtmlCards = true,
            codeBlockAutoPreview = true,
            allowHtmlCardExternalResources = true,
            maxActiveHtmlCards = 9,
        )
        val cfg = resolveCardRenderConfig(base, Assistant(htmlCardMode = AssistantHtmlCardMode.FOLLOW_GLOBAL))
        assertTrue(cfg.enabled)
        assertTrue(cfg.autoRenderFencedHtml)
        assertTrue(cfg.autoRenderRawHtml)
        assertTrue(cfg.allowExternalResources)
        assertEquals(4, cfg.maxActiveCards)

        val noAuto = resolveCardRenderConfig(
            base.copy(codeBlockAutoPreview = false, maxActiveHtmlCards = 0),
            Assistant(htmlCardMode = AssistantHtmlCardMode.FOLLOW_GLOBAL),
        )
        assertTrue(noAuto.enabled)
        assertFalse(noAuto.autoRenderFencedHtml)
        assertFalse(noAuto.autoRenderRawHtml)
        assertEquals(1, noAuto.maxActiveCards)
    }

    @Test
    fun `render all overrides codeBlockAutoPreview false when global enabled`() {
        val cfg = resolveCardRenderConfig(
            DisplaySetting(enableHtmlCards = true, codeBlockAutoPreview = false),
            Assistant(htmlCardMode = AssistantHtmlCardMode.RENDER_ALL),
        )
        assertTrue(cfg.enabled)
        assertTrue(cfg.autoRenderFencedHtml)
        assertTrue(cfg.autoRenderRawHtml)
    }

    @Test
    fun `explicit or raw only disables plain html fences and raw html blocks`() {
        val cfg = resolveCardRenderConfig(
            DisplaySetting(enableHtmlCards = true, codeBlockAutoPreview = true),
            Assistant(htmlCardMode = AssistantHtmlCardMode.EXPLICIT_OR_RAW_ONLY),
        )
        assertTrue(cfg.enabled)
        assertFalse(cfg.autoRenderFencedHtml)
        assertFalse(cfg.autoRenderRawHtml)
    }

    @Test
    fun `global disabled overrides assistant render all and assistant disabled turns everything off`() {
        val globalOff = resolveCardRenderConfig(
            DisplaySetting(enableHtmlCards = false, codeBlockAutoPreview = true, allowHtmlCardExternalResources = true),
            Assistant(htmlCardMode = AssistantHtmlCardMode.RENDER_ALL),
        )
        assertFalse(globalOff.enabled)
        assertFalse(globalOff.autoRenderFencedHtml)
        assertFalse(globalOff.autoRenderRawHtml)
        assertFalse(globalOff.allowExternalResources)

        val assistantOff = resolveCardRenderConfig(
            DisplaySetting(enableHtmlCards = true, codeBlockAutoPreview = true, allowHtmlCardExternalResources = true),
            Assistant(htmlCardMode = AssistantHtmlCardMode.DISABLED),
        )
        assertFalse(assistantOff.enabled)
        assertFalse(assistantOff.autoRenderFencedHtml)
        assertFalse(assistantOff.autoRenderRawHtml)
        assertFalse(assistantOff.allowExternalResources)
    }
}
