package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardThemeColors
import app.androidrik.rikkahub.ui.components.charts.CHART_LIBRARY
import app.androidrik.rikkahub.ui.components.charts.ChartWebDocument
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.charts.buildGeometry
import app.androidrik.rikkahub.ui.components.message.isSuccessfulChartDisplay
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Design §11.7 C-B. Export fixtures use the APK asset, not a library downloaded by the browser. */
class ChartWebExportTest {
    private val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved data") { "Series $it" }
    private val appDir = listOf(File("."), File("app")).first { it.resolve("src/main/assets/cards").isDirectory }
    private val library by lazy { appDir.resolve("src/main/assets/cards/$CHART_LIBRARY").readBytes() }
    private val line = """{"title":"Trend","style":"line","x_axis":{"title":"Month","data":["Jan","Feb","Feb"]},"y_axis":{"title":"Rate","min":0,"max":1,"format":".1%"},"series":[{"color":"#f80","values":[0.125,0.5,0.8]}]}"""
    private val bar = """{"style":"bar","series":[{"name":"North","values":[-3,4,8]},{"values":[2,6,1]}]}"""
    private val scatter = """{"style":"scatter","x_axis":{"title":"Time","scale":"log","min":1,"max":1000},"y_axis":{"scale":"log"},"series":[{"name":"Size","points":[{"x":1,"y":0.1},{"x":100,"y":100}]}]}"""
    private val injection = "</script><script>window.injected=1</script><img src=\"https://invalid.test/\"> & 🐈\u2028\u2029"
    private val attack = """{"title":${JsonPrimitive(injection)},"style":"bar","series":[{"name":${JsonPrimitive(injection)},"values":[2]}]}"""

    private fun model(raw: String) = requireNotNull(ChartModel.fromJson(Json.parseToJsonElement(raw)))

    @Test
    fun onlyCompletedSuccessfulCallsAreEligible() {
        fun call(output: String?, name: String = "chart_display") = UIMessagePart.Tool(
            toolCallId = "id", toolName = name, input = line,
            output = output?.let { listOf(UIMessagePart.Text(it)) }.orEmpty(),
        )
        assertTrue(call("""{"success":true}""").isSuccessfulChartDisplay())
        assertFalse(call(null).isSuccessfulChartDisplay())
        assertFalse(call("""{"error":"INVALID_CHART"}""").isSuccessfulChartDisplay())
        assertFalse(call("""{"success":true}""", "other").isSuccessfulChartDisplay())
    }

    @Test
    fun markdownKeepsEvenBrokenChartArgumentsInsideOneFence() {
        val tool = UIMessagePart.Tool(
            toolCallId = "c1", toolName = "chart_display", input = "broken\n```\nrest",
            output = listOf(UIMessagePart.Text("""{"success":true}""")),
        )
        assertEquals("````json\nbroken\n```\nrest\n````", markdownToolInput(tool))
        val json = markdownToolInput(tool.copy(input = scatter)).substringAfter('\n').substringBeforeLast('\n')
        assertEquals(model(scatter), model(json))
    }

    @Test
    fun maximumChartRetainsAllRowsAndAllSeries() {
        val values = (1..ChartModel.MAX_SERIES_POINTS).joinToString(",")
        val series = List(ChartModel.MAX_SERIES) { """{"values":[$values]}""" }.joinToString(",")
        val chart = ChartWebDocument(model("""{"style":"line","series":[$series]}"""), labels)
        val table = chart.tableHtml()
        assertEquals(ChartModel.MAX_SERIES_POINTS, Regex("<th scope=\"row\">").findAll(table).count())
        assertEquals(ChartModel.MAX_SERIES_POINTS * ChartModel.MAX_SERIES, Regex("<td>").findAll(table).count())
        val data = Json.parseToJsonElement(chart.payload()).jsonObject.getValue("series").jsonArray
        assertEquals(ChartModel.MAX_SERIES, data.size)
        assertTrue(data.all { it.jsonObject.getValue("data").jsonArray.size == ChartModel.MAX_SERIES_POINTS })
    }

