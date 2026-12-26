package app.androidrik.rikkahub.ui.components.message.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.common.http.jsonObjectOrNull
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.search.resolveCachedSearchImage
import app.androidrik.rikkahub.ui.components.richtext.CodeHighlightText
import app.androidrik.rikkahub.ui.components.ui.Favicon
import app.androidrik.rikkahub.ui.components.ui.ImagePreviewDialog
import app.androidrik.rikkahub.ui.components.ui.LocalChatImageSearch
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.modifier.shimmer
import app.androidrik.rikkahub.utils.JsonInstantPretty
import app.androidrik.rikkahub.utils.getStringContent
import app.androidrik.rikkahub.utils.jsonPrimitiveOrNull
import app.androidrik.rikkahub.utils.openUrl
import app.androidrik.rikkahub.utils.toLocalString
import coil3.compose.AsyncImage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Image02
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * 图片搜索工具卡片与图文详情预览（`search_image`）。
 */
object SearchImageToolUI : ToolUIRenderer {
    override val toolName: String = "search_image"

    override fun icon(context: ToolUIContext): ImageVector = HugeIcons.Image02

    @Composable
    override fun title(context: ToolUIContext): String {
        val mode = context.arguments.getStringContent("mode")
        val query = context.arguments.getStringContent("query")?.takeIf { it.isNotBlank() }
        return when {
            mode == "image_to_image" && query != null ->
                stringResource(R.string.chat_message_tool_search_image_by_image_with_query, query)
            mode == "image_to_image" ->
                stringResource(R.string.chat_message_tool_search_image_by_image)
            else ->
                stringResource(R.string.chat_message_tool_search_image_text, query.orEmpty())
        }
    }

    private fun items(context: ToolUIContext): List<JsonElement> =
        context.content?.jsonObjectOrNull?.get("items")?.jsonArray ?: emptyList()

    override fun hasSummary(context: ToolUIContext): Boolean = items(context).isNotEmpty()

