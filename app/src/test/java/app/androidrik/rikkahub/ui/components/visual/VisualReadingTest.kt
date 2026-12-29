package app.androidrik.rikkahub.ui.components.visual

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.androidrik.rikkahub.data.charts.*
import app.androidrik.rikkahub.ui.components.charts.chartHeightDp
import org.junit.Assert.*
import org.junit.Test

class VisualReadingTest {
    @Test fun focusSurvivesRotationAndZoomClamps() {
        val focus = Offset(.4f, .6f)
        val image = IntSize(200, 200)
        for (screen in listOf(IntSize(200, 400), IntSize(400, 200))) {
            val view = ReadingViewport(screen, image, Fit.All, 9f, focus)
            assertEquals(6f, view.scale)
            val center = Offset(screen.width / 2f, screen.height / 2f)
            assertEquals(focus, view.relative(center))
            assertEquals(focus, view.move(center, Offset.Zero, 2f))
            assertEquals(.5f, ReadingViewport(screen, image, Fit.Original, .01f, focus).scale)
            assertEquals(screen.width.toFloat(), ReadingViewport(screen, image, Fit.Width, 1f, focus).w)
        }
    }

    @Test fun panningNeverLosesTheImage() {
        val view = ReadingViewport(IntSize(320, 600), IntSize(640, 400), Fit.Original, 1f, Offset(1f, 1f))
        assertEquals(Offset(-320f, 100f), view.origin)
        assertEquals(Offset.Zero, view.move(Offset.Zero, Offset(5000f, 5000f), 1f))
    }

    @Test fun chartSourceRoundTripsAndHeightIsBounded() {
        for (style in ChartStyle.entries) {
            val scatter = style == ChartStyle.Scatter
            val spec = ChartModel(style, title = "test", xAxis = if (scatter) ChartAxis() else ChartAxis(data = listOf("a","b")),
                series = listOf(if (scatter) ChartSeries(points = listOf(ChartPoint(1.0, 2.0), ChartPoint(2.0, 4.0)))
                    else ChartSeries(name = "series", values = listOf(1.0, 2.0), colorArgb = 0xff13aafeL)))
            assertEquals(ChartParseResult.Success(spec), ChartModel.parse(spec.asChartArguments()))
            assertTrue(chartHeightDp(spec) in 160..219)
            assertEquals(380, chartHeightDp(spec.copy(series = List(30) { spec.series.first() })))
        }
    }
}
