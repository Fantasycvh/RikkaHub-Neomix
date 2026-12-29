package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dokar.sonner.ToastType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.View
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.webview.rememberAutoInlineWebViewSlot
import app.androidrik.rikkahub.ui.components.webview.WEB_VIEW_ASSET_URL
import app.androidrik.rikkahub.ui.components.webview.WEB_VIEW_BASE_URL
import app.androidrik.rikkahub.ui.components.webview.WebView
import app.androidrik.rikkahub.ui.components.webview.WebViewContentCache
import app.androidrik.rikkahub.ui.components.webview.rememberWebViewState
import app.androidrik.rikkahub.ui.components.webview.rememberWebSkinStyle
import app.androidrik.rikkahub.ui.components.webview.APP_SKIN_HTML_META
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalConfiguration
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import app.androidrik.rikkahub.ui.components.cards.CardScrollZones
import app.androidrik.rikkahub.ui.components.cards.attachCardTouchArbiter
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.toComposeColorOrNull
import app.androidrik.rikkahub.utils.escapeHtml
import app.androidrik.rikkahub.utils.tryExportImage
import app.androidrik.rikkahub.utils.toCssHex

@Composable
fun Mermaid(
    code: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val webSkin = rememberWebSkinStyle()
    val accent = LocalAppSkin.current.skin.embedded.web.accentHex.toComposeColorOrNull()
    val darkMode = LocalDarkMode.current
    val context = LocalContext.current
    // The WebView retains its JavaScript interface, so callbacks must read the latest resources.
    val resources by rememberUpdatedState(LocalResources.current)
    val activity = LocalActivity.current
    val toaster = LocalToaster.current
    val navController = LocalNavController.current

    if (LocalExportContext.current) {
        // PNG 导出是首帧截图：优先展示预热阶段产出的离屏快照，未命中时展示可读源码摘要。
        val snapshot = CardExportSnapshots.get(CardExportSnapshots.key(code.trim(), CardExportSnapshots.MERMAID_LANGUAGE))
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            if (snapshot != null) {
                Image(
                    bitmap = snapshot,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    text = code.take(600),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        return
    }

    var heightDp by remember(code) { mutableIntStateOf(200) }
    val capDp = (LocalConfiguration.current.screenHeightDp * 0.65f).toInt().coerceIn(80, 800)
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val scope = rememberCoroutineScope()
    var currentWebView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    val latestWebView by rememberUpdatedState(currentWebView)

    // Each document must report to its own height state, even when the AndroidView is reused.
    val jsInterface = remember(code, mainHandler, scope) {
        MermaidInterface(
            onExportImage = { base64Image ->
                scope.launch {
                    val act = activity
                    val saved = if (act == null) {
                        false
                    } else {
                        try {
                            val decodedSaved = if (base64Image.isNotBlank()) {
                                withContext(Dispatchers.IO) {
                                    val imageBytes = runCatching { Base64.decode(base64Image, Base64.DEFAULT) }.getOrNull()
                                    val bitmap = imageBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                                    if (bitmap != null) {
                                        try {
                                            context.tryExportImage(act, bitmap, "mermaid_${System.currentTimeMillis()}.png")
                                        } finally {
                                            bitmap.recycle()
                                        }
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                false
                            }
                            if (decodedSaved) {
                                true
                            } else {
                                // 部分含 <foreignObject> HTML 标签的图表会让 HTML5 canvas 受污染而返回空串，
                                // 降级走 WebView 直接截屏保底导出。
                                latestWebView?.let { webView ->
                                    CardImageExporter.saveToGallery(context, act, webView, "mermaid")
                                } ?: false
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            e.printStackTrace()
                            false
                        }
                    }
                    if (saved) {
                        toaster.show(
                            resources.getString(R.string.mermaid_export_success),
                            type = ToastType.Success
                        )
                    } else {
                        toaster.show(
                            resources.getString(R.string.mermaid_export_failed),
                            type = ToastType.Error
                        )
                    }
                }
            },
            onReportHeight = { reportedPx ->
                if (reportedPx.isFinite() && reportedPx > 0f) {
                    val next = ceil(reportedPx.toDouble()).toInt().coerceIn(48, 800)
                    mainHandler.post { heightDp = next }
                }
            },
        )
    }

    val maxActiveCards = LocalSettings.current.displaySetting.maxActiveHtmlCards
    var manualRender by remember(code) { mutableStateOf(false) }
    val autoRender = rememberAutoInlineWebViewSlot(maxSlots = maxActiveCards)
    val renderInline = manualRender || autoRender

    val html = remember(code, colorScheme, darkMode, webSkin, accent) {
        buildMermaidHtml(
            code = code,
            colorScheme = if (webSkin.enabled) colorScheme.copy(background = webSkin.background,
                onBackground = webSkin.foreground) else colorScheme,
            fontFamily = if (webSkin.enabled) webSkin.fontFamily else "sans-serif",
            fontSize = if (webSkin.enabled) webSkin.fontSizePx else 16f,
            accent = accent.takeIf { webSkin.enabled },
        )
    }

    val webViewState = if (renderInline) {
        rememberWebViewState(
            data = html,
            baseUrl = WEB_VIEW_BASE_URL,
            mimeType = "text/html",
            encoding = "UTF-8",
            interfaces = mapOf(
                "AndroidInterface" to jsInterface
            ),
            settings = {
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = false
            }
        )
    } else {
        null
    }

    Column(
        modifier = modifier
    ) {
        if (webViewState != null) {
            WebView(
                state = webViewState,
                modifier = Modifier
                    .clip(appSkinRoundedShape(4f))
                    .height(heightDp.coerceIn(48, capDp).dp),
                onCreated = { view ->
                    currentWebView = view
                    attachCardTouchArbiter(
                        webView = view,
                        isHeightCapped = {
                            view.canScrollVertically(-1) ||
                                view.canScrollVertically(1) ||
                                view.canScrollHorizontally(-1) ||
                                view.canScrollHorizontally(1)
                        },
                        currentZones = { CardScrollZones() },
                    )
                },
            )
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(appSkinRoundedShape(4f)),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.mermaid_diagram_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { manualRender = true }) {
                        Text(stringResource(R.string.mermaid_tap_to_render))
                    }
                }
            }
        }

        if (activity != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = {
                        val contentId = WebViewContentCache.store(context.cacheDir, html)
                        navController.navigate(Screen.WebView(contentId = contentId))
                    },
                ) {
                    Icon(
                        HugeIcons.View,
                        contentDescription = "Preview"
                    )
                }
                if (webViewState != null) {
                    IconButton(
                        onClick = {
                            webViewState.webView?.evaluateJavascript(
                                "exportSvgToPng();",
                                null
                            )
                        },
                    ) {
                        Icon(
                            HugeIcons.Download01,
                            contentDescription = stringResource(R.string.mermaid_export)
                        )
                    }
                }
            }
        }
    }
}

