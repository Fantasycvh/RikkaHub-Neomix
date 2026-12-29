package app.androidrik.rikkahub.ui.components.visual

import android.graphics.Bitmap
import app.androidrik.rikkahub.ui.context.LocalToaster
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.withSave
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import app.androidrik.rikkahub.utils.tryExportImage
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X
import kotlinx.coroutines.*
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class Fit(val label: Int) { All(R.string.visual_fit), Width(R.string.visual_width), Original(R.string.visual_size) }

// Keep the requested normalized focus independent of the clamped position in each orientation.
internal class ReadingViewport(
    val screen: IntSize, val content: IntSize, fit: Fit, zoom: Float, focus: Offset,
) {
    private val sx = screen.width.toFloat() / content.width
    private val sy = screen.height.toFloat() / content.height
    val scale = when (fit) {
        Fit.All -> min(sx, sy)
        Fit.Width -> sx
        Fit.Original -> 1f
    } * zoom.coerceIn(.5f, 6f)
    val w = content.width * scale
    val h = content.height * scale
    private fun start(space: Int, length: Float, center: Float) =
        if (length <= space) (space - length) / 2 else (space / 2f - center * length).coerceIn(space - length, 0f)
    val origin = Offset(start(screen.width, w, focus.x), start(screen.height, h, focus.y))
    fun relative(point: Offset) = Offset((point.x - origin.x) / w, (point.y - origin.y) / h)
    fun move(point: Offset, pan: Offset, ratio: Float): Offset {
        val anchor = relative(point)
        val delta = Offset(screen.width / 2f, screen.height / 2f) - point - pan
        return Offset(
            (anchor.x + delta.x / (w * ratio)).coerceIn(0f, 1f),
            (anchor.y + delta.y / (h * ratio)).coerceIn(0f, 1f)
        )
    }
}

@Composable
internal fun rememberVisualReader(
    key: Any, title: String, source: String? = null, capture: suspend () -> VisualFrame?,
): () -> Unit = key(key) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    var busy by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<VisualFrame?>(null) }
    frame?.let { VisualFullscreenViewerDialog(it, title, source) { frame = null } }
    val open: () -> Unit = {
        if (!busy && frame == null) {
            busy = true
            scope.launch(Dispatchers.Main.immediate) {
                try {
                    frame = capture()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    toaster.show(context.getString(R.string.card_export_failed))
                } finally {
                    busy = false
                }
            }
        }
    }
    open
}

