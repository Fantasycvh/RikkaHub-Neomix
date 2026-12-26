package app.androidrik.rikkahub.ui.components.crop

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppLoadingIndicator as LoadingIndicator
import app.androidrik.search.ImageSearchRegion
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.X

/**
 * 复用 [ImageCropper] 的全屏区域框选器，用于产出 DeepSeek 以图搜图所需的归一化 [ImageSearchRegion]。
 *
 * 刻意不提供旋转操作，保证画布坐标系与 EXIF 摆正后的上传图片严格一致。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ImageRegionPickerDialog(
    image: Uri,
    onDismiss: () -> Unit,
    onConfirm: (ImageSearchRegion) -> Unit,
    maxPreviewSize: Int = 2048,
) {
    val context = LocalContext.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    var state by remember(image) { mutableStateOf<ImageCropState?>(null) }

    val loadFailed = stringResource(R.string.image_search_region_load_failed)
    LaunchedEffect(image, maxPreviewSize) {
        val loaded = loadCropImage(context, image, maxPreviewSize)
        if (loaded != null) {
            state = ImageCropState(loaded.bitmap, loaded.preview, lockedRatio = null)
        } else {
            Toast.makeText(context, loadFailed, Toast.LENGTH_SHORT).show()
            currentOnDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val containerColor = MaterialTheme.colorScheme.surfaceContainer
        val lightContainer = containerColor.luminance() > 0.5f
        SideEffect {
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = lightContainer
                    isAppearanceLightNavigationBars = lightContainer
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = containerColor,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
            ) {
                val current = state
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = stringResource(android.R.string.cancel))
                    }
                    Text(
                        text = stringResource(R.string.image_region_picker_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { current?.reset() },
                        enabled = current?.modified == true,
                    ) {
                        Icon(Lucide.RotateCcw, contentDescription = stringResource(R.string.image_crop_reset))
                    }
                    FilledIconButton(
                        onClick = { current?.let { onConfirm(it.normalizedRegion()) } },
                        enabled = current != null,
                    ) {
                        Icon(Lucide.Check, contentDescription = stringResource(android.R.string.ok))
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (current != null) {
                        ImageCropper(
                            state = current,
                            refitSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("image_region_picker_cropper"),
                        )
                    } else {
                        LoadingIndicator()
                    }
                }
            }
        }
    }
}
