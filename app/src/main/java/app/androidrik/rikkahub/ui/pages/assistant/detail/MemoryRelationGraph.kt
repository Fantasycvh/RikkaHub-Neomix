package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryRelation

@Composable
internal fun MemoryRelationGraph(
    byId: Map<String, AssistantMemory>,
    edges: List<MemoryRelation>,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
) {
    var seed by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val pad = if (expanded) 22.dp else 10.dp
    val height = if (expanded) 640.dp else 156.dp
    val width = if (expanded) 680.dp else 340.dp
    Surface(
        modifier.widthIn(max = width).fillMaxWidth().height(height),
        color = lerp(colors.surface, colors.onSurface, 0.04f),
        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.14f)),
        shape = appSkinRoundedShape(if (expanded) 18f else 12f),
    ) {
        Column(Modifier.padding(horizontal = pad, vertical = if (expanded) 16.dp else 6.dp)) {
            var active by remember(edges, seed) { mutableStateOf<String?>(null) }
            val direct = edges.asSequence().filter { it.fromId == active || it.toId == active }
                .flatMap { sequenceOf(it.fromId, it.toId) }.distinct().count() - 1
            val count = edges.flatMap { listOf(it.fromId, it.toId) }.distinct().size
            val meta = active?.let {
                stringResource(
                    R.string.memory_relation_graph_active_meta,
                    byId.getValue(it).relationTitle.take(8),
                    direct,
                )
            } ?: stringResource(R.string.memory_relation_graph_meta, count, edges.size)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (expanded) 10.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.memory_garden_view_relations), fontSize = if (expanded) 16.sp else 11.sp)
                Text(
                    meta, Modifier.weight(1f), fontSize = if (expanded) 11.5.sp else 8.5.sp,
                    color = if (active != null) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (expanded) AppTextButton(onClick = { seed++ }, modifier = Modifier.height(40.dp)) {
                    Text(stringResource(R.string.memory_relation_graph_relayout))
                }
                if (onClose != null) IconButton(onClick = onClose) {
                    Icon(Lucide.X, stringResource(R.string.memory_relation_graph_close))
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(top = 2.dp)) {
                if (maxWidth > 0.dp && maxHeight > 0.dp) {
                    val graph = remember(maxWidth, maxHeight, edges, seed) {
                        MemoryRelationLayout(maxWidth.value, maxHeight.value, edges, seed)
                    }
                    key(graph) {
                        RelationCanvas(graph, byId, expanded) { active = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun RelationCanvas(
    graph: MemoryRelationLayout,
    byId: Map<String, AssistantMemory>,
    expanded: Boolean,
    onFocus: (String?) -> Unit,
) {
    var points by remember { mutableStateOf(graph.start) }
    var dragging by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(focus) { onFocus(focus?.let { graph.ids[it] }) }
    val reduced = LocalMotionTokens.current.isReduced
    val transition = tween<Float>(if (reduced) 0 else 180)
    LaunchedEffect(dragging, revision, reduced) {
        if (dragging) return@LaunchedEffect
        val animate = !reduced && coroutineContext[MotionDurationScale]?.scaleFactor != 0f
        val relaxed = revision != 0
        var heat = graph.heat(relaxed)
        var state = points
        repeat(if (relaxed) 80 else 200) {
            if (animate && heat < 0.3f) return@LaunchedEffect
            if (animate) withFrameNanos { }
            if (dragging) return@LaunchedEffect
            state = graph.step(state, heat)
            if (animate) points = state
            heat *= 0.965f
        }
        points = state
    }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer(cacheSize = 12)
    val labels = remember(measurer, byId) {
        if (expanded) graph.ids.map {
            val name = byId.getValue(it).relationTitle
            measurer.measure(if (name.length > 6) name.take(5) + "…" else name, TextStyle(fontSize = 12.sp))
        } else emptyList()
    }
    val nodeLight = graph.ids.indices.map { i ->
        animateFloatAsState(if (focus == i || graph.neighbors[i].any { it == focus }) 1f else 0f, transition)
    }
    val edgeLight = graph.links.map { (a, b) ->
        animateFloatAsState(if (focus == a || focus == b) 1f else 0f, transition)
    }
    val dim by animateFloatAsState(if (focus == null) 0f else 1f, transition)
    val graphA11y = stringResource(R.string.memory_relation_graph_a11y, graph.ids.size, graph.edges.size)
    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = graphA11y }
            .pointerInput(graph) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        if (dragging || change.pressed) continue
                        when (event.type) {
                            PointerEventType.Exit -> focus = null
                            PointerEventType.Move -> focus = graph.hit(points, change.position / density)
                        }
                    }
                }
            }
            .pointerInput(graph) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val touch = down.position / density
                    val index = graph.hit(points, touch)
                    focus = index
                    if (index == null) return@awaitEachGesture
                    down.consume()
                    val delta = points[index] - touch
                    dragging = true
                    try {
                        while (true) {
                            val p = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!p.pressed || p.isConsumed) break
                            p.consume()
                            points = points.toMutableList().apply {
                                this[index] = graph.clamp(p.position / density + delta)
                            }
                        }
                    } finally {
                        dragging = false
                        revision++
                    }
                }
            }
    ) {
        val nodes = points
        val radius = graph.radius * density
        graph.links.forEachIndexed { i, (a, b) ->
            val light = edgeLight[i].value
            val color = lerp(colors.onSurface, colors.primary, light)
                .copy(alpha = (0.26f + 0.46f * light) * (1f - 0.82f * dim * (1f - light)))
            val stroke = if (expanded) 1.6f + light * 1.2f else 1.1f + light * 1.1f
            val from = nodes[a] * density
            val to = nodes[b] * density
            drawLine(color, from, to, stroke * density)
            if (!graph.edges[i].type.symmetric && (to - from).getDistance() > radius * 2 + 8 * density) {
                val unit = (to - from) / (to - from).getDistance()
                val tip = to - unit * (radius + 2 * density)
                val base = tip - unit * (6 * density)
                val wing = Offset(-unit.y, unit.x) * (4 * density)
                drawLine(color, tip, base + wing, stroke * density)
                drawLine(color, tip, base - wing, stroke * density)
            }
        }
        val labelPositions = if (expanded) graph.placeLabels(nodes, labels.map {
            Offset(it.size.width / density, it.size.height / density)
        }) else null
        nodes.forEachIndexed { i, position ->
            val light = nodeLight[i].value
            val opacity = 1f - 0.74f * dim * (1f - light)
            val center = position * density
            val intensity = when (graph.neighbors[i].size) {
                1 -> 0.36f
                2 -> 0.60f
                else -> 0.88f
            }
            drawCircle(
                colors.primary.copy(alpha = light * 0.52f), radius + 3.6f * density, center,
                style = Stroke((if (expanded) 2f else 1.4f) * density),
            )
            drawCircle(lerp(colors.surface, colors.primary, intensity), radius, center, alpha = opacity)
            drawCircle(
                colors.surface, radius, center, alpha = opacity,
                style = Stroke((if (expanded) 2.2f else 1.4f) * density),
            )
            labelPositions?.get(i)?.let {
                drawText(
                    labels[i], color = lerp(colors.onSurface, colors.primary, light),
                    alpha = opacity, topLeft = it * density,
                )
            }
        }
    }
}
