package app.androidrik.rikkahub.ui.components.richtext

import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.ui.components.table.TableColumnWidthHint
import app.androidrik.rikkahub.ui.components.table.TableMeasuredHeightOracle
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import kotlin.math.ceil
import kotlin.math.max

// Guard against 1-2px rounding/kerning differences between TextPaint.measureText and
// StaticLayout/Layout.getDesiredWidth before skipping an offscreen candidate cell.
private const val PLAIN_WIDTH_SAFETY_MARGIN_PX = 4
private val EMPTY_INT_ARRAY = IntArray(0)

/**
 * Incremental natural column-width and row-height index for [MarkdownBlock.Table].
 *
 * Indexes cells incrementally on append-only streaming snapshots (`O(Δrows × columns)`):
 * - Deduplicates repeated plain-text cell values per column so `TextPaint` measures each distinct
 *   string once.
 * - Identifies at most one widest plain-text row plus unique rich/extrema cells per unsaturated
 *   column for exact subcomposition verification, keeping column widths 100% consistent with full
 *   measurement without subcomposing every offscreen row on the first screen.
 * - Estimates offscreen row heights and reuses exact measured heights from [TableMeasuredHeightOracle].
 */
internal class TableNaturalWidthIndex(
    private val columnCount: Int,
    private val stats: TableDataViewStats?,
    private val showDataView: Boolean,
    private val measurePlainTextWidthPx: (String) -> Int,
) : TableColumnWidthHint {

    private data class RichCellKey(val cell: TableCell, val extremaKind: Int)

    private class ColumnState {
        val uniquePlainWidths = HashMap<String, Int>()
        var maxPlainWidthPx: Int = -1
        var widestPlainRow: Int = -1
        val richSignatures = HashSet<RichCellKey>()
        val richRepRows = ArrayList<Int>()

        fun reset() {
            uniquePlainWidths.clear()
            maxPlainWidthPx = -1
            widestPlainRow = -1
            richSignatures.clear()
            richRepRows.clear()
        }
    }

    private val columns = Array(columnCount) { ColumnState() }
    private var previousRows: List<List<TableCell>> = emptyList()
    private var previousAlignments: List<TextAlign?>? = null
    private var indexedRowCount: Int = 0
    private val cellPlainTexts = ArrayList<String?>()
    private var cellPlainWidths = IntArray(0)
    private var cellLineBreaks = IntArray(0)
    private var hasFootnoteRef = false

    override val requiresFullComposition: Boolean
        get() = hasFootnoteRef

    fun update(table: MarkdownBlock.Table): TableNaturalWidthIndex {
        if (columnCount <= 0) return this
        val rows = table.rows
        val alignments = table.alignments
        val alignmentsChanged = alignments != previousAlignments
        if (!alignmentsChanged && previousRows === rows) return this

        val common = if (alignmentsChanged) 0 else tableRowPrefix(previousRows, rows)
        if (!alignmentsChanged && common == previousRows.size && common == rows.size) {
            return this
        }

        val startRow = if (common < indexedRowCount || alignmentsChanged) {
            resetAll()
            0
        } else {
            common
        }
        ensureCapacity(rows.size)
        val totalCells = rows.size * columnCount
        if (cellPlainTexts.size > totalCells) {
            cellPlainTexts.subList(totalCells, cellPlainTexts.size).clear()
        }
        while (cellPlainTexts.size < totalCells) cellPlainTexts.add(null)

        for (r in startRow until rows.size) {
            val row = rows[r]
            val base = r * columnCount
            for (c in 0 until columnCount) {
                val cell = row.getOrNull(c)
                val idx = base + c
                if (cell == null || cell.content.isEmpty()) {
                    cellPlainTexts[idx] = ""
                    cellPlainWidths[idx] = 0
                    cellLineBreaks[idx] = 0
                    continue
                }
                if (!hasFootnoteRef && cell.content.containsFootnoteRef()) {
                    hasFootnoteRef = true
                }
                val extremaKind = if (showDataView) {
                    val overlay = stats?.cellAt(r, c)
                    when {
                        overlay == null -> 0
                        overlay.isMax -> 1
                        overlay.isMin -> -1
                        else -> 0
                    }
                } else {
                    0
                }
                val col = columns[c]
                val singlePlain = if (extremaKind == 0 && cell.style == null && cell.content.size == 1) {
                    cell.content[0] as? MarkdownInline.Text
                } else {
                    null
                }
                if (singlePlain != null) {
                    val text = singlePlain.text
                    val widthPx = col.uniquePlainWidths.getOrPut(text) { measurePlainTextWidthPx(text) }
                    cellPlainTexts[idx] = text
                    cellPlainWidths[idx] = widthPx
                    cellLineBreaks[idx] = countNewlines(text)
                    if (widthPx > col.maxPlainWidthPx) {
                        col.maxPlainWidthPx = widthPx
                        col.widestPlainRow = r
                    }
                } else {
                    cellPlainTexts[idx] = null
                    cellPlainWidths[idx] = -1
                    cellLineBreaks[idx] = 0
                    if (col.richSignatures.add(RichCellKey(cell, extremaKind))) {
                        col.richRepRows.add(r)
                    }
                }
            }
        }
        indexedRowCount = rows.size
        previousRows = rows
        previousAlignments = alignments
        return this
    }

    override fun candidateRowsForColumn(
        column: Int,
        currentNaturalWidthPx: Int,
        maxWidthPx: Int,
        horizontalPaddingPx: Int,
    ): IntArray {
        if (column !in 0 until columnCount || currentNaturalWidthPx >= maxWidthPx) {
            return EMPTY_INT_ARRAY
        }
        val col = columns[column]
        val includePlain = col.widestPlainRow >= 0 &&
            col.maxPlainWidthPx + horizontalPaddingPx + PLAIN_WIDTH_SAFETY_MARGIN_PX > currentNaturalWidthPx
        val richCount = col.richRepRows.size
        if (!includePlain && richCount == 0) return EMPTY_INT_ARRAY

        val out = IntArray(richCount + if (includePlain) 1 else 0)
        var cursor = 0
        if (includePlain) out[cursor++] = col.widestPlainRow
        for (i in 0 until richCount) {
            out[cursor++] = col.richRepRows[i]
        }
        return out
    }

    override fun cellHeightKey(row: Int, column: Int): Any? {
        if (row !in 0 until indexedRowCount || column !in 0 until columnCount) return null
        return cellPlainTexts[row * columnCount + column]
    }

    override fun isKnownSingleLineCell(row: Int, column: Int, innerColumnWidthPx: Int): Boolean {
        if (row !in 0 until indexedRowCount || column !in 0 until columnCount) return false
        val idx = row * columnCount + column
        val width = cellPlainWidths[idx]
        if (width < 0) return false
        return cellLineBreaks[idx] == 0 && width <= innerColumnWidthPx
    }

    override fun estimateRowHeight(
        row: Int,
        colWidthsPx: IntArray,
        horizontalPaddingPx: Int,
        verticalPaddingPx: Int,
        fallbackSingleLineHeightPx: Int,
        lineHeightPx: Int,
        oracle: TableMeasuredHeightOracle,
    ): Int {
        if (row !in 0 until indexedRowCount) return fallbackSingleLineHeightPx
        val base = row * columnCount
        var allSingleLine = true
        var maxHeight = fallbackSingleLineHeightPx.coerceAtLeast(verticalPaddingPx + lineHeightPx)
        val baseContentHeight = (fallbackSingleLineHeightPx - verticalPaddingPx).coerceAtLeast(lineHeightPx)
        for (c in 0 until columnCount) {
            val idx = base + c
            val colW = colWidthsPx.getOrElse(c) { 0 }
            val text = cellPlainTexts[idx]
            if (text != null) {
                val innerW = (colW - horizontalPaddingPx).coerceAtLeast(1)
                val breaks = cellLineBreaks[idx]
                val w = cellPlainWidths[idx]
                val singleLine = breaks == 0 && w <= innerW
                if (!singleLine) allSingleLine = false
                val oracleHit = if (colW > 0) oracle.measuredCellHeight(c, colW, text) else 0
                if (oracleHit > 0) {
                    maxHeight = max(maxHeight, oracleHit)
                } else if (!singleLine) {
                    val wrappedLines = max(breaks + 1, (w + innerW - 1) / innerW + breaks)
                    val estimated = baseContentHeight + (wrappedLines - 1) * lineHeightPx + verticalPaddingPx
                    maxHeight = max(maxHeight, estimated)
                }
            } else {
                allSingleLine = false
            }
        }
        if (allSingleLine && oracle.measuredSingleLineRowHeightPx > 0) {
            return oracle.measuredSingleLineRowHeightPx
        }
        return maxHeight
    }

    private fun resetAll() {
        for (col in columns) col.reset()
        indexedRowCount = 0
        cellPlainTexts.clear()
        hasFootnoteRef = false
    }

    private fun ensureCapacity(rowCount: Int) {
        val needed = rowCount * columnCount
        if (cellPlainWidths.size < needed) {
            val next = max(needed, cellPlainWidths.size * 2)
            cellPlainWidths = cellPlainWidths.copyOf(next)
            cellLineBreaks = cellLineBreaks.copyOf(next)
        }
    }
}