@Composable
private fun VisualFullscreenViewerDialog(frame: VisualFrame, title: String, source: String?, dismiss: () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var trimmed by rememberSaveable { mutableStateOf(frame.trim != null) }
    val crop = frame.trim.takeIf { trimmed }
    val bitmap = frame.bitmap
    val offset = IntOffset(crop?.left ?: 0, crop?.top ?: 0)
    val content = IntSize(crop?.width() ?: bitmap.width, crop?.height() ?: bitmap.height)
    var raw by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var mini by rememberSaveable { mutableStateOf(true) }
    var fit by rememberSaveable { mutableStateOf(Fit.All) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var cx by rememberSaveable { mutableFloatStateOf(.5f) }
    var cy by rememberSaveable { mutableFloatStateOf(.5f) }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    fun focus(p: Offset) { cx = p.x.coerceIn(0f, 1f); cy = p.y.coerceIn(0f, 1f) }
    fun reset(mode: Fit) {
        fit = mode
        zoom = 1f
        focus(Offset(.5f, if (mode == Fit.Width) 0f else .5f))
    }
    fun transform(p: Offset) = Offset(
        (p.x * bitmap.width - offset.x) / content.width, (p.y * bitmap.height - offset.y) / content.height
    )
    val boxes = remember(crop, frame) {
        frame.labels.map { label ->
            Rect(transform(label.bounds.topLeft), transform(label.bounds.bottomRight))
        }
    }
    val hits = remember(frame, query) {
        frame.labels.indices.filter { query.isNotBlank() && frame.labels[it].title.contains(query.trim(), true) }
    }
    fun select(index: Int) {
        selected = index
        if (index in boxes.indices) {
            focus(boxes[index].center)
            zoom = maxOf(zoom, 2f)
        }
    }
    fun export(share: Boolean) {
        if (exporting) return
        exporting = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                val image = withContext(Dispatchers.Default) {
                    if (crop == null) bitmap else Bitmap.createBitmap(bitmap, offset.x, offset.y, content.width, content.height)
                }
                if (share) CardImageExporter.shareBitmap(context, image, title)
                else {
                    val saved = withContext(Dispatchers.IO) {
                        context.tryExportImage(checkNotNull(activity), image, "visual_${System.currentTimeMillis()}.png")
                    }
                    toaster.show(context.getString(if (saved) R.string.card_export_success else R.string.card_export_failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toaster.show(context.getString(R.string.card_export_failed))
            } finally {
                exporting = false
            }
        }
    }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag("visual-reader")) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(dismiss) { Icon(Lucide.X, stringResource(R.string.visual_exit)) }
                    Text(title, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleSmall)
                    if (!raw && boxes.isNotEmpty()) {
                        IconButton({ search = !search; selected = -1 }, Modifier.testTag("visual-search")) {
                            Icon(Lucide.Search, stringResource(R.string.visual_search))
                        }
                    }
                    VisualMenu("visual-reader-menu") { close ->
                        if (source != null) {
                            VisualAction(if (raw) R.string.card_action_view_preview else R.string.card_action_view_source, close) { raw = !raw }
                            CopySource(source, close)
                        }
                        if (frame.trim != null) {
                            VisualAction(if (trimmed) R.string.visual_restore else R.string.visual_trim, close) {
                                trimmed = !trimmed
                                reset(Fit.All)
                            }
                        }
                        VisualAction(R.string.visual_map, close) { mini = !mini }
                        VisualAction(R.string.card_action_save_png, close) { export(false) }
                        VisualAction(R.string.card_action_share_png, close) { export(true) }
                    }
                }
                if (raw && source != null) {
                    SelectionContainer {
                        Text(source, Modifier.verticalScroll(rememberScrollState()).padding(12.dp), fontFamily = FontFamily.Monospace)
                    }
                    return@Column
                }
                if (search) {
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it; selected = -1 }, singleLine = true,
                            modifier = Modifier.weight(1f).testTag("visual-query"),
                            placeholder = { Text(stringResource(R.string.visual_search)) })
                        Text("${hits.indexOf(selected) + 1}/${hits.size}")
                        IconButton({ select(hits[(hits.indexOf(selected).let { if (it < 0) 0 else it } - 1).mod(hits.size)]) },
                            enabled = hits.isNotEmpty()) { Icon(Lucide.ChevronUp, stringResource(R.string.visual_prev)) }
                        IconButton({ select(hits[(hits.indexOf(selected) + 1) % hits.size]) },
                            Modifier.testTag("visual-next"), enabled = hits.isNotEmpty()) {
                            Icon(Lucide.ChevronDown, stringResource(R.string.visual_next))
                        }
                    }
                    if (hits.isNotEmpty()) {
                        LazyRow(Modifier.padding(horizontal = 8.dp)) {
                            items(hits, key = { it }, contentType = { "label" }) { index ->
                                TextButton({ select(index) }) { Text(frame.labels[index].title, maxLines = 1) }
                            }
                        }
                    }
                }
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                val accent = MaterialTheme.colorScheme.primary
                val adjacent = remember(frame, selected) {
                    val id = frame.labels.getOrNull(selected)?.id.orEmpty()
                    if (id.isEmpty()) emptyList() else frame.edges.filter { it.from == id || it.to == id }
                }
                val neighbors = remember(adjacent) { adjacent.flatMap { listOf(it.from, it.to) }.toSet() }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    val screen = IntSize(constraints.maxWidth.coerceAtLeast(1), constraints.maxHeight.coerceAtLeast(1))
                    val viewport by remember(screen, content) {
                        derivedStateOf { ReadingViewport(screen, content, fit, zoom, Offset(cx, cy)) }
                    }
                    val overflow by remember(screen, content) {
                        derivedStateOf { viewport.w > screen.width + 1 || viewport.h > screen.height + 1 }
                    }
                    Canvas(Modifier.fillMaxSize().testTag("visual-canvas")
                        .pointerInput(screen, content) {
                            detectTransformGestures { center, pan, factor, _ ->
                                val next = (zoom * factor).coerceIn(.5f, 6f)
                                val current = ReadingViewport(screen, content, fit, zoom, Offset(cx, cy))
                                focus(current.move(center, pan, next / zoom))
                                zoom = next
                            }
                        }
                        .pointerInput(screen, content) {
                            detectTapGestures(onDoubleTap = {
                                if (zoom > 1f) reset(Fit.All) else { focus(viewport.relative(it)); zoom = 2f }
                            }, onTap = { point ->
                                selected = boxes.indexOfFirst { viewport.relative(point) in it }
                            })
                        }
                    ) {
                        val v = viewport
                        drawImage(image, offset, content, IntOffset(v.origin.x.roundToInt(), v.origin.y.roundToInt()),
                            IntSize(v.w.roundToInt().coerceAtLeast(1), v.h.roundToInt().coerceAtLeast(1)))
                        fun project(point: Offset): Offset {
                            val p = transform(point)
                            return v.origin + Offset(p.x * v.w, p.y * v.h)
                        }
                        if (adjacent.isNotEmpty()) drawContext.canvas.withSave {
                            // Mermaid paints edge captions over its lines. Preserve that ordering in the overlay.
                            boxes.forEachIndexed { index, rect ->
                                if (frame.labels[index].id.isEmpty()) {
                                    val topLeft = v.origin + Offset(rect.left * v.w, rect.top * v.h)
                                    val size = Size(rect.width * v.w, rect.height * v.h)
                                    val mask = Rect(topLeft, size).inflate(1.dp.toPx())
                                    drawContext.canvas.clipRect(mask.left, mask.top, mask.right, mask.bottom, ClipOp.Difference)
                                }
                            }
                            for (edge in adjacent) for (n in 1 until edge.points.size) {
                                drawLine(accent, project(edge.points[n - 1]), project(edge.points[n]), 2.dp.toPx())
                            }
                        }
                        boxes.forEachIndexed { index, rect ->
                            val active = selected == index
                            if (active || frame.labels[index].id in neighbors) {
                                val at = v.origin + Offset(rect.left * v.w, rect.top * v.h)
                                val extent = Size(rect.width * v.w, rect.height * v.h)
                                drawRect(accent.copy(alpha = if (active) .26f else .12f), at, extent)
                                drawRect(accent, at, extent, style = Stroke(if (active) 3.dp.toPx() else 1.dp.toPx()))
                            }
                        }
                    }
                    if (mini && overflow) {
                        val ratio = content.width.toFloat() / content.height
                        Canvas(Modifier.align(Alignment.BottomEnd).padding(8.dp).testTag("visual-map")
                            .size(min(112f, 112f * ratio).dp, min(112f, 112f / ratio).dp)
                            .background(MaterialTheme.colorScheme.surface).border(1.dp, accent)
                            .pointerInput(Unit) { detectTapGestures { focus(Offset(it.x / size.width, it.y / size.height)) } }
                            .pointerInput(Unit) { detectDragGestures { event, _ ->
                                focus(Offset(event.position.x / size.width, event.position.y / size.height))
                            } }
                        ) {
                            drawImage(image, offset, content, IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
                            val p = viewport.relative(Offset.Zero)
                            val start = Offset(p.x.coerceAtLeast(0f) * size.width, p.y.coerceAtLeast(0f) * size.height)
                            val area = Size(min(1f, screen.width / viewport.w) * size.width, min(1f, screen.height / viewport.h) * size.height)
                            drawRect(accent.copy(alpha = .2f), start, area)
                            drawRect(accent, start, area, style = Stroke(2.dp.toPx()))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Fit.entries.forEach { mode ->
                        FilterChip(fit == mode && zoom == 1f, { reset(mode) }, { Text(stringResource(mode.label)) },
                            Modifier.testTag("visual-${mode.name}"))
                    }
                }
            }
        }
    }
}
