package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartScaleTest {
    @Test fun denseBarsReserveSpaceForEverySeries() {
        for (width in listOf(.125f, 1f, 16f, 512f)) for (count in 1..ChartModel.MAX_SERIES) {
            val gap = barGap(width, count, 6f)
            assertTrue(gap in 0f..6f)
            assertTrue(width - (count - 1) * gap >= .75f * width)
        }
    }

    @Test
    fun singleBoundPadsOnlyTheOtherEnd() {
        for (log in listOf(false, true)) {
            val top = buildAxisScale(listOf(10.0), null, 10.0, log, false)
            val bottom = buildAxisScale(listOf(10.0), 10.0, null, log, false)
            assertEquals(1f, top.fraction(10.0), 0f)
            assertEquals(0f, bottom.fraction(10.0), 0f)
        }
    }

    @Test
    fun seededAxisRegression() {
        val random = Random(20261227)
        repeat(10_000) {
            val a = random.nextInt(41) - 20
            val b = random.nextInt(41) - 20
            val max = random.nextInt(10)
            val min = random.nextInt(10)
            val axis = when (random.nextInt(6)) {
                0 -> "{}"
                1 -> """{"max":$max}"""
                2 -> """{"min":$min}"""
                3 -> """{"scale":"log"}"""
                4 -> """{"max":5,"min":2}"""
                else -> """{"max":-3,"min":4}"""
            }
            val raw = """{"style":"line","y_axis":$axis,"series":[{"values":[$a,$b]}]}"""
            val parsed = ChartModel.parse(raw) as? ChartParseResult.Success ?: return@repeat
            val scale = parsed.model.buildGeometry().yScale
            assertTrue(raw, scale.min < scale.max)
            assertTrue(raw, scale.fraction(a.toDouble()).isFinite() && scale.fraction(b.toDouble()).isFinite())
        }
    }
}
