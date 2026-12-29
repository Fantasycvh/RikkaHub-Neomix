package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.content.FileProvider
import java.io.File
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.tikz.TikzDiagramDetector
import app.androidrik.rikkahub.ui.components.table.DataTable
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.context.LocalSettings
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import app.androidrik.rikkahub.ui.context.LocalWorkspaceId
import app.androidrik.rikkahub.ui.modifier.onClick
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalChatTextGradient
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.toBrush
import app.androidrik.rikkahub.data.model.AppearanceGradient
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.bettertext.latex.LatexBlock
import me.rerere.bettertext.latex.LatexInline
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownComponents
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.MarkdownTheme
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.plainText
import me.rerere.bettertext.markdown.rememberMarkdownRenderDocument
import me.rerere.bettertext.markdown.MarkdownRenderDocument
import me.rerere.bettertext.markdown.MarkdownRenderUnit
import me.rerere.bettertext.text.BetterInline
import me.rerere.bettertext.text.ComposableInline
import me.rerere.bettertext.text.InlineAlign
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Download04
import org.koin.compose.koinInject
import kotlin.math.max
import kotlin.time.Clock
import me.rerere.bettertext.markdown.Markdown as BetterMarkdown

/**
 * 用 Material 3 主题渲染 Markdown：解析、排版、选择交给 BetterText。
 *
 * 与旧渲染链的区别：行内公式是 `LatexInline`（KaTeX 行内折行、基线对齐、行高随内容增高），
 * 自定义行内组件是 `ComposableInline`/`DrawnInline`，不再使用 Compose `InlineTextContent` 的固定占位符。
 *
 * @param streaming 内容还在生成时为 true，末尾没写完的语法（如 `**加粗`、`$\frac{`）会被补全或隐藏
 */