private fun countNewlines(text: String): Int {
    var count = 0
    for (i in 0 until text.length) if (text[i] == '\n') count++
    return count
}

private fun List<MarkdownInline>.containsFootnoteRef(): Boolean {
    for (i in 0 until size) {
        val found = when (val node = this[i]) {
            is MarkdownInline.FootnoteRef -> true
            is MarkdownInline.Styled -> node.children.containsFootnoteRef()
            is MarkdownInline.Highlight -> node.children.containsFootnoteRef()
            is MarkdownInline.Spoiler -> node.children.containsFootnoteRef()
            is MarkdownInline.Link -> node.children.containsFootnoteRef()
            else -> false
        }
        if (found) return true
    }
    return false
}

@Composable
internal fun rememberTableNaturalWidthIndex(
    table: MarkdownBlock.Table,
    columnCount: Int,
    stats: TableDataViewStats?,
    showDataView: Boolean,
): TableNaturalWidthIndex {
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val measurer = remember(style, density, fontFamilyResolver) {
        val baseSize = with(density) {
            when {
                style.fontSize.isSp -> style.fontSize.toPx()
                style.fontSize.isEm -> 14.sp.toPx() * style.fontSize.value
                else -> 14.sp.toPx()
            }
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.density = density.density
            textSize = baseSize
            typeface = fontFamilyResolver.resolve(
                style.fontFamily,
                style.fontWeight ?: FontWeight.Normal,
                style.fontStyle ?: FontStyle.Normal,
                style.fontSynthesis ?: FontSynthesis.All,
            ).value as Typeface
            style.fontFeatureSettings?.let { fontFeatureSettings = it }
        }
        val measure: (String) -> Int = { text -> measurePlainTextMaxLineWidthPx(paint, text) }
        measure
    }
    val index = remember(columnCount, stats, showDataView, measurer) {
        TableNaturalWidthIndex(
            columnCount = columnCount,
            stats = stats,
            showDataView = showDataView,
            measurePlainTextWidthPx = measurer,
        )
    }
    return index.update(table)
}

internal fun measurePlainTextMaxLineWidthPx(paint: TextPaint, text: String): Int {
    if (text.isEmpty()) return 0
    val firstBreak = text.indexOf('\n')
    if (firstBreak < 0) return ceil(paint.measureText(text)).toInt()
    var maxWidth = 0f
    var start = 0
    while (start <= text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        if (end > start) {
            maxWidth = max(maxWidth, paint.measureText(text, start, end))
        }
        if (end == text.length) break
        start = end + 1
    }
    return ceil(maxWidth).toInt()
}
