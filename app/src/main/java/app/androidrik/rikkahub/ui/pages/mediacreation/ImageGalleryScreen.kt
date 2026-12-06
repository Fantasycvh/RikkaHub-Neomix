package app.androidrik.rikkahub.ui.pages.mediacreation

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.dokar.sonner.ToastType
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Image03
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.image.GeneratedImage
import app.androidrik.rikkahub.ui.components.ui.ImagePreviewDialog
import app.androidrik.rikkahub.ui.context.LocalToaster
import org.koin.compose.koinInject
import java.io.File
import androidx.lifecycle.viewmodel.compose.viewModel
import app.androidrik.rikkahub.data.repository.GenMediaRepository

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImageGalleryScreen(
    repository: GenMediaRepository = koinInject(),
    filesManager: FilesManager = koinInject(),
) {
    val vm = viewModel { GalleryImages(repository, filesManager) }
    val generatedImages = vm.generatedImages.collectAsLazyPagingItems()
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val pullToRefreshState = rememberPullToRefreshState()

    // 长按进入多选，勾选后批量删除（对齐上游 3896b6d6 / #1813；fork GeneratedImage.id 为 Int）
    var selectionMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Int>() }
    var deleting by remember { mutableStateOf(false) }

    fun allImages(): List<GeneratedImage> =
        (0 until generatedImages.itemCount).mapNotNull { generatedImages[it] }

    fun toggleSelect(id: Int) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds.clear()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selectionMode) {
            // 多选模式顶栏：退出 / 已选计数 + 全选 / 删除
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { exitSelectionMode() }) {
                    Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.cancel))
                }
                Text(
                    text = stringResource(R.string.imggen_page_selected_count, selectedIds.size),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    // 全选 = 精确选中当前全部图片（clear + addAll，避免重复叠加）
                    val ids = allImages().map { img -> img.id }
                    selectedIds.clear()
                    selectedIds.addAll(ids)
                }) {
                    Text(stringResource(R.string.imggen_page_select_all))
                }
                TextButton(
                    onClick = {
                        if (deleting || selectedIds.isEmpty()) return@TextButton
                        deleting = true
                        scope.launch {
                            val toDelete = allImages().filter { img -> img.id in selectedIds }
                            val failed = vm.deleteImages(toDelete)
                            exitSelectionMode()
                            generatedImages.refresh()
                            deleting = false
                            if (failed.isNotEmpty()) {
                                toaster.show(
                                    message = resources.getString(R.string.imggen_page_delete_failed_count, failed.size),
                                    type = ToastType.Error
                                )
                            }
                        }
                    },
                    enabled = selectedIds.isNotEmpty() && !deleting,
                ) {
                    Text(
                        text = stringResource(R.string.imggen_page_delete_selected),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { generatedImages.refresh() },
            state = pullToRefreshState
        ) {
            if (generatedImages.itemCount == 0) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = HugeIcons.Image03,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.imggen_page_no_generated_images),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        count = generatedImages.itemCount,
                        key = generatedImages.itemKey { img -> img.id },
                        contentType = generatedImages.itemContentType { "GeneratedImage" }
                    ) { index ->
                        val image = generatedImages[index]
                        image?.let { img ->
                            var showPreview by remember { mutableStateOf(false) }
                            val isSelected = img.id in selectedIds

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (selectionMode) toggleSelect(img.id) else showPreview = true
                                        },
                                        onLongClick = {
                                            if (!selectionMode) {
                                                selectionMode = true
                                                selectedIds.add(img.id)
                                            } else {
                                                toggleSelect(img.id)
                                            }
                                        },
                                    )
                            ) {
                                Box {
                                    Column {
                                        AsyncImage(
                                            model = File(img.filePath),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                                // 多选模式下禁用内层点击，让事件穿透到卡片的勾选切换
                                                .clickable(enabled = !selectionMode) {
                                                    showPreview = true
                                                },
                                            contentScale = ContentScale.Crop
                                        )

                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Column {
                                                Text(
                                                    text = img.model,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = img.prompt.take(20) + if (img.prompt.length > 20) "..." else "",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2
                                                )
                                            }

                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(img.prompt))
                                                        toaster.show(
                                                            message = "Prompt copied to clipboard",
                                                            type = ToastType.Success
                                                        )
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = HugeIcons.Copy01,
                                                        contentDescription = "Copy prompt",
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }

                                                IconButton(
                                                    onClick = {
                                                        scope.launch {
                                                            try {
                                                                filesManager.saveMessageImage(context, "file://${img.filePath}")
                                                                toaster.show(
                                                                    message = resources.getString(R.string.imggen_page_image_saved_success),
                                                                    type = ToastType.Success
                                                                )
                                                            } catch (e: Exception) {
                                                                toaster.show(
                                                                    message = resources.getString(
                                                                        R.string.imggen_page_save_failed,
                                                                        e.message
                                                                    ),
                                                                    type = ToastType.Error
                                                                )
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = HugeIcons.FloppyDisk,
                                                        contentDescription = stringResource(R.string.imggen_page_save),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }

                                                IconButton(
                                                    onClick = {
                                                        vm.deleteImage(img) {
                                                            toaster.show(
                                                                message = resources.getString(R.string.imggen_page_delete_failed_count, 1),
                                                                type = ToastType.Error,
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = HugeIcons.Delete01,
                                                        contentDescription = stringResource(R.string.imggen_page_delete),
                                                        modifier = Modifier.size(16.dp),
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 选中视觉反馈：主色边框 + 右上角勾选角标
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .border(
                                                    width = 3.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = appSkinRoundedShape(12f)
                                                )
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.primary,
                                                    CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "✓",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }

                            if (showPreview) {
                                ImagePreviewDialog(
                                    images = listOf(img.filePath),
                                    onDismissRequest = { showPreview = false }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
