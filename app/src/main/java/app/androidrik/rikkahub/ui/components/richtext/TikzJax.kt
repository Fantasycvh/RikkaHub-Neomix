package app.androidrik.rikkahub.ui.components.richtext

import android.content.ClipData
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.tikz.MupdfSvgBridge
import app.androidrik.rikkahub.tikz.PdfToBitmap
import app.androidrik.rikkahub.tikz.TIKZ_DARK_PAPER_ARGB
import app.androidrik.rikkahub.tikz.TectonicNative
import app.androidrik.rikkahub.tikz.TikzCompileErrorInfo
import app.androidrik.rikkahub.tikz.TikzErrorKind
import app.androidrik.rikkahub.tikz.TikzSvgCache
import app.androidrik.rikkahub.tikz.classifyTikzCompileError
import app.androidrik.rikkahub.tikz.createTikzDarkColorFilter
import app.androidrik.rikkahub.tikz.createTikzDarkModePaint
import app.androidrik.rikkahub.tikz.parseValidTikzSvg
import app.androidrik.rikkahub.tikz.renderTikzSvgToBitmap
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.utils.tryExportImage
import com.caverock.androidsvg.SVG
import com.dokar.sonner.ToastType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.rerere.bettertext.highlight.HighlightTextColorPalette
import me.rerere.bettertext.text.BetterText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AlertCircle
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.FullScreen
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.hugeicons.stroke.View

internal object TikzTestTags {
    const val DIAGRAM_CANVAS = "tikz_diagram_canvas"
    const val TOOLBAR = "tikz_toolbar"
    const val SOURCE_VIEW = "tikz_source_view"
    const val COMPILING = "tikz_compiling"
    const val ERROR_BANNER = "tikz_error_banner"
    const val ERROR_DETAIL = "tikz_error_detail"
    const val ERROR_TOGGLE = "tikz_error_toggle"
    const val RETRY_BUTTON = "tikz_retry_button"
    const val PAPER_TOGGLE = "tikz_paper_toggle"
    const val PREVIEW_DIALOG = "tikz_preview_dialog"
    const val ZOOM_BADGE = "tikz_zoom_badge"
}

private const val INLINE_EXPORT_SCALE = 2f
// Single-permit gate keeps concurrent diagrams from spawning parallel native TeX processes.
private val TikzCompileSemaphore = Semaphore(permits = 1)

private sealed interface TikzRenderState {
    data object Compiling : TikzRenderState
    data class VectorReady(val svg: SVG) : TikzRenderState
    data class BitmapReady(val bitmap: ImageBitmap) : TikzRenderState
    data class Failed(val error: TikzCompileErrorInfo) : TikzRenderState
    data object EngineUnavailable : TikzRenderState
}

/**
 * Renders TikZ/LaTeX via native Tectonic with MuPDF SVG priority, PDF bitmap fallback,
 * dark-mode adaptation, source toggle, diagnostics, and vector-sharp fullscreen preview.
 */
