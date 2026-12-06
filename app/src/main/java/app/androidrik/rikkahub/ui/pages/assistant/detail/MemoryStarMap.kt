package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import kotlin.math.hypot
import kotlin.math.sqrt

private val starSlotSaver = mapSaver<Map<String, MemoryStarSlot>>(
    save = { slots -> slots.mapValues { (_, slot) -> "${slot.kind.storage}:${slot.index}" } },
    restore = { stored -> stored.mapNotNull { (id, raw) ->
        val parts = (raw as? String)?.split(':') ?: return@mapNotNull null
        val kind = MemoryKind.entries.firstOrNull { it.storage == parts.firstOrNull() } ?: return@mapNotNull null
        val index = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..10_000 } ?: return@mapNotNull null
        id to MemoryStarSlot(kind, index)
    }.toMap() },
)

/** A projection of existing records: spokes indicate category membership, not inferred relationships. */
@Composable
internal fun MemoryStarMap(
    storeId: String,
    memories: List<AssistantMemory>,
    visibleMemories: List<AssistantMemory>,
    focusKey: String,
    onOpen: (AssistantMemory) -> Unit,
    onFollowUp: (AssistantMemory) -> Unit,
    onEvidence: (AssistantMemory) -> Unit = onOpen,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var slots by rememberSaveable(storeId, stateSaver = starSlotSaver) {
        mutableStateOf(reconcileMemoryStars(emptyMap(), memories))
    }
    val identities = memories.map { it.id to it.kind }
    LaunchedEffect(storeId, identities) { slots = reconcileMemoryStars(slots, memories) }
    val nodes = visibleMemories.mapNotNull { memory -> slots[memory.id]?.let { memory to memoryStarPosition(it) } }
    val groups = if (visibleMemories.isEmpty()) emptyList() else visibleMemories.map { it.kind }.distinct()
    val points = nodes.map { it.second } + groups.map(::memoryStarHub)
    val density = LocalDensity.current.density
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val width = viewport.width / density
    val height = viewport.height / density
    var centerX by rememberSaveable(storeId) { mutableFloatStateOf(0f) }
    var centerY by rememberSaveable(storeId) { mutableFloatStateOf(0f) }
    var zoom by rememberSaveable(storeId) { mutableFloatStateOf(0.15f) }
    var selectedId by rememberSaveable(storeId) { mutableStateOf<String?>(null) }
    var lastFocus by rememberSaveable(storeId) { mutableStateOf<String?>(null) }
    var lastWidth by rememberSaveable(storeId) { mutableFloatStateOf(0f) }
    var lastHeight by rememberSaveable(storeId) { mutableFloatStateOf(0f) }
    var hadNodes by rememberSaveable(storeId) { mutableStateOf(false) }
    fun move(camera: MemoryStarCamera) { centerX = camera.x; centerY = camera.y; zoom = camera.zoom }
    fun fit() { move(fitMemoryStars(points, width, height)) }
    LaunchedEffect(storeId, focusKey, viewport, nodes.isNotEmpty()) {
        if (width > 0 && height > 0) {
            if (lastFocus != focusKey || lastWidth != width || lastHeight != height || (!hadNodes && nodes.isNotEmpty())) fit()
            lastFocus = focusKey
            lastWidth = width
            lastHeight = height
            hadNodes = nodes.isNotEmpty()
        }
    }
    val camera = MemoryStarCamera(centerX, centerY, zoom)
    val liveCamera by rememberUpdatedState(camera)
    val liveNodes by rememberUpdatedState(nodes)
    val liveGroups by rememberUpdatedState(groups)
    val liveViewport by rememberUpdatedState(MemoryStarPoint(width, height))
    val selected = visibleMemories.firstOrNull { it.id == selectedId }
    val colors = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val categoryStyle = MaterialTheme.typography.labelMedium
    val categoryColors = mapOf(MemoryKind.PROFILE to colors.primary, MemoryKind.TOPIC to colors.tertiary, MemoryKind.TASK to colors.secondary)
    val labels = groups.associateWith { kind -> textMeasurer.measure(
        "${memoryKindLabel(kind)} · ${nodes.count { it.first.kind == kind }}", categoryStyle.copy(color = categoryColors.getValue(kind))) }

    val canvasDesc = stringResource(R.string.memory_star_canvas_desc, visibleMemories.size)
    val zoomStateDesc = stringResource(R.string.memory_star_zoom_state, (zoom * 100).toInt())
    val zoomOutDesc = stringResource(R.string.memory_star_zoom_out)
    val zoomInDesc = stringResource(R.string.memory_star_zoom_in)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)
            .clip(appSkinRoundedShape(24f)).background(colors.surfaceContainerLow), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().onSizeChanged { viewport = it }.testTag("memory-star-canvas")
                .semantics {
                    contentDescription = canvasDesc
                    stateDescription = zoomStateDesc
                }
                .pointerInput(storeId, density) {
                    detectTransformGestures { centroid, pan, factor, _ ->
                        val size = liveViewport
                        move(liveCamera.transform(MemoryStarPoint(centroid.x / density, centroid.y / density),
                            MemoryStarPoint(pan.x / density, pan.y / density), factor, size.x, size.y))
                    }
                }
                .pointerInput(storeId, density) {
                    detectTapGestures(onDoubleTap = { tap ->
                        val size = liveViewport
                        move(liveCamera.transform(MemoryStarPoint(tap.x / density, tap.y / density), MemoryStarPoint(0f, 0f), 2f, size.x, size.y))
                    }, onTap = { tap ->
                        val size = liveViewport
                        val target = MemoryStarPoint(tap.x / density, tap.y / density)
                        val nearest = liveNodes.minByOrNull { (_, point) ->
                            val screen = liveCamera.project(point, size.x, size.y)
                            hypot(screen.x - target.x, screen.y - target.y)
                        }
                        val screen = nearest?.let { liveCamera.project(it.second, size.x, size.y) }
                        if (screen != null && hypot(screen.x - target.x, screen.y - target.y) <= 24f) {
                            selectedId = nearest.first.id
                        } else {
                            selectedId = null
                            liveGroups.firstOrNull { kind ->
                                val hub = liveCamera.project(memoryStarHub(kind), size.x, size.y)
                                hypot(hub.x - target.x, hub.y - target.y) <= 24f
                            }?.let { kind -> move(fitMemoryStars(liveNodes.filter { it.first.kind == kind }.map { it.second } + memoryStarHub(kind), size.x, size.y)) }
                        }
                    })
                }) {
                drawRect(Brush.radialGradient(listOf(colors.primaryContainer.copy(alpha = 0.45f), colors.surfaceContainerLow),
                    center = Offset(size.width * 0.3f, size.height * 0.25f), radius = size.maxDimension.coerceAtLeast(1f)))
                repeat(70) { index ->
                    val x = ((index * 137 + 43) % 997) / 997f * size.width
                    val y = ((index * 241 + 67) % 991) / 991f * size.height
                    drawCircle(colors.primary.copy(alpha = 0.12f), (if (index % 4 == 0) 1.1f else 0.6f).dp.toPx(), Offset(x, y))
                }
                fun project(point: MemoryStarPoint): Offset = camera.project(point, width, height).let { Offset(it.x * density, it.y * density) }
                nodes.forEach { (memory, point) ->
                    val color = categoryColors.getValue(memory.kind)
                    drawLine(color.copy(alpha = 0.16f), project(memoryStarHub(memory.kind)), project(point), 0.8.dp.toPx())
                }
                nodes.forEach { (memory, point) ->
                    val position = project(point)
                    if (position.x !in -30.dp.toPx()..(size.width + 30.dp.toPx()) || position.y !in -30.dp.toPx()..(size.height + 30.dp.toPx())) return@forEach
                    val color = categoryColors.getValue(memory.kind)
                    val importance = memory.importance.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.6f
                    val radius = ((2.5f + 3f * importance) * sqrt(zoom / 0.25f)).coerceIn(2f, 10f).dp.toPx()
                    if (memory.id == selectedId) {
                        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent), position, 24.dp.toPx()),
                            24.dp.toPx(), position)
                    }
                    val closed = memory.kind == MemoryKind.TASK && memory.taskStatus != MemoryTaskStatus.OPEN
                    drawCircle(color, radius, position, style = if (closed) Stroke(1.5.dp.toPx()) else androidx.compose.ui.graphics.drawscope.Fill)
                    if (memory.isAnchor) drawCircle(color.copy(alpha = 0.65f), radius + 3.dp.toPx(), position, style = Stroke(0.8.dp.toPx()))
                }
                groups.forEach { kind ->
                    val position = project(memoryStarHub(kind))
                    val color = categoryColors.getValue(kind)
                    drawCircle(color.copy(alpha = 0.16f), 13.dp.toPx(), position)
                    drawCircle(color, 5.dp.toPx(), position)
                    labels[kind]?.let { label -> drawText(label, topLeft = Offset(position.x - label.size.width / 2, position.y + 15.dp.toPx())) }
                }
            }
            FlowRow(Modifier.align(Alignment.TopEnd).padding(4.dp).background(colors.surfaceContainer.copy(alpha = 0.9f), appSkinRoundedShape(16f)), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AppTextButton(onClick = { move(camera.transform(MemoryStarPoint(width / 2, height / 2), MemoryStarPoint(0f, 0f), 1 / 1.5f, width, height)) },
                    modifier = Modifier.semantics { contentDescription = zoomOutDesc }) { Text("−") }
                AppTextButton(onClick = { fit() }) { Text(stringResource(R.string.memory_star_fit_all)) }
                AppTextButton(onClick = { move(camera.transform(MemoryStarPoint(width / 2, height / 2), MemoryStarPoint(0f, 0f), 1.5f, width, height)) },
                    modifier = Modifier.semantics { contentDescription = zoomInDesc }) { Text("＋") }
                AppTextButton(onClick = onAdd) { Text(stringResource(R.string.memory_garden_editor_new_title)) }
            }
            selected?.let { memory ->
                val kindLabel = memoryKindLabel(memory.kind)
                val anchoredLabel = stringResource(R.string.memory_garden_tag_anchored)
                val statusLabel = if (memory.kind == MemoryKind.TASK) when (memory.taskStatus) {
                    MemoryTaskStatus.OPEN -> stringResource(R.string.memory_garden_task_open)
                    MemoryTaskStatus.DONE -> stringResource(R.string.memory_garden_task_done)
                    MemoryTaskStatus.DROPPED -> stringResource(R.string.memory_garden_task_dropped)
                } else null
                Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), shape = appSkinRoundedShape(18f),
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer)) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(memory.description.ifBlank { memory.content }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        if (memory.description.isNotBlank()) Text(memory.content, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                        Text(buildString {
                            append(kindLabel)
                            if (memory.isAnchor) append(" · ").append(anchoredLabel)
                            if (statusLabel != null) append(" · ").append(statusLabel)
                        }, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AppTextButton(onClick = { onOpen(memory) }) { Text(stringResource(R.string.memory_star_view_detail)) }
                            AppTextButton(onClick = { onEvidence(memory) }) { Text(stringResource(R.string.memory_evidence_title)) }
                            AppTextButton(onClick = { selectedId = null }) { Text(stringResource(R.string.memory_star_collapse)) }
                            if (memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN) {
                                AppTextButton(onClick = { onFollowUp(memory) }) { Text(stringResource(R.string.memory_garden_schedule_followup)) }
                            }
                        }
                    }
                }
            }
            if (nodes.isEmpty()) Text(stringResource(if (memories.isEmpty()) R.string.memory_star_empty else R.string.memory_garden_no_match),
                Modifier.padding(24.dp), color = colors.onSurfaceVariant)
        }
        Text(stringResource(R.string.memory_star_legend), Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visibleMemories, key = { it.id }) { memory ->
                FilterChip(selectedId == memory.id, { selectedId = memory.id },
                    modifier = Modifier.widthIn(max = 200.dp).testTag("memory-star-pick-${memory.id}"), label = {
                        Text(memory.description.ifBlank { memory.content }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    })
            }
        }

    }
}
