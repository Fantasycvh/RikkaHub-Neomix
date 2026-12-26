package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.util.Log
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book02
import me.rerere.hugeicons.stroke.Book04
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Search01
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
import app.androidrik.rikkahub.ui.components.cards.preheatCardSnapshots
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.message.ChatMessageNarrationStep
import app.androidrik.rikkahub.ui.components.message.ChatMessageServerToolStep
import app.androidrik.rikkahub.ui.components.message.tools.ToolDisplayNameSpec
import app.androidrik.rikkahub.ui.components.message.tools.localizedToolDisplayName
import app.androidrik.rikkahub.ui.components.message.tools.resolveToolDisplayName
import app.androidrik.rikkahub.ui.components.message.MessagePartBlock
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
import app.androidrik.rikkahub.utils.exportImage
import app.androidrik.rikkahub.utils.getActivity
import app.androidrik.rikkahub.utils.jsonPrimitiveOrNull
import app.androidrik.rikkahub.utils.toLocalString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

private const val TAG = "ChatExport"

/** PNG 导出分页捕获参数：单页高度（每页一张 PNG，一次分享多张；不受单 Bitmap 高度上限约束） */
private val PAGE_CAPTURE_HEIGHT_PX = 15_000

/** 页数上限（防异常输入导致页数爆炸；15000px/页 ≈ 300 万 px 内容） */
private const val MAX_EXPORT_PAGES = 200

/** 整页是否纯背景色：逐行精确比较（真空白页每行同色；含任何内容必有色差行） */
private fun isBlankPage(bitmap: Bitmap): Boolean {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return true
    val row = IntArray(w)
    val ref = IntArray(w)
    bitmap.getPixels(ref, 0, w, 0, 0, w, 1)
    for (y in 1 until h) {
        bitmap.getPixels(row, 0, w, 0, y, w, 1)
        if (!row.contentEquals(ref)) return false
    }
    return true
}