@Composable
fun TikzJax(
    code: String,
    modifier: Modifier = Modifier,
    showSourceToggle: Boolean = true,
    showCopyAction: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = LocalActivity.current
    val toaster = LocalToaster.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val darkMode = LocalDarkMode.current
    val isExport = LocalExportContext.current

    // Synchronous cache lookup preserves frame-1 capture for BitmapComposer PNG export.
    var renderState by remember(context, code, isExport) {
        val parsed = if (isExport) parseValidTikzSvg(TikzSvgCache.get(context, code)) else null
        mutableStateOf<TikzRenderState>(if (parsed != null) TikzRenderState.VectorReady(parsed) else TikzRenderState.Compiling)
    }
    if (isExport && renderState !is TikzRenderState.VectorReady) {
        TikzSourceBlock(code = code, darkMode = darkMode, modifier = modifier)
        return
    }

    var darkPaperOverride by remember(code) { mutableStateOf<Boolean?>(null) }
    val darkAdapted = darkPaperOverride ?: darkMode
    var showSource by remember(code) { mutableStateOf(false) }
    var showFullscreen by remember(code) { mutableStateOf(false) }
    var errorExpanded by remember(code) { mutableStateOf(false) }
    var retryToken by remember(code) { mutableIntStateOf(0) }

    val darkPaint = remember { createTikzDarkModePaint() }
    val darkColorFilter = remember { createTikzDarkColorFilter() }
    val widthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx().toInt().coerceAtLeast(1)
    }

    LaunchedEffect(context, code, isExport, retryToken) {
        if (isExport) return@LaunchedEffect
        // A cache hit should not queue behind another diagram's native compile.
        val ready = withContext(Dispatchers.IO) { parseValidTikzSvg(TikzSvgCache.get(context, code)) }
        if (ready != null) {
            renderState = TikzRenderState.VectorReady(ready)
            return@LaunchedEffect
        }
        renderState = TikzRenderState.Compiling
        val nextState = TikzCompileSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                val cached = TikzSvgCache.get(context, code)
                val cachedSvg = parseValidTikzSvg(cached)
                if (cachedSvg != null) {
                    return@withContext TikzRenderState.VectorReady(cachedSvg)
                }
                if (!TectonicNative.isPackaged) return@withContext TikzRenderState.EngineUnavailable
                val prepared = TectonicNative.wrapDocument(code)
                val result = TectonicNative.compilePreparedIsolatedResult(context, prepared)
                val pdf = result.data
                if (pdf == null) {
                    val body = prepared.substringAfter("\\begin{document}").substringBeforeLast("\\end{document}")
                    return@withContext TikzRenderState.Failed(classifyTikzCompileError(result.error, sourceCode = body))
                }
                if (MupdfSvgBridge.available) {
                    val mupdfSvg = MupdfSvgBridge.pdfToSvg(pdf)
                    val parsedSvg = parseValidTikzSvg(mupdfSvg)
                    if (mupdfSvg != null && parsedSvg != null) {
                        TikzSvgCache.put(context, code, mupdfSvg)
                        return@withContext TikzRenderState.VectorReady(parsedSvg)
                    }
                }
                val bitmap = PdfToBitmap.renderFirstPage(pdf, widthPx)
                if (bitmap != null) {
                    TikzRenderState.BitmapReady(bitmap)
                } else {
                    TikzRenderState.Failed(classifyTikzCompileError("Failed to render compiled PDF"))
                }
            }
        }
        renderState = nextState
    }

    fun copySource() {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("latex", code)))
        }
        toaster.show(
            resources.getString(R.string.tikz_source_copied),
            type = ToastType.Success,
        )
    }

    var exporting by remember { mutableStateOf(false) }
    fun exportSvgPng(svg: SVG, scale: Float) {
        if (activity == null || exporting) return
        exporting = true
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bitmap = renderTikzSvgToBitmap(svg, scale = scale, darkAdapted = darkAdapted)
                        try {
                            context.tryExportImage(activity, bitmap, "tikz_${System.currentTimeMillis()}.png")
                        } finally {
                            bitmap.recycle()
                        }
                    }.getOrDefault(false)
                }
            } finally {
                exporting = false
            }
            toaster.show(
                resources.getString(if (saved) R.string.mermaid_export_success else R.string.mermaid_export_failed),
                type = if (saved) ToastType.Success else ToastType.Error,
            )
        }
    }

    if (showSource && showSourceToggle && !isExport) {
        Column(modifier = modifier) {
            TikzSourceBlock(code = code, darkMode = darkMode)
            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 2.dp)
                    .testTag(TikzTestTags.TOOLBAR),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = { showSource = false }) {
                    Icon(
                        imageVector = HugeIcons.View,
                        contentDescription = stringResource(R.string.tikz_view_diagram),
                    )
                }
                if (showCopyAction) {
                    IconButton(onClick = ::copySource) {
                        Icon(
                            imageVector = HugeIcons.Copy01,
                            contentDescription = stringResource(R.string.tikz_copy_source),
                        )
                    }
                }
            }
        }
        return
    }

    when (val state = renderState) {
        is TikzRenderState.VectorReady -> {
            val svgObj = state.svg
            val aspectRatio = remember(svgObj) {
                val w = svgObj.documentWidth
                val h = svgObj.documentHeight
                // Keep extreme diagrams within Compose's measurable range. Fit the whole drawing below.
                (w / h).coerceIn(0.5f, 16f)
            }
            Column(modifier = modifier) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .clip(appSkinRoundedShape(4f))
                        .then(
                            if (!isExport) {
                                Modifier.combinedClickable(
                                    onClick = { showFullscreen = true },
                                    onLongClick = onLongClick,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .testTag(TikzTestTags.DIAGRAM_CANVAS),
                ) {
                    drawIntoCanvas { canvas ->
                        val c = canvas.nativeCanvas
                        val w = svgObj.documentWidth
                        val h = svgObj.documentHeight
                        val scale = minOf(size.width / w, size.height / h)
                        val saved = if (darkAdapted) c.saveLayer(0f, 0f, size.width, size.height, darkPaint) else c.save()
                        c.drawColor(android.graphics.Color.WHITE)
                        c.translate((size.width - w * scale) / 2f, (size.height - h * scale) / 2f)
                        c.scale(scale, scale)
                        svgObj.renderToCanvas(c)
                        c.restoreToCount(saved)
                    }
                }

                if (!isExport) {
                    TikzDiagramToolbar(
                        darkMode = darkMode,
                        darkAdapted = darkAdapted,
                        showSourceToggle = showSourceToggle,
                        showCopyAction = showCopyAction,
                        canExport = activity != null,
                        onShowSource = { showSource = true },
                        onToggleDarkAdapted = { darkPaperOverride = !darkAdapted },
                        onOpenFullscreen = { showFullscreen = true },
                        onCopySource = ::copySource,
                        onExport = { exportSvgPng(svgObj, INLINE_EXPORT_SCALE) },
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }

            if (showFullscreen && !isExport) {
                TikzFullscreenPreviewDialog(
                    svgObj = svgObj,
                    fallbackBitmap = null,
                    darkAdapted = darkAdapted,
                    onToggleDarkAdapted = { darkPaperOverride = !darkAdapted },
                    onCopySource = ::copySource,
                    onExportPng = if (activity != null) { scale -> exportSvgPng(svgObj, scale) } else null,
                    onDismissRequest = { showFullscreen = false },
                )
            }
        }

        is TikzRenderState.BitmapReady -> {
            val bitmap = state.bitmap
            Column(modifier = modifier) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(appSkinRoundedShape(4f))
                        .background(if (darkAdapted) Color(TIKZ_DARK_PAPER_ARGB) else Color.White)
                        .then(
                            if (!isExport) {
                                Modifier.combinedClickable(
                                    onClick = { showFullscreen = true },
                                    onLongClick = onLongClick,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .padding(4.dp)
                        .testTag(TikzTestTags.DIAGRAM_CANVAS),
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        colorFilter = if (darkAdapted) darkColorFilter else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!isExport) {
                    TikzDiagramToolbar(
                        darkMode = darkMode,
                        darkAdapted = darkAdapted,
                        showSourceToggle = showSourceToggle,
                        showCopyAction = showCopyAction,
                        canExport = false,
                        onShowSource = { showSource = true },
                        onToggleDarkAdapted = { darkPaperOverride = !darkAdapted },
                        onOpenFullscreen = { showFullscreen = true },
                        onCopySource = ::copySource,
                        onExport = {},
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }

            if (showFullscreen && !isExport) {
                TikzFullscreenPreviewDialog(
                    svgObj = null,
                    fallbackBitmap = bitmap,
                    darkAdapted = darkAdapted,
                    onToggleDarkAdapted = { darkPaperOverride = !darkAdapted },
                    onCopySource = ::copySource,
                    onExportPng = null,
                    onDismissRequest = { showFullscreen = false },
                )
            }
        }

        TikzRenderState.Compiling -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag(TikzTestTags.COMPILING),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = appSkinRoundedShape(8f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = stringResource(R.string.tikz_compiling),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (showSourceToggle && !isExport) {
                        TextButton(onClick = { showSource = true }) {
                            Text(text = stringResource(R.string.tikz_view_source))
                        }
                    }
                }
            }
        }

        is TikzRenderState.Failed -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!isExport) {
                    val errorSummary = formatTikzErrorSummary(state.error)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TikzTestTags.ERROR_BANNER),
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = appSkinRoundedShape(8f),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = HugeIcons.AlertCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = errorSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        renderState = TikzRenderState.Compiling
                                        errorExpanded = false
                                        retryToken += 1
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .testTag(TikzTestTags.RETRY_BUTTON),
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.Refresh01,
                                        contentDescription = stringResource(R.string.tikz_retry),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            if (!state.error.rawDetail.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = { errorExpanded = !errorExpanded },
                                        modifier = Modifier.testTag(TikzTestTags.ERROR_TOGGLE),
                                    ) {
                                        Icon(
                                            imageVector = if (errorExpanded) {
                                                HugeIcons.ArrowUp01
                                            } else {
                                                HugeIcons.ArrowDown01
                                            },
                                            contentDescription = null,
                                            modifier = Modifier
                                                .padding(end = 4.dp)
                                                .size(14.dp),
                                        )
                                        Text(
                                            text = stringResource(
                                                if (errorExpanded) {
                                                    R.string.tikz_error_detail_collapse
                                                } else {
                                                    R.string.tikz_error_detail_expand
                                                },
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    if (showCopyAction) {
                                        IconButton(
                                            onClick = ::copySource,
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                imageVector = HugeIcons.Copy01,
                                                contentDescription = stringResource(R.string.tikz_copy_source),
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                                if (errorExpanded) {
                                    SelectableContent {
                                        Text(
                                            text = state.error.rawDetail,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = JetbrainsMono,
                                                fontSize = appSkinTextSize(11.sp),
                                                lineHeight = appSkinTextSize(15.sp),
                                            ),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .padding(bottom = 4.dp)
                                                .testTag(TikzTestTags.ERROR_DETAIL),
                                        )
                                    }
                                }
                            } else if (showCopyAction) {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = ::copySource,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.Copy01,
                                            contentDescription = stringResource(R.string.tikz_copy_source),
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                TikzSourceBlock(code = code, darkMode = darkMode)
            }
        }

        TikzRenderState.EngineUnavailable -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!isExport) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = appSkinRoundedShape(8f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.tikz_engine_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                TikzSourceBlock(code = code, darkMode = darkMode)
            }
        }
    }
}

@Composable
private fun TikzDiagramToolbar(
    darkMode: Boolean,
    darkAdapted: Boolean,
    showSourceToggle: Boolean,
    showCopyAction: Boolean,
    canExport: Boolean,
    onShowSource: () -> Unit,
    onToggleDarkAdapted: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onCopySource: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isOverridden = darkAdapted != darkMode
    val iconTint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .padding(top = 2.dp)
            .testTag(TikzTestTags.TOOLBAR),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSourceToggle) {
            IconButton(onClick = onShowSource) {
                Icon(
                    imageVector = HugeIcons.Code,
                    contentDescription = stringResource(R.string.tikz_view_source),
                    tint = iconTint,
                )
            }
        }
        IconButton(
            onClick = onToggleDarkAdapted,
            modifier = Modifier.testTag(TikzTestTags.PAPER_TOGGLE),
        ) {
            Icon(
                imageVector = HugeIcons.Sun01,
                contentDescription = stringResource(
                    if (darkAdapted) R.string.tikz_light_paper else R.string.tikz_dark_paper,
                ),
                tint = if (isOverridden) MaterialTheme.colorScheme.primary else iconTint,
            )
        }
        IconButton(onClick = onOpenFullscreen) {
            Icon(
                imageVector = HugeIcons.FullScreen,
                contentDescription = stringResource(R.string.tikz_fullscreen_preview),
                tint = iconTint,
            )
        }
        if (showCopyAction) {
            IconButton(onClick = onCopySource) {
                Icon(
                    imageVector = HugeIcons.Copy01,
                    contentDescription = stringResource(R.string.tikz_copy_source),
                    tint = iconTint,
                )
            }
        }
        if (canExport) {
            IconButton(onClick = onExport) {
                Icon(
                    imageVector = HugeIcons.Download01,
                    contentDescription = stringResource(R.string.mermaid_export),
                    tint = iconTint,
                )
            }
        }
    }
}

