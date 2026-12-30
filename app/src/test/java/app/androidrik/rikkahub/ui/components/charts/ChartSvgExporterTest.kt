package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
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

    @Test
    fun `all six p1 extended chart styles including dual-axis combo export valid XML SVGs`() {
        val factory = DocumentBuilderFactory.newInstance()
        val fixtures = listOf(
            ChartModel(
                style = ChartStyle.HorizontalBar,
                title = "Latency <ms>",
                xAxis = ChartAxis(data = listOf("Model & A", "Model B")),
                yAxis = ChartAxis(title = "ms"),
                series = listOf(ChartSeries(name = "P50", values = listOf(12.0, 28.0))),
            ) to listOf("P50"),
            ChartModel(
                style = ChartStyle.Pie,
                title = "Share",
                xAxis = ChartAxis(data = listOf("One")),
                series = listOf(ChartSeries(name = "Part", values = listOf(100.0))),
            ) to listOf("Part"),
            ChartModel(
                style = ChartStyle.Donut,
                title = "Donut",
                xAxis = ChartAxis(data = listOf("A", "B", "C")),
                series = listOf(ChartSeries(name = "Mix", values = listOf(40.0, 35.0, 25.0))),
            ) to listOf("Mix"),
            ChartModel(
                style = ChartStyle.StackedPercentBar,
                title = "100% Mix",
                xAxis = ChartAxis(data = listOf("Q1", "Q2")),
                series = listOf(
                    ChartSeries(name = "Cloud", values = listOf(30.0, 70.0)),
                    ChartSeries(name = "Local", values = listOf(70.0, 30.0)),
                ),
            ) to listOf("Cloud", "Local"),
            ChartModel(
                style = ChartStyle.Radar,
                title = "Capability",
                xAxis = ChartAxis(data = listOf("Speed", "Cost", "Code", "Math")),
                yAxis = ChartAxis(max = 100.0),
                series = listOf(
                    ChartSeries(name = "Alpha", values = listOf(80.0, 75.0, 90.0, 85.0)),
                    ChartSeries(name = "Beta", values = listOf(70.0, 95.0, 75.0, 80.0)),
                ),
            ) to listOf("Alpha", "Beta"),
            ChartModel(
                style = ChartStyle.Combo,
                title = "Traffic & Latency",
                xAxis = ChartAxis(data = listOf("Mon", "Tue", "Wed")),
                yAxis = ChartAxis(title = "Requests"),
                y2Axis = ChartAxis(title = "ms"),
                series = listOf(
                    ChartSeries(name = "Req", kind = ChartSeriesKind.Bar, values = listOf(120.0, 180.0, 150.0)),
                    ChartSeries(name = "P95", kind = ChartSeriesKind.Line, yAxisIndex = 1, values = listOf(35.0, 52.0, 41.0)),
                ),
            ) to listOf("Req", "P95"),
        )
        for ((model, names) in fixtures) {
            val svg = exportChartToSvg(model, names)
            assertTrue("${model.style} missing svg header", svg.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\""))
            assertFalse("${model.style} must not include scripts", "<script" in svg.lowercase())
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(svg.toByteArray(Charsets.UTF_8)))
            assertTrue(doc.documentElement.tagName == "svg")
        }
    }

    @Test fun allSlicesAndSmallMagnitudesSurviveExport() {
        val model = ChartModel(ChartStyle.Pie, xAxis = ChartAxis(data = List(24) { "Very long label $it" }),
            series = listOf(ChartSeries(values = List(24) { 1e-15 })))
        val svg = exportChartToSvg(model, width = 320)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream())
        assertTrue(doc.documentElement.textContent.contains("Very long label 23 (4%)"))
        assertTrue(doc.documentElement.getAttribute("height").toInt() > 440)
    }
}
