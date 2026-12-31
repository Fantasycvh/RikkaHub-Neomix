package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.ui.appSkinButtonShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book02
import me.rerere.hugeicons.stroke.Book04
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Video01
import me.rerere.hugeicons.stroke.Wrench01
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.export.readableExportParts
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isEmptyUIMessage
import app.androidrik.ai.ui.semanticRole
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.export.buildConversationExportBaseName
import app.androidrik.rikkahub.data.export.buildConversationImagePageFileName
import app.androidrik.rikkahub.data.export.effectiveExportDisplayConfig
import app.androidrik.rikkahub.data.export.messageExportDisplayConfig
import app.androidrik.rikkahub.data.export.resolveExportMessageTimestamp
import app.androidrik.rikkahub.data.export.resolveExportModelLabel
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.ChatCardBlock
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.cards.preheatCardSnapshots
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.message.ChatMessageNarrationStep
import app.androidrik.rikkahub.ui.components.message.ChatMessageServerToolStep
import app.androidrik.rikkahub.ui.components.message.tools.ToolDisplayNameSpec
import app.androidrik.rikkahub.ui.components.message.tools.localizedToolDisplayName
import app.androidrik.rikkahub.ui.components.message.tools.resolveToolDisplayName
import app.androidrik.rikkahub.ui.components.message.MessagePartBlock
import app.androidrik.rikkahub.ui.components.message.ReadOnlyMessageStep
import app.androidrik.rikkahub.ui.components.message.ThinkingStep
import app.androidrik.rikkahub.ui.components.message.groupMessageParts
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.ui.AutoAIIcon
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.components.ui.ChainOfThought
import app.androidrik.rikkahub.ui.components.charts.ChartBlockContent
import app.androidrik.rikkahub.ui.components.ui.ChainOfThoughtScope
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.Navigator
import com.dokar.sonner.rememberToasterState
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.components.message.LocalBubbleTextureBitmaps
import app.androidrik.rikkahub.data.files.BubbleTextureStore
import app.androidrik.rikkahub.data.model.textureIds
import app.androidrik.rikkahub.ui.theme.resolveAppSkin
import app.androidrik.rikkahub.ui.theme.resolveChatAppearance
import app.androidrik.rikkahub.ui.theme.ChatAppearanceRegistry
import app.androidrik.rikkahub.ui.components.message.ChatBubbleSurface
import app.androidrik.rikkahub.ui.theme.ChatFontProvider
import app.androidrik.rikkahub.ui.theme.LocalChatFontFamily
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.rememberChatFontFamily
import app.androidrik.rikkahub.ui.theme.ChatMessageLayoutHost
import app.androidrik.rikkahub.ui.theme.LocalChatTextGradient
import app.androidrik.rikkahub.ui.components.message.chatBubbleBaseColor
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.rikkahub.ui.theme.adaptiveContentColor
import app.androidrik.rikkahub.utils.getActivity
import app.androidrik.rikkahub.utils.jsonPrimitiveOrNull
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import app.androidrik.rikkahub.utils.toLocalString
import app.androidrik.rikkahub.utils.tryExportImageFile
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

private const val TAG = "ChatExport"

/** PNG 导出分页捕获参数：单页高度（每页一张 PNG，一次分享多张；不受单 Bitmap 高度上限约束） */
private val PAGE_CAPTURE_HEIGHT_PX = 15_000

/** 页数上限（防异常输入导致页数爆炸；15000px/页 ≈ 300 万 px 内容） */
private const val MAX_EXPORT_PAGES = 200

/**
 * Computes contiguous `[start..endInclusive]` Y ranges for planned PNG pagination.
 * Keeping exact height per planned page avoids blank trailing space on the last planned page.
 */
internal fun computePlannedPageRanges(
    totalHeightPx: Int,
    pageHeightPx: Int = PAGE_CAPTURE_HEIGHT_PX,
    maxPages: Int = MAX_EXPORT_PAGES,
): List<IntRange> {
    val safeHeight = totalHeightPx.coerceAtLeast(1)
    val safePage = pageHeightPx.coerceAtLeast(1)
    val safeMax = maxPages.coerceAtLeast(1)
    require(safeHeight <= safeMax.toLong() * safePage) { "Image export exceeds $safeMax pages" }
    val result = mutableListOf<IntRange>()
    var offset = 0
    while (offset < safeHeight && result.size < safeMax) {
        val endExclusive = offset + minOf(safePage, safeHeight - offset)
        result += offset until endExclusive
        offset = endExclusive
    }
    return result
}