@Composable
private fun TikzSourceBlock(
    code: String,
    darkMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorPalette = if (darkMode) HighlightTextColorPalette.AtomOneDark else HighlightTextColorPalette.AtomOneLight
    val highlighted = rememberAsyncHighlightedCode(
        code = code,
        language = "latex",
        colors = colorPalette,
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, appSkinRoundedShape(8f))
            .clip(appSkinRoundedShape(8f))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (LocalExportContext.current) Modifier else Modifier.horizontalScroll(rememberScrollState()))
            .padding(10.dp)
            .testTag(TikzTestTags.SOURCE_VIEW),
    ) {
        SelectableContent {
            BetterText(
                text = highlighted,
                style = TextStyle(
                    fontSize = appSkinTextSize(12.sp),
                    lineHeight = appSkinTextSize(16.sp),
                    fontFamily = JetbrainsMono,
                    fontFeatureSettings = CODE_FONT_FEATURES,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

@Composable
private fun formatTikzErrorSummary(error: TikzCompileErrorInfo): String = when (error.kind) {
    TikzErrorKind.UNDEFINED_CONTROL_SEQUENCE ->
        if (!error.token.isNullOrBlank()) {
            stringResource(R.string.tikz_error_undefined_macro, error.token)
        } else {
            stringResource(R.string.tikz_error_undefined_macro_generic)
        }
    TikzErrorKind.MISSING_FILE ->
        if (!error.token.isNullOrBlank()) {
            stringResource(R.string.tikz_error_missing_file, error.token)
        } else {
            stringResource(R.string.tikz_error_missing_file_generic)
        }
    TikzErrorKind.SYNTAX_OR_PARAMETER ->
        if (!error.token.isNullOrBlank()) {
            stringResource(R.string.tikz_error_syntax, error.token)
        } else {
            stringResource(R.string.tikz_error_syntax_generic)
        }
    TikzErrorKind.TIMEOUT -> stringResource(R.string.tikz_error_timeout)
    TikzErrorKind.SERVICE_IPC -> stringResource(R.string.tikz_error_service)
    TikzErrorKind.GENERIC ->
        if (!error.token.isNullOrBlank()) {
            error.token
        } else {
            stringResource(R.string.tikz_compile_failed)
        }
    TikzErrorKind.UNKNOWN -> stringResource(R.string.tikz_compile_failed)
}
