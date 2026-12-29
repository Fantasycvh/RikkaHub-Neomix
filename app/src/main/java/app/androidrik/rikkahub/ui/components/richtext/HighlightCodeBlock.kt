package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.ui.components.visual.VisualBlockToolbar
import app.androidrik.rikkahub.data.datastore.codeLineHeightSp
import app.androidrik.rikkahub.data.datastore.coerceCodeFontSizeSp
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.androidrik.rikkahub.ui.components.cards.CardWebView
import app.androidrik.rikkahub.ui.components.cards.rememberCurrentCardTheme
import app.androidrik.rikkahub.ui.components.webview.APP_SKIN_HTML_META
import androidx.activity.compose.LocalActivityResultRegistryOwner
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import org.koin.compose.koinInject
import app.androidrik.rikkahub.ui.pages.assistant.detail.CardDuplicateConfirmDialog
import app.androidrik.rikkahub.ui.pages.assistant.detail.TavernCardImport
import app.androidrik.rikkahub.ui.pages.assistant.detail.appendAssistantWithLorebook
import app.androidrik.rikkahub.ui.pages.assistant.detail.findCardDuplicate
import app.androidrik.rikkahub.ui.pages.assistant.detail.parseAssistantFromJsonText
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.ui.pages.backup.components.DuplicateImportRecord
import com.dokar.sonner.ToastType
import me.rerere.hugeicons.stroke.AiUser
import android.content.ClipData
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.bettertext.highlight.CodeHighlighter
import me.rerere.bettertext.highlight.HighlightTextColorPalette
import me.rerere.bettertext.text.BetterText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.Eye
import me.rerere.hugeicons.stroke.View
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.tikz.TikzDiagramDetector
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.webview.rememberAutoInlineWebViewSlot
import app.androidrik.rikkahub.ui.components.webview.WebView
import app.androidrik.rikkahub.ui.components.webview.WebViewContentCache
import app.androidrik.rikkahub.ui.components.webview.rememberWebViewState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.modifier.onClick
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.utils.toDp
import kotlin.time.Clock

private const val COLLAPSE_LINES = 10
private val PREVIEWABLE_LANGUAGES = setOf("html", "svg")