/**
 * Next vertical offset right after [plannedRanges] so overflow capture continues seamlessly
 * without leaving an uncaptured vertical gap.
 */
internal fun nextOverflowStartOffset(plannedRanges: List<IntRange>): Int =
    plannedRanges.lastOrNull()?.let { it.last + 1 } ?: 0

/**
 * Returns null when [bitmap] is entirely uniform background; otherwise crops excess uniform
 * trailing background rows (keeping [paddingPx]) so overflow pages don't carry huge white tails.
 */
private fun trimTrailingBlankRows(bitmap: Bitmap, paddingPx: Int = 32): Bitmap? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val row = IntArray(w)
    bitmap.getPixels(row, 0, w, 0, h - 1, w, 1)
    val bg = row[0]
    for (x in 1 until w) {
        if (row[x] != bg) return bitmap
    }
    var lastContentRow = -1
    for (y in h - 2 downTo 0) {
        bitmap.getPixels(row, 0, w, 0, y, w, 1)
        for (x in 0 until w) {
            if (row[x] != bg) {
                lastContentRow = y
                break
            }
        }
        if (lastContentRow >= 0) break
    }
    if (lastContentRow < 0) return null
    val targetHeight = (lastContentRow + 1 + paddingPx.coerceAtLeast(0)).coerceAtMost(h)
    if (targetHeight >= h) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, w, targetHeight).also {
        bitmap.recycle()
    }
}

// The offscreen bitmap cache is shared. Another export must not clear it between pages.
private val imageExportMutex = Mutex()

internal suspend fun exportToImage(
    context: Context,
    scope: CoroutineScope,
    density: Density,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
    options: ImageExportOptions = ImageExportOptions()
): List<ExportedFile> = imageExportMutex.withLock {
    try {
        captureImagePages(context, scope, density, conversation, messages, settings, options)
    } finally {
        // Includes cancellation during preheat or the first height measurement.
        CardExportSnapshots.clear()
    }
}