    @Test
    fun axesTicksAndPaletteAreSharedWithNative() {
        for (raw in listOf(line, bar, scatter, bar.replace("bar", "area"), bar.replace("bar", "step"), bar.replace("bar", "stacked_bar"))) {
            val spec = model(raw)
            val geometry = spec.buildGeometry()
            val data = Json.parseToJsonElement(ChartWebDocument(spec, labels).payload()).jsonObject
            assertEquals(spec.style.wireName, data.getValue("type").jsonPrimitive.content)
            for ((axis, scale) in listOf("x" to geometry.xScale, "y" to geometry.yScale)) {
                val options = data.getValue(axis).jsonObject
                if (scale == null) {
                    assertEquals("category", options.getValue("type").jsonPrimitive.content)
                    continue
                }
                assertEquals(if (scale.log) "logarithmic" else "linear", options.getValue("type").jsonPrimitive.content)
                assertEquals(JsonPrimitive(scale.min), options["min"])
                assertEquals(JsonPrimitive(scale.max), options["max"])
                assertEquals(scale.ticks.map { JsonPrimitive(it) }, options.getValue("ticks").jsonArray.map { it.jsonObject["value"] })
            }
            data.getValue("series").jsonArray.forEachIndexed { i, entry ->
                assertEquals("#%06x".format(spec.seriesColorArgb(i) and 0xffffff), entry.jsonObject.getValue("color").jsonPrimitive.content)
            }
        }
    }

    @Test(timeout = 3000)
    fun subnormalNumbersDoNotStallTickConstruction() {
        val tiny = model("""{"style":"line","series":[{"values":[0,5e-323]}]}""")
        assertTrue(tiny.buildGeometry().yScale.ticks.size in 1..20)
    }

    @Test
    fun modelTextCannotEscapeItsDataIslandOrInjectAnAsset() {
        val doc = ChartWebDocument(model(attack), labels)
        val json = doc.payload()
        assertTrue(json.none { it in "<>&\u2028\u2029" })
        assertEquals(injection, Json.parseToJsonElement(json).jsonObject.getValue("series").jsonArray[0].jsonObject.getValue("label").jsonPrimitive.content)
        val body = doc.body()
        assertFalse(body.contains("<script>window.injected"))
        assertFalse(body.contains("<img"))
        assertTrue(body.contains("src=\"$CARD_ASSET_BASE_URL$CHART_LIBRARY\""))
        val frame = renderChartExport(attack, labels, true) { library }
        assertTrue(frame.contains("sandbox=\"allow-scripts\""))
        assertFalse(frame.contains("allow-same-origin"))
        assertFalse(frame.contains("src=&quot;$CARD_ASSET_BASE_URL"))
        assertTrue(frame.contains("Chart.js v4.4.8"))
        assertFalse(frame.contains("window.TavernHelper"))
        assertFalse(frame.contains("getChatMessages"))
    }

    @Test
    fun disabledCardsMissingAssetsAndInvalidHistoryAlwaysLeaveReadableData() {
        val disabled = renderChartExport(line, labels, false) { error("should not read assets") }
        assertFalse(disabled.contains("iframe"))
        assertTrue(disabled.contains("<table>"))
        val missing = renderChartExport(bar, labels, true) { null }
        assertTrue(missing.contains("Unavailable"))
        assertTrue(missing.contains("Series 2"))
        assertTrue(missing.contains("<table>"))
        val broken = renderChartExport("<img> broken", labels, true) { error("invalid arguments") }
        assertTrue(broken.contains("Unavailable"))
        assertTrue(broken.contains("&lt;img&gt; broken"))
        assertFalse(broken.contains("<table>"))
        assertFalse(broken.contains("<iframe"))
    }

    @Test
    fun buildOfflineComparisonGallery() {
        val light = CardExportSnapshots.defaultTheme()
        val dark = CardThemeColors(true, mapOf(
            "--md-on-surface" to "#eeeeee", "--md-outline-variant" to "#666666",
            "--md-surface-container-low" to "#202124", "--md-surface-container-high" to "#37383a",
            "--md-primary" to "#bbcafa",
        ), fontSizePx = 20f)
        val gallery = buildString {
            append("""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Chart C1</title><style>body{margin:0;max-width:800px}pre{overflow:auto}</style><body>""")
            for (theme in listOf(light, dark)) {
                for (raw in listOf(line, bar, scatter, bar.replace("bar", "area"), bar.replace("bar", "step"), bar.replace("bar", "stacked_bar"))) {
                    append(renderChartExport(raw, labels, true, theme) { library })
                }
            }
            append(renderChartExport(attack, labels, true) { library })
            append(renderChartExport(line, labels, true) { "window.Chart = () => { throw Error() };".toByteArray() })
            append(renderChartExport(bar, labels, true) { null })
            append(renderChartExport(line, labels, false) { error("disabled") })
            append("</body></html>")
        }
        assertEquals(14, Regex("<iframe ").findAll(gallery).count())
        appDir.resolve("build/reports/chart-c1/gallery.html").apply {
            checkNotNull(parentFile).mkdirs()
            writeText(gallery)
        }
    }

