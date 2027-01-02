@file:Suppress("unused")

package app.androidrik.rikkahub.ui.components.table

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeLayoutState
import androidx.compose.ui.layout.SubcomposeSlotReusePolicy
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.packInts
import androidx.compose.ui.util.unpackInt1
import androidx.compose.ui.util.unpackInt2
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * DataTable（单次测量布局 + 横向滚动 + 行内等高，可选纵向滚动与表头吸顶）
 * - 单阶段 SubcomposeLayout 测量，网格背景与边框在 drawBehind 一次绘制，避免双倍组合节点与重复测量
 * - 默认高度自适应内容（不提供纵向滚动）；开启 [enableVerticalScroll] 后支持纵横双向独立滚动
 * - [batchBody] 供行回调稳定的 Markdown 表使用；按固定批次子组合，不改变自然列宽或选择顺序。
 * - 提供 [widthIndex] 时，大表（≥32 行）按视口批次窗口化子组合，并用自然列宽索引 + 代表格验证保持全表列宽一致。
 * - 开启 [stickyHeader] 且启用纵向滚动时，在 placement 阶段将表头背景与表头单元格钉在视口顶部
 */
@Composable
fun DataTable(
    headers: List<@Composable () -> Unit>,
    rows: List<List<@Composable () -> Unit>>,
    modifier: Modifier = Modifier,
    cellPadding: Dp = 4.dp,
    cellBorder: BorderStroke? = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    headerBackground: Color = MaterialTheme.colorScheme.surfaceVariant,
    zebraStriping: Boolean = false,
    columnMinWidths: List<Dp> = emptyList(),
    columnMaxWidths: List<Dp> = emptyList(),
    columnAlignments: List<Alignment> = emptyList(),
    cellAlignment: Alignment = Alignment.CenterStart,
    outerBorder: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    shape: Shape = MaterialTheme.shapes.small,
    stretchToFillWidth: Boolean = true,
    enableVerticalScroll: Boolean = false,
    stickyHeader: Boolean = false,
    batchBody: Boolean = false,
    widthIndex: TableColumnWidthHint? = null,
    drawCellBackground: (DrawScope.(row: Int, column: Int, topLeft: Offset, size: Size) -> Unit)? = null,
) {
    val hScroll = rememberScrollState()
    val vScroll = if (enableVerticalScroll) rememberScrollState() else null
    val scrollStrip = remember(vScroll) { derivedStateOf { (vScroll?.value ?: 0) / GRID_STRIP_PX } }
    val pinHeader = stickyHeader && vScroll != null
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val gridMetrics = remember { TableGridMetrics() }
    val paddedCells = remember(cellPadding) { PaddedTableCells(cellPadding) }
    val layoutCache = remember { TableLayoutCache() }
    val batchPins = remember { ArrayList<BatchPinnableContainer>() }
    val warmBatches = remember { LinkedHashSet<Int>() }
    val subcomposeState = remember { SubcomposeLayoutState(SubcomposeSlotReusePolicy(TABLE_SLOT_REUSE_POOL)) }
    val scrollCaptureInProgress = LocalScrollCaptureInProgress.current
    val textStyle = LocalTextStyle.current
    val density = LocalDensity.current
    val styleKey = remember(textStyle, density) { textStyle to density }
    val localView = LocalView.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val screenFallbackPx = remember(density, screenHeightDp) {
        with(density) { screenHeightDp.dp.roundToPx() }.coerceAtLeast(GRID_STRIP_PX * 2)
    }
    // Quantized visible strip range for tables hosted inside an outer vertical scroll container
    // (e.g., ChatList LazyColumn). Read strictly in Layout and Draw, never in Composition.
    val viewportStrips = remember { mutableLongStateOf(UNSET_VIEWPORT_STRIPS) }
    val trackWindowRect = vScroll == null && widthIndex != null

    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .then(
                if (outerBorder != null) Modifier.border(outerBorder, shape) else Modifier
            )
    ) {
        // 捕获滚动视口的可用宽度，用于在内容较窄时把列宽拉伸铺满
        val viewportMaxWidth = constraints.maxWidth
        val viewportMaxHeight = constraints.maxHeight
        val scrollModifier = if (vScroll != null) {
            Modifier.horizontalScroll(hScroll).verticalScroll(vScroll)
        } else {
            Modifier.horizontalScroll(hScroll)
        }
        val rectModifier = if (trackWindowRect) {
            Modifier.onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { bounds ->
                val winRect = bounds.boundsInWindow
                val winHeight = localView.height.takeIf { it > 0 } ?: screenFallbackPx
                val tableH = winRect.height.coerceAtLeast(0)
                val rawTop = (-winRect.top).coerceIn(0, tableH)
                val rawBottom = (winHeight - winRect.top).coerceIn(rawTop, tableH)
                val startStrip = (rawTop / GRID_STRIP_PX).coerceAtLeast(0)
                val endStrip = ((rawBottom + GRID_STRIP_PX - 1) / GRID_STRIP_PX).coerceAtLeast(startStrip + 1)
                val packed = packInts(startStrip, endStrip)
                if (viewportStrips.longValue != packed) {
                    viewportStrips.longValue = packed
                }
            }
        } else {
            Modifier
        }

        Box(modifier = scrollModifier) {
            SubcomposeLayout(
                state = subcomposeState,
                modifier = rectModifier.drawBehind {
                    drawTableGrid(
                        gridMetrics = gridMetrics,
                        vScroll = vScroll,
                        scrollStrip = scrollStrip,
                        viewportStrips = viewportStrips,
                        screenFallbackPx = screenFallbackPx,
                        headerBackground = headerBackground,
                        zebraStriping = zebraStriping,
                        surfaceContainer = surfaceContainer,
                        cellBorder = cellBorder,
                        drawCellBackground = drawCellBackground,
                    )
                }
            ) { layoutConstraints ->
                val columnCount = max(headers.size, rows.maxOfOrNull { it.size } ?: 0)
                val rowCount = rows.size
                paddedCells.trim((rowCount + 1) * columnCount)
                if (columnCount == 0) {
                    paddedCells.trimBatches(0)
                    layoutCache.clearMeasurements()
                    warmBatches.clear()
                    gridMetrics.colWidths = IntArray(0)
                    gridMetrics.headerHeight = 0
                    gridMetrics.rowHeights = IntArray(0)
                    gridMetrics.rowOffsets = IntArray(0)
                    gridMetrics.tableWidth = 0
                    gridMetrics.tableHeight = 0
                    gridMetrics.windowed = false
                    return@SubcomposeLayout layout(0, 0) {}
                }

                val padPx = cellPadding.roundToPx()
                val minWidthsPx = IntArray(columnCount) { columnMinWidths.getOrNull(it)?.roundToPx() ?: 0 }
                val maxWidthsPx = IntArray(columnCount) { columnMaxWidths.getOrNull(it)?.roundToPx() ?: Int.MAX_VALUE }
                val cellConstraints = Array(columnCount) { c ->
                    Constraints(maxWidth = maxWidthsPx[c])
                }
                if (layoutCache.configure(
                        columnCount = columnCount,
                        padHPx = padPx * 2,
                        padVPx = padPx * 2,
                        minWidthsPx = minWidthsPx,
                        maxWidthsPx = maxWidthsPx,
                        viewportMaxWidth = viewportMaxWidth,
                        stretchToFillWidth = stretchToFillWidth,
                        styleKey = styleKey,
                    )
                ) {
                    warmBatches.clear()
                }
                layoutCache.syncRows(rowCount, rows)

                val naturalWidths = IntArray(columnCount)
                val headerPlaceables = Array(columnCount) { c ->
                    val measurables = subcompose("h_$c", paddedCells.slot(c, headers.getOrNull(c)))
                    measurables.first().measure(cellConstraints[c]).also { naturalWidths[c] = it.width }
                }
                val headerHeight = headerPlaceables.maxOfOrNull { it.height } ?: 0

                val windowBody = batchBody &&
                    widthIndex != null &&
                    !widthIndex.requiresFullComposition &&
                    rowCount >= LONG_TABLE_ROWS &&
                    !scrollCaptureInProgress

                val colWidths: IntArray
                val rowHeights: IntArray
                val tableWidth: Int
                val tableHeight: Int
                val fullBodyPlaceables: ArrayList<Placeable>?
                val windowedBatchPlaceables: Array<List<Placeable>?>?
                var placedCellCount = 0

                if (windowBody) {
                    val hint = widthIndex
                    for (c in 0 until columnCount) {
                        naturalWidths[c] = max(naturalWidths[c], layoutCache.maxMeasuredWidthForColumn(c))
                    }
                    val visTop: Int
                    val visBottom: Int
                    if (vScroll != null) {
                        val stripTop = scrollStrip.value * GRID_STRIP_PX
                        val vpH = when {
                            vScroll.viewportSize > 0 -> vScroll.viewportSize
                            viewportMaxHeight != Constraints.Infinity -> viewportMaxHeight
                            else -> screenFallbackPx
                        }
                        visTop = (stripTop - WINDOW_OVERSCAN_PX).coerceAtLeast(0)
                        visBottom = stripTop + GRID_STRIP_PX + vpH + WINDOW_OVERSCAN_PX
                    } else {
                        val packed = viewportStrips.longValue
                        if (packed == UNSET_VIEWPORT_STRIPS) {
                            visTop = 0
                            visBottom = screenFallbackPx + WINDOW_OVERSCAN_PX
                        } else {
                            visTop = (unpackInt1(packed) * GRID_STRIP_PX - WINDOW_OVERSCAN_PX).coerceAtLeast(0)
                            visBottom = unpackInt2(packed) * GRID_STRIP_PX + WINDOW_OVERSCAN_PX
                        }
                    }

                    val lineHeightPx = when {
                        textStyle.lineHeight.isSp -> textStyle.lineHeight.roundToPx()
                        textStyle.fontSize.isSp -> (textStyle.fontSize.toPx() * 1.35f).roundToInt()
                        else -> 20.dp.roundToPx()
                    }.coerceAtLeast(1)
                    val fallbackRowHeight = max(headerHeight, lineHeightPx + padPx * 2)

                    val prelimCols = distributeColumnWidths(
                        naturalWidths = naturalWidths,
                        minWidths = minWidthsPx,
                        maxWidths = maxWidthsPx,
                        viewportMaxWidth = viewportMaxWidth,
                        stretchToFillWidth = stretchToFillWidth,
                    )
                    for (r in 0 until rowCount) {
                        if (!layoutCache.isRowMeasured(r) && layoutCache.rowHeight(r) == 0) {
                            layoutCache.setEstimatedRowHeight(
                                r,
                                hint.estimateRowHeight(
                                    row = r,
                                    colWidthsPx = prelimCols,
                                    horizontalPaddingPx = padPx * 2,
                                    verticalPaddingPx = padPx * 2,
                                    fallbackSingleLineHeightPx = fallbackRowHeight,
                                    lineHeightPx = lineHeightPx,
                                    oracle = layoutCache,
                                ),
                            )
                        }
                    }
                    val prelimOffsets = layoutCache.ensureOffsets(rowCount, headerHeight)
                    val batchCount = (rowCount + TABLE_BATCH_ROWS - 1) / TABLE_BATCH_ROWS
                    paddedCells.trimBatches(batchCount)
                    while (batchPins.size < batchCount) batchPins.add(BatchPinnableContainer())
                    if (batchPins.size > batchCount) batchPins.subList(batchCount, batchPins.size).clear()

                    val activeBatches = selectActiveTableBatches(
                        offsets = prelimOffsets,
                        rowCount = rowCount,
                        batchRows = TABLE_BATCH_ROWS,
                        visibleTopPx = visTop,
                        visibleBottomPx = visBottom,
                        pins = batchPins,
                    )

                    val staleWarm = warmBatches.iterator()
                    while (staleWarm.hasNext()) {
                        if (staleWarm.next() >= batchCount) staleWarm.remove()
                    }
                    for (b in 0 until batchCount) {
                        if (activeBatches[b]) {
                            warmBatches.remove(b)
                            warmBatches.add(b)
                        }
                    }
                    while (warmBatches.size > MAX_WARM_TABLE_BATCHES) {
                        var evicted = false
                        val evictIt = warmBatches.iterator()
                        while (evictIt.hasNext()) {
                            val candidate = evictIt.next()
                            if (!activeBatches[candidate] && !batchPins[candidate].isPinned) {
                                evictIt.remove()
                                evicted = true
                                break
                            }
                        }
                        if (!evicted) break
                    }

                    val batchPlaceables = arrayOfNulls<List<Placeable>>(batchCount)
                    for (b in 0 until batchCount) {
                        val isActive = activeBatches[b]
                        if (!isActive && b !in warmBatches) continue
                        val startRow = b * TABLE_BATCH_ROWS
                        val endRow = minOf(startRow + TABLE_BATCH_ROWS, rowCount)
                        val firstSlot = (startRow + 1) * columnCount
                        for (row in startRow until endRow) {
                            for (c in 0 until columnCount) {
                                paddedCells.slot((row + 1) * columnCount + c, rows[row].getOrNull(c))
                            }
                        }
                        val content = paddedCells.batch(b, firstSlot, (endRow - startRow) * columnCount, batchPins[b])
                        val measurables = subcompose(b, content)
                        if (isActive) {
                            val measured = ArrayList<Placeable>(measurables.size)
                            for (i in measurables.indices) {
                                val row = startRow + i / columnCount
                                val c = i % columnCount
                                val p = measurables[i].measure(cellConstraints[c])
                                naturalWidths[c] = max(naturalWidths[c], p.width)
                                layoutCache.recordCellMeasurement(row, c, p.width, p.height)
                                measured.add(p)
                            }
                            batchPlaceables[b] = measured
                            placedCellCount += measured.size
                        } else {
                            // Keep recently-visited offscreen batches warm so BetterText preserves
                            // its StaticLayout cache on reverse swipes, without placing or drawing them.
                            for (i in measurables.indices) {
                                val row = startRow + i / columnCount
                                val c = i % columnCount
                                val p = measurables[i].measure(cellConstraints[c])
                                naturalWidths[c] = max(naturalWidths[c], p.width)
                                if (!layoutCache.isCellMeasured(row, c)) {
                                    layoutCache.recordCellMeasurement(row, c, p.width, p.height)
                                }
                            }
                        }
                    }

                    // Resolve offscreen natural column widths via indexed candidate rows only.
                    for (c in 0 until columnCount) {
                        if (naturalWidths[c] >= maxWidthsPx[c]) continue
                        val candidates = hint.candidateRowsForColumn(c, naturalWidths[c], maxWidthsPx[c], padPx * 2)
                        for (repRow in candidates) {
                            if (naturalWidths[c] >= maxWidthsPx[c]) break
                            if (repRow !in 0 until rowCount) continue
                            if (layoutCache.isCellMeasured(repRow, c)) {
                                naturalWidths[c] = max(naturalWidths[c], layoutCache.cachedCellWidth(repRow, c))
                                continue
                            }
                            val slotContent = paddedCells.slot((repRow + 1) * columnCount + c, rows[repRow].getOrNull(c))
                            val p = subcompose("rep_${repRow}_$c", slotContent).first().measure(cellConstraints[c])
                            naturalWidths[c] = max(naturalWidths[c], p.width)
                            layoutCache.recordCellMeasurement(repRow, c, p.width, p.height)
                        }
                    }

                    colWidths = distributeColumnWidths(
                        naturalWidths = naturalWidths,
                        minWidths = minWidthsPx,
                        maxWidths = maxWidthsPx,
                        viewportMaxWidth = viewportMaxWidth,
                        stretchToFillWidth = stretchToFillWidth,
                    )

                    for (b in 0 until batchCount) {
                        val measured = batchPlaceables[b] ?: continue
                        val startRow = b * TABLE_BATCH_ROWS
                        val endRow = minOf(startRow + TABLE_BATCH_ROWS, rowCount)
                        for (row in startRow until endRow) {
                            var rowH = 0
                            var singleLineRow = true
                            val rowBase = (row - startRow) * columnCount
                            for (c in 0 until columnCount) {
                                val p = measured[rowBase + c]
                                rowH = max(rowH, p.height)
                                layoutCache.recordCellHeightOracle(c, colWidths[c], hint.cellHeightKey(row, c), p.height)
                                if (singleLineRow &&
                                    !hint.isKnownSingleLineCell(row, c, (colWidths[c] - padPx * 2).coerceAtLeast(1))
                                ) {
                                    singleLineRow = false
                                }
                            }
                            layoutCache.recordMeasuredRowHeight(row, rowH, singleLineRow)
                        }
                    }

                    for (r in 0 until rowCount) {
                        if (!layoutCache.isRowMeasured(r)) {
                            layoutCache.setEstimatedRowHeight(
                                r,
                                hint.estimateRowHeight(
                                    row = r,
                                    colWidthsPx = colWidths,
                                    horizontalPaddingPx = padPx * 2,
                                    verticalPaddingPx = padPx * 2,
                                    fallbackSingleLineHeightPx = fallbackRowHeight,
                                    lineHeightPx = lineHeightPx,
                                    oracle = layoutCache,
                                ),
                            )
                        }
                    }

                    val offsets = layoutCache.ensureOffsets(rowCount, headerHeight)
                    rowHeights = layoutCache.rowHeightsSnapshot(rowCount)
                    tableWidth = colWidths.sum()
                    tableHeight = offsets[rowCount]
                    gridMetrics.rowOffsets = offsets
                    gridMetrics.windowed = true
                    fullBodyPlaceables = null
                    windowedBatchPlaceables = batchPlaceables
                } else {
                    val batchRows = if (batchBody) TABLE_BATCH_ROWS else 1
                    val batchCount = if (batchBody) (rowCount + batchRows - 1) / batchRows else 0
                    paddedCells.trimBatches(batchCount)
                    val bodyPlaceables = ArrayList<Placeable>(rowCount * columnCount)
                    for (r in 0 until rowCount step batchRows) {
                        val end = minOf(r + batchRows, rowCount)
                        val first = (r + 1) * columnCount
                        for (row in r until end) {
                            for (c in 0 until columnCount) {
                                val cell = paddedCells.slot((row + 1) * columnCount + c, rows[row].getOrNull(c))
                                if (!batchBody) {
                                    val p = subcompose("b_${row}_$c", cell).single().measure(cellConstraints[c])
                                    naturalWidths[c] = max(naturalWidths[c], p.width)
                                    bodyPlaceables.add(p)
                                }
                            }
                        }
                        if (batchBody) {
                            val batch = r / batchRows
                            val content = paddedCells.batch(batch, first, (end - r) * columnCount)
                            subcompose(batch, content).forEachIndexed { i, measurable ->
                                val c = i % columnCount
                                val p = measurable.measure(cellConstraints[c])
                                naturalWidths[c] = max(naturalWidths[c], p.width)
                                bodyPlaceables.add(p)
                            }
                        }
                    }

                    colWidths = distributeColumnWidths(
                        naturalWidths = naturalWidths,
                        minWidths = minWidthsPx,
                        maxWidths = maxWidthsPx,
                        viewportMaxWidth = viewportMaxWidth,
                        stretchToFillWidth = stretchToFillWidth,
                    )
                    for (r in 0 until rowCount) {
                        var h = 0
                        for (c in 0 until columnCount) {
                            h = max(h, bodyPlaceables[r * columnCount + c].height)
                        }
                        layoutCache.recordMeasuredRowHeight(r, h, singleLineRow = false)
                    }
                    val offsets = layoutCache.ensureOffsets(rowCount, headerHeight)
                    rowHeights = layoutCache.rowHeightsSnapshot(rowCount)
                    tableWidth = colWidths.sum()
                    tableHeight = offsets[rowCount]
                    gridMetrics.rowOffsets = if (vScroll != null && rowCount >= LONG_TABLE_ROWS) offsets else IntArray(0)
                    gridMetrics.windowed = false
                    placedCellCount = bodyPlaceables.size
                    fullBodyPlaceables = bodyPlaceables
                    windowedBatchPlaceables = null
                }

                gridMetrics.colWidths = colWidths
                gridMetrics.headerHeight = headerHeight
                gridMetrics.rowHeights = rowHeights
                gridMetrics.tableWidth = tableWidth
                gridMetrics.tableHeight = tableHeight

                val layerCells = batchBody && rowCount >= LONG_TABLE_ROWS && placedCellCount <= MAX_CELL_LAYERS
                val finalWidth = tableWidth.coerceIn(layoutConstraints.minWidth, layoutConstraints.maxWidth)
                val finalHeight = tableHeight.coerceIn(layoutConstraints.minHeight, layoutConstraints.maxHeight)
                val stickyHeaderBgPlaceable = if (pinHeader && headerHeight > 0) {
                    val strip = stickyBackgroundConstraints(tableWidth, viewportMaxWidth, headerHeight)
                    subcompose("sticky_header_bg") {
                        Box(
                            modifier = Modifier.drawBehind {
                                drawStickyHeaderBackground(
                                    headerBackground = headerBackground,
                                    cellBorder = cellBorder,
                                    colWidths = colWidths,
                                    hScrollValue = hScroll.value,
                                )
                            }
                        )
                    }.first().measure(strip)
                } else {
                    null
                }

                layout(finalWidth, finalHeight) {
                    val stickyY = if (pinHeader) {
                        computeStickyHeaderOffset(vScroll.value, tableHeight, headerHeight)
                    } else {
                        0
                    }
                    if (windowedBatchPlaceables != null) {
                        val offsets = gridMetrics.rowOffsets
                        for (b in windowedBatchPlaceables.indices) {
                            val measured = windowedBatchPlaceables[b] ?: continue
                            val startRow = b * TABLE_BATCH_ROWS
                            val endRow = minOf(startRow + TABLE_BATCH_ROWS, rowCount)
                            for (row in startRow until endRow) {
                                var x = 0
                                val y = offsets[row]
                                val rowH = rowHeights[row]
                                val rowBase = (row - startRow) * columnCount
                                for (c in 0 until columnCount) {
                                    val p = measured[rowBase + c]
                                    val align = columnAlignments.getOrNull(c) ?: cellAlignment
                                    val offset = align.align(
                                        size = IntSize(p.width, p.height),
                                        space = IntSize(colWidths[c], rowH),
                                        layoutDirection = layoutDirection,
                                    )
                                    if (layerCells) {
                                        p.placeRelativeWithLayer(x + offset.x, y + offset.y)
                                    } else {
                                        p.placeRelative(x + offset.x, y + offset.y)
                                    }
                                    x += colWidths[c]
                                }
                            }
                        }
                    } else if (fullBodyPlaceables != null) {
                        var y = headerHeight
                        for (r in 0 until rowCount) {
                            var x = 0
                            val rowH = rowHeights[r]
                            for (c in 0 until columnCount) {
                                val p = fullBodyPlaceables[r * columnCount + c]
                                val align = columnAlignments.getOrNull(c) ?: cellAlignment
                                val offset = align.align(
                                    size = IntSize(p.width, p.height),
                                    space = IntSize(colWidths[c], rowH),
                                    layoutDirection = layoutDirection,
                                )
                                if (layerCells) {
                                    p.placeRelativeWithLayer(x + offset.x, y + offset.y)
                                } else {
                                    p.placeRelative(x + offset.x, y + offset.y)
                                }
                                x += colWidths[c]
                            }
                            y += rowH
                        }
                    }
                    stickyHeaderBgPlaceable?.placeRelative(hScroll.value, stickyY, zIndex = 1f)
                    var x = 0
                    for (c in 0 until columnCount) {
                        val p = headerPlaceables[c]
                        val align = columnAlignments.getOrNull(c) ?: cellAlignment
                        val offset = align.align(
                            size = IntSize(p.width, p.height),
                            space = IntSize(colWidths[c], headerHeight),
                            layoutDirection = layoutDirection,
                        )
                        p.placeRelative(x + offset.x, stickyY + offset.y, zIndex = if (pinHeader) 2f else 0f)
                        x += colWidths[c]
                    }
                }
            }
        }
    }
}

