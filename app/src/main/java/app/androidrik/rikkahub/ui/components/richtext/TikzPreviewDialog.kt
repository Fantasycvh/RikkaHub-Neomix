package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.tikz.clampZoomOffset
import app.androidrik.rikkahub.tikz.createTikzDarkColorFilter
import app.androidrik.rikkahub.tikz.createTikzDarkModePaint
import com.caverock.androidsvg.SVG
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.Sun01
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN_PREVIEW_ZOOM = 1f
private const val MAX_PREVIEW_ZOOM = 8f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val FULLSCREEN_EXPORT_SCALE = 3f
private val PREVIEW_BACKDROP_COLOR = Color(0xFF101114)
private val LIGHT_PAPER_ICON_TINT = Color(0xFFFFD54F)

@Composable
internal fun TikzFullscreenPreviewDialog(
    svgObj: SVG?,
    fallbackBitmap: ImageBitmap?,
    darkAdapted: Boolean,
    onToggleDarkAdapted: () -> Unit,
    onCopySource: () -> Unit,
    onExportPng: ((exportScale: Float) -> Unit)?,
    onDismissRequest: () -> Unit,
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 16.dp.toPx() }
    val darkPaint = remember { createTikzDarkModePaint() }
    val darkColorFilter = remember { createTikzDarkColorFilter() }
    val whitePaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            style = android.graphics.Paint.Style.FILL
        }
    }

    var zoom by remember { mutableFloatStateOf(MIN_PREVIEW_ZOOM) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    val contentWidth = svgObj?.documentWidth ?: fallbackBitmap?.width?.toFloat() ?: 1f
    val contentHeight = svgObj?.documentHeight ?: fallbackBitmap?.height?.toFloat() ?: 1f

    fun fitMetrics(size: IntSize): Triple<Float, Float, Float> {
        val availW = (size.width - marginPx * 2f).coerceAtLeast(1f)
        val availH = (size.height - marginPx * 2f).coerceAtLeast(1f)
        val fitScale = if (contentWidth > 0f && contentHeight > 0f) {
            min(availW / contentWidth, availH / contentHeight)
        } else {
            1f
        }
        return Triple(fitScale, contentWidth * fitScale, contentHeight * fitScale)
    }

    val resetZoomLabel = stringResource(R.string.tikz_reset_zoom)

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PREVIEW_BACKDROP_COLOR)
                .testTag(TikzTestTags.PREVIEW_DIALOG),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged {
                        if (viewportSize != it) {
                            viewportSize = it
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                    .pointerInput(svgObj, fallbackBitmap, viewportSize) {
                        detectTransformGestures { centroid, pan, gestureZoom, _ ->
                            val nextZoom = (zoom * gestureZoom).coerceIn(MIN_PREVIEW_ZOOM, MAX_PREVIEW_ZOOM)
                            // Keep the point under the fingers stationary, even at the zoom limits.
                            val ratio = nextZoom / zoom
                            val focalX = centroid.x - viewportSize.width / 2f
                            val focalY = centroid.y - viewportSize.height / 2f
                            val (_, fittedW, fittedH) = fitMetrics(viewportSize)
                            val (clampedX, clampedY) = clampZoomOffset(
                                offsetX = focalX + (offsetX - focalX) * ratio + pan.x,
                                offsetY = focalY + (offsetY - focalY) * ratio + pan.y,
                                viewportWidth = viewportSize.width.toFloat(),
                                viewportHeight = viewportSize.height.toFloat(),
                                fittedContentWidth = fittedW,
                                fittedContentHeight = fittedH,
                                scale = nextZoom,
                            )
                            zoom = nextZoom
                            offsetX = clampedX
                            offsetY = clampedY
                        }
                    }
                    .pointerInput(svgObj, fallbackBitmap, viewportSize) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (zoom > 1.05f) {
                                    zoom = MIN_PREVIEW_ZOOM
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    zoom = DOUBLE_TAP_ZOOM
                                }
                            },
                        )
                    },
            ) {
                if (svgObj != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val (fitScale, fittedW, fittedH) = fitMetrics(
                            IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        )
                        val renderScale = fitScale * zoom
                        val drawW = fittedW * zoom
                        val drawH = fittedH * zoom
                        val left = (size.width - drawW) / 2f + offsetX
                        val top = (size.height - drawH) / 2f + offsetY
                        drawIntoCanvas { canvas ->
                            val c = canvas.nativeCanvas
                            if (darkAdapted) {
                                // Viewport-bounded saveLayer stays compact even at 8x vector zoom.
                                val layerId = c.saveLayer(0f, 0f, size.width, size.height, darkPaint)
                                c.drawRect(left, top, left + drawW, top + drawH, whitePaint)
                                c.save()
                                c.translate(left, top)
                                c.scale(renderScale, renderScale)
                                svgObj.renderToCanvas(c)
                                c.restore()
                                c.restoreToCount(layerId)
                            } else {
                                c.drawRect(left, top, left + drawW, top + drawH, whitePaint)
                                c.save()
                                c.translate(left, top)
                                c.scale(renderScale, renderScale)
                                svgObj.renderToCanvas(c)
                                c.restore()
                            }
                        }
                    }
                } else if (fallbackBitmap != null) {
                    Image(
                        bitmap = fallbackBitmap,
                        contentDescription = null,
                        colorFilter = if (darkAdapted) darkColorFilter else null,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offsetX
                                translationY = offsetY
                            },
                    )
                }
            }

            Text(
                text = "${(zoom * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .zIndex(1f)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {
                        zoom = MIN_PREVIEW_ZOOM
                        offsetX = 0f
                        offsetY = 0f
                    }
                    .semantics { contentDescription = resetZoomLabel }
                    .testTag(TikzTestTags.ZOOM_BADGE)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )

            IconButton(
                onClick = onDismissRequest,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .zIndex(1f),
            ) {
                Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = stringResource(R.string.close),
                    tint = Color.White,
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
                    .zIndex(1f)
                    .clip(appSkinRoundedShape(24f))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleDarkAdapted) {
                    Icon(
                        imageVector = HugeIcons.Sun01,
                        contentDescription = stringResource(
                            if (darkAdapted) R.string.tikz_light_paper else R.string.tikz_dark_paper,
                        ),
                        tint = if (darkAdapted) Color.White else LIGHT_PAPER_ICON_TINT,
                    )
                }
                IconButton(onClick = onCopySource) {
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = stringResource(R.string.tikz_copy_source),
                        tint = Color.White,
                    )
                }
                if (onExportPng != null) {
                    IconButton(onClick = { onExportPng(FULLSCREEN_EXPORT_SCALE) }) {
                        Icon(
                            imageVector = HugeIcons.Download01,
                            contentDescription = stringResource(R.string.mermaid_export),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}