@Composable
fun MarkdownBlock(
    content: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    onClickCitation: (String) -> Unit = {},
    streaming: Boolean = false,
    textGradient: AppearanceGradient? = LocalChatTextGradient.current,
    // Scope parser state by message + original text-part identity, independent of its content.
    documentKey: Any? = null,
    renderUnit: MarkdownRenderUnit? = null,
    renderDocument: MarkdownRenderDocument? = null,
    /** 流式新块淡入（方向 F）：仅生成中的文档路径启用，静态/历史路径保持 false */
    blockFadeIn: Boolean = false,
    preprocessKey: Any? = null,
    preprocess: ((String) -> String)? = null,
) {
    val displaySetting = LocalSettings.current.displaySetting
    val enableLatexRendering = displaySetting.enableLatexRendering
    val fontSize = LocalTextStyle.current.merge(style).fontSize
    val density = LocalDensity.current
    val context = LocalContext.current
    val currentOnClickCitation by rememberUpdatedState(onClickCitation)
    val workspaceId = LocalWorkspaceId.current
    // 只在消息确实绑定了工作区时才取仓库，避免无 Koin 的预览环境在组合期抛异常
    val workspaceRepository: WorkspaceRepository? = if (workspaceId != null) koinInject() else null
    val baseUriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    // `sandbox:/workspace/...` 是模型输出里指向工作区文件的链接；Web/未绑定工作区时回退为复制路径，
    // 其余链接保持 BetterText 的默认打开行为。
    val sandboxUriHandler = remember(workspaceId, workspaceRepository, baseUriHandler, context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val parsed = runCatching { uri.toUri() }.getOrNull()
                if (parsed?.scheme?.equals("sandbox", ignoreCase = true) != true) {
                    baseUriHandler.openUri(uri)
                    return
                }
                val path = parsed.path?.takeIf { it.isNotBlank() } ?: return

                fun copyPath(message: String) {
                    runCatching {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("workspace-path", path))
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }

                if (workspaceId == null || workspaceRepository == null) {
                    copyPath("未绑定工作区，已复制文件路径")
                    return
                }
                val repository = workspaceRepository
                scope.launch {
                    val file = repository.resolveAbsoluteFile(workspaceId, path)
                    if (file == null) {
                        copyPath("工作区中未找到该文件，已复制路径")
                        return@launch
                    }
                    val opened = runCatching {
                        // file_paths.xml 只暴露 cache 等白名单目录，工作区文件先复制到缓存再交给外部应用
                        val cacheFile = withContext(Dispatchers.IO) {
                            File(context.cacheDir, "workspace-links")
                                .apply { mkdirs() }
                                .resolve("${file.absolutePath.hashCode()}-${file.name}")
                                .also { file.copyTo(it, overwrite = true) }
                        }
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            cacheFile,
                        )
                        val mime = MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, null))
                    }
                    if (opened.isFailure) {
                        Toast.makeText(context, "无法打开该文件", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val defaultTheme = remember(fontSize, colorScheme, isDark) { markdownTheme(fontSize, colorScheme, isDark) }
    val theme = remember(defaultTheme, fontSize, density) {
        defaultTheme.copy(
            inlineCode = defaultTheme.inlineCode.copy(
                fontFamily = JetbrainsMono,
                fontFeatureSettings = CODE_FONT_FEATURES,
            ),
            // 段落间距跟随字号，调整字体大小时保持比例
            blockSpacing = if (fontSize.isSp) with(density) { fontSize.toDp() } else defaultTheme.blockSpacing,
        )
    }

    val exporting = LocalExportContext.current
    var inspectedFootnote by remember { mutableStateOf<MarkdownBlock.FootnoteItem?>(null) }
    val footnoteLookup = remember { arrayOf<(String) -> MarkdownBlock.FootnoteItem?>({ null }) }
    val components = remember(enableLatexRendering, exporting, streaming) {
        MarkdownComponents(
            callout = { block, title, body -> CalloutBlock(block, title, body) },
            customContainer = { block, title, body -> StructuredContainerBlock(block, title, body) },
            codeBlock = { block ->
                val lang = block.language?.lowercase()
                if (lang in TREE_FENCE_LANGUAGES) {
                    FileTreeBlock(
                        code = block.code,
                        language = block.language ?: "tree",
                        completeCodeBlock = block.closed,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    HighlightCodeBlock(
                        code = block.code,
                        language = block.language ?: "plaintext",
                        modifier = Modifier.fillMaxWidth(),
                        completeCodeBlock = block.closed,
                    )
                }
            },
            image = { image, _ ->
                ZoomableAsyncImage(
                    model = rememberBetterWorkspaceImageUrl(image.url),
                    contentDescription = image.alt,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(8f))
                        .widthIn(min = 120.dp)
                        .heightIn(min = 120.dp),
                )
            },
            // 禁用 LaTeX 渲染时不注册公式组件，公式以等宽字体显示源码
            mathBlock = if (enableLatexRendering) {
                { formula -> FormulaBlock(latex = formula, modifier = Modifier.fillMaxWidth()) }
            } else {
                null
            },
            table = { table -> TableCard(table, streaming) },
            // The default non-interactive renderer emits both summary and children.
            details = if (exporting) null else MarkdownDefaults.components.details,
            footnotes = { block, onBackClick, highlightedId ->
                FootnotesSection(block = block, onBackClick = onBackClick, highlightedId = highlightedId)
            },
            onOpenFootnote = { stub ->
                inspectedFootnote = footnoteLookup[0](stub.id) ?: stub
            },
            spoilerAlwaysRevealed = exporting,
            inlineMath = if (enableLatexRendering) {
                { formula -> LatexInline.cached(formula, context) }
            } else {
                null
            },
            inlineLink = { link -> citationWidget(link) { currentOnClickCitation(it) } },
        )
    }

    val merged = LocalTextStyle.current.merge(style)
    val solid = merged.copy(color = merged.color.takeOrElse { LocalContentColor.current })
    val brush = remember(textGradient) { textGradient?.toBrush() }
    val resolved = if (brush != null) solid.copy(brush = brush) else solid
    // 插槽里的组件（代码块、表格工具栏等）用 Material 的 Text，让它们也拿到正文样式
    // 块淡入时长跟随皮肤 motion token（库内不引 app token，由这里传标准档）
    val blockFadeInDurationMs = LocalMotionTokens.current.standardMs
    CompositionLocalProvider(LocalUriHandler provides sandboxUriHandler) {
        ProvideTextStyle(resolved) {
            key(documentKey) {
                if (renderUnit != null) {
                    val unitDoc = renderDocument
                    footnoteLookup[0] = { id ->
                        unitDoc?.document?.blocks
                            ?.filterIsInstance<MarkdownBlock.Footnotes>()
                            ?.flatMap { it.items }
                            ?.find { it.id == id }
                    }
                    BetterMarkdown(
                        unit = renderUnit,
                        modifier = modifier.padding(horizontal = 4.dp),
                        style = resolved,
                        theme = theme,
                        components = components,
                    )
                } else {
                    // 渲染前两步归一化（顺序敏感：LatexEnvironments → normalizeDisplayMath）与视觉正则一同迁到后台解析线程执行
                    val document = renderDocument ?: rememberMarkdownRenderDocument(
                        content = content,
                        streaming = streaming,
                        preprocessKey = preprocessKey,
                        preprocess = { raw ->
                            val transformed = preprocess?.invoke(raw) ?: raw
                            normalizeMarkdownForDisplay(transformed)
                        },
                    )
                    footnoteLookup[0] = { id ->
                        document.document.blocks
                            .filterIsInstance<MarkdownBlock.Footnotes>()
                            .flatMap { it.items }
                            .find { it.id == id }
                    }
                    BetterMarkdown(
                        document = document.document,
                        modifier = modifier.padding(horizontal = 4.dp),
                        style = resolved,
                        theme = theme,
                        components = components,
                        blockFadeIn = blockFadeIn,
                        blockFadeInDurationMillis = blockFadeInDurationMs,
                    )
                }
            }
        }
        inspectedFootnote?.let { item ->
            FootnoteDetailSheet(
                item = item,
                style = resolved,
                theme = theme,
                components = components,
                onDismiss = { inspectedFootnote = null },
            )
        }
    }
}

private val TREE_FENCE_LANGUAGES = setOf("tree", "filetree", "file-tree")

internal fun normalizeMarkdownForDisplay(content: String) = normalizeDisplayMath(LatexEnvironments.normalize(content))

/**
 * 块级公式：TikZ 图块继续走原来的 TikzJax，普通公式用 BetterText 的 KaTeX 排版（超宽横向滚动）。
 * 两条路径都支持长按复制源码（[formulaSourceCopy]）。
 */
@Composable
private fun FormulaBlock(latex: String, modifier: Modifier = Modifier) {
    val formula = stripFormulaWrappers(latex)
    val copyModifier = Modifier.formulaSourceCopy(source = blockFormulaSource(formula))
    // T1：图表公式必须在此分流，绝不能落到 KaTeX（未渲染的 TikZ 环境会显示成红字错误）。
    if (isDiagramFormula(formula)) {
        val context = LocalContext.current
        val clipboard = LocalClipboard.current
        val scope = rememberCoroutineScope()
        val copiedMessage = androidx.compose.ui.res.stringResource(R.string.markdown_formula_copied)
        val source = blockFormulaSource(formula)
        TikzJax(
            code = formula,
            modifier = modifier,
            onLongClick = {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("latex", source)))
                }
                Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
            },
        )
        return
    }
    val style = me.rerere.bettertext.markdown.LocalMarkdownTextStyle.current
    LatexBlock(
        latex = formula,
        modifier = modifier.padding(8.dp).then(copyModifier),
        fontSize = style.fontSize,
        color = style.color.takeOrElse { LocalContentColor.current },
    )
}

