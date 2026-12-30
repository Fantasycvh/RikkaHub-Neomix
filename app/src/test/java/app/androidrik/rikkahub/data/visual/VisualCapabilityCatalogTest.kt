package app.androidrik.rikkahub.data.visual

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardLocalAssets
import app.androidrik.rikkahub.ui.components.richtext.metricTable
import app.androidrik.rikkahub.ui.components.richtext.progressSpec
import app.androidrik.rikkahub.ui.components.richtext.ratingSpec
import app.androidrik.rikkahub.ui.components.richtext.rankingSpec
import app.androidrik.rikkahub.ui.components.richtext.sparklineSpec
import app.androidrik.rikkahub.ui.components.richtext.toTableChart
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualCapabilityCatalogTest {
    @Test
    fun `catalog has unique ids, covers every category, and references only allowed local assets`() {
        val items = VisualCapabilityCatalog.items
        assertEquals(35, items.size)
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
    fun `all catalog samples pass real parsers and schema validators`() {
        for (item in VisualCapabilityCatalog.items) {
            when (item.renderKind) {
                VisualCapabilityRenderKind.MARKDOWN -> {
                    val doc = parseMarkdown(item.sampleContent)
                    assertTrue("${item.id} produced no blocks", doc.blocks.isNotEmpty())
                    when (item.id) {
                        "markdown_callout" -> {
                            assertTrue(doc.blocks.any { it is MarkdownBlock.Callout })
                        }
                        "markdown_steps_timeline" -> {
                            val names = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().map { it.name }.toSet()
                            assertTrue("steps" in names && "timeline" in names)
                        }
                        "markdown_tabs_compare" -> {
                            val names = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().map { it.name }.toSet()
                            assertTrue("tabs" in names && "compare" in names)
                        }
                        "markdown_file_tree" -> {
                            assertTrue(doc.blocks.filterIsInstance<MarkdownBlock.CodeBlock>().any { it.language == "tree" })
                        }
                        "markdown_inline_extras" -> {
                            val inlines = doc.blocks.filterIsInstance<MarkdownBlock.Paragraph>().flatMap { it.content }
                            assertTrue(inlines.any { it is MarkdownInline.Kbd })
                            assertTrue(inlines.any { it is MarkdownInline.Highlight })
                            assertTrue(inlines.any { it is MarkdownInline.Spoiler })
                            assertTrue(inlines.any { it is MarkdownInline.FootnoteRef })
                            assertTrue(doc.blocks.any { it is MarkdownBlock.Footnotes })
                        }
                        "table_to_chart" -> {
                            val table = doc.blocks.filterIsInstance<MarkdownBlock.Table>().single()
                            val tableChart = table.toTableChart()
                            assertNotNull("${item.id} table should convert to chart", tableChart)
                            assertTrue(tableChart!!.columns.isNotEmpty())
                        }
                        "kpi_metrics" -> {
                            val c = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().single { it.name == "metrics" }
                            assertNotNull(c.metricTable())
                        }
                        "markdown_progress" -> {
                            val c = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().single { it.name == "progress" }
                            assertNotNull(c.progressSpec())
                        }
                        "markdown_rating" -> {
                            val c = doc.blocks.single() as MarkdownBlock.CustomContainer
                            assertEquals(2, c.ratingSpec()?.size)
                        }
                        "markdown_ranking" -> {
                            val c = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().single { it.name == "ranking" }
                            assertNotNull(c.rankingSpec())
                        }
                        "markdown_sparkline" -> {
                            val c = doc.blocks.filterIsInstance<MarkdownBlock.CustomContainer>().single { it.name == "sparkline" }
                            assertNotNull(c.sparklineSpec())
                        }
                        "latex_math" -> {
                            val inlines = doc.blocks.filterIsInstance<MarkdownBlock.Paragraph>().flatMap { it.content }
                            assertTrue(inlines.any { it is MarkdownInline.Math })
                        }
                        else -> error("Unhandled MARKDOWN item in contract test: ${item.id}")
                    }
                }

                VisualCapabilityRenderKind.CHART_TOOL -> {
                    val result = ChartModel.parse(item.sampleContent)
                    assertTrue(
                        "${item.id} sample must be valid v1 ChartModel JSON, got $result",
                        result is ChartParseResult.Success,
                    )
                    val model = (result as ChartParseResult.Success).model
                    when (item.id) {
                        "chart_heatmap" -> assertEquals(ChartStyle.Heatmap, model.style)
                        "chart_boxplot" -> assertEquals(ChartStyle.Boxplot, model.style)
                        "chart_bubble" -> assertEquals(ChartStyle.Bubble, model.style)
                        "chart_waterfall" -> assertEquals(ChartStyle.Waterfall, model.style)
                        "chart_histogram" -> assertEquals(ChartStyle.Histogram, model.style)
                        "chart_display_tool" -> {
                            assertEquals(ChartStyle.Area, model.style)
                            assertEquals(listOf("Mon", "Tue", "Wed", "Thu"), model.xAxis.data)
                            assertEquals("ms", model.yAxis.title)
                        }
                        else -> error(item.id)
                    }
                }

                VisualCapabilityRenderKind.MERMAID -> {
                    val doc = parseMarkdown(item.sampleContent)
                    val code = doc.blocks.filterIsInstance<MarkdownBlock.CodeBlock>().singleOrNull { it.language == "mermaid" }
                    assertNotNull("${item.id} must parse as closed mermaid code block", code)
                    assertTrue(code!!.closed && code.code.trimStart().startsWith("graph LR"))
                }

                VisualCapabilityRenderKind.HTML_CARD -> {
                    assertTrue("${item.id} missing script asset tag", "<script src=\"$CARD_ASSET_BASE_URL" in item.sampleContent)
                    for (asset in item.requiredAssets) {
                        assertTrue("${item.id} sample missing asset $asset", "$CARD_ASSET_BASE_URL$asset" in item.sampleContent)
                    }
                }
            }
        }
    }

    @Test
    fun `availability predicates honor HTML cards, callout style, LaTeX, and chart_display assistant tool`() {
        val fullOn = DisplaySetting(
            enableHtmlCards = true,
            enableLatexRendering = true,
            calloutStyle = CalloutStyle.SOFT_CARD,
        )
        val chartToolItem = VisualCapabilityCatalog.items.single { it.id == "chart_display_tool" }

        assertEquals(
            VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL,
            VisualCapabilityCatalog.availability(chartToolItem, VisualCapabilityEnvironment(fullOn, chartToolEnabled = null)),
        )
        assertEquals(
            VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL,
            VisualCapabilityCatalog.availability(chartToolItem, VisualCapabilityEnvironment(fullOn, chartToolEnabled = false)),
        )
        assertEquals(
            VisualCapabilityAvailability.READY,
            VisualCapabilityCatalog.availability(chartToolItem, VisualCapabilityEnvironment(fullOn, chartToolEnabled = true)),
        )
        assertEquals(VisualCapabilityCatalog.items.size - 6, VisualCapabilityCatalog.availableItems(fullOn).size)
        assertEquals(
            VisualCapabilityCatalog.items.size,
            VisualCapabilityCatalog.availableItems(VisualCapabilityEnvironment(fullOn, chartToolEnabled = true)).size,
        )

        val noCards = fullOn.copy(enableHtmlCards = false)
        assertTrue(VisualCapabilityCatalog.availableItems(noCards).none { it.renderKind == VisualCapabilityRenderKind.HTML_CARD })

        val plainCallout = fullOn.copy(calloutStyle = CalloutStyle.PLAIN)
        assertTrue(VisualCapabilityCatalog.availableItems(plainCallout).none { it.id == "markdown_callout" })

        val noLatex = fullOn.copy(enableLatexRendering = false)
        assertTrue(VisualCapabilityCatalog.availableItems(noLatex).none { it.id == "latex_math" })
    }
}