// -------------------- 示例 --------------------
@Preview(showBackground = true)
@Composable
private fun DataTablePreview() {
    CompositionLocalProvider(LocalSettings provides Settings()) {
        Surface {
            val headers = listOf<@Composable () -> Unit>(
                { Text("Semester", style = MaterialTheme.typography.labelLarge) },
                { Text("Attendance", style = MaterialTheme.typography.labelLarge) },
                { Text("Notes / Example", style = MaterialTheme.typography.labelLarge) },
            )

            val rows = listOf<List<@Composable () -> Unit>>(
                listOf<@Composable () -> Unit>(
                    { Text("Fall 2024") },
                    { Text("Excellent", style = MaterialTheme.typography.bodyMedium) },
                    { Text("x² + y² = 1") },
                ),
                listOf(
                    { Text("Fall 2024") },
                    { Text("Good", style = MaterialTheme.typography.bodyMedium) },
                    { Text("∑ k = n(n+1)/2", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                ),
                listOf(
                    { Text("Fall 2024") },
                    { Text("Fair", style = MaterialTheme.typography.bodyMedium) },
                    { MarkdownBlock("这行更高会把整行拉齐! 这是一个很长的文本用来测试换行功能!  \n>haha") },
                ),
            )

            DataTable(
                headers = headers,
                rows = rows,
                columnMinWidths = listOf(60.dp, 100.dp, 80.dp),
                columnMaxWidths = listOf(120.dp, 100.dp, 200.dp),
                zebraStriping = false,
            )
        }
    }
}
