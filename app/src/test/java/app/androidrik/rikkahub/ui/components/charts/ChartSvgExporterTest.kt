package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ChartSvgExporterTest {
    @Test
    fun `all six chart styles export standalone valid offline SVG with XML escaping`() {
        val categories = listOf("Q1 & <Start>", "Q2 \"Mid\"", "Q3 'End'")
        val categorical = ChartModel(
            style = ChartStyle.Bar,
            title = "Sales & Growth <2026> ©",
            xAxis = ChartAxis(title = "Quarter", data = categories),
            yAxis = ChartAxis(title = "Revenue (USD)"),
            series = listOf(
                ChartSeries(name = "Product A & B", values = listOf(120.0, -30.0, 200.0)),
                ChartSeries(name = "Product C <D>", values = listOf(80.0, -10.0, 140.0)),
            ),
        )
        val factory = DocumentBuilderFactory.newInstance()
        for (style in listOf(
            ChartStyle.Bar, ChartStyle.Line, ChartStyle.Area, ChartStyle.Step, ChartStyle.StackedBar,
        )) {
            val svg = exportChartToSvg(categorical.copy(style = style), listOf("Product A & B", "Product C <D>"))
            assertTrue("$style missing <svg>", svg.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\""))
            assertTrue("$style missing closing </svg>", svg.endsWith("</svg>"))
            assertFalse("$style must not emit scripts", "<script" in svg.lowercase())
            val withoutXmlns = svg.replace("http://www.w3.org/2000/svg", "")
            assertFalse("$style must not link external URLs", "http://" in withoutXmlns.lowercase() || "https://" in withoutXmlns.lowercase())
            assertTrue("Title must escape & and <", "Sales &amp; Growth &lt;2026&gt; ©" in svg)
            // Must parse cleanly as strict XML.
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(svg.toByteArray(Charsets.UTF_8)))
            assertTrue(doc.documentElement.tagName == "svg")
        }

        val scatter = ChartModel(
            style = ChartStyle.Scatter,
            title = "Latency vs Memory",
            xAxis = ChartAxis(title = "Latency (ms)"),
            yAxis = ChartAxis(title = "Memory (MB)"),
            series = listOf(
                ChartSeries(
                    name = "Runs",
                    points = listOf(ChartPoint(12.0, 256.0), ChartPoint(45.0, 512.0)),
                ),
            ),
        )
        val scatterSvg = exportChartToSvg(scatter, listOf("Runs"))
        assertTrue(scatterSvg.contains("<circle "))
        factory.newDocumentBuilder().parse(ByteArrayInputStream(scatterSvg.toByteArray(Charsets.UTF_8)))
    }
}