private suspend fun captureImagePages(
    context: Context,
    scope: CoroutineScope,
    density: Density,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
    options: ImageExportOptions,
): List<ExportedFile> {
    val baseName = buildConversationExportBaseName(conversation.title)
    val composer = BitmapComposer(scope)
    val activity = context.getActivity()
        // 原先此处只弹 Toast 后 **静默 return** —— 调用方随即报「已导出」并触发续作，
        // 又一处假成功。改为抛错，由调用方统一走失败分支。
        ?: error("Failed to get activity for image export")

    val widthDp = 540.dp
    val exportWidthPx = with(density) { widthDp.roundToPx() }.coerceAtLeast(320)

    // PNG 是逐页捕获：动态 html-card 与非纯 SVG 必须在捕获前离屏预渲染为位图快照
    // （单卡超时回退摘要占位，design §8.5）；图表卡片同步使用与 Compose 版心一致的宽度。
    val cardConfig = resolveCardRenderConfig(
        displaySetting = settings.displaySetting,
        assistant = settings.assistants.find { it.id == conversation.assistantId },
    )
    val charts = chartSnapshots(activity, messages, cardConfig, settings.assistants, widthPx = exportWidthPx)
    val textPieces = withContext(Dispatchers.Default) { planImageExportText(messages, cardConfig) }
    val snapshotRequests = withContext(Dispatchers.Default) { imageSnapshotRequests(textPieces, cardConfig) }
    if (snapshotRequests.isNotEmpty()) {
        CardExportSnapshots.clear()
        preheatCardSnapshots(
            context = context,
            activity = activity,
            requests = snapshotRequests,
            widthPx = exportWidthPx,
        )
    }

    // 会话所属助手名（自定义文案的 {assistant} 占位符）：逐页捕获共用同一份
    val assistantName = settings.assistants
        .find { it.id == conversation.assistantId }
        ?.name
        ?.takeIf { it.isNotBlank() }
    // 会话级覆盖优先，否则跟随全局（三个导出器共用同一决策点）；
    // 逐条消息再叠「消息级覆盖」（三级：消息 > 会话 > 全局），由 ExportedChatMessage 取用
    val displayConfig = effectiveExportDisplayConfig(
        conversationOverride = conversation.exportDisplayConfig,
        global = settings.exportDisplayConfig,
    )
    val resolvedAppearance = resolveChatAppearance(settings.displaySetting, ChatAppearanceRegistry.shared.presets.value)
    val textureIds = resolvedAppearance.userBubble.textureIds() + resolvedAppearance.assistantBubble.textureIds() +
        resolveAppSkin(settings.displaySetting).skin.textureIds()
    val textureBitmaps = withContext(Dispatchers.IO) {
        val store = BubbleTextureStore(context)
        textureIds.mapNotNull { id -> store.load(id)?.let { id to it } }.toMap()
    }
    val exportContent: @Composable () -> Unit = {
        CompositionLocalProvider(
            LocalSettings provides settings,
            LocalBubbleTextureBitmaps provides textureBitmaps,
            LocalChartSnapshots provides charts,
        ) {
            ExportedChatImage(
                textPieces = textPieces,
                conversation = conversation,
                messages = messages,
                assistantName = assistantName,
                displayConfig = displayConfig,
                messageOverrides = conversation.exportDisplayOverrides,
                options = options
            )
        }
    }

    // 长对话高度可能超过单 Bitmap 硬件上限（16384~32768px）——分页每页一张 PNG，
    // 一次分享全部（ACTION_SEND_MULTIPLE）。UNSPECIFIED 测量（无高度约束）得到内容
    // 真实全高，按页高切页；最后一页取剩余高度（自然不产空白页）。
    val totalHeightPx = composer.measureContentHeight(
        activity = activity,
        width = widthDp,
        screenDensity = density,
        content = exportContent,
    )
    val plannedRanges = computePlannedPageRanges(totalHeightPx)
    val pageCount = plannedRanges.size

    suspend fun persistPage(bitmap: Bitmap, name: String): ExportedFile {
        val exported = try {
            writeExportStream(displayName = name, mimeType = "image/png") { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 90, output)) { "PNG compression failed" }
            }
        } finally {
            bitmap.recycle()
        }
        val savedToGallery = withContext(Dispatchers.IO) {
            context.tryExportImageFile(activity, exported.file, name)
        }
        if (!savedToGallery) {
            Log.w(TAG, "Failed to save image page $name to gallery")
        }
        return exported
    }

    val files = mutableListOf<ExportedFile>()
    try {
        plannedRanges.forEachIndexed { pageIndex, range ->
            val offsetPx = range.first
            val pageHeightPx = (range.last - range.first + 1).coerceAtLeast(1)
            val pageBitmap = composer.composableToBitmapPage(
                activity = activity,
                width = widthDp,
                pageHeight = density.run { pageHeightPx.toDp() },
                offset = density.run { offsetPx.toDp() },
                screenDensity = density,
                content = exportContent,
            )
            val name = buildConversationImagePageFileName(baseName, pageIndex + 1, pageCount)
            files += persistPage(pageBitmap, name)
        }

        // 兜底补页：从规划末页下沿紧邻偏移开始捕获，避免高度增长时出现整段空洞。
        var overflowOffsetPx = nextOverflowStartOffset(plannedRanges)
        while (true) {
            val overflowRaw = composer.composableToBitmapPage(
                activity = activity,
                width = widthDp,
                pageHeight = density.run { PAGE_CAPTURE_HEIGHT_PX.toDp() },
                offset = density.run { overflowOffsetPx.toDp() },
                screenDensity = density,
                content = exportContent,
            )
            val trimmed = trimTrailingBlankRows(overflowRaw)
            if (trimmed == null) {
                overflowRaw.recycle()
                break
            }
            if (files.size >= MAX_EXPORT_PAGES) {
                trimmed.recycle()
                error("Image export exceeds $MAX_EXPORT_PAGES pages")
            }
            val nextPageNumber = files.size + 1
            val name = buildConversationImagePageFileName(baseName, nextPageNumber, nextPageNumber)
            files += persistPage(trimmed, name)
            overflowOffsetPx += PAGE_CAPTURE_HEIGHT_PX
        }

        if (files.isEmpty()) error("No pages rendered")

        return files
    } catch (e: CancellationException) {
        // 取消必须向上传播（调用方据此区分"用户返回"与"导出失败"）
        throw e
    } catch (e: Exception) {
        // **不再吞异常**：写盘/渲染失败必须冒泡，否则卡片会误报「已导出」（设计稿 §1.2 ①）
        Log.e(TAG, "exportToImage failed", e)
        throw e
    }
}

data class ImageExportOptions(val expandReasoning: Boolean = false)

