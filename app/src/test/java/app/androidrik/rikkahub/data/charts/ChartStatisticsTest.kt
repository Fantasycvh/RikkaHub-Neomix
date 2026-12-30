package app.androidrik.rikkahub.data.charts

import org.junit.Assert.*
import org.junit.Test

class ChartStatisticsTest {
    private fun parsed(raw: String) = (ChartModel.parse(raw) as ChartParseResult.Success).model
    private fun reject(raw: String) = assertTrue(raw.take(180), ChartModel.parse(raw) is ChartParseResult.Failure)

    @Test fun explicitBinsPreserveObservationsAndIncludeRightEndpointOnlyAtEnd() {
        val model = parsed("""{"style":"histogram","bin_edges":[0,1,2,3],"series":[{"values":[0,1,1,2,3]}]}""")
        val bins = model.histogramBins()
        assertEquals(listOf(1, 2, 2), bins.map { it.count })
        assertEquals(listOf("[0, 1)", "[1, 2)", "[2, 3]"), bins.map { it.label })
        assertEquals(listOf(1, 2), bins[1].sampleIndices)
        assertEquals("40.0%", bins[2].percent)
        assertEquals(model, parsed(model.asChartArguments().toString()))
    }

    @Test fun automaticEdgesCoverConstantsDecimalsAndAdjacentDoubles() {
        fun bins(samples: List<Double>) = ChartModel(ChartStyle.Histogram, series = listOf(ChartSeries(values = samples))).histogramBins()
        assertEquals("[7, 7]", bins(List(8) { 7.0 }).single().label)
        assertEquals(listOf(1, 2, 2), bins(listOf(0.0, 0.1, 0.1, 0.2, 0.3)).map { it.count })
        assertEquals(1, bins(List(12) { if (it == 0) Math.nextUp(1.0) else 1.0 }).size)
        val extreme = bins(List(2000) { if (it % 2 == 0) -1e300 else 1e300 })
        assertEquals(40, extreme.size)
        assertEquals(2000, extreme.sumOf { it.count })
        assertTrue(extreme.all { it.upper > it.lower })
    }

    @Test fun invalidEdgesAndAxisCombinationsAreRejected() {
        for (edges in listOf("[]", "[1]", "[0,0,2]", "[0,2,1]", "[1,2]", "[0,1]", "[0,null,2]",
            "[0,\"2\"]", "[0,1e301]", (0..41).joinToString(",", "[", "]"))) {
            reject("""{"style":"histogram","bin_edges":$edges,"series":[{"values":[0,2]}]}""")
        }
        for (style in ChartStyle.entries.filter { it != ChartStyle.Histogram }) {
            reject("""{"style":"${style.wireName}","bin_edges":[0,1],"series":[{"values":[1]}]}""")
        }
        reject("""{"style":"histogram","series":[{"values":[1]},{"values":[2]}]}""")
        reject("""{"style":"histogram","x_axis":{"data":["sample"]},"series":[{"values":[1]}]}""")
        reject("""{"style":"histogram","y_axis":{"scale":"log"},"series":[{"values":[1]}]}""")
    }

    @Test fun matrixRequiresCompleteNamedRowsAndChecksTotalBudget() {
        val valid = parsed("""{"style":"heatmap","x_axis":{"data":["A","B"]},"series":[{"name":"a","values":[-2,0]}]}""")
        assertEquals(valid, parsed(valid.asChartArguments().toString()))
        reject("""{"style":"heatmap","series":[{"name":"a","values":[1]}]}""")
        for (row in listOf("""{"values":[1,2]}""", """{"name":"x","values":[1]}""",
            """{"name":"x","values":[1,null]}""", """{"name":"x","values":[1,""]}""")) {
            reject("""{"style":"heatmap","x_axis":{"data":["A","B"]},"series":[$row]}""")
        }
        val large = valid.copy(xAxis = ChartAxis(data = List(1024) { "col $it" }),
            series = List(4) { ChartSeries("row $it", values = List(1024) { 2.0 }) })
        assertNull(large.statisticsError())
        reject(valid.copy(yAxis = ChartAxis(title = "x".repeat(257))).asChartArguments().toString())
        reject(large.copy(series = large.series + large.series.first()).asChartArguments().toString())
    }
}