internal suspend fun exportToImage(
    context: Context,
    scope: CoroutineScope,
    density: Density,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
    options: ImageExportOptions = ImageExportOptions()
): List<ExportedFile> {
    val baseName = buildConversationExportBaseName(conversation.title)
    val composer = BitmapComposer(scope)
    val activity = context.getActivity()
        // 原先此处只弹 Toast 后 **静默 return** —— 调用方随即报「已导出」并触发续作，
        // 又一处假成功。改为抛错，由调用方统一走失败分支。
        ?: error("Failed to get activity for image export")

    // PNG 是逐页捕获：动态 html-card 必须在捕获前离屏预渲染为位图快照
    // （单卡 3s 超时，超时/失败回退摘要占位，design §8.5）；历史 TikZ 命中缓存时由
    // TikzJax 同步矢量直出，未命中显示源码卡片，不再依赖任何编译管线。
    val cardConfig = resolveCardRenderConfig(
        displaySetting = settings.displaySetting,
        assistant = settings.assistants.find { it.id == conversation.assistantId },
    )
    val charts = chartSnapshots(activity, messages, cardConfig, settings.assistants)
    val snapshotRequests = collectCardSnapshotRequests(messages, cardConfig)
    if (snapshotRequests.isNotEmpty()) {
        CardExportSnapshots.clear()
        preheatCardSnapshots(
            context = context,
            activity = activity,
            requests = snapshotRequests,
            widthPx = context.resources.displayMetrics.widthPixels,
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
                conversation = conversation,
                messages = messages,
                assistantName = assistantName,
                displayConfig = displayConfig,
                messageOverrides = conversation.exportDisplayOverrides,
                options = options
            )
        }
    }
    val widthDp = 540.dp

    // 长对话高度可能超过单 Bitmap 硬件上限（16384~32768px）——分页每页一张 PNG，
    // 一次分享全部（ACTION_SEND_MULTIPLE）。UNSPECIFIED 测量（无高度约束）得到内容
    // 真实全高，按页高切页；最后一页取剩余高度（自然不产空白页）。
    val totalHeightPx = composer.measureContentHeight(
        activity = activity,
        width = widthDp,
        screenDensity = density,
        content = exportContent,
    )
    val pageCount = if (totalHeightPx > 0) {
        ((totalHeightPx + PAGE_CAPTURE_HEIGHT_PX - 1) / PAGE_CAPTURE_HEIGHT_PX)
            .coerceAtMost(MAX_EXPORT_PAGES)
    } else {
        1
    }

    val files = mutableListOf<ExportedFile>()
    try {
        for (pageIndex in 0 until pageCount) {
            val offsetPx = pageIndex * PAGE_CAPTURE_HEIGHT_PX
            val pageHeightPx = minOf(PAGE_CAPTURE_HEIGHT_PX, totalHeightPx - offsetPx).coerceAtLeast(1)
            val pageBitmap = composer.composableToBitmapPage(
                activity = activity,
                width = widthDp,
                pageHeight = density.run { pageHeightPx.toDp() },
                offset = density.run { offsetPx.toDp() },
                screenDensity = density,
                content = exportContent,
            )
            val name = buildConversationImagePageFileName(baseName, pageIndex + 1, pageCount)
            files += writeBitmapToRetention(pageBitmap, name)
            // 每页分别存入相册（独立文件名）——相册是 PNG 的主留存路径（见设计稿 §六.5）
            context.exportImage(activity, pageBitmap, name)
            pageBitmap.recycle()
        }

        // 兜底补页：图片/Mermaid 等异步内容就绪后实际高度可能高于量测值 → 量测偏小会截掉尾部。
        // 继续逐页捕获，直到出现整页纯背景为止（逐行精确判定，误判率为零）
        var overflowOffsetPx = pageCount * PAGE_CAPTURE_HEIGHT_PX
        while (files.size < MAX_EXPORT_PAGES) {
            val overflow = composer.composableToBitmapPage(
                activity = activity,
                width = widthDp,
                pageHeight = density.run { PAGE_CAPTURE_HEIGHT_PX.toDp() },
                offset = density.run { overflowOffsetPx.toDp() },
                screenDensity = density,
                content = exportContent,
            )
            if (isBlankPage(overflow)) {
                overflow.recycle()
                break
            }
            val nextPageNumber = files.size + 1
            val name = buildConversationImagePageFileName(baseName, nextPageNumber, nextPageNumber)
            files += writeBitmapToRetention(overflow, name)
            context.exportImage(activity, overflow, name)
            overflow.recycle()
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
    } finally {
        // 快照只在本次捕获期间有效；及时释放位图，避免多轮导出累积内存。
        CardExportSnapshots.clear()
    }
}

/** 把一页 PNG 原子写入留存区（保留展示名），供后续分享或另存。 */
private suspend fun writeBitmapToRetention(
    bitmap: Bitmap,
    displayName: String,
): ExportedFile {
    val bytes = ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        out.toByteArray()
    }
    return writeExportBytes(
        displayName = displayName,
        bytes = bytes,
        mimeType = "image/png",
    )
}

data class ImageExportOptions(val expandReasoning: Boolean = false)

@Composable
private fun ExportedChatImage(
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
                        messages.forEach { message ->
                            ExportedChatMessage(
                                message = message,
                                assistantName = assistantName,
                                displayConfig = displayConfig,
                                messageOverrides = messageOverrides,
                                options = options,
                                prevMessage = messages.getOrNull(messages.indexOf(message) - 1)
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
    val showModelLabel = message.role == MessageRole.ASSISTANT &&
        ((prevMessage?.role == MessageRole.USER && exportLabel.label.isNotBlank()) || message.groupSpeakerId != null)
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
                                            MarkdownBlock(content = part.text, textGradient = appearance.typography.gradient)
                                        }
                                    }
                                }
                            }

                            is UIMessagePart.Image -> {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(part.url)
                                        .allowHardware(false)
                                        .crossfade(false)
                                        .build(),
                                    contentDescription = "Image",
                                    modifier = Modifier
                                        .sizeIn(maxHeight = 300.dp)
                                        .clip(appSkinRoundedShape(12f)),
                                )
                            }

                            else -> {
                                // Other parts are not rendered in image export for now
                            }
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
