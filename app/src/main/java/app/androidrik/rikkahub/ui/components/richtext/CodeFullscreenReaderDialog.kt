package app.androidrik.rikkahub.ui.components.richtext

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import kotlinx.coroutines.launch
import me.rerere.bettertext.highlight.HighlightTextColorPalette
import me.rerere.bettertext.text.BetterText
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WrapText
import kotlin.math.roundToInt

private const val WRAPPED_SELECTABLE_MAX_LINES = 400

@Composable
internal fun CodeFullscreenReaderDialog(
    code: String,
    language: String,
    initialFontSizeSp: Float,
    initialAutoWrap: Boolean,
    initialShowLineNumbers: Boolean,
    completeCodeBlock: Boolean,
    onSave: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isLandscape = rememberIsLandscape()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val darkMode = LocalDarkMode.current
    val colorPalette = if (darkMode) HighlightTextColorPalette.AtomOneDark else HighlightTextColorPalette.AtomOneLight
    val copiedMessage = stringResource(R.string.code_block_copied)

    val safeInitialSp = resolveCodeReaderInitialSp(initialFontSizeSp)
    var fontSizeSp by remember(safeInitialSp) { mutableFloatStateOf(safeInitialSp) }
    var autoWrap by remember(initialAutoWrap) { mutableStateOf(initialAutoWrap) }
    var showLineNumbers by remember(initialShowLineNumbers) { mutableStateOf(initialShowLineNumbers) }
    var orientationOverride by remember { mutableStateOf<Int?>(null) }

    val lines = remember(code) { code.lines() }
    val lineNumberWidth = remember(lines.size) { lines.size.toString().length }
    val highlighted = rememberAsyncHighlightedCode(
        code = code,
        language = language,
        colors = colorPalette,
        streaming = !completeCodeBlock,
    )
    val highlightedLines = remember(highlighted, autoWrap) {
        if (autoWrap) splitAnnotatedStringByLines(highlighted) else emptyList()
    }
    val codeStyle = TextStyle(
        color = MaterialTheme.colorScheme.onSurface.takeOrElse { LocalContentColor.current },
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * 4f / 3f).sp,
        fontFamily = JetbrainsMono,
        fontFeatureSettings = CODE_FONT_FEATURES,
    )
    val lineNumberColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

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
                title = language.ifBlank { "plaintext" },
                subtitle = stringResource(R.string.code_block_line_count, lines.size),
                zoomLabel = "${fontSizeSp.roundToInt()} sp",
                canZoomOut = fontSizeSp > MIN_CODE_READER_FONT_SP + 0.01f,
                canZoomIn = fontSizeSp < MAX_CODE_READER_FONT_SP - 0.01f,
                onZoomOut = { fontSizeSp = stepCodeReaderFontSizeSp(fontSizeSp, -CODE_READER_STEP_SP) },
                onZoomIn = { fontSizeSp = stepCodeReaderFontSizeSp(fontSizeSp, CODE_READER_STEP_SP) },
                onResetZoom = { fontSizeSp = safeInitialSp },
                showRotate = activity != null,
                onToggleOrientation = {
                    orientationOverride = toggleReaderOrientationOverride(orientationOverride, isLandscape)
                },
                onCopy = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("code", code)))
                        Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                    }
                },
                onSave = onSave,
                onDismiss = onDismiss,
                extraActions = {
                    ReaderIconAction(
                        icon = Lucide.WrapText,
                        contentDescription = stringResource(R.string.reader_toggle_wrap),
                        tint = if (autoWrap) MaterialTheme.colorScheme.primary else null,
                        onClick = { autoWrap = !autoWrap },
                    )
                    ReaderIconAction(
                        icon = Lucide.Hash,
                        contentDescription = stringResource(R.string.reader_toggle_line_numbers),
                        tint = if (showLineNumbers) MaterialTheme.colorScheme.primary else null,
                        onClick = { showLineNumbers = !showLineNumbers },
                    )
                },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .pinchToZoom { zoom ->
                        fontSizeSp = applyPinchZoom(
                            current = fontSizeSp,
                            zoomFactor = zoom,
                            minValue = MIN_CODE_READER_FONT_SP,
                            maxValue = MAX_CODE_READER_FONT_SP,
                        )
                    },
            ) {
                when {
                    !autoWrap -> {
                        val vScroll = rememberScrollState()
                        val hScroll = rememberScrollState()
                        val lineNumbersText = remember(lines.size, lineNumberWidth) {
                            buildLineNumbersText(lines.size, lineNumberWidth)
                        }
                        val dividerColor = MaterialTheme.colorScheme.outlineVariant
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(vScroll)
                                .padding(vertical = 12.dp),
                        ) {
                            if (showLineNumbers) {
                                Text(
                                    text = lineNumbersText,
                                    style = codeStyle.copy(color = lineNumberColor),
                                    softWrap = false,
                                    modifier = Modifier.padding(start = 12.dp, end = 8.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (showLineNumbers) {
                                            Modifier.drawBehind {
                                                val strokePx = 1.dp.toPx()
                                                drawLine(
                                                    color = dividerColor,
                                                    start = Offset(strokePx / 2f, 0f),
                                                    end = Offset(strokePx / 2f, size.height),
                                                    strokeWidth = strokePx,
                                                )
                                            }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .horizontalScroll(hScroll)
                                    .padding(horizontal = 12.dp),
                            ) {
                                SelectableContent {
                                    BetterText(
                                        text = highlighted,
                                        style = codeStyle,
                                    )
                                }
                            }
                        }
                    }

                    lines.size <= WRAPPED_SELECTABLE_MAX_LINES -> {
                        val vScroll = rememberScrollState()
                        SelectableContent {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(vScroll)
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            ) {
                                lines.forEachIndexed { index, line ->
                                    WrappedCodeReaderRow(
                                        index = index,
                                        line = line,
                                        highlightedLine = highlightedLines.getOrElse(index) { AnnotatedString(line) },
                                        showLineNumbers = showLineNumbers,
                                        lineNumberWidth = lineNumberWidth,
                                        lineNumberColor = lineNumberColor,
                                        codeStyle = codeStyle,
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            itemsIndexed(lines) { index, line ->
                                SelectableContent {
                                    WrappedCodeReaderRow(
                                        index = index,
                                        line = line,
                                        highlightedLine = highlightedLines.getOrElse(index) { AnnotatedString(line) },
                                        showLineNumbers = showLineNumbers,
                                        lineNumberWidth = lineNumberWidth,
                                        lineNumberColor = lineNumberColor,
                                        codeStyle = codeStyle,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedCodeReaderRow(
    index: Int,
    line: String,
    highlightedLine: AnnotatedString,
    showLineNumbers: Boolean,
    lineNumberWidth: Int,
    lineNumberColor: androidx.compose.ui.graphics.Color,
    codeStyle: TextStyle,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        if (showLineNumbers) {
            Text(
                text = (index + 1).toString().padStart(lineNumberWidth, ' '),
                style = codeStyle.copy(color = lineNumberColor),
                softWrap = false,
                modifier = Modifier.padding(end = 10.dp),
            )
        }
        BetterText(
            text = highlightedLine.ifEmpty { AnnotatedString(line) },
            style = codeStyle,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun buildLineNumbersText(lineCount: Int, width: Int): String {
    if (lineCount <= 0) return ""
    return buildString(lineCount * (width + 1)) {
        for (index in 1..lineCount) {
            if (index > 1) append('\n')
            append(index.toString().padStart(width, ' '))
        }
    }
}

internal fun resolveCodeReaderInitialSp(rawSp: Float): Float =
    if (rawSp.isFinite()) rawSp.coerceIn(MIN_CODE_READER_FONT_SP, MAX_CODE_READER_FONT_SP) else 12f
