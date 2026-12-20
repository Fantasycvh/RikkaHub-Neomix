package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.ui.theme.isReduced
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Edit03

private val AssistantExpressivePolygons = listOf(
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Sunny,
    MaterialShapes.Cookie7Sided,
    MaterialShapes.Flower,
    MaterialShapes.SoftBurst,
    MaterialShapes.Cookie6Sided,
    MaterialShapes.Cookie12Sided,
)

@Composable
internal fun Assistant.homeAvatarShape(): Shape {
    val chrome = LocalComponentStyle.current.chrome
    return when (chrome) {
        ChromeStyle.EXPRESSIVE -> {
            val polygon = AssistantExpressivePolygons[(id.hashCode() and Int.MAX_VALUE) % AssistantExpressivePolygons.size]
            polygon.toShape()
        }
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(16.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.CLASSIC -> CircleShape
    }
}

/** 按标签筛选助手，[tagIds] 为空时不筛选。 */
internal fun List<Assistant>.filterByTags(tagIds: List<String>): List<Assistant> =
    if (tagIds.isEmpty()) this else filter { assistant -> assistant.tags.any { it.toString() in tagIds } }

@Composable
internal fun AssistantTagFilter(
    settings: Settings,
    selectedTagIds: List<String>,
    onChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = contentPadding,
    ) {
        items(settings.assistantTags, key = { it.id }) { tag ->
            val id = tag.id.toString()
            val selected = id in selectedTagIds
            FilterChip(
                selected = selected,
                onClick = {
                    onChange(if (selected) selectedTagIds - id else selectedTagIds + id)
                },
                label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
internal fun HomeAssistantsTab(
    settings: Settings,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    onStartChat: (Assistant) -> Unit,
    onEdit: (Assistant) -> Unit,
) {
    var selectedTagIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(settings.assistantTags) {
        val validIds = settings.assistantTags.map { it.id.toString() }.toSet()
        if (selectedTagIds.any { it !in validIds }) {
            selectedTagIds = selectedTagIds.filter { it in validIds }
        }
    }
    val assistants = remember(settings.assistants, selectedTagIds) {
        settings.assistants.filterByTags(selectedTagIds)
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding + PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (settings.assistantTags.isNotEmpty()) {
            item(key = "tags", span = { GridItemSpan(maxLineSpan) }, contentType = "tags") {
                AssistantTagFilter(
                    settings = settings,
                    selectedTagIds = selectedTagIds,
                    onChange = { selectedTagIds = it },
                    contentPadding = PaddingValues(bottom = 8.dp),
                )
            }
        }

        items(assistants, key = { it.id }) { assistant ->
            HomeAssistantCard(
                assistant = assistant,
                settings = settings,
                onClick = { onStartChat(assistant) },
                onEdit = { onEdit(assistant) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun HomeAssistantCard(
    assistant: Assistant,
    settings: Settings,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val model = settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
    val avatarShape = assistant.homeAvatarShape()
    val chrome = LocalComponentStyle.current.chrome
    val reduced = LocalMotionTokens.current.isReduced

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed && !reduced) 12f.dp else 20f.dp,
        label = "assistantCardCorner",
    )
    val cardShape = when (chrome) {
        ChromeStyle.EXPRESSIVE -> appSkinRoundedShape(corner.value)
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(18.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.CLASSIC -> MaterialTheme.shapes.large
    }
    val border = when (chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.MINIMAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val containerColor = when (chrome) {
        ChromeStyle.ENGINEERING, ChromeStyle.MINIMAL -> MaterialTheme.colorScheme.surface
        ChromeStyle.IOS -> MaterialTheme.colorScheme.surfaceBright
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = cardShape,
        color = containerColor,
        border = border,
        interactionSource = interactionSource,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                UIAvatar(
                    name = name,
                    value = assistant.avatar,
                    shape = avatarShape,
                    onClick = onClick,
                    modifier = Modifier.size(76.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (model != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            FilledTonalIconButton(
                onClick = onEdit,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(34.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Edit03,
                    contentDescription = stringResource(R.string.assistant_page_title),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
