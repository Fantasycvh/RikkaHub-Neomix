package app.androidrik.rikkahub.data.visual

import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardLocalAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualCapabilityCatalogTest {
    @Test
    fun `catalog has unique ids, covers every category, and references only allowed local assets`() {
        val items = VisualCapabilityCatalog.items
        assertTrue(items.size >= 18)
        assertEquals(items.size, items.map { it.id }.toSet().size)
        assertEquals(VisualCapabilityCategory.entries.toSet(), items.map { it.category }.toSet())

        val forbidden = listOf("http://", "esm.sh", "jsdelivr", "unpkg", "cdnjs", "100vh")
        for (item in items) {
            assertTrue("${item.id} syntaxSummary blank", item.syntaxSummary.isNotBlank())
            assertTrue("${item.id} sampleContent blank", item.sampleContent.isNotBlank())
            assertTrue("${item.id} unknown required asset", item.requiredAssets.all { it in CardLocalAssets.ALLOWED_ASSET_PATHS })
            for (bad in forbidden) {
                assertFalse("${item.id} contains forbidden token $bad", bad in item.sampleContent.lowercase())
            }
            if (item.renderKind == VisualCapabilityRenderKind.HTML_CARD) {
                assertTrue("${item.id} HTML card must reference local assets", CARD_ASSET_BASE_URL in item.sampleContent)
            }
        }
    }

    @Test
    fun `availability predicates honor HTML cards, callout style, and LaTeX toggles`() {
        val defaultOn = DisplaySetting()
        val fullOn = defaultOn.copy(enableHtmlCards = true, enableLatexRendering = true, calloutStyle = CalloutStyle.SOFT_CARD)
        assertEquals(VisualCapabilityCatalog.items.size, VisualCapabilityCatalog.availableItems(fullOn).size)

        val noCards = fullOn.copy(enableHtmlCards = false)
        assertTrue(VisualCapabilityCatalog.availableItems(noCards).none { it.renderKind == VisualCapabilityRenderKind.HTML_CARD })

        val plainCallout = fullOn.copy(calloutStyle = CalloutStyle.PLAIN)
        assertTrue(VisualCapabilityCatalog.availableItems(plainCallout).none { it.id == "markdown_callout" })

        val noLatex = fullOn.copy(enableLatexRendering = false)
        assertTrue(VisualCapabilityCatalog.availableItems(noLatex).none { it.id == "latex_math" })
    }
}
