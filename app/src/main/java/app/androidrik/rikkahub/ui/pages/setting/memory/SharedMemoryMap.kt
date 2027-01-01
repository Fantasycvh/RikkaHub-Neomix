package app.androidrik.rikkahub.ui.pages.setting.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog

internal fun LazyListScope.sharingMap(data: SharedMemoryCatalog, rows: List<SharedEntryMap>) {
    item("map_intro", "notice") { Hint(stringResource(R.string.shared_memory_map_help)) }
    if (rows.isEmpty()) item("map_empty", "notice") { Hint(stringResource(R.string.shared_memory_no_entries)) }
    items(rows, key = { "memory:${it.entry.publicId}" }, contentType = { "map" }) { row ->
        val entry = row.entry
        val readers = remember(data, entry) { data.activeReaders(entry) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Surface(
                modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth().semantics { isTraversalGroup = true },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(8.dp)) {
                    val source = stringResource(R.string.shared_memory_source, assistantLabel(data, entry.sourceId))
                    val stats = stringResource(R.string.shared_memory_map_stats, row.libraries.size, row.pending)
                    Branch(
                        tag = "share_map_entry_${entry.publicId}",
                        title = entry.description.ifBlank { entry.content },
                        detail = "$source · $stats",
                    ) {
                        EntryText(entry)
                        Hint("#${entry.publicId} · v${entry.revision}")
                        Hint(stringResource(R.string.shared_memory_map_readers, names(data, readers)))
                        row.libraries.forEach { library ->
                            key(library.id) { LibraryBranch(data, entry, library) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun names(data: SharedMemoryCatalog, ids: Collection<String>): String =
    if (ids.isEmpty()) stringResource(R.string.shared_memory_map_none)
    else ids.map { assistantLabel(data, it) }.joinToString(" · ")

@Composable
private fun LibraryBranch(data: SharedMemoryCatalog, entry: ShareableMemory, library: LibrarySelection) {
    val approved = data.isApproved(library, entry)
    val status = when {
        !entry.eligible -> stringResource(R.string.shared_memory_ineligible)
        !approved -> stringResource(R.string.shared_memory_pending) +
            " · v${library.grants.getValue(entry.id)} → v${entry.revision}"
        else -> stringResource(R.string.shared_memory_map_approved, entry.revision)
    }
    Branch("share_map_library_${entry.publicId}_${library.id}", library.name, status) {
        val members = library.members.filter { it != entry.sourceId && it in data.assistants }
        val readers = members.filter { approved && data.assistants[it]?.active == true }
        Leaf(stringResource(R.string.shared_memory_map_readers, names(data, readers)))
        if (members.isNotEmpty()) {
            Leaf(stringResource(R.string.shared_memory_members) + " · " + names(data, members))
        }
        val retained = remember(data, entry, library) { data.activeReaders(entry, excludingLibrary = library.id) }
        Leaf(stringResource(R.string.shared_memory_map_retained, names(data, retained)))
    }
}

@Composable
private fun Leaf(text: String) {
    Row(Modifier.padding(horizontal = 6.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.size(20.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
    }
}

private val ease = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

@Composable
private fun Branch(tag: String, title: String, detail: String, children: @Composable () -> Unit) {
    var expanded by rememberSaveable(tag) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background by animateColorAsState(
        if (hovered) colors.surfaceContainerHigh else Color.Transparent, tween(150, easing = ease),
    )
    val label by animateColorAsState(
        if (expanded) colors.primary else colors.onSurfaceVariant, tween(180, easing = ease),
    )
    val angle by animateFloatAsState(if (expanded) 90f else 0f, tween(220, easing = ease))
    val arrow by animateColorAsState(
        if (hovered) colors.onSurface else colors.onSurfaceVariant, tween(150, easing = ease),
    )
    val state = stringResource(
        if (expanded) R.string.shared_memory_map_expanded else R.string.shared_memory_map_collapsed,
    )
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(7.dp)).background(background)
                .testTag(tag).semantics { stateDescription = state }
                .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button) {
                    expanded = !expanded
                }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val tint = if (hovered) colors.onSurface.copy(alpha = 0.07f) else Color.Transparent
            Box(Modifier.size(20.dp).background(tint, RoundedCornerShape(4.dp)), Alignment.Center) {
                Canvas(Modifier.size(11.dp).rotate(angle)) {
                    val scale = size.width / 12f
                    val path = Path().apply {
                        moveTo(4.6f * scale, 3f * scale)
                        lineTo(7.4f * scale, 6f * scale)
                        lineTo(4.6f * scale, 9f * scale)
                    }
                    drawPath(path, arrow, style = Stroke(1.8f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Column {
                Text(
                    title, color = label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (expanded) FontWeight.SemiBold else FontWeight.Normal,
                )
                Text(detail, color = colors.onSurfaceVariant, fontSize = 11.sp)
            }
        }
        // Animate measured height, not a fixed cap: never clip grants or large accessibility text.
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(280, easing = ease), expandFrom = Alignment.Top),
            exit = shrinkVertically(tween(280, easing = ease), shrinkTowards = Alignment.Top),
        ) {
            Column(Modifier.padding(start = 16.dp).semantics { isTraversalGroup = true }) { children() }
        }
    }
}