/**
 * 长按复制公式源码：渲染后的公式不在文本选择范围内，关掉 LaTeX 渲染反而能选中复制（上游 #2441）。
 * BetterText 交给组件的是公式正文，复制时补回块级定界符，粘回输入框可以重新渲染。
 *
 * 反馈沿用本文件沙箱链接那处的 Android Toast：这段 Markdown 的宿主不固定（悬浮面板、导出预览等），
 * 不能假设一定提供了 `LocalToaster`。
 */
@Composable
private fun Modifier.formulaSourceCopy(source: String): Modifier {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedMessage = androidx.compose.ui.res.stringResource(R.string.markdown_formula_copied)
    val longClickLabel = androidx.compose.ui.res.stringResource(R.string.markdown_formula_copy)
    return combinedClickable(
        onLongClickLabel = longClickLabel,
        onLongClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("latex", source)))
            }
            Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
        },
        onClick = {},
    )
}

/** 判定公式是否是需要 TikZ 渲染的图表代码（委托统一检测器 [TikzDiagramDetector]） */
private fun isDiagramFormula(latex: String): Boolean =
    TikzDiagramDetector.isDiagramCode(latex)

/** 去掉 Markdown 块公式的 $$ / \[...\] 外层包裹（TikZ 渲染需要裸环境） */
private fun stripFormulaWrappers(latex: String): String =
    TikzDiagramDetector.stripMathWrappers(latex)

