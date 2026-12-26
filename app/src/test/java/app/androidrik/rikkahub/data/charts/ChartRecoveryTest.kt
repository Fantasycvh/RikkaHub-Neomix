package app.androidrik.rikkahub.data.charts

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C0：历史坏数据只进入可见的 Unavailable / 只读恢复表，不能静默消失或被当成可绘制图。 */
class ChartRecoveryTest {
    @Test
    fun recoveryBoundsColumnsAndAllocatesOnlyDisplayedCells() {
        val series = """{"values":[1]}"""
        val raw = """{"style":"line","series":[${List(1365) { series }.joinToString()}]}"""
        val invalid = unavailable(raw)
        assertNull(invalid.recovery)
        assertEquals(raw, invalid.rawArguments)
        val large = """{"values":[${(1..1000).joinToString()}]}"""
        val table = valuesOf(unavailable("""{"style":"bad","series":[${List(12) { large }.joinToString()}]}""").recovery)
        assertEquals(1000, table.totalRowCount)
        assertEquals(61, table.displayedRowCount)
        assertEquals(61, table.series.last().values.size)
    }

    private fun unavailable(raw: String): ResolvedChartContent.Unavailable {
        val resolved = resolveChartContent(raw)
        assertTrue("expected Unavailable, got $resolved", resolved is ResolvedChartContent.Unavailable)
        return resolved as ResolvedChartContent.Unavailable
    }

    private fun valuesOf(recovery: ChartRecovery?): ChartRecovery.Values {
        assertTrue("expected Values recovery, got $recovery", recovery is ChartRecovery.Values)
        return recovery as ChartRecovery.Values
    }

    private fun pointsOf(recovery: ChartRecovery?): ChartRecovery.Points {
        assertTrue("expected Points recovery, got $recovery", recovery is ChartRecovery.Points)
        return recovery as ChartRecovery.Points
    }

    @Test
    fun `valid arguments resolve to the same normalized model as ChartModel`() {
        val raw = """ { "style": "line", "title": " 销售 ", "x_axis": {"data": ["一","二"]}, "series": [{"name":"A","color":"#F80","values":[1,2]}] } """
        val resolved = resolveChartContent(raw)
        assertTrue(resolved is ResolvedChartContent.Renderable)
        val expected = (ChartModel.parse(raw) as ChartParseResult.Success).model
        assertEquals(expected, (resolved as ResolvedChartContent.Renderable).model)
        assertEquals(" 销售 ", resolved.model.title)
        assertEquals(0xFFFF8800L, resolved.model.series.single().colorArgb)
    }

    @Test
    fun `malformed JSON and blank saved arguments stay visible with exact raw text`() {
        for (raw in listOf("{broken", "{\"style\":\"line\",\"series\":[{\"values\":[1,}", "not-json at all")) {
            val result = unavailable(raw)
            assertEquals("chart arguments must be valid JSON", result.message)
            assertEquals(raw, result.rawArguments)
            assertNull(result.recovery)
        }
        val blank = unavailable("   \n ")
        assertEquals("   \n ", blank.rawArguments)
        assertTrue(blank.message.isNotBlank())
        assertNull(blank.recovery)
    }

    @Test
    fun `semantically invalid line data with unknown field is never renderable but preserves typed raw values`() {
        val raw = """{"style":"line","title":"Report <b>Q1</b>","x_axis":{"title":"Month","data":["Jan","Feb","Mar"]},"y_axis":{"title":"Sales"},"stacked":true,"series":[{"name":"Actual","values":[10,"oops",null]},{"name":"Plan","values":[1]}]}"""
        val result = unavailable(raw)
        assertTrue(result.message.contains("stacked"))
        assertEquals(raw, result.rawArguments)
        val table = valuesOf(result.recovery)
        assertEquals("Report <b>Q1</b>", table.title)
        assertEquals("Month", table.xAxisTitle)
        assertEquals(listOf("Jan", "Feb", "Mar"), table.xLabels)
        assertEquals(3, table.displayedRowCount)
        assertEquals(3, table.totalRowCount)
        // 原始 token 原样展示：非数字不被悄悄转成 0，缺失与显式 null 可区分。
        assertEquals(listOf("10", "oops", "null"), table.series[0].values)
        assertEquals(listOf("1", null, null), table.series[1].values)
        assertEquals("Actual", table.series[0].name)
        // HTML 片段只作为文本数据保存，是否安全渲染由 UI 的 Text 负责。
        assertEquals("Report <b>Q1</b>", table.title)
    }