    @Composable
    override fun Summary(context: ToolUIContext) {
        val items = items(context)
        if (items.isEmpty()) return
        val localContext = LocalContext.current
        val thumbs = remember(items) {
            items.mapNotNull { item ->
                val img = item.jsonObjectOrNull?.get("image")?.jsonObjectOrNull
                val full = img?.getStringContent("url")?.takeIf { it.isNotBlank() }
                    ?: img?.getStringContent("thumbnailUrl")?.takeIf { it.isNotBlank() }
                    ?: img?.getStringContent("originUrl")?.takeIf { it.isNotBlank() }
                val thumb = img?.getStringContent("thumbnailUrl")?.takeIf { it.isNotBlank() } ?: full
                if (thumb != null || full != null) thumb to full else null
            }.distinct().take(4)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.shimmer(isLoading = context.loading),
        ) {
            Text(
                text = stringResource(R.string.chat_message_tool_search_results_count, items.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
            if (thumbs.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(thumbs) { (thumbUrl, fullUrl) ->
                        AsyncImage(
                            model = resolveCachedSearchImage(localContext, thumbUrl, fullUrl),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(appSkinRoundedShape(8f)),
                        )
                    }
                }
            }
        }
    }

    @Composable
    override fun Preview(context: ToolUIContext, onDismissRequest: () -> Unit) {
        val content = context.content
        if (content == null) {
            DefaultToolPreview(context = context)
            return
        }
        SearchImagePreview(arguments = context.arguments, content = content)
    }
}

@Composable
private fun SearchImagePreview(
    arguments: JsonElement,
    content: JsonElement,
) {
    val context = LocalContext.current
    val items = content.jsonObjectOrNull?.get("items")?.jsonArray ?: emptyList()
    var previewImageUrl by remember { mutableStateOf<String?>(null) }

    val previewList = remember(items) {
        items.mapNotNull { item ->
            val img = item.jsonObjectOrNull?.get("image")?.jsonObjectOrNull
            img?.getStringContent("url")?.takeIf { it.isNotBlank() }
                ?: img?.getStringContent("thumbnailUrl")?.takeIf { it.isNotBlank() }
                ?: img?.getStringContent("originUrl")?.takeIf { it.isNotBlank() }
        }.distinct()
    }

    previewImageUrl?.let { current ->
        val images = previewList.ifEmpty { listOf(current) }
        CompositionLocalProvider(LocalChatImageSearch provides null) {
            ImagePreviewDialog(
                images = images,
                initialIndex = images.indexOf(current).coerceAtLeast(0),
                onDismissRequest = { previewImageUrl = null },
            )
        }
    }

    val mode = arguments.getStringContent("mode")
    val query = arguments.getStringContent("query")?.takeIf { it.isNotBlank() }
    val heading = when {
        mode == "image_to_image" && query != null ->
            stringResource(R.string.chat_message_tool_search_image_by_image_with_query, query)
        mode == "image_to_image" ->
            stringResource(R.string.chat_message_tool_search_image_by_image)
        else ->
            stringResource(R.string.chat_message_tool_search_image_text, query.orEmpty())
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxHeight(0.8f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleMedium,
            )
        }

        val chips = buildList {
            arguments.jsonObjectOrNull?.entries?.forEach { (name, value) ->
                when (name) {
                    "mode", "query" -> Unit
                    "region" -> {
                        val obj = value as? JsonObject
                        if (obj != null) {
                            val xMin = obj["x_min"]?.jsonPrimitiveOrNull?.doubleOrNull ?: 0.0
                            val yMin = obj["y_min"]?.jsonPrimitiveOrNull?.doubleOrNull ?: 0.0
                            val xMax = obj["x_max"]?.jsonPrimitiveOrNull?.doubleOrNull ?: 1.0
                            val yMax = obj["y_max"]?.jsonPrimitiveOrNull?.doubleOrNull ?: 1.0
                            add(
                                "region: ${(xMin * 100).roundToInt()}%,${(yMin * 100).roundToInt()}%→" +
                                    "${(xMax * 100).roundToInt()}%,${(yMax * 100).roundToInt()}%",
                            )
                        }
                    }
                    else -> {
                        val displayValue = when (value) {
                            is JsonArray -> value.joinToString(", ") {
                                it.jsonPrimitiveOrNull?.contentOrNull ?: it.toString()
                            }
                            else -> value.jsonPrimitiveOrNull?.contentOrNull ?: value.toString()
                        }
                        if (displayValue.isNotBlank() && displayValue != "null") {
                            add("$name: $displayValue")
                        }
                    }
                }
            }
        }
        if (chips.isNotEmpty()) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chips.forEach { label ->
                        Surface(
                            shape = appSkinRoundedShape(8f),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                text = label,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }

        if (items.isNotEmpty()) {
            items(items) { item ->
                val pageUrl = item.getStringContent("url") ?: return@items
                val title = item.getStringContent("title") ?: pageUrl
                val text = item.getStringContent("text").orEmpty()
                val imgObj = item.jsonObjectOrNull?.get("image")?.jsonObjectOrNull
                val fullImageUrl = imgObj?.getStringContent("url")?.takeIf { it.isNotBlank() }
                    ?: imgObj?.getStringContent("thumbnailUrl")?.takeIf { it.isNotBlank() }
                    ?: imgObj?.getStringContent("originUrl")?.takeIf { it.isNotBlank() }
                val thumbUrl = imgObj?.getStringContent("thumbnailUrl")?.takeIf { it.isNotBlank() }
                    ?: fullImageUrl
                val altText = imgObj?.getStringContent("alt")?.takeIf { it.isNotBlank() }
                val publishedDate = item.getStringContent("publishedDate")?.takeIf { it.isNotBlank() }
                val dateLabel = remember(publishedDate) {
                    publishedDate?.let(::formatSearchPublishedDate)
                }

                Card(
                    onClick = { context.openUrl(pageUrl) },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        if (thumbUrl != null && fullImageUrl != null) {
                            AsyncImage(
                                model = resolveCachedSearchImage(context, thumbUrl, fullImageUrl),
                                contentDescription = altText,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(appSkinRoundedShape(10f))
                                    .clickable { previewImageUrl = fullImageUrl },
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Favicon(url = pageUrl, modifier = Modifier.size(16.dp))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (dateLabel != null) {
                                Text(
                                    text = dateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (text.isNotBlank()) {
                                Text(
                                    text = text,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Text(
                                text = pageUrl,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
            }
        } else {
            item {
                CodeHighlightText(
                    code = JsonInstantPretty.encodeToString(content),
                    language = "json",
                    fontSize = appSkinTextSize(12.sp),
                )
            }
        }
    }
}

private fun formatSearchPublishedDate(value: String): String = runCatching {
    LocalDate.parse(value, DateTimeFormatter.ISO_DATE_TIME)
}.recoverCatching {
    LocalDate.parse(value, DateTimeFormatter.ISO_DATE)
}.getOrNull()?.toLocalString(includeYear = true) ?: value