@Composable
internal fun ExportedChatImage(
    textPieces: Map<String, List<MessagePiece>>,
    conversation: Conversation,
    messages: List<UIMessage>,
    assistantName: String? = null,
    /** 生效的导出显示配置（会话覆盖优先，否则全局；解析点在 [exportToImage]）。 */
    displayConfig: ExportDisplayConfig,
    /** 按消息覆盖（messageId → config）；逐条消息优先于 [displayConfig]。 */
    messageOverrides: Map<String, ExportDisplayConfig> = emptyMap(),
    options: ImageExportOptions = ImageExportOptions()
) {
    val settings = LocalSettings.current
    val navBackStack = remember { mutableStateListOf<NavKey>() }
    val navigator = Navigator(navBackStack)
    val toasterState = rememberToasterState()
    RikkahubTheme {
        CompositionLocalProvider(
            LocalNavController provides navigator,
            LocalToaster provides toasterState
        ) {
            Surface(
                modifier = Modifier.width(540.dp) // like 1080p but with density independence
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = conversation.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                            )
                            Text(
                                text = LocalDateTime.now().toLocalString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        // Use painterResource for the logo
                        val painter = painterResource(id = R.mipmap.ic_launcher_foreground)
                        Image(
                            painter = painter,
                            contentDescription = "Logo",
                            modifier = Modifier.size(60.dp)
                        )
                    }

                    // Messages: 字体只解析一次，所有消息共用（与聊天页 ChatFontProvider 一致）
                    ChatFontProvider(displaySetting = settings.displaySetting) {
                        messages.forEachIndexed { index, message ->
                            ExportedChatMessage(
                                textPieces = textPieces,
                                message = message,
                                assistantName = assistantName,
                                displayConfig = displayConfig,
                                messageOverrides = messageOverrides,
                                options = options,
                                prevMessage = messages.getOrNull(index - 1)
                            )
                        }
                    }

                    // Watermark
                    Column {
                        Text(
                            text = stringResource(R.string.export_image_warning),
                            fontSize = appSkinTextSize(10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ExportedChatMessage(
    textPieces: Map<String, List<MessagePiece>>,
    message: UIMessage,
    prevMessage: UIMessage? = null,
    assistantName: String? = null,
    displayConfig: ExportDisplayConfig,
    messageOverrides: Map<String, ExportDisplayConfig> = emptyMap(),
    options: ImageExportOptions = ImageExportOptions()
) {
    if (message.parts.isEmptyUIMessage()) return
    val context = LocalContext.current
    val settings = LocalSettings.current
    val appearance = rememberChatAppearance(settings.displaySetting)
    // 整张图外层已有 ChatFontProvider，直接取已解析的聊天字体，避免每条消息重复加载字体文件
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings.displaySetting)
    // 导出标签统一走三级优先级的生效配置（消息 > 会话 > 全局；PNG / Markdown / HTML 同一份解析，
    // 见 data/export/ExportDisplayLabel.kt）。图标种子与显示文案**分开**：自定义文案不能拿去选图标。
    val messageDisplayConfig = messageExportDisplayConfig(
        base = displayConfig,
        messageOverride = messageOverrides[message.id.toString()],
    )
    val exportLabel = remember(message, settings.providers, messageDisplayConfig, assistantName) {
        resolveExportModelLabel(
            message = message,
            providers = settings.providers,
            config = messageDisplayConfig,
            assistantName = assistantName,
        )
    }
    // 消息时间戳（#2368）：全角色生效，同一份三级决议的 config（Markdown / HTML / PNG 统一）
    val messageTimestamp = remember(message, messageDisplayConfig) {
        resolveExportMessageTimestamp(message, messageDisplayConfig)
    }
    val showModelLabel = message.semanticRole == MessageRole.ASSISTANT &&
        ((prevMessage?.semanticRole == MessageRole.USER && exportLabel.label.isNotBlank()) || message.groupSpeakerId != null)
    // 导出完整展示显式步骤；与聊天页共用正文归属规则，不根据工具位置猜测过程解说。
    val groupedParts = remember(message.parts, message.annotations, message.role) {
        message.readableExportParts().groupMessageParts(role = message.role)
    }
    val messageContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .widthIn(max = (540 * 0.9).dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = if (message.semanticRole == MessageRole.USER && appearance.layout.userAlignEnd) Alignment.End else Alignment.Start
        ) {
            groupedParts.forEach { block ->
                when (block) {
                    is MessagePartBlock.ThinkingBlock -> {
                        if (block.steps.isNotEmpty()) {
                            ChainOfThought(
                                steps = block.steps,
                                collapsedVisibleCount = block.steps.size
                            ) { step ->
                                when (step) {
                                    is ThinkingStep.ReasoningStep -> {
                                        ExportedReasoningStep(
                                            reasoning = step.reasoning,
                                            expanded = options.expandReasoning,
                                            fontFamily = chatFontFamily,
                                            fontSizeRatio = appearance.typography.sizeRatio,
                                        )
                                    }

                                    is ThinkingStep.ToolStep -> {
                                        ExportedToolStep(
                                            tool = step.tool
                                        )
                                    }

                                    // ServerTool 已从正文常驻状态条移进思考链（本仓无 isFinished/FAILED）
                                    is ThinkingStep.ServerToolStep -> {
                                        ChatMessageServerToolStep(tool = step.tool)
                                    }

                                    // 过程解说：导出图里也是一行可读的说明
                                    is ThinkingStep.NarrationStep -> {
                                        ChatMessageNarrationStep(text = step.text)
                                    }
                                }
                            }
                        }
                    }

                    is MessagePartBlock.ChartBlock -> {
                        val chart = LocalChartSnapshots.current[block.tool.input]
                            ?.takeIf { message.allowsSpeakerCharts(settings.assistants) }
                        if (chart != null) {
                            Image(
                                bitmap = chart,
                                contentDescription = stringResource(R.string.chart_mode_chart),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            ChartBlockContent(rawArguments = block.tool.input)
                        }
                    }

                    is MessagePartBlock.ContentBlock -> {
                        when (val part = block.part) {
                            is UIMessagePart.Text -> {
                                if (part.text.isNotBlank()) {
                                    val user = message.semanticRole == MessageRole.USER
                                    val baseColor = chatBubbleBaseColor(user)
                                    ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = chatFontFamily,
                                        fontSize = MaterialTheme.typography.bodyMedium.fontSize * appearance.typography.sizeRatio,
                                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * appearance.typography.sizeRatio,
                                    )) {
                                        ChatBubbleSurface(
                                            style = if (user) appearance.userBubble else appearance.assistantBubble,
                                            defaultColor = baseColor,
                                            defaultContentColor = if (user) adaptiveContentColor(baseColor) else MaterialTheme.colorScheme.onSurface,
                                            padWhenHidden = user,
                                            tailAtEnd = user == appearance.layout.userAlignEnd,
                                        ) {
                                            ExportedTextPieces(message, textPieces.getValue(part.text))
                                        }
                                    }
                                }
                            }

                            is UIMessagePart.Image -> {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(context.normalizeLocalFileUrl(part.url))
                                        .allowHardware(false)
                                        .crossfade(false)
                                        .build(),
                                    contentDescription = "Image",
                                    modifier = Modifier
                                        .sizeIn(maxHeight = 300.dp)
                                        .clip(appSkinRoundedShape(12f)),
                                )
                            }

                            is UIMessagePart.Document -> {
                                Surface(
                                    shape = appSkinButtonShape(),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.File02,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = part.fileName.ifBlank { part.url.ifBlank { "Document" } },
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            is UIMessagePart.Video -> {
                                Surface(
                                    shape = appSkinButtonShape(),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.Video01,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = part.url.substringAfterLast('/').ifBlank { "Video" },
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            is UIMessagePart.Audio -> {
                                Surface(
                                    shape = appSkinButtonShape(),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.MusicNote03,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = part.url.substringAfterLast('/').ifBlank { "Audio" },
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            is UIMessagePart.Notice -> {
                                if (part.text.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = appSkinRoundedShape(12f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = part.text,
                                            modifier = Modifier.padding(12.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }

                            is UIMessagePart.Tool, is UIMessagePart.ServerTool, is UIMessagePart.Reasoning ->
                                ReadOnlyMessageStep(part, expandReasoning = options.expandReasoning)
                            is UIMessagePart.ToolCall, is UIMessagePart.ToolResult, is UIMessagePart.Search -> Unit
                        }
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalChatTextGradient provides appearance.typography.gradient) {
        ChatMessageLayoutHost(
            layout = appearance.layout,
            isUser = message.semanticRole == MessageRole.USER,
            exporting = true,
            header = {
    if (showModelLabel || messageTimestamp.isNotBlank()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            if (showModelLabel) {
                AutoAIIcon(
                    // 图标只认模型身份；显示文案可能被用户改成任意文字
                    name = exportLabel.iconSeed ?: exportLabel.label,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .size(36.dp)
                )

                Text(
                    text = listOfNotNull(message.groupSpeakerName?.takeIf { message.groupSpeakerId != null }, exportLabel.label.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .weight(1f, fill = false)
                )
            }
            if (messageTimestamp.isNotBlank()) {
                Text(
                    text = messageTimestamp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
            },
            body = messageContent,
        )
    }
}

@Composable
private fun ChainOfThoughtScope.ExportedReasoningStep(
    reasoning: UIMessagePart.Reasoning,
    expanded: Boolean,
    fontFamily: FontFamily,
    fontSizeRatio: Float,
) {
    val bodySmall = MaterialTheme.typography.bodySmall
    val reasoningTextStyle = bodySmall.copy(
        fontSize = bodySmall.fontSize * fontSizeRatio,
        lineHeight = bodySmall.lineHeight * fontSizeRatio,
        fontFamily = fontFamily,
    )
    val duration = reasoning.finishedAt?.let { endTime ->
        endTime - reasoning.createdAt
    } ?: (kotlin.time.Clock.System.now() - reasoning.createdAt)

    ControlledChainOfThoughtStep(
        expanded = expanded,
        onExpandedChange = {},
        icon = {
            Icon(
                painter = painterResource(R.drawable.deepthink),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary
            )
        },
        label = {
            Text(
                text = stringResource(R.string.deep_thinking),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary
            )
        },
        extra = if (duration > 0.seconds) {
            {
                Text(
                    text = duration.toString(DurationUnit.SECONDS, 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            null
        },
        contentVisible = expanded,
        content = {
            MarkdownBlock(
                content = reasoning.reasoning,
                style = reasoningTextStyle,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    )
}

@Composable
private fun ChainOfThoughtScope.ExportedToolStep(
    tool: UIMessagePart.Tool
) {
    val memoryAction = runCatching {
        tool.inputAsJson().jsonObject["action"]?.jsonPrimitiveOrNull?.contentOrNull
    }.getOrNull()
    val title = when (tool.toolName) {
        "memory_tool" -> when (memoryAction) {
            "create" -> stringResource(R.string.chat_message_tool_create_memory)
            "edit" -> stringResource(R.string.chat_message_tool_edit_memory)
            "delete" -> stringResource(R.string.chat_message_tool_delete_memory)
            else -> stringResource(R.string.chat_message_tool_call_generic, tool.toolName)
        }

        "search_web" -> {
            val query = runCatching {
                tool.inputAsJson().jsonObject["query"]?.jsonPrimitiveOrNull?.contentOrNull ?: ""
            }.getOrDefault("")
            stringResource(R.string.chat_message_tool_search_web, query)
        }

        "scrape_web" -> stringResource(R.string.chat_message_tool_scrape_web)
        else -> {
            val displayName = localizedToolDisplayName(tool.toolName)
            when (resolveToolDisplayName(tool.toolName)) {
                is ToolDisplayNameSpec.Resource -> displayName
                is ToolDisplayNameSpec.Mcp, is ToolDisplayNameSpec.Raw ->
                    stringResource(R.string.chat_message_tool_call_generic, displayName)
            }
        }
    }
    ControlledChainOfThoughtStep(
        expanded = true,
        onExpandedChange = {},
        icon = {
            Icon(
                imageVector = when (tool.toolName) {
                    "memory_tool" -> when (memoryAction) {
                        "create", "edit" -> HugeIcons.Book04
                        "delete" -> HugeIcons.Book02
                        else -> HugeIcons.Wrench01
                    }

                    "search_web" -> HugeIcons.Search01
                    "scrape_web" -> HugeIcons.Earth
                    else -> HugeIcons.Wrench01
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary
            )
        },
        label = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        contentVisible = false,
        content = null,
    )
}

@Composable
private fun ExportedTextPieces(message: UIMessage, pieces: List<MessagePiece>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pieces.forEachIndexed { index, piece ->
            when (piece) {
                is MessagePiece.Markdown -> if (piece.content.isNotBlank()) {
                    MarkdownBlock(content = piece.content)
                }
                is MessagePiece.HtmlCard -> ChatCardBlock(
                    cardKey = "export-${message.id}-$index",
                    messageId = message.id,
                    html = piece.html,
                    title = piece.title,
                    sourceLanguage = piece.sourceLanguage,
                )
            }
        }
    }
}
