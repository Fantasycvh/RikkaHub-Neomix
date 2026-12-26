package app.androidrik.rikkahub.ui.components.search

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.search.ImageSearchExecutionRequest
import app.androidrik.rikkahub.data.search.ImageSearchQueryImage
import app.androidrik.rikkahub.data.search.SearchImageExecutor
import app.androidrik.rikkahub.data.search.resolveCachedSearchImage
import app.androidrik.rikkahub.ui.components.crop.ImageRegionPickerDialog
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.Favicon
import app.androidrik.rikkahub.ui.components.ui.ImagePreviewDialog
import app.androidrik.rikkahub.ui.components.ui.LocalChatImageSearch
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.utils.openUrl
import app.androidrik.search.ImageSearchRegion
import app.androidrik.search.ImageSearchType
import app.androidrik.search.SearchCommonOptions
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchServiceOptions
import coil3.compose.AsyncImage
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.LocateFixed
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.MessageAdd01
import com.dokar.sonner.ToastType
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/**
 * 聊天区手动「以图搜图」弹层：
 * 选定图片 → 可选交互式框选区域 (`region`) 与补充描述词 → 调用 DeepSeek Search API →
 * 展示图文结果（原图预览/保存、跳转来源页、一键带入当前对话）。
 */
@Composable
fun ImageSearchSheet(
    initialImageUrl: String,
    deepSeekOptions: SearchServiceOptions.DeepSeekOptions,
    commonOptions: SearchCommonOptions,
    onInsertIntoChat: (String) -> Unit,
    onDismiss: () -> Unit,
    executor: SearchImageExecutor = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val queryState = rememberTextFieldState("")
    var region by remember { mutableStateOf<ImageSearchRegion?>(null) }
    var regionPickerUri by remember { mutableStateOf<Uri?>(null) }
    var preparingRegion by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<Result<SearchResult>?>(null) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }

    regionPickerUri?.let { pickerUri ->
        ImageRegionPickerDialog(
            image = pickerUri,
            onDismiss = { regionPickerUri = null },
            onConfirm = { picked ->
                region = picked
                regionPickerUri = null
            },
        )
    }

    previewImageUrl?.let { target ->
        val allUrls = remember(searchResult, target, initialImageUrl) {
            val resultUrls = searchResult?.getOrNull()?.items.orEmpty().mapNotNull { item ->
                item.image?.url?.takeIf { it.isNotBlank() }
                    ?: item.image?.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: item.image?.originUrl?.takeIf { it.isNotBlank() }
            }.distinct()
            if (target in resultUrls) resultUrls else listOf(target)
        }
        CompositionLocalProvider(LocalChatImageSearch provides null) {
            ImagePreviewDialog(
                images = allUrls,
                initialIndex = allUrls.indexOf(target).coerceAtLeast(0),
                onDismissRequest = { previewImageUrl = null },
            )
        }
    }

    AppModalBottomSheet(onDismissRequest = onDismiss) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.image_search_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = dismiss) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.close))
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = resolveCachedSearchImage(context, initialImageUrl),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(68.dp)
                            .clip(appSkinRoundedShape(10f))
                            .clickable { previewImageUrl = initialImageUrl },
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val activeRegion = region
                        Text(
                            text = if (activeRegion == null) {
                                stringResource(R.string.image_search_region_full)
                            } else {
                                stringResource(
                                    R.string.image_search_region_active,
                                    ((activeRegion.xMax - activeRegion.xMin) * 100).roundToInt(),
                                    ((activeRegion.yMax - activeRegion.yMin) * 100).roundToInt(),
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                enabled = !preparingRegion && !searching,
                                onClick = {
                                    if (preparingRegion) return@OutlinedButton
                                    preparingRegion = true
                                    scope.launch {
                                        executor.prepareRegionPickerSource(initialImageUrl)
                                            .onSuccess { resolved ->
                                                regionPickerUri = resolved.toUri()
                                            }
                                            .onFailure { err ->
                                                toaster.show(
                                                    message = err.message
                                                        ?: context.getString(R.string.image_search_region_load_failed),
                                                    type = ToastType.Error,
                                                )
                                            }
                                        preparingRegion = false
                                    }
                                },
                            ) {
                                if (preparingRegion) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        Lucide.LocateFixed,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.image_search_select_region))
                            }
                            if (activeRegion != null) {
                                IconButton(
                                    enabled = !searching,
                                    onClick = { region = null },
                                ) {
                                    Icon(
                                        Lucide.RotateCcw,
                                        contentDescription = stringResource(R.string.image_search_reset_region),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AppOutlinedTextField(
                state = queryState,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                placeholder = { Text(stringResource(R.string.image_search_query_hint)) },
            )

            Button(
                enabled = !searching && !preparingRegion,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (searching) return@Button
                    searching = true
                    scope.launch {
                        val queryImage = if (
                            initialImageUrl.startsWith("http://", ignoreCase = true) ||
                            initialImageUrl.startsWith("https://", ignoreCase = true)
                        ) {
                            ImageSearchQueryImage.Url(initialImageUrl)
                        } else {
                            ImageSearchQueryImage.LocalSource(initialImageUrl)
                        }
                        searchResult = executor.execute(
                            options = deepSeekOptions,
                            commonOptions = commonOptions,
                            request = ImageSearchExecutionRequest(
                                type = ImageSearchType.IMAGE_TO_IMAGE,
                                query = queryState.text.toString().trim().ifBlank { null },
                                image = queryImage,
                                region = region,
                            ),
                        )
                        searching = false
                    }
                },
            ) {
                if (searching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.image_search_searching))
                } else {
                    Icon(
                        Lucide.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.image_search_run))
                }
            }

            searchResult?.onFailure { error ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Text(
                        text = error.message ?: stringResource(R.string.search_detail_unknown_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            }?.onSuccess { result ->
                if (result.items.isEmpty()) {
                    Text(
                        text = stringResource(R.string.image_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.chat_message_tool_search_results_count, result.items.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    result.items.forEach { item ->
                        val fullImage = item.image?.url?.takeIf { it.isNotBlank() }
                            ?: item.image?.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: item.image?.originUrl?.takeIf { it.isNotBlank() }
                        val thumbImage = item.image?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: fullImage

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    if (thumbImage != null && fullImage != null) {
                                        AsyncImage(
                                            model = resolveCachedSearchImage(context, thumbImage, fullImage),
                                            contentDescription = item.image?.alt?.ifBlank { null },
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(80.dp)
                                                .clip(appSkinRoundedShape(10f))
                                                .clickable { previewImageUrl = fullImage },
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
                                            Favicon(url = item.url, modifier = Modifier.size(16.dp))
                                            Text(
                                                text = item.title.ifBlank { item.url },
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.text.isNotBlank()) {
                                            Text(
                                                text = item.text,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = item.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(onClick = { context.openUrl(item.url) }) {
                                        Icon(
                                            Lucide.ExternalLink,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.image_search_open_source))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    FilledTonalButton(
                                        onClick = {
                                            onInsertIntoChat(formatImageSearchItemForChat(item))
                                            dismiss()
                                        },
                                    ) {
                                        Icon(
                                            HugeIcons.MessageAdd01,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.image_search_insert_to_chat))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatImageSearchItemForChat(item: SearchResult.SearchResultItem): String = buildString {
    append("[搜图结果] ")
    appendLine(item.title.ifBlank { item.url })
    append("来源：")
    appendLine(item.url)
    val imageUrl = item.image?.url?.takeIf { it.isNotBlank() }
        ?: item.image?.thumbnailUrl?.takeIf { it.isNotBlank() }
        ?: item.image?.originUrl?.takeIf { it.isNotBlank() }
    if (imageUrl != null) {
        append("图片：")
        appendLine(imageUrl)
    }
    if (item.text.isNotBlank()) {
        append("摘要：")
        append(item.text.take(400))
    }
}.trimEnd()