private class MermaidInterface(
    private val onExportImage: (String) -> Unit,
    private val onReportHeight: (Float) -> Unit = {},
) {
    @JavascriptInterface
    fun exportImage(base64Image: String) {
        onExportImage(base64Image)
    }

    @JavascriptInterface
    fun reportHeight(heightCssPx: Float) {
        onReportHeight(heightCssPx)
    }
}

internal fun buildMermaidHtml(
    code: String,
    colorScheme: ColorScheme,
    fontFamily: String,
    fontSize: Float,
    accent: Color?,
): String {
    val primaryColor = colorScheme.primaryContainer.toCssHex()
    val secondaryColor = colorScheme.secondaryContainer.toCssHex()
    val tertiaryColor = colorScheme.tertiaryContainer.toCssHex()
    val background = colorScheme.background.toCssHex()
    val surface = colorScheme.surface.toCssHex()
    val onPrimary = colorScheme.onPrimaryContainer.toCssHex()
    val onSecondary = colorScheme.onSecondaryContainer.toCssHex()
    val onTertiary = colorScheme.onTertiaryContainer.toCssHex()
    val onBackground = colorScheme.onBackground.toCssHex()
    val errorColor = colorScheme.error.toCssHex()
    val onErrorColor = colorScheme.onError.toCssHex()

    return """
        <!DOCTYPE html>
        <html>
        <head>
            $APP_SKIN_HTML_META
            <meta charset="UTF-8">
            <!-- The height bridge reports CSS pixels as dp. Keep the initial viewport at 1:1. -->
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <script src="${WEB_VIEW_ASSET_URL}/html/mermaid.min.js"></script>
            <style>
                body {
                    margin: 0;
                    padding: 0;
                    background-color: var(--rikka-background, ${background});
                }
                pre.mermaid {
                    margin: 0;
                    padding: 4px;
                    overflow-wrap: anywhere;
                    white-space: pre-wrap;
                }
                pre.mermaid > svg {
                    display: block;
                    margin: 0 auto;
                    background: transparent !important;
                }
                pre.mermaid > svg[viewBox] {
                    width: 100%;
                    max-width: 100%;
                    height: auto;
                }
                /* The idle tooltip otherwise sits below the diagram and creates a scroll range.
                   Mermaid sets its own inline coordinates when showing a real tooltip. */
                body > .mermaidTooltip {
                    top: 0;
                    left: 0;
                }
            </style>
        </head>
        <body>
            <pre class="mermaid">
                ${code.escapeHtml()}
            </pre>
            <script>
              mermaid.initialize({
                    startOnLoad: true,
                    theme: 'base',
                    themeVariables: {
                        fontFamily: '${fontFamily}',
                        fontSize: '${fontSize}px',
                        primaryColor: '${primaryColor}',
                        primaryTextColor: '${onPrimary}',
                        primaryBorderColor: '${accent?.toCssHex() ?: primaryColor}',

                        secondaryColor: '${secondaryColor}',
                        secondaryTextColor: '${onSecondary}',
                        secondaryBorderColor: '${secondaryColor}',

                        tertiaryColor: '${tertiaryColor}',
                        tertiaryTextColor: '${onTertiary}',
                        tertiaryBorderColor: '${tertiaryColor}',

                        background: '${background}',
                        mainBkg: '${primaryColor}',
                        secondBkg: '${secondaryColor}',

                        lineColor: '${accent?.toCssHex() ?: onBackground}',
                        textColor: '${onBackground}',

                        nodeBkg: '${surface}',
                        nodeBorder: '${primaryColor}',
                        clusterBkg: '${surface}',
                        clusterBorder: '${primaryColor}',

                        actorBorder: '${primaryColor}',
                        actorBkg: '${surface}',
                        actorTextColor: '${onBackground}',
                        actorLineColor: '${primaryColor}',

                        taskBorderColor: '${primaryColor}',
                        taskBkgColor: '${primaryColor}',
                        taskTextLightColor: '${onPrimary}',
                        taskTextDarkColor: '${onBackground}',

                        labelColor: '${onBackground}',
                        errorBkgColor: '${errorColor}',
                        errorTextColor: '${onErrorColor}'
                    }
              });

              (function() {
                const container = document.querySelector('pre.mermaid');
                let lastH = 0;
                function report() {
                  try {
                    // Ignore the source text and Mermaid's temporary measurement nodes.
                    if (!container.querySelector(':scope > svg')) return;
                    const h = Math.ceil(container.getBoundingClientRect().height);
                    if (h > 0 && h !== lastH && window.AndroidInterface && window.AndroidInterface.reportHeight) {
                      lastH = h;
                      window.AndroidInterface.reportHeight(h);
                    }
                  } catch (_) {}
                }
                window.addEventListener('load', () => setTimeout(report, 60));
                if (typeof ResizeObserver !== 'undefined') {
                  new ResizeObserver(() => requestAnimationFrame(report)).observe(container);
                }
                if (typeof MutationObserver !== 'undefined') {
                  new MutationObserver(() => requestAnimationFrame(report)).observe(container, {
                    childList: true
                  });
                }
              })();

              window.exportSvgToPng = function() {
                try {
                    const svgElement = document.querySelector('.mermaid svg');
                    if (!svgElement) {
                        AndroidInterface.exportImage('');
                        return;
                    }

                    const resolveSize = (el) => {
                        const vb = el.viewBox && el.viewBox.baseVal;
                        if (vb && vb.width > 0 && vb.height > 0) {
                            return { width: vb.width, height: vb.height };
                        }
                        const attrW = el.getAttribute('width') || '';
                        const attrH = el.getAttribute('height') || '';
                        if (!attrW.includes('%') && !attrH.includes('%')) {
                            const pw = parseFloat(attrW);
                            const ph = parseFloat(attrH);
                            if (pw > 0 && ph > 0) {
                                return { width: pw, height: ph };
                            }
                        }
                        const rect = el.getBoundingClientRect();
                        return { width: rect.width, height: rect.height };
                    };

                    const dims = resolveSize(svgElement);
                    const width = dims.width;
                    const height = dims.height;
                    if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) {
                        AndroidInterface.exportImage('');
                        return;
                    }

                    const clonedSvg = svgElement.cloneNode(true);
                    if (!clonedSvg.getAttribute('xmlns')) {
                        clonedSvg.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
                    }
                    clonedSvg.setAttribute('width', String(width));
                    clonedSvg.setAttribute('height', String(height));
                    if (!clonedSvg.getAttribute('viewBox')) {
                        clonedSvg.setAttribute('viewBox', '0 0 ' + width + ' ' + height);
                    }

                    const MAX_DIM = 4096;
                    const MAX_PIXELS = 8000000;
                    const desiredScale = Math.max(window.devicePixelRatio || 1, 1) * 2;
                    const scaleFactor = Math.min(
                        desiredScale,
                        MAX_DIM / width,
                        MAX_DIM / height,
                        Math.sqrt(MAX_PIXELS / (width * height))
                    );
                    if (!Number.isFinite(scaleFactor) || scaleFactor <= 0) {
                        AndroidInterface.exportImage('');
                        return;
                    }

                    const canvas = document.createElement('canvas');
                    const ctx = canvas.getContext('2d');
                    if (!ctx) {
                        AndroidInterface.exportImage('');
                        return;
                    }
                    canvas.width = Math.max(1, Math.round(width * scaleFactor));
                    canvas.height = Math.max(1, Math.round(height * scaleFactor));

                    const encodeSvgBase64 = (xml) => {
                        if (typeof TextEncoder !== 'undefined') {
                            const bytes = new TextEncoder().encode(xml);
                            let bin = '';
                            for (let i = 0; i < bytes.length; i += 0x8000) {
                                bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
                            }
                            return btoa(bin);
                        }
                        return btoa(unescape(encodeURIComponent(xml)));
                    };

                    const svgXml = new XMLSerializer().serializeToString(clonedSvg);
                    const svgBase64 = encodeSvgBase64(svgXml);

                    const img = new Image();
                    img.onload = function() {
                        try {
                            ctx.fillStyle = '${background}';
                            ctx.fillRect(0, 0, canvas.width, canvas.height);
                            ctx.drawImage(img, 0, 0, canvas.width, canvas.height);

                            const dataUrl = canvas.toDataURL('image/png');
                            if (!dataUrl || !dataUrl.startsWith('data:image/png;base64,')) {
                                AndroidInterface.exportImage('');
                                return;
                            }
                            const pngBase64 = dataUrl.slice('data:image/png;base64,'.length);
                            AndroidInterface.exportImage(pngBase64 || '');
                        } catch (err) {
                            AndroidInterface.exportImage('');
                        }
                    };
                    img.onerror = function(e) {
                        AndroidInterface.exportImage('');
                    };
                    img.src = 'data:image/svg+xml;base64,' + svgBase64;
                } catch (e) {
                    AndroidInterface.exportImage('');
                }
              };
            </script>
        </body>
        </html>
    """.trimIndent()
}
