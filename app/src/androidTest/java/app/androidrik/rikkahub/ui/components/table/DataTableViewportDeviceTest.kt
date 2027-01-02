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
import app.androidrik.rikkahub.ui.components.richtext.rememberTableNaturalWidthIndex
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

    @Test
    fun windowedTableReducesFirstScreenSubcompositionWithoutShiftingColumnWidths() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = CompletableFuture<Unit>()
        val rowCount = 150
        val widestOffscreenRow = 140
        val measuredRows = mutableSetOf<Int>()
        val col0Left = AtomicInteger(0)
        val col1Left = AtomicInteger(0)
        val fullCol0Left = AtomicInteger(0)
        val fullCol1Left = AtomicInteger(0)

        fun cell(text: String) = TableCell(listOf(MarkdownInline.Text(text)))
        val table = MarkdownBlock.Table(
            header = listOf(cell("Col0"), cell("Col1")),
            rows = List(rowCount) { r ->
                listOf(
                    cell(if (r == widestOffscreenRow) "VeryWideOffscreenCellLabelValue" else "R$r"),
                    cell("v$r"),
                )
            },
        )
        val rows = List(rowCount) { r ->
            listOf<@Composable () -> Unit>(
                {
                    Text(
                        text = if (r == widestOffscreenRow) "VeryWideOffscreenCellLabelValue" else "R$r",
                        modifier = Modifier.layout { measurable, constraints ->
                            measuredRows += r
                            val p = measurable.measure(constraints)
                            layout(p.width, p.height) { p.place(0, 0) }
                        },
                    )
                },
                { Text("v$r") },
            )
        }

        val intent = Intent(context, SketchTestHostActivity::class.java)
        ActivityScenario.launch<SketchTestHostActivity>(intent).use { scenario ->
            scenario.onActivity { host ->
                host.setContent {
                    val widthIndex = rememberTableNaturalWidthIndex(table, 2, null, false)
                    // Reference full-measurement table (no widthIndex)
                    DataTable(
                        headers = listOf(
                            { Text("Col0", Modifier.onGloballyPositioned { fullCol0Left.set(it.boundsInRoot().left.toInt()) }) },
                            { Text("Col1", Modifier.onGloballyPositioned { fullCol1Left.set(it.boundsInRoot().left.toInt()) }) },
                        ),
                        rows = List(rowCount) { r ->
                            listOf<@Composable () -> Unit>(
                                { Text(if (r == widestOffscreenRow) "VeryWideOffscreenCellLabelValue" else "R$r") },
                                { Text("v$r") },
                            )
                        },
                        modifier = Modifier.size(300.dp, 200.dp),
                        columnMinWidths = listOf(60.dp, 60.dp),
                        columnMaxWidths = listOf(260.dp, 260.dp),
                        enableVerticalScroll = true,
                        stretchToFillWidth = false,
                        batchBody = true,
                    )
                    // Windowed table with TableNaturalWidthIndex
                    DataTable(
                        headers = listOf(
                            { Text("Col0", Modifier.onGloballyPositioned { col0Left.set(it.boundsInRoot().left.toInt()) }) },
                            { Text("Col1", Modifier.onGloballyPositioned { col1Left.set(it.boundsInRoot().left.toInt()) }) },
                        ),
                        rows = rows,
                        modifier = Modifier.size(300.dp, 200.dp),
                        columnMinWidths = listOf(60.dp, 60.dp),
                        columnMaxWidths = listOf(260.dp, 260.dp),
                        enableVerticalScroll = true,
                        stretchToFillWidth = false,
                        batchBody = true,
                        widthIndex = widthIndex,
                    )
                    LaunchedEffect(Unit) {
                        repeat(4) { withFrameNanos { } }
                        try {
                            // First screen should measure far fewer than all 150 rows, yet include the widest offscreen row.
                            assertTrue("Expected windowed measurement (< 80 rows), got ${measuredRows.size}", measuredRows.size < 80)
                            assertTrue("Expected widest offscreen row $widestOffscreenRow to be measured", widestOffscreenRow in measuredRows)
                            // Column 0's computed track width (header1.left - header0.left) must match full measurement identically.
                            val fullCol0Width = fullCol1Left.get() - fullCol0Left.get()
                            val windowedCol0Width = col1Left.get() - col0Left.get()
                            assertTrue("Expected wide col0 > 150px, got $windowedCol0Width", windowedCol0Width > 150)
                            assertEquals(fullCol0Width, windowedCol0Width)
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
