package app.androidrik.rikkahub.ui.components.table

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class DataTableViewportDeviceTest {
    @Test
    fun appendKeepsOffscreenMeasurementsAndStickyHeader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = CompletableFuture<Unit>()
        val count = mutableIntStateOf(90)
        val padding = mutableIntStateOf(4)
        val scroll = BringIntoViewRequester()
        var measures = 0
        lateinit var header: LayoutCoordinates
        lateinit var first: LayoutCoordinates
        lateinit var target: LayoutCoordinates
        val rows = List(91) { index ->
            listOf<@Composable () -> Unit>({
                val modifier = when (index) {
                    0 -> Modifier.onGloballyPositioned { first = it }.layout { measurable, constraints ->
                        measures++
                        val child = measurable.measure(constraints)
                        layout(child.width, child.height) { child.place(0, 0) }
                    }
                    89 -> Modifier.bringIntoViewRequester(scroll).onGloballyPositioned { target = it }
                    else -> Modifier
                }
                Text("row-$index", modifier)
            }, { Text("value-$index") })
        }
        val intent = Intent(context, SketchTestHostActivity::class.java)
        ActivityScenario.launch<SketchTestHostActivity>(intent).use { scenario ->
            scenario.onActivity { host ->
                host.setContent {
                    DataTable(
                        headers = listOf(
                            { Text("Header", Modifier.onGloballyPositioned { header = it }) },
                            { Text("Value") },
                        ),
                        rows = rows.take(count.intValue),
                        modifier = Modifier.size(260.dp, 220.dp),
                        cellPadding = padding.intValue.dp,
                        columnMaxWidths = listOf(120.dp, 120.dp),
                        enableVerticalScroll = true,
                        stickyHeader = true,
                        zebraStriping = true,
                        batchBody = true,
                    )
                    LaunchedEffect(Unit) {
                        suspend fun awaitLayout() = repeat(3) { withFrameNanos { } }
                        try {
                            awaitLayout()
                            val top = header.boundsInRoot().top
                            assertTrue(first.boundsInRoot().height > 0f)
                            scroll.bringIntoView()
                            awaitLayout()
                            assertTrue(target.boundsInRoot().height > 0f)
                            assertTrue(first.boundsInRoot().isEmpty)
                            assertEquals(top, header.boundsInRoot().top, 1f)
                            val settled = measures
                            assertTrue(settled > 0)
                            count.intValue++
                            awaitLayout()
                            assertEquals(settled, measures)
                            padding.intValue = 8
                            awaitLayout()
                            scroll.bringIntoView()
                            awaitLayout()
                            assertTrue(target.boundsInRoot().height > 0f)
                            assertTrue(header.boundsInRoot().height > 0f)
                            assertTrue(measures > settled)
                            result.complete(Unit)
                        } catch (failure: Throwable) {
                            result.completeExceptionally(failure)
                        }
                    }
                }
            }
            result.get(20, TimeUnit.SECONDS)
        }
    }
}