    @Test
    fun extendedP1StylesEmitNormalizedPayloadsAndDualAxisComboJson() {
        val pctSpec = model("""{"style":"stacked_percent_bar","x_axis":{"data":["Q1","Q2"]},"series":[{"name":"A","values":[30,80]},{"name":"B","values":[70,20]}]}""")
        val pctJson = Json.parseToJsonElement(ChartWebDocument(pctSpec, labels).payload()).jsonObject
        val firstSeries = pctJson.getValue("series").jsonArray[0].jsonObject.getValue("data").jsonArray
        assertEquals(30.0, firstSeries[0].jsonPrimitive.content.toDouble(), 0.01)
        assertEquals(80.0, firstSeries[1].jsonPrimitive.content.toDouble(), 0.01)

        val donutSpec = model("""{"style":"donut","x_axis":{"data":["Win","Mac"]},"series":[{"values":[60,40]}]}""")
        val donutDoc = ChartWebDocument(donutSpec, labels)
        val donutPayload = Json.parseToJsonElement(donutDoc.payload()).jsonObject
        assertEquals(2, donutPayload.getValue("sliceColors").jsonArray.size)
        assertTrue(donutDoc.body().contains("Win (60%)"))

        val comboSpec = model("""{"style":"combo","x_axis":{"data":["M1","M2"]},"y_axis":{"title":"Req"},"y2_axis":{"title":"ms","min":0,"max":100},"series":[{"name":"Req","kind":"bar","values":[10,20]},{"name":"Lat","kind":"line","y_axis_index":1,"values":[30,40]}]}""")
        val comboPayload = Json.parseToJsonElement(ChartWebDocument(comboSpec, labels).payload()).jsonObject
        assertEquals("ms", comboPayload.getValue("y2").jsonObject.getValue("title").jsonPrimitive.content)
        val comboSeries = comboPayload.getValue("series").jsonArray
        assertEquals("bar", comboSeries[0].jsonObject.getValue("kind").jsonPrimitive.content)
        assertEquals("y", comboSeries[0].jsonObject.getValue("yAxisId").jsonPrimitive.content)
        assertEquals("line", comboSeries[1].jsonObject.getValue("kind").jsonPrimitive.content)
        assertEquals("y1", comboSeries[1].jsonObject.getValue("yAxisId").jsonPrimitive.content)

        for (raw in listOf(
            """{"style":"horizontal_bar","x_axis":{"data":["Go","Rust"]},"series":[{"values":[12,34]}]}""",
            """{"style":"pie","x_axis":{"data":["A","B"]},"series":[{"values":[40,60]}]}""",
            """{"style":"radar","x_axis":{"data":["S","C","Q"]},"y_axis":{"max":100},"series":[{"values":[80,70,90]}]}""",
        )) {
            val rendered = renderChartExport(raw, labels, true) { library }
            assertTrue("Expected iframe for $raw", rendered.contains("<iframe "))
        }
    }

    @Test fun tinyDonutAndPercentStackKeepOriginalMagnitude() {
        val donut = model("""{"style":"donut","x_axis":{"data":["A","B"]},"series":[{"values":[1e-15,3e-15]}]}""")
        assertTrue(ChartWebDocument(donut, labels).body().contains("A (25%)"))
        val pct = model("""{"style":"stacked_percent_bar","series":[{"values":[2]},{"values":[8]}]}""")
        val payload = Json.parseToJsonElement(ChartWebDocument(pct, labels).payload()).jsonObject
        val first = payload.getValue("series").jsonArray[0].jsonObject
        assertEquals("2.0", first.getValue("rawData").jsonArray[0].toString())
        assertEquals("20.0", first.getValue("data").jsonArray[0].toString())
    }
}