/**
 * 绑定了工作区时, 把 Rootfs 绝对路径 (如 /workspace/out.png) 解析成宿主机上的文件路径;
 * 解析期间返回 null 显示占位图, 找不到文件时原样返回交给 Coil。
 *
 * Markdown 解析器会对 src 做百分号编码 (空格、中文等), 需取解码后的 path 并丢掉 query/fragment
 */
@Composable
private fun rememberBetterWorkspaceImageUrl(url: String): String? {
    val workspaceId = LocalWorkspaceId.current
    if (workspaceId == null || !url.startsWith("/") || url.startsWith("//")) return url
    val path = remember(url) { url.toUri().path } ?: return url
    val workspaceRepository: WorkspaceRepository = koinInject()
    val resolved by produceState<String?>(initialValue = null, workspaceId, path) {
        value = workspaceRepository.resolveAbsoluteFile(workspaceId, path)?.absolutePath ?: url
    }
    return resolved
}

// 搜索引用在正文里写作 [citation,域名](引用id)，渲染成可点击的角标
private fun citationWidget(link: MarkdownInline.Link, onClick: (String) -> Unit): BetterInline? {
    val text = link.children.plainText()
    if (!text.startsWith("citation,")) return null
    val domain = text.substringAfter("citation,")
    val id = link.destination
    if (id.length != 6) {
        // id 不合法的引用没法跳转，不显示
        return ComposableInline {}
    }
    return ComposableInline(align = InlineAlign.Center) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onClick(id.trim()) }
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = domain,
                style = TextStyle(
                    fontSize = appSkinTextSize(10.sp),
                    lineHeight = appSkinTextSize(10.sp),
                    fontFamily = JetbrainsMono,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
    }
}

/** Material 3 的 Markdown 主题：标题字号按正文字号等比放大 */
private fun markdownTheme(
    fontSize: androidx.compose.ui.unit.TextUnit,
    colorScheme: androidx.compose.material3.ColorScheme,
    isDark: Boolean = false,
): MarkdownTheme {
    val headingFontSize = if (fontSize.isSp) fontSize else 16.sp
    return MarkdownTheme(
        headings = HeadingScales.map { scale ->
            TextStyle(
                fontWeight = FontWeight.Bold,
                fontSize = headingFontSize * scale,
                lineHeight = headingFontSize * (scale * 1.25f),
            )
        },
        link = SpanStyle(color = colorScheme.primary, textDecoration = TextDecoration.Underline),
        inlineCode = SpanStyle(
            color = colorScheme.primary,
            fontFamily = JetbrainsMono,
            fontSize = 0.9.em,
        ),
        blockSpacing = 12.dp,
        markerColor = colorScheme.primary,
        quoteColor = colorScheme.tertiary,
        dividerColor = colorScheme.outlineVariant,
        highlight = SpanStyle(
            background = if (isDark) Color(0x47FFD54F) else Color(0x5CEFE055),
            color = colorScheme.onSurface,
        ),
        kbdBackground = colorScheme.surfaceContainerHighest,
        kbdBorder = colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.45f),
        spoilerMaskColor = colorScheme.onSurface.copy(alpha = if (isDark) 0.85f else 0.82f),
        spoilerRevealedBackground = colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.45f),
    )
}

