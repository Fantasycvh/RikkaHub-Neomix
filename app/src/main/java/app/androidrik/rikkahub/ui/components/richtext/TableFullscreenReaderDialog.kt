package app.androidrik.rikkahub.ui.components.richtext

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.table.DataTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.bettertext.markdown.MarkdownBlock
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
internal fun TableFullscreenReaderDialog(
    table: MarkdownBlock.Table,
    onExportCsv: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isLandscape = rememberIsLandscape()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val latestTable by rememberUpdatedState(table)
    val copiedMessage = stringResource(R.string.markdown_table_copied)

    val columnCount = max(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (columnCount == 0) return

    var zoom by remember { mutableFloatStateOf(1f) }
    var orientationOverride by remember { mutableStateOf<Int?>(null) }

    val baseStyle = LocalTextStyle.current
    val scaledStyle = baseStyle.copy(
        fontSize = if (baseStyle.fontSize.isSp) baseStyle.fontSize * zoom else baseStyle.fontSize,
        lineHeight = if (baseStyle.lineHeight.isSp) baseStyle.lineHeight * zoom else baseStyle.lineHeight,
    )

    val headers: List<@Composable () -> Unit> = remember(table) {
        table.header.mapIndexed { index, cell ->
            @Composable {
                TableCellContent(
                    cell = cell,
                    columnAlign = table.alignments.getOrNull(index),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    val rows: List<List<@Composable () -> Unit>> = remember(table, columnCount) {
        table.rows.map { row ->
            List(columnCount) { index ->
                @Composable {
                    val cell = row.getOrNull(index)
                    if (cell != null) {
                        TableCellContent(
                            cell = cell,
                            columnAlign = table.alignments.getOrNull(index),
                            fontWeight = null,
                        )
                    }
                }
            }
        }
    }
    val columnAlignments = remember(table.alignments, columnCount) {
        List(columnCount) { index ->
            when (table.alignments.getOrNull(index)) {
                TextAlign.Center -> Alignment.Center
                TextAlign.End, TextAlign.Right -> Alignment.CenterEnd
                else -> Alignment.CenterStart
            }
        }
    }

    ReaderOrientationEffect(activity = activity, orientationOverride = orientationOverride)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            FullscreenReaderTopBar(
                title = stringResource(R.string.markdown_table_title),
                subtitle = stringResource(R.string.markdown_table_dimensions, columnCount, table.rows.size),
                zoomLabel = "${(zoom * 100f).roundToInt()}%",
                canZoomOut = zoom > MIN_TABLE_READER_SCALE + 0.01f,
                canZoomIn = zoom < MAX_TABLE_READER_SCALE - 0.01f,
                onZoomOut = { zoom = stepTableReaderScale(zoom, -TABLE_READER_STEP) },
                onZoomIn = { zoom = stepTableReaderScale(zoom, TABLE_READER_STEP) },
                onResetZoom = { zoom = 1f },
                showRotate = activity != null,
                onToggleOrientation = {
                    orientationOverride = toggleReaderOrientationOverride(orientationOverride, isLandscape)
                },
                onCopy = {
                    val snapshot = latestTable
                    scope.launch {
                        val tableText = snapshot.source ?: withContext(Dispatchers.Default) {
                            buildMarkdownTableCsv(snapshot)
                        }
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("table", tableText)))
                        Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                    }
                },
                onSave = onExportCsv,
                onDismiss = onDismiss,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .padding(8.dp)
                    .pinchToZoom { factor ->
                        zoom = applyPinchZoom(
                            current = zoom,
                            zoomFactor = factor,
                            minValue = MIN_TABLE_READER_SCALE,
                            maxValue = MAX_TABLE_READER_SCALE,
                        )
                    },
            ) {
                ProvideTextStyle(scaledStyle) {
                    DataTable(
                        headers = headers,
                        rows = rows,
                        cellPadding = (8.dp * zoom).coerceIn(4.dp, 16.dp),
                        columnMinWidths = List(columnCount) { 88.dp * zoom },
                        columnMaxWidths = List(columnCount) { 320.dp * zoom },
                        columnAlignments = columnAlignments,
                        zebraStriping = true,
                        outerBorder = null,
                        shape = RectangleShape,
                        stretchToFillWidth = true,
                        enableVerticalScroll = true,
                        stickyHeader = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