@Composable
fun HighlightCodeBlock(
    code: String,
    language: String,
    modifier: Modifier = Modifier,
    completeCodeBlock: Boolean = true,
    style: TextStyle? = null,
    allowInlinePreview: Boolean = true,
) {
    val darkMode = LocalDarkMode.current
    val colorPalette = if (darkMode) HighlightTextColorPalette.AtomOneDark else HighlightTextColorPalette.AtomOneLight
    val scrollState = rememberScrollState()
    val clipboardManager = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val settings = LocalSettings.current
    val codeFontSp = coerceCodeFontSizeSp(settings.displaySetting.codeFontSizeSp)
    val resolvedStyle = style ?: TextStyle(
        fontSize = codeFontSp.sp,
        lineHeight = codeLineHeightSp(codeFontSp).sp,
    )
    val isExportContext = LocalExportContext.current
    var showFullscreenReader by remember { mutableStateOf(false) }
    val normalizedLanguage = remember(language) { language.lowercase() }
    val canInlinePreview = !isExportContext && allowInlinePreview && completeCodeBlock && normalizedLanguage in PREVIEWABLE_LANGUAGES
    var previewOverride by remember(canInlinePreview, code, normalizedLanguage) { mutableStateOf<Boolean?>(null) }
    val autoPreview = rememberAutoInlineWebViewSlot(
        enabled = canInlinePreview &&
            settings.displaySetting.enableHtmlCards &&
            settings.displaySetting.codeBlockAutoPreview &&
            previewOverride != false,
        maxSlots = settings.displaySetting.maxActiveHtmlCards,
    )
    val previewMode = previewOverride ?: autoPreview

    var isExpanded by remember(settings.displaySetting.codeBlockAutoCollapse) {
        mutableStateOf(!settings.displaySetting.codeBlockAutoCollapse)
    }
    val autoWrap = isExportContext || settings.displaySetting.codeBlockAutoWrap
    val showLineNumbers = settings.displaySetting.showLineNumbers

    val hasResultRegistryOwner = LocalActivityResultRegistryOwner.current != null
    val createDocumentLauncher = if (hasResultRegistryOwner) {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("*/*")
        ) { uri: Uri? ->
            uri?.let {
                // 截断模式("wt")覆盖已有文件：重复导出到同一 URI 时残留旧内容 → 清空重写（上游 #1841）
                scope.launch(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(it, "wt")?.use { outputStream ->
                            outputStream.write(code.toByteArray(Charsets.UTF_8))
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }
    } else {
        null
    }

    // T1：原生 TikZ 引擎已退场，命中缓存的历史图秒开，未命中降级为源码卡片（不再走编译开关）。
    val shouldRenderTikz = remember(completeCodeBlock, normalizedLanguage, code) {
        completeCodeBlock && TikzDiagramDetector.shouldRenderFence(normalizedLanguage, code)
    }
    var tikzShowSource by remember(code, normalizedLanguage) { mutableStateOf(false) }
    if (shouldRenderTikz && LocalExportContext.current) {
        // PNG captures the first frame. Neither the interactive header nor a loading indicator belongs in it.
        TikzJax(code = TikzDiagramDetector.stripMathWrappers(code), modifier = modifier)
        return
    }

    Column(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        val visual = allowInlinePreview && completeCodeBlock && normalizedLanguage in setOf("mermaid", "svg")
        val visualPreview = if (normalizedLanguage == "mermaid") previewOverride != false else previewMode
        var visualView by remember(code, normalizedLanguage) { mutableStateOf<android.webkit.WebView?>(null) }
        if (!isExportContext || !visual) Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 12.dp, vertical = if (visual) 0.dp else 8.dp)
        ) {
            if (visual) VisualBlockToolbar(
                language = normalizedLanguage, code = code, view = visualView, preview = visualPreview,
                toggle = { previewOverride = !visualPreview },
                readCode = { showFullscreenReader = true },
                saveSource = createDocumentLauncher?.let { launcher -> { launcher.launch(codeBlockExportFileName(language)) } },
            ) else HighlightCodeActions(
                language = language,
                scope = scope,
                clipboardManager = clipboardManager,
                code = code,
                createDocumentLauncher = createDocumentLauncher,
                navController = navController,
                completeCodeBlock = completeCodeBlock,
                previewMode = if (shouldRenderTikz) !tikzShowSource else previewMode,
                canInlinePreview = canInlinePreview || shouldRenderTikz,
                onTogglePreviewMode = {
                    if (shouldRenderTikz) {
                        tikzShowSource = !tikzShowSource
                    } else {
                        previewOverride = !previewMode
                    }
                },
                canOpenFullscreen = !isExportContext && code.isNotEmpty(),
                onOpenFullscreen = { showFullscreenReader = true },
            )
        }
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
        ) {
            // 仅在开启图表渲染且代码块闭合后进入 TikZ 原生编译：流式阶段每帧内容变化都会重触发 3-6s 级编译。
            when {
                canInlinePreview && previewMode -> {
                    CodeBlockPreview(
                        code = code,
                        language = normalizedLanguage,
                        allowExternalResources = settings.displaySetting.allowHtmlCardExternalResources,
                        onViewChanged = { visualView = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                visual && visualPreview && normalizedLanguage == "mermaid" -> {
                    Mermaid(
                        onViewChanged = { visualView = it },
                        code = code,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                shouldRenderTikz && !tikzShowSource -> {
                    TikzJax(
                        // AI 常在 ``` 块内包 $$...$$ / \[...\] 包裹 tikz，剥掉外层定界符再传给引擎
                        code = TikzDiagramDetector.stripMathWrappers(code),
                        modifier = Modifier.fillMaxWidth(),
                        showSourceToggle = false,
                        showCopyAction = false,
                    )
                }
                else -> {
                    val textStyle = LocalTextStyle.current.merge(resolvedStyle)
                    val codeLines = remember(code) { code.lines() }
                    val collapsedCode = remember(codeLines) { codeLines.take(COLLAPSE_LINES).joinToString("\n") }
                    val displayCode = if (isExportContext || isExpanded) code else collapsedCode
                    val displayLines = remember(displayCode) { displayCode.lines() }

                    // 如果显示行号且自动换行，需要逐行渲染以保持对齐
                    when {
                        showLineNumbers && autoWrap -> {
                            CodeBlockWithLineNumbersWrapped(
                                displayCode = displayCode,
                                displayLines = displayLines,
                                language = language,
                                textStyle = textStyle,
                                colorPalette = colorPalette,
                                completeCodeBlock = completeCodeBlock,
                            )
                        }
                        else -> {
                            CodeBlockDefault(
                                displayCode = displayCode,
                                displayLines = displayLines,
                                language = language,
                                textStyle = textStyle,
                                colorPalette = colorPalette,
                                autoWrap = autoWrap,
                                showLineNumbers = showLineNumbers,
                                scrollState = scrollState,
                                completeCodeBlock = completeCodeBlock,
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    // 代码折叠按钮
                    if (!isExportContext && settings.displaySetting.codeBlockAutoCollapse && codeLines.size > COLLAPSE_LINES) {
                        Box(
                            modifier = Modifier
                                .onClick {
                                    isExpanded = !isExpanded
                                }
                                .fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(textStyle.fontSize.toDp())
                                )
                                Text(
                                    text = if (isExpanded) {
                                        stringResource(id = R.string.code_block_collapse)
                                    } else {
                                        stringResource(id = R.string.code_block_expand)
                                    },
                                    fontSize = textStyle.fontSize,
                                    lineHeight = textStyle.lineHeight,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullscreenReader) {
        CodeFullscreenReaderDialog(
            code = code,
            language = language,
            initialFontSizeSp = if (resolvedStyle.fontSize.isSp) resolvedStyle.fontSize.value else codeFontSp,
            initialAutoWrap = autoWrap,
            initialShowLineNumbers = showLineNumbers,
            completeCodeBlock = completeCodeBlock,
            onSave = createDocumentLauncher?.let { launcher ->
                { launcher.launch(codeBlockExportFileName(language)) }
            },
            onDismiss = { showFullscreenReader = false },
        )
    }
}

@Composable
private fun BetterCodeText(
    code: String,
    language: String,
    colors: HighlightTextColorPalette,
    style: TextStyle,
    streaming: Boolean,
    modifier: Modifier = Modifier,
) {
    BetterText(
        text = rememberAsyncHighlightedCode(code, language, colors, streaming = streaming),
        modifier = modifier,
        style = style,
    )
}

/** 代码的文字样式：等宽字体、关掉连字；颜色跟随正文 */
@Composable
private fun codeTextStyle(textStyle: TextStyle): TextStyle = textStyle.merge(
    TextStyle(
        color = textStyle.color.takeOrElse { LocalContentColor.current },
        fontFamily = JetbrainsMono,
        fontFeatureSettings = CODE_FONT_FEATURES,
    )
)

@Composable
private fun CodeBlockWithLineNumbersWrapped(
    displayCode: String,
    displayLines: List<String>,
    language: String,
    textStyle: TextStyle,
    colorPalette: HighlightTextColorPalette,
    completeCodeBlock: Boolean,
) {
    val lineNumberWidth = remember(displayLines.size) {
        displayLines.size.toString().length
    }
    val codeStyle = codeTextStyle(textStyle)
    val highlighted = rememberAsyncHighlightedCode(
        code = displayCode,
        language = language,
        colors = colorPalette,
        streaming = !completeCodeBlock,
    )
    val highlightedLines = remember(highlighted) { splitAnnotatedStringByLines(highlighted) }
    // 行号用普通的 Text，不参与选择；每行代码是一个 BetterText，选中多行时以换行连接
    SelectableContent {
        Column {
            displayLines.forEachIndexed { index, line ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = (index + 1).toString().padStart(lineNumberWidth, ' '),
                        fontSize = textStyle.fontSize,
                        lineHeight = textStyle.lineHeight,
                        fontFamily = JetbrainsMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        softWrap = false,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    BetterText(
                        text = highlightedLines.getOrElse(index) { AnnotatedString(line) },
                        style = codeStyle,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockDefault(
    displayCode: String,
    displayLines: List<String>,
    language: String,
    textStyle: TextStyle,
    colorPalette: HighlightTextColorPalette,
    autoWrap: Boolean,
    showLineNumbers: Boolean,
    scrollState: ScrollState,
    completeCodeBlock: Boolean,
) {
    Row(
        modifier = if (autoWrap) Modifier else Modifier.horizontalScroll(scrollState)
    ) {
        // 行号列
        if (showLineNumbers) {
            val lineNumberWidth = remember(displayLines.size) {
                displayLines.size.toString().length
            }
            Column(
                modifier = Modifier.padding(end = 8.dp)
            ) {
                displayLines.forEachIndexed { index, _ ->
                    Text(
                        text = (index + 1).toString().padStart(lineNumberWidth, ' '),
                        fontSize = textStyle.fontSize,
                        lineHeight = textStyle.lineHeight,
                        fontFamily = JetbrainsMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        softWrap = false,
                    )
                }
            }
        }

        // 代码列
        SelectableContent {
            BetterCodeText(
                code = displayCode,
                language = language,
                colors = colorPalette,
                style = codeTextStyle(textStyle),
                streaming = !completeCodeBlock,
                modifier = if (completeCodeBlock) Modifier.animateContentSize() else Modifier,
            )
        }
    }
}

@Composable
private fun HighlightCodeActions(
    language: String,
    scope: CoroutineScope,
    clipboardManager: Clipboard,
    code: String,
    createDocumentLauncher: ManagedActivityResultLauncher<String, Uri?>?,
    navController: Navigator,
    completeCodeBlock: Boolean = true,
    previewMode: Boolean = false,
    canInlinePreview: Boolean = false,
    onTogglePreviewMode: () -> Unit = {},
    canOpenFullscreen: Boolean = false,
    onOpenFullscreen: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = language,
            fontSize = appSkinTextSize(12.sp),
            lineHeight = appSkinTextSize(12.sp),
            fontFamily = JetbrainsMono,
            color = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = 0.5f),
        )
        Spacer(Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconSize = 16.dp
            val iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)

            // #1942：JSON 代码块 → 一步设为助手（免去「存文件再走文件选择器导入」）。
            // 门控两条：①只认 json 围栏（AI 写角色卡的常见形态；对任意块挂一个可能失败的
            // 按钮会更差）②**代码块必须已闭合**——流式输出中 JSON 尚不完整，点了必然解析失败。
            // 误报由解析层兜底：非角色卡会给出「这是预设文件」「缺少 spec」等可读指引。
            if (completeCodeBlock && language.lowercase() == "json") {
                val toaster = LocalToaster.current
                val settingsStore = koinInject<SettingsStore>()
                // 重复导入的中间态：命中后停在这里等确认（§6.3），确认才落库
                var pendingDuplicate by remember {
                    mutableStateOf<Pair<TavernCardImport, DuplicateImportRecord>?>(null)
                }

                fun showSuccessToast(result: TavernCardImport) {
                    // 卡内嵌世界书已随导入落库；有书时反馈带上书信息（设计稿 §4.4）
                    val message = result.lorebook
                        ?.let { book ->
                            resources.getString(
                                R.string.code_block_add_assistant_success_with_lorebook,
                                result.assistant.name,
                                book.name,
                                book.entries.size,
                            )
                        }
                        ?: resources.getString(
                            R.string.code_block_add_assistant_success,
                            result.assistant.name,
                        )
                    toaster.show(message = message, type = ToastType.Success)
                }

                fun commitImport(result: TavernCardImport) {
                    scope.launch {
                        runCatching {
                            // 助手 + 书 + 来源记录同一次原子写（§6.3；重复确认「继续」也走这里刷新 importedAt）
                            settingsStore.appendAssistantWithLorebook(result)
                        }.onSuccess { showSuccessToast(result) }
                            .onFailure { error ->
                                toaster.show(
                                    message = error.message
                                        ?: resources.getString(R.string.assistant_importer_import_failed),
                                    type = ToastType.Error,
                                )
                            }
                    }
                }

                Icon(
                    imageVector = HugeIcons.AiUser,
                    contentDescription = stringResource(id = R.string.code_block_add_assistant),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick {
                            scope.launch {
                                runCatching {
                                    val result = parseAssistantFromJsonText(
                                        context = context,
                                        jsonText = code,
                                    )
                                    val duplicate = settingsStore.findCardDuplicate(result.sourceKey)
                                    if (duplicate == null) {
                                        commitImport(result)
                                    } else {
                                        pendingDuplicate = result to DuplicateImportRecord(
                                            title = duplicate.title,
                                            importedAt = duplicate.importedAt,
                                        )
                                    }
                                }.onFailure { error ->
                                    toaster.show(
                                        message = error.message
                                            ?: resources.getString(R.string.assistant_importer_import_failed),
                                        type = ToastType.Error,
                                    )
                                }
                            }
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )

                pendingDuplicate?.let { (result, record) ->
                    CardDuplicateConfirmDialog(
                        record = record,
                        onConfirm = {
                            pendingDuplicate = null
                            commitImport(result)
                        },
                        onDismiss = { pendingDuplicate = null },
                    )
                }
            }

            if (createDocumentLauncher != null) {
                Icon(
                    imageVector = HugeIcons.Download04,
                    contentDescription = stringResource(id = R.string.chat_page_save),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick {
                            createDocumentLauncher.launch(codeBlockExportFileName(language))
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }

            Icon(
                imageVector = HugeIcons.Copy01,
                contentDescription = stringResource(id = R.string.code_block_copy),
                tint = iconTint,
                modifier = Modifier
                    .clip(appSkinRoundedShape(4f))
                    .onClick {
                        scope.launch {
                            clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("code", code)))
                        }
                    }
                    .padding(4.dp)
                    .size(iconSize)
            )

            if (canOpenFullscreen) {
                Icon(
                    imageVector = Lucide.Maximize2,
                    contentDescription = stringResource(id = R.string.code_block_fullscreen),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick { onOpenFullscreen() }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }

            val normalizedLanguage = language.lowercase()
            if (canInlinePreview) {
                Icon(
                    imageVector = if (previewMode) HugeIcons.Code else HugeIcons.View,
                    contentDescription = if (previewMode) "Code" else stringResource(id = R.string.code_block_preview),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick {
                            onTogglePreviewMode()
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }

            if (completeCodeBlock && normalizedLanguage in PREVIEWABLE_LANGUAGES) {
                Icon(
                    imageVector = HugeIcons.Eye,
                    contentDescription = stringResource(id = R.string.code_block_preview),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick {
                            val content = buildCodePreviewHtml(code = code, language = normalizedLanguage)
                            val contentId = WebViewContentCache.store(context.cacheDir, content)
                            navController.navigate(Screen.WebView(contentId = contentId))
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }
        }
    }
}

@Composable
private fun CodeBlockPreview(
    code: String,
    language: String,
    allowExternalResources: Boolean,
    onViewChanged: (android.webkit.WebView?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = rememberCurrentCardTheme()
    val capDp = (LocalConfiguration.current.screenHeightDp * 0.65f).toInt().coerceIn(48, 800)
    var heightDp by remember(code, language) { mutableIntStateOf(200) }
    var cardRef by remember(code, language, allowExternalResources) { mutableStateOf<CardWebView?>(null) }
    var crashed by remember(code, language, allowExternalResources) { mutableStateOf(false) }
    var retryNonce by remember(code, language, allowExternalResources) { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(cardRef, crashed) {
        onViewChanged(cardRef?.takeUnless { crashed || it.isDestroyed }?.view)
        onDispose { onViewChanged(null) }
    }
    DisposableEffect(lifecycleOwner, cardRef) {
        val card = cardRef
        if (card == null || card.isDestroyed) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> card.pause()
                    Lifecycle.Event.ON_RESUME -> card.resume()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    if (crashed) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = appSkinRoundedShape(4f),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.webview_render_process_reset),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = {
                        crashed = false
                        retryNonce++
                    },
                ) {
                    Text(stringResource(R.string.webview_reload_button))
                }
            }
        }
    } else {
        key(retryNonce, code, language, allowExternalResources) {
            AndroidView(
                modifier = modifier
                    .height(heightDp.coerceIn(48, capDp).dp)
                    .clip(appSkinRoundedShape(4f)),
                factory = { viewContext ->
                    FrameLayout(viewContext).apply {
                        val card = CardWebView(
                            context = viewContext,
                            rawHtml = code,
                            initialTheme = theme,
                            allowExternalResources = allowExternalResources,
                            sourceLanguage = language,
                        )
                        cardRef = card
                        card.onResize = { reported ->
                            heightDp = reported
                        }
                        card.onCrash = {
                            if (cardRef === card) cardRef = null
                            crashed = true
                        }
                        if (card.isDestroyed) {
                            cardRef = null
                            crashed = true
                        } else {
                            addView(card.view, FrameLayout.LayoutParams(-1, -1))
                        }
                    }
                },
                update = {
                    cardRef?.takeIf { !it.isDestroyed }?.let { card ->
                        card.heightCapped = heightDp >= capDp
                        card.loadCard(
                            rawHtml = code,
                            theme = theme,
                            allowExternalResources = allowExternalResources,
                            sourceLanguage = language,
                        )
                    }
                },
                onRelease = { view ->
                    (view as? ViewGroup)?.removeAllViews()
                    cardRef?.dispose()
                    cardRef = null
                },
            )
        }
    }
}

private fun codeBlockExportFileName(language: String): String {
    val extension = when (language.lowercase()) {
        "kotlin" -> "kt"
        "java" -> "java"
        "python" -> "py"
        "javascript" -> "js"
        "typescript" -> "ts"
        "cpp", "c++" -> "cpp"
        "c" -> "c"
        "html" -> "html"
        "css" -> "css"
        "xml" -> "xml"
        "json" -> "json"
        "yaml", "yml" -> "yml"
        "markdown", "md" -> "md"
        "sql" -> "sql"
        "sh", "bash" -> "sh"
        "svg" -> "svg"
        else -> "txt"
    }
    return "code_${Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())}.$extension"
}

private fun buildCodePreviewHtml(code: String, language: String): String {
    return if (language == "svg") {
        """<!DOCTYPE html><html><head>$APP_SKIN_HTML_META</head><body style="margin:0;display:flex;justify-content:center;align-items:center;min-height:100vh;">$code</body></html>"""
    } else {
        code
    }
}

/**
 * 超过这个字符数就不再逐键做全文高亮。
 *
 * 自定义 JS（搜索脚本）/ JSON 请求体可能有上千行；每次按键把全文重新 token 化
 * 会阻塞主线程，输入直接卡死甚至 ANR（上游 #2436）。20k 字符约 500–600 行 JS，
 * 短脚本与普通代码块不受影响；超长文本退化为等宽纯文本，仍可正常编辑。
 */
internal const val CODE_HIGHLIGHT_MAX_CHARS = 20_000

/** 只对非空且不超过上限的文本做高亮；纯函数，便于 JVM 单测钉住边界。 */
internal fun shouldHighlightCode(textLength: Int): Boolean =
    textLength in 1..CODE_HIGHLIGHT_MAX_CHARS

class HighlightCodeVisualTransformation(
    val language: String,
    val highlighter: CodeHighlighter,
    val darkMode: Boolean
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // 超长文本直接原样返回：省掉整段高亮，也避免 TransformedText 缓存再复制一份。
        if (!shouldHighlightCode(text.text.length)) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val annotatedString = try {
            val colorPalette = if (darkMode) HighlightTextColorPalette.AtomOneDark else HighlightTextColorPalette.AtomOneLight
            if (text.text.isEmpty()) {
                AnnotatedString("")
            } else {
                highlighter.highlightToAnnotatedString(text.text, language, colorPalette)
            }
        } catch (e: Exception) {
            AnnotatedString(text.text)
        }

        return TransformedText(
            text = annotatedString,
            offsetMapping = OffsetMapping.Identity
        )
    }
}