private object MarkdownDefaults {
    val components = MarkdownComponents(
        details = { block, summary, content -> Details(block, summary, content) },
    )
}

private val HeadingScales = floatArrayOf(1.5f, 1.375f, 1.25f, 1.125f, 1f, 0.875f)

/** 根据 open 属性初始化折叠状态，正文更新时保留用户的展开选择。 */
@Composable
private fun Details(
    block: MarkdownBlock.Details,
    summary: @Composable () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 流式输出中 open 属性可能后到；只在它变化时重新初始化状态。
    var expanded by rememberSaveable(block.open) { mutableStateOf(block.open) }
    val rotation by animateFloatAsState(if (expanded) 90f else 0f)
    Column(modifier.testTag("markdown-details")) {
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = HugeIcons.ArrowRight01,
                contentDescription = null,
                modifier = Modifier.size(18.dp).rotate(rotation),
            )
            Column(Modifier.weight(1f, fill = false)) {
                if (block.summary.isEmpty()) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(R.string.markdown_details_default),
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    summary()
                }
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 22.dp, top = 6.dp)) {
                content()
            }
        }
    }
}

/** 表格卡片（工具栏 + 表格），工具栏提供复制 Markdown / 导出 CSV。 */
@Composable
private fun TableCard(table: MarkdownBlock.Table, streaming: Boolean) {
    val columnCount = max(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (columnCount == 0) return
    if (LocalExportContext.current) {
        ExportTable(table, columnCount)
        return
    }

    val headers: List<@Composable () -> Unit> = remember(table) {
        table.header.mapIndexed { index, cell ->
            @Composable {
                TableCellContent(
                    cell = cell,
                    columnAlign = table.alignments.getOrNull(index),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    val rows: List<List<@Composable () -> Unit>> = remember(table, columnCount) {
        table.rows.map { row ->
            List(columnCount) { index ->
                @Composable {
                    val cell = row.getOrNull(index)
                    if (cell != null) {
                        TableCellContent(
                            cell = cell,
                            columnAlign = table.alignments.getOrNull(index),
                            fontWeight = null,
                        )
                    }
                }
            }
        }
    }
    val columnAlignments = remember(table.alignments, columnCount) {
        List(columnCount) { index ->
            when (table.alignments.getOrNull(index)) {
                TextAlign.Center -> Alignment.Center
                TextAlign.End, TextAlign.Right -> Alignment.CenterEnd
                else -> Alignment.CenterStart
            }
        }
    }

    val clipboardManager = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val latestTable by rememberUpdatedState(table)
    var showFullscreenReader by remember { mutableStateOf(false) }

    // 浮窗/悬浮面板等无 Activity 宿主的组合环境没有 ActivityResultRegistryOwner，
    // rememberLauncherForActivityResult 会直接抛异常——此时隐藏「导出 CSV」入口（复制走 Clipboard 不受影响）
    val hasResultRegistryOwner = LocalActivityResultRegistryOwner.current != null
    val createDocumentLauncher = if (hasResultRegistryOwner) {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/csv")
        ) { uri ->
            uri?.let {
                val snapshot = latestTable
                scope.launch(Dispatchers.IO) {
                    try {
                        val csvBytes = buildMarkdownTableCsv(snapshot).toByteArray()
                        val output = context.contentResolver.openTruncatingOutputStream(it)
                            ?: error("Cannot open destination")
                        output.use { outputStream ->
                            outputStream.write(csvBytes)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.chat_page_export_save_failed, e.message ?: ""),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
        }
    } else {
        null
    }

    Column(
        modifier = Modifier
            .padding(vertical = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = androidx.compose.ui.res.stringResource(R.string.markdown_table_title),
                fontSize = appSkinTextSize(12.sp),
                lineHeight = appSkinTextSize(12.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val iconSize = 16.dp
                val iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)

                if (!streaming && columnCount >= 2 && table.rows.isNotEmpty()) {
                    var showChart by remember(table) { mutableStateOf(false) }
                    Icon(
                        imageVector = Lucide.ChartColumn,
                        contentDescription = androidx.compose.ui.res.stringResource(R.string.markdown_table_chart),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(appSkinRoundedShape(4f))
                            .onClick { showChart = true }.padding(4.dp).size(iconSize),
                    )
                    if (showChart) TableChartSheet(table) { showChart = false }
                }
                Icon(
                    imageVector = HugeIcons.Copy01,
                    contentDescription = "Copy",
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick {
                            val snapshot = latestTable
                            scope.launch {
                                // 懒计算 CSV，避免表格流式生成期每帧在主线程拼装整表字符串
                                val tableText = snapshot.source ?: withContext(Dispatchers.Default) {
                                    buildMarkdownTableCsv(snapshot)
                                }
                                clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("table", tableText)))
                            }
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )

                if (createDocumentLauncher != null) {
                    Icon(
                        imageVector = HugeIcons.Download04,
                        contentDescription = "Download",
                        tint = iconTint,
                        modifier = Modifier
                            .clip(appSkinRoundedShape(4f))
                            .onClick {
                                createDocumentLauncher.launch(
                                    "table_${
                                        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
                                    }.csv"
                                )
                            }
                            .padding(4.dp)
                            .size(iconSize)
                    )
                }

                Icon(
                    imageVector = Lucide.Maximize2,
                    contentDescription = androidx.compose.ui.res.stringResource(R.string.markdown_table_fullscreen),
                    tint = iconTint,
                    modifier = Modifier
                        .clip(appSkinRoundedShape(4f))
                        .onClick { showFullscreenReader = true }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }
        }
        DataTable(
            headers = headers,
            rows = rows,
            columnMinWidths = List(columnCount) { 80.dp },
            columnMaxWidths = List(columnCount) { 200.dp },
            columnAlignments = columnAlignments,
            outerBorder = null,
            shape = RectangleShape,
        )
    }

    if (showFullscreenReader) {
        TableFullscreenReaderDialog(
            table = latestTable,
            onExportCsv = createDocumentLauncher?.let { launcher ->
                {
                    launcher.launch(
                        "table_${Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())}.csv"
                    )
                }
            },
            onDismiss = { showFullscreenReader = false },
        )
    }
}

internal fun buildMarkdownTableCsv(table: MarkdownBlock.Table): String = buildTableCsv(
    headerCells = table.header.map { it.content.plainText() },
    rows = table.rows.map { row -> row.map { it.content.plainText() } },
)

@Composable
internal fun TableCellContent(
    cell: TableCell,
    columnAlign: TextAlign?,
    fontWeight: FontWeight?,
) {
    val columnStyle = TextStyle(
        fontWeight = fontWeight,
        textAlign = columnAlign ?: TextAlign.Unspecified,
    )
    // 单元格自己的样式优先于列的对齐方式和表头的字重
    MarkdownInlineContent(cell.content, style = columnStyle.merge(cell.style))
}

// 构建CSV内容，对包含逗号/引号/换行的字段进行转义
private fun buildTableCsv(headerCells: List<String>, rows: List<List<String>>): String {
    fun escape(field: String): String {
        return if (field.any { it == ',' || it == '"' || it == '\n' }) {
            "\"${field.replace("\"", "\"\"")}\""
        } else {
            field
        }
    }
    return buildString {
        appendLine(headerCells.joinToString(",") { escape(it) })
        rows.forEach { row ->
            appendLine(row.joinToString(",") { escape(it) })
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BetterMarkdownPreview() {
    MaterialTheme {
        CompositionLocalProvider(LocalSettings provides app.androidrik.rikkahub.data.datastore.Settings()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MarkdownBlock(
                    content = """
                        矩阵 ${'$'}\begin{pmatrix} a & b \\ c & d \end{pmatrix}${'$'} 的行列式是 ${'$'}ad - bc${'$'}。
                        连分数 ${'$'}\cfrac{1}{1 + \cfrac{1}{1 + x}}${'$'} 和 ${'$'}\sqrt{\begin{matrix} 1 \\ 2 \\ 3 \end{matrix}}${'$'} 会把所在的行撑高。
                    """.trimIndent()
                )
            }
        }
    }
}
