package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import android.content.ClipData
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.androidrik.rikkahub.data.ai.TIKZ_REDRAW_GUIDE
import app.androidrik.rikkahub.tikz.TIKZ_DARK_PAPER_ARGB
import app.androidrik.rikkahub.tikz.TikzSvgCache
import app.androidrik.rikkahub.tikz.createTikzDarkColorFilter
import app.androidrik.rikkahub.tikz.createTikzDarkModePaint
import app.androidrik.rikkahub.tikz.parseValidTikzSvg
import app.androidrik.rikkahub.tikz.renderTikzSvgToBitmap
import app.androidrik.rikkahub.ui.components.cards.LocalCardChatHost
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
import kotlinx.coroutines.withContext
import me.rerere.bettertext.highlight.HighlightTextColorPalette
import me.rerere.bettertext.text.BetterText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.FullScreen
import me.rerere.hugeicons.stroke.MagicWand01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.MagicWand01

internal object TikzTestTags {
    const val DIAGRAM_CANVAS = "tikz_diagram_canvas"
    const val TOOLBAR = "tikz_toolbar"
    const val SOURCE_VIEW = "tikz_source_view"
    const val SOURCE_CARD = "tikz_source_card"
    const val CONVERT_BUTTON = "tikz_convert_button"
    const val PAPER_TOGGLE = "tikz_paper_toggle"
    const val PREVIEW_DIALOG = "tikz_preview_dialog"
    const val ZOOM_BADGE = "tikz_zoom_badge"
}

private const val INLINE_EXPORT_SCALE = 2f

/**
 * Historical TikZ block renderer after the native TeX engine was retired (T1, design §8.4).
 *
 * - Cache hit in [TikzSvgCache]: renders the stored vector SVG exactly as before.
 * - Cache miss: never falls through to KaTeX (that produced red error text); shows a
 *   highlighted source card with copy / fullscreen / "convert to interactive card" actions.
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
    val chatHost = LocalCardChatHost.current

    // Synchronous cache lookup preserves frame-1 capture for BitmapComposer PNG export.
    var cachedSvg by remember(context, code) {
        mutableStateOf(if (isExport) parseValidTikzSvg(TikzSvgCache.get(context, code)) else null)
    }
    var showSource by remember(code) { mutableStateOf(false) }
    val inlineSolidify = LocalTikzInlineSolidifyAction.current?.takeIf { !isExport }
    var showSolidifyConfirm by remember(code) { mutableStateOf(false) }
    var showFullscreen by remember(code) { mutableStateOf(false) }
    var darkPaperOverride by remember(code) { mutableStateOf<Boolean?>(null) }
    val darkAdapted = darkPaperOverride ?: darkMode

    val darkPaint = remember { createTikzDarkModePaint() }
    val darkColorFilter = remember { createTikzDarkColorFilter() }
    val widthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx().toInt().coerceAtLeast(1)
    }

    LaunchedEffect(context, code, isExport) {
        if (isExport || cachedSvg != null) return@LaunchedEffect
        cachedSvg = withContext(Dispatchers.IO) { parseValidTikzSvg(TikzSvgCache.get(context, code)) }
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

    val svgObj = cachedSvg
    if (svgObj == null || showSource && showSourceToggle && !isExport) {
        TikzSourceCard(
            code = code,
            darkMode = darkMode,
            showDiagramToggle = svgObj != null && showSourceToggle && !isExport,
            showCopyAction = showCopyAction,
            canConvert = !isExport && chatHost != null,
            onShowDiagram = { showSource = false },
            onCopySource = ::copySource,
            onConvert = {
                chatHost?.requestTikzConvert(
                    text = resources.getString(R.string.tikz_convert_prompt, code, TIKZ_REDRAW_GUIDE),
                    tikzCode = code,
                )
                toaster.show(
                    resources.getString(R.string.tikz_convert_filled),
                    type = ToastType.Success,
                )
            },
            modifier = modifier,
        )
        return
    }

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
                onSolidify = if (inlineSolidify != null) ({ showSolidifyConfirm = true }) else null,
                onShowSource = { showSource = true },
                onToggleDarkAdapted = { darkPaperOverride = !darkAdapted },
                onOpenFullscreen = { showFullscreen = true },
                onCopySource = ::copySource,
                onExport = { exportSvgPng(svgObj, INLINE_EXPORT_SCALE) },
                modifier = Modifier.align(Alignment.End),
            )
        }
    }

    if (showSolidifyConfirm && inlineSolidify != null && !isExport) {
        AlertDialog(
            onDismissRequest = { showSolidifyConfirm = false },
            title = { Text(stringResource(R.string.tikz_inline_solidify_title)) },
            text = { Text(stringResource(R.string.tikz_inline_solidify_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showSolidifyConfirm = false
                    scope.launch {
                        val ok = inlineSolidify.onSolidify(code)
                        toaster.show(
                            resources.getString(
                                if (ok) R.string.tikz_inline_solidify_done else R.string.tikz_inline_solidify_failed,
                            ),
                            type = if (ok) ToastType.Success else ToastType.Error,
                        )
                    }
                }) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSolidifyConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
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

@Composable
private fun TikzDiagramToolbar(
    darkMode: Boolean,
    darkAdapted: Boolean,
    showSourceToggle: Boolean,
    showCopyAction: Boolean,
    canExport: Boolean,
    onSolidify: (() -> Unit)? = null,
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
        if (onSolidify != null) {
            TextButton(
                onClick = onSolidify,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text(
                    text = stringResource(R.string.tikz_inline_solidify_action),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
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

/**
 * Read-only source card for historical TikZ blocks without a cached SVG.
 * Keeps syntax highlighting, copy, fullscreen reading and the one-tap conversion action.
 */
@Composable
private fun TikzSourceCard(
    code: String,
    darkMode: Boolean,
    showDiagramToggle: Boolean,
    showCopyAction: Boolean,
    canConvert: Boolean,
    onShowDiagram: () -> Unit,
    onCopySource: () -> Unit,
    onConvert: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showFullscreenSource by remember(code) { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, appSkinRoundedShape(8f))
            .clip(appSkinRoundedShape(8f))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .testTag(TikzTestTags.SOURCE_CARD),
    ) {
        if (!LocalExportContext.current) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tikz_legacy_card_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = stringResource(R.string.tikz_legacy_card_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (canConvert) {
                        IconButton(
                            onClick = onConvert,
                            modifier = Modifier.testTag(TikzTestTags.CONVERT_BUTTON),
                        ) {
                            Icon(
                                imageVector = HugeIcons.MagicWand01,
                                contentDescription = stringResource(R.string.tikz_convert_to_card),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (showDiagramToggle) {
                        IconButton(onClick = onShowDiagram) {
                            Icon(
                                imageVector = HugeIcons.View,
                                contentDescription = stringResource(R.string.tikz_view_diagram),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { showFullscreenSource = true }) {
                        Icon(
                            imageVector = HugeIcons.FullScreen,
                            contentDescription = stringResource(R.string.tikz_fullscreen_preview),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (showCopyAction) {
                        IconButton(onClick = onCopySource) {
                            Icon(
                                imageVector = HugeIcons.Copy01,
                                contentDescription = stringResource(R.string.tikz_copy_source),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        TikzSourceBlock(code = code, darkMode = darkMode)
    }

    if (showFullscreenSource) {
        CodeFullscreenReaderDialog(
            code = code,
            language = "latex",
            initialFontSizeSp = 12f,
            initialAutoWrap = true,
            initialShowLineNumbers = false,
            completeCodeBlock = true,
            onSave = null,
            onDismiss = { showFullscreenSource = false },
        )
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