    @Test
    fun `values recovery keeps mismatched lengths missing labels and raw token text`() {
        val raw = """{"title":"T","x_axis":{"data":["A",3,true]},"series":[{"values":[1,true,"x",{"k":1},[2],1.50]}],"style":"bar"}"""
        val table = valuesOf(unavailable(raw).recovery)
        assertEquals(listOf("A", "3", "true"), table.xLabels)
        assertEquals(listOf<String?>("1", "true", "x", "{\"k\":1}", "[2]", "1.50"), table.series.single().values)
        assertEquals(6, table.displayedRowCount)
        assertEquals(6, table.totalRowCount)
    }

    @Test
    fun `values recovery uses positional labels when absent or unusable and never depends on tool success`() {
        val semantic = unavailable("""{"style":"line","series":[{"values":["NaN",2]}]}""")
        assertTrue(semantic.message.contains("must be a number"))
        val table = valuesOf(semantic.recovery)
        assertNull(table.xLabels)
        assertNull(table.xAxisTitle)
        assertEquals(listOf("NaN", "2"), table.series.single().values)
        assertEquals(listOf<String?>("NaN", "2"), table.series.single().values)
        assertNull(table.title)
    }

    @Test
    fun `scatter recovery flattens malformed and primitive points without inventing coordinates`() {
        val raw = """{"style":"scatter","title":"Scatter","x_axis":{"title":"Weight"},"y_axis":{"title":"Price"},"series":[{"name":"A","points":[{"x":1,"y":"oops"},{"x":"2","y":4}]},{"name":"B","points":["junk",{"y":7}]}]}"""
        val result = unavailable(raw)
        assertTrue(result.message.contains("must have numeric x and y") || result.message.contains("must be a number"))
        val table = pointsOf(result.recovery)
        assertEquals("Scatter", table.title)
        assertEquals("Weight", table.xAxisTitle)
        assertEquals("Price", table.yAxisTitle)
        assertEquals(2, table.series.size)
        assertEquals(listOf(RecoveredPoint("1", "oops"), RecoveredPoint("2", "4")), table.series[0].points)
        assertEquals(listOf(RecoveredPoint("junk", null), RecoveredPoint(null, "7")), table.series[1].points)
        assertEquals(4, table.displayedRowCount)
        assertEquals(4, table.totalRowCount)
    }

    @Test
    fun `scatter recovery reads numeric bad data that only fails a later point`() {
        val raw = """{"style":"scatter","series":[{"name":"A","points":[{"x":1,"y":2},{"x":3,"y":0}]}],"x_axis":{"scale":"log"},"y_axis":{"scale":"log"}}"""
        val result = unavailable(raw)
        assertTrue(result.message.contains("> 0"))
        val table = pointsOf(result.recovery)
        assertEquals(listOf(RecoveredPoint("1", "2"), RecoveredPoint("3", "0")), table.series.single().points)
    }

    @Test
    fun `ambiguous mixed shapes fall back to raw only rather than guessing a series shape`() {
        val sameSeries = unavailable("""{"style":"line","series":[{"values":[1,"bad"],"points":[{"x":1,"y":2}]}],"unknown":true}""")
        assertNull(sameSeries.recovery)
        assertEquals("""{"style":"line","series":[{"values":[1,"bad"],"points":[{"x":1,"y":2}]}],"unknown":true}""", sameSeries.rawArguments)
        val crossSeries = unavailable("""{"style":"line","series":[{"values":[1,"bad"]},{"points":[{"x":1,"y":2}]}],"unknown":true}""")
        assertNull(crossSeries.recovery)
        val mixedInterpretation = unavailable("""{"style":"scatter","series":[{"values":["bad"]},{"points":[{"x":1,"y":2}]}],"unknown":true}""")
        assertNull(mixedInterpretation.recovery)
    }

    @Test
    fun `no recoverable rows or not an object yields unavailable without a table`() {
        val cases = listOf(
            "{}", "[]", "null", "42",
            """{"style":"line","series":[]}""",
            """{"style":"line","series":[{"values":[]}]}""",
            """{"style":"scatter","series":[{"points":[]}]}""",
            """{"style":"line","series":[null,3,"x",{}]}""",
            """{"style":"line","series":[{"values":"oops"},{"points":"nope"}]}""",
            """{"style":"line","series":[{"values":[],"points":[]}]}""",
        )
        for (raw in cases) {
            val result = unavailable(raw)
            assertNull("no table expected for $raw", result.recovery)
            assertEquals(raw, result.rawArguments)
            assertTrue(result.message.isNotBlank())
        }
    }

