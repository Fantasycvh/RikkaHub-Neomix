package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun MemoryTrail(
    rows: List<BoardItem>, timeline: List<MemoryHistoryRecord>, storeId: String, now: Long, zone: ZoneId,
    actions: BoardActions, hasFilter: Boolean, modifier: Modifier,
) {
    var planned by rememberSaveable { mutableStateOf(false) }
    val groups = remember(rows, timeline, storeId, now, planned, zone) {
        memoryTrail(rows, timeline, storeId, now, planned).groupBy { it.at.dateAt(zone) }
    }
    Column(modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!planned, { planned = false }, { Text(stringResource(R.string.memory_trail_tab_recent)) },
                modifier = Modifier.testTag("trail_history"))
            FilterChip(planned, { planned = true }, { Text(stringResource(R.string.memory_trail_tab_planned)) },
                modifier = Modifier.testTag("trail_plan"))
        }
        Text(
            stringResource(if (planned) R.string.memory_trail_planned_desc else R.string.memory_trail_history_desc),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (groups.isEmpty()) {
            BoardEmpty(
                stringResource(
                    when {
                        hasFilter -> R.string.memory_trail_empty_filtered
                        planned -> R.string.memory_trail_empty_planned
                        else -> R.string.memory_trail_empty_history
                    }
                ),
                hasFilter, actions.clear, actions,
            )
            return@Column
        }
        key(planned) {
            var selected by remember { mutableStateOf<String?>(null) }
            val compact = LocalConfiguration.current.screenHeightDp <= 420
            val list = rememberLazyListState()
            val colors = MaterialTheme.colorScheme
            val text = colors.onSurface
            val shape = RoundedCornerShape(if (compact) 10.dp else 12.dp)
            val pad = if (compact) 8.dp else 10.dp
            val time = remember(zone) { DateTimeFormatter.ofPattern("HH:mm").withZone(zone) }
            LazyColumn(state = list, contentPadding = PaddingValues(pad + 2.dp, pad, pad, pad),
                modifier = Modifier.fillMaxSize().testTag("memory_trail")
                    .background(text.copy(alpha = .04f).compositeOver(colors.surface), shape)
                    .border(1.dp, text.copy(alpha = .14f), shape)
                    .drawWithContent {
                        drawContent()
                        val layout = list.layoutInfo
                        val count = layout.totalItemsCount
                        val visible = layout.visibleItemsInfo.size
                        if (count > 0 && (list.canScrollForward || list.canScrollBackward)) {
                            val track = (size.height - 12.dp.toPx()).coerceAtLeast(0f)
                            val length = (track * visible / count).coerceIn(minOf(track, 16.dp.toPx()), track)
                            val offset = list.firstVisibleItemIndex.toFloat() / (count - visible).coerceAtLeast(1)
                            val y = 6.dp.toPx() + (track - length) * offset.coerceIn(0f, 1f)
                            val x = size.width - 5.5.dp.toPx()
                            drawLine(text.copy(alpha = .3f), Offset(x, y), Offset(x, y + length),
                                3.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }) {
                groups.forEach { (date, entries) ->
                    item("date:$date") {
                        Text(date.toString(), modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                    entries.forEachIndexed { i, entry ->
                        item(entry.key) {
                            TrailRow(entry, time, zone, compact, i == 0, i == entries.lastIndex,
                                actions, selected == entry.key) {
                                selected = if (selected == entry.key) null else entry.key
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailRow(
    event: TrailEvent, time: DateTimeFormatter, zone: ZoneId, compact: Boolean, first: Boolean, last: Boolean,
    actions: BoardActions, expanded: Boolean, toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val completed = event.state == TrailState.RECORDED
    val current = event.state == TrailState.CURRENT
    val muted = colors.onSurfaceVariant
    val state = stringResource(
        when (event.state) {
            TrailState.RECORDED -> R.string.memory_trail_state_recorded
            TrailState.CURRENT -> R.string.memory_trail_state_current
            TrailState.PLANNED -> R.string.memory_trail_state_planned
        }
    )
    val baseLabel = stringResource(event.labelRes)
    val label = if (event.overdue) stringResource(R.string.memory_trail_overdue_format, baseLabel) else baseLabel
    val reduced = LocalMotionTokens.current.isReduced
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val pulse = if (current && !reduced && scale > 0f) {
        val animation = rememberInfiniteTransition(label = "current_trail_item")
        animation.animateFloat(0f, 1f, infiniteRepeatable(keyframes {
            durationMillis = 2200
            0f at 0 using LinearOutSlowInEasing
            1f at 1540
            1f at 2200
        }), label = "follow_up_node")
    } else null
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = if (compact) 5.dp.toPx() else 6.dp.toPx()
        val center = Offset(x, 8.dp.toPx())
        if (!first || !last) {
            drawLine(colors.onSurface.copy(alpha = .14f),
                Offset(x, if (first) 10.dp.toPx() else 0f),
                Offset(x, if (last) center.y else size.height), 2.dp.toPx())
        }
        val fill = when {
            completed -> Color(0xFF269764)
            current -> colors.primary
            else -> colors.surface
        }
        drawCircle(fill, 6.dp.toPx(), center)
        if (!completed && !current) {
            drawCircle(colors.onSurface.copy(alpha = .3f), 5.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        }
        pulse?.value?.let { t ->
            val factor = 1f + 1.1f * t
            drawCircle(colors.primary.copy(alpha = .7f * (1f - t)), 8.dp.toPx() * factor,
                center, style = Stroke(2.dp.toPx() * factor))
        }
    }.padding(start = if (compact) 20.dp else 22.dp, bottom = when {
        last -> 0.dp
        compact -> 11.dp
        else -> 13.dp
    })) {
        Column(Modifier.fillMaxWidth().testTag("trail_${event.key}").clickable(
            onClickLabel = stringResource(
                if (expanded) R.string.memory_trail_collapse else R.string.memory_trail_view_item,
            ),
            onClick = toggle,
        ).heightIn(min = 48.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(event.item.memory.relationTitle, Modifier.weight(1f).alignByBaseline(),
                    color = if (completed || current) colors.onSurface else muted,
                    fontWeight = if (completed || current) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = if (compact) 11.sp else 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(time.format(Instant.ofEpochMilli(event.at)), Modifier.alignByBaseline(), color = muted,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"), fontSize = 9.5.sp)
            }
            Text("$state · $label", fontSize = if (compact) 10.sp else 10.5.sp,
                lineHeight = if (compact) 15.sp else 16.275.sp, color = muted)
        }
        if (expanded) {
            BoardMetadata(event.item, zone)
            BoardDetails(event.item, actions)
        }
    }
}
