package app.androidrik.rikkahub.ui.components.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.AlertDialog
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import java.security.MessageDigest
import kotlin.math.abs
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Edit03
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import app.androidrik.rikkahub.data.datastore.AvatarFrameParams
import app.androidrik.rikkahub.data.datastore.AvatarFrameStyle
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.ui.components.ai.useCropLauncher
import app.androidrik.rikkahub.ui.components.motion.rememberDecorativeAnimationGate
import app.androidrik.rikkahub.ui.hooks.rememberAvatarShape
import org.koin.compose.koinInject
import java.io.File

@Composable
fun TextAvatar(
    text: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    color: Color = MaterialTheme.colorScheme.secondaryContainer
) {
    val gate = if (loading) rememberDecorativeAnimationGate() else null
    Box(
        modifier = modifier
            .then(gate?.modifier ?: Modifier)
            .then(Modifier.size(32.dp))
            .then(rememberAvatarShape(loading = loading, animated = gate?.active).boxClip)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.take(1).uppercase(),
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 8.sp,
                maxFontSize = 32.sp,
                stepSize = 1.sp
            ),
            lineHeight = 0.8.em
        )
    }
}

@Composable
fun UIAvatar(
    name: String,
    value: Avatar,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    // 头像装饰框（轻量个性化）：聊天页双侧头像传入 DisplaySetting.avatarFrameStyle，
    // 其余调用处默认 NONE 零变化（design-light-personalization.md 决策 2/3）。
    // CUSTOM_IMAGE 档用 [frameImagePath]（正方形透明中框素材，与头像同尺寸叠放）；
    // CUSTOM_PARAMS 档用 [frameParams]（JSON 可导入的环参数）。
    frame: AvatarFrameStyle = AvatarFrameStyle.NONE,
    frameImagePath: String = "",
    frameParams: AvatarFrameParams? = null,
    shape: Shape? = null,
    onUpdate: ((Avatar) -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val filesManager: FilesManager = koinInject()
    val context = LocalContext.current
    var showPickOption by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showUrlInput by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    fun saveAvatarImage(uri: Uri) {
        // 用 createAvatarImage（落 files/avatars）而不是 createChatFilesByContents（落 files/upload）：
        // 头像不能进聊天附件目录，否则「设置 → 文件管理」里对聊天文件的清理会把
        // 正在使用的头像一起删掉（上游 issue #2127）。见 FileFolders.AVATARS。
        // 失败时保持原头像不变（与改动前的静默行为一致，不新增失败提示文案）。
        val localUri = filesManager.createAvatarImage(uri)
        if (localUri != null) {
            onUpdate?.invoke(Avatar.Image(localUri.toString()))
        }
    }

    val launchImageCrop = useCropLauncher(
        onCroppedImageReady = { croppedUri ->
            saveAvatarImage(croppedUri)
        },
        aspectRatio = 1f,
    )

    // 用 GetContent（ACTION_GET_CONTENT）而非 PickVisualMedia：
    // 系统 Photo Picker 只给「相册视图」、无文件浏览入口，照片多时翻找很慢；
    // GetContent 会交给系统/文件管理器，可进目录树。**此处有意与上游 d3a53e0a 相反**——
    // 上游已于 4b36640a 自行 revert（close #1821），理由即「要保留文件浏览入口」；
    // 下次同步若再见到该改动，勿无脑吸收。
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        // 裁剪对话框直接在进程内解码原始 URI（支持 HEIF 与 EXIF 方向），无需先拷临时文件
        uri?.let { launchImageCrop(it) }
    }

    val gate = if (loading) rememberDecorativeAnimationGate() else null
    val outline = rememberAvatarShape(loading = loading, animated = gate?.active, fixedShape = shape)
    Box(modifier = modifier.then(gate?.modifier ?: Modifier).then(Modifier.size(32.dp))) {
        Surface(
            shape = outline.surfaceShape,
            modifier = Modifier
                .fillMaxSize()
                .padding(frame.contentInset(frameParams))
                .then(outline.surfaceClip),
            onClick = {
                onClick?.invoke()
                if (onUpdate != null) showPickOption = true
            },
            tonalElevation = 4.dp,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                when (value) {
                    is Avatar.Image -> {
                        AsyncImage(
                            model = context.normalizeLocalFileUrl(value.url),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }

                    is Avatar.Emoji -> {
                        // An avatar is an icon-sized glyph, independent of the body-text font scale.
                        BoxWithConstraints(Modifier.fillMaxSize().padding(5.dp), contentAlignment = Alignment.Center) {
                            val glyphSize = with(LocalDensity.current) { (minOf(maxWidth, maxHeight) * .8f).toSp() }
                            Text(
                                text = value.content,
                                fontSize = glyphSize,
                                lineHeight = 1.em,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }

                    is Avatar.Dummy -> {
                        ProceduralAvatar(
                            name = name,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        when {
            frame == AvatarFrameStyle.CUSTOM_IMAGE && frameImagePath.isNotBlank() -> {
                AsyncImage(
                    model = context.normalizeLocalFileUrl(frameImagePath),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.matchParentSize(),
                )
            }
            frame == AvatarFrameStyle.CUSTOM_PARAMS && frameParams != null -> {
                val fallbackPrimary = MaterialTheme.colorScheme.primary
                val fallbackTertiary = MaterialTheme.colorScheme.tertiary
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawAvatarFrameParams(frameParams, fallbackPrimary, fallbackTertiary)
                }
            }
            else -> AvatarFrameOverlay(
                style = frame,
                primary = MaterialTheme.colorScheme.primary,
                tertiary = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.matchParentSize(),
            )
        }

        // Show edit icon when editable
        if (onUpdate != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(14.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = HugeIcons.Edit03,
                    contentDescription = "Edit",
                    modifier = Modifier
                        .size(10.dp)
                        .padding(1.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
    }

    if (showPickOption) {
        AlertDialog(
            onDismissRequest = {
                showPickOption = false
            },
            title = {
                Text(text = stringResource(id = R.string.avatar_change_avatar))
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            showPickOption = false
                            imagePickerLauncher.launch("image/*")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(id = R.string.avatar_pick_image))
                    }
                    Button(
                        onClick = {
                            showPickOption = false
                            showEmojiPicker = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(id = R.string.avatar_pick_emoji))
                    }
                    Button(
                        onClick = {
                            showPickOption = false
                            urlInput = ""
                            showUrlInput = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(id = R.string.avatar_input_url))
                    }
                    Button(
                        onClick = {
                            showPickOption = false
                            onUpdate?.invoke(Avatar.Dummy)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(id = R.string.avatar_reset))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPickOption = false
                    }
                ) {
                    Text(stringResource(id = R.string.avatar_cancel))
                }
            }
        )
    }

    if (showEmojiPicker) {
        ModalBottomSheet(
            onDismissRequest = {
                showEmojiPicker = false
            },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ) {
            EmojiPicker(
                onEmojiSelected = { emoji ->
                    onUpdate?.invoke(Avatar.Emoji(content = emoji.emoji))
                    showEmojiPicker = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .padding(16.dp)
            )
        }
    }

    if (showUrlInput) {
        AlertDialog(
            onDismissRequest = {
                showUrlInput = false
            },
            title = {
                Text(text = stringResource(id = R.string.avatar_url_dialog_title))
            },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(id = R.string.avatar_url_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (urlInput.isNotBlank()) {
                            onUpdate?.invoke(Avatar.Image(urlInput.trim()))
                            showUrlInput = false
                        }
                    }
                ) {
                    Text(stringResource(id = R.string.avatar_url_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showUrlInput = false
                    }
                ) {
                    Text(stringResource(id = R.string.avatar_cancel))
                }
            }
        )
    }
}

@Composable
private fun ProceduralAvatar(name: String, modifier: Modifier = Modifier) {
    val (fromColor, toColor) = remember(name) {
        vercelAvatarColors(name.ifBlank { "?" })
    }
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(fromColor, toColor),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
        )
    }
}

private fun vercelAvatarColors(name: String): Pair<Color, Color> {
    val bytes = MessageDigest.getInstance("SHA-1").digest(name.toByteArray(Charsets.UTF_8))
    val sum = bytes.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }
    val hue = (sum % 360).toFloat()
    return Pair(
        hslToColor(hue, 0.65f, 0.55f),
        hslToColor((hue + 120f) % 360f, 0.65f, 0.55f)
    )
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val hPrime = h / 60f
    val x = c * (1f - abs(hPrime % 2f - 1f))
    val (r1, g1, b1) = when {
        hPrime < 1f -> Triple(c, x, 0f)
        hPrime < 2f -> Triple(x, c, 0f)
        hPrime < 3f -> Triple(0f, c, x)
        hPrime < 4f -> Triple(0f, x, c)
        hPrime < 5f -> Triple(x, 0f, c)
        else        -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    return Color(r1 + m, g1 + m, b1 + m)
}

@Preview(showBackground = true)
@Composable
private fun PreviewUIAvatar() {
    var loading by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        UIAvatar(
            name = "John Doe",
            value = Avatar.Dummy,
            loading = false
        )

        UIAvatar(
            name = "John Doe",
            value = Avatar.Dummy,
            loading = loading,
        )

        Button(
            onClick = {
                loading = !loading
            }
        ) {
            Text("Toggle Loading")
        }
    }
}