    @Test
    fun `values recovery truncates to 200 displayed rows but reports complete totals`() {
        val labels = (1..205).joinToString(",") { "\"D$it\"" }
        val longSeries = (1..205).joinToString(",") { it.toString() }
        val raw = """{"style":"line","x_axis":{"data":[$labels]},"series":[{"name":"Long","values":[$longSeries]},{"name":"Short","values":[7,8]}]}"""
        val table = valuesOf(unavailable(raw).recovery)
        assertEquals(ChartRecoveryReader.MAX_DISPLAYED_ROWS, table.displayedRowCount)
        assertEquals(200, table.displayedRowCount)
        assertEquals(205, table.totalRowCount)
        assertEquals(200, table.xLabels!!.size)
        assertEquals("D1", table.xLabels!!.first())
        assertEquals("D200", table.xLabels!!.last())
        assertEquals(200, table.series[0].values.size)
        assertEquals("1", table.series[0].values.first())
        assertEquals("200", table.series[0].values.last())
        assertEquals(200, table.series[1].values.size)
        assertEquals(listOf("7", "8"), table.series[1].values.take(2))
        assertTrue(table.series[1].values.drop(2).all { it == null })
        // 原文始终完整保留给“显示已保存的数据”。
        assertEquals(raw, unavailable(raw).rawArguments)
    }

    @Test
    fun `values rows include extra data beyond labels and preserve series when labels absent`() {
        val raw = """{"style":"line","x_axis":{"data":["only-one"]},"series":[{"values":[1,2,3]}]}"""
        val table = valuesOf(unavailable(raw).recovery)
        assertEquals(listOf("only-one"), table.xLabels)
        assertEquals(listOf<String?>("1", "2", "3"), table.series.single().values)
        assertEquals(3, table.displayedRowCount)
        assertEquals(3, table.totalRowCount)
    }

    @Test
    fun `points recovery truncates across series boundaries and reports complete totals`() {
        fun points(n: Int, offset: Int) = (1..n).joinToString(",") { """{"x":${it + offset},"y":$it}""" }
        val raw = """{"style":"scatter","series":[{"name":"A","points":[${points(150, 0)}]},{"name":"B","points":[${points(100, 1000)}]}],"unknown":true}"""
        val table = pointsOf(unavailable(raw).recovery)
        assertEquals(200, table.displayedRowCount)
        assertEquals(250, table.totalRowCount)
        assertEquals(2, table.series.size)
        assertEquals(150, table.series[0].points.size)
        assertEquals(50, table.series[1].points.size)
        assertEquals(RecoveredPoint("1001", "1"), table.series[1].points.first())
        assertEquals(RecoveredPoint("1050", "50"), table.series[1].points.last())
        // 第一组就超过 200 时不捏造第二组的行。
        val oversizedFirst = """{"style":"scatter","series":[{"name":"A","points":[${points(205, 0)}]},{"name":"B","points":[${points(3, 500)}]}],"unknown":true}"""
        val capped = pointsOf(unavailable(oversizedFirst).recovery)
        assertEquals(1, capped.series.size)
        assertEquals(200, capped.series.single().points.size)
        assertEquals(200, capped.displayedRowCount)
        assertEquals(208, capped.totalRowCount)
    }

    @Test
    fun `raw cells are bounded and reader helpers never throw on malformed history`() {
        val huge = "x".repeat(500)
        val raw = """{"style":"bogus","series":[{"values":["$huge"]}]}"""
        val table = valuesOf(unavailable(raw).recovery)
        val cell = table.series.single().values.single()!!
        assertEquals(160, cell.length)
        assertTrue(cell.endsWith("…"))
        assertTrue(cell.startsWith("xxx"))
        assertNull(ChartRecoveryReader.fromArguments("{bad"))
        assertNull(ChartRecoveryReader.fromArguments(""))
        assertNull(ChartRecoveryReader.fromArguments("[]"))
        assertNull(ChartRecoveryReader.fromJson(null))
        assertNull(ChartRecoveryReader.fromJson(Json.parseToJsonElement("null")))
        // 辅助读取器的结果永远不构成 Renderable。
        val resolved = resolveChartContent(raw)
        assertFalse(resolved is ResolvedChartContent.Renderable)
        assertTrue(resolved is ResolvedChartContent.Unavailable)
    }
}
