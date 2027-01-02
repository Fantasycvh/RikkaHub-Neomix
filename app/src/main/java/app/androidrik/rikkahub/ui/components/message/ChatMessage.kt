package app.androidrik.rikkahub.ui.components.message

import app.androidrik.rikkahub.ui.components.ui.appSkinButtonShape
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.core.content.FileProvider
import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isEmptyRefusal
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isProviderSigned
import app.androidrik.ai.ui.isEmptyUIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Video01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.transformers.buildDisplayRegexMacroResolver
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.effectiveRegexes
import app.androidrik.rikkahub.data.model.runAssistantRegexes
import app.androidrik.rikkahub.ui.components.cards.ChatCardBlock
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.richtext.MessageSelectionGroup
import app.androidrik.rikkahub.ui.components.richtext.SelectableContent
import app.androidrik.rikkahub.ui.components.richtext.ZoomableAsyncImage
import app.androidrik.rikkahub.ui.components.richtext.buildMarkdownPreviewHtml
import app.androidrik.rikkahub.ui.components.webview.WebViewContentCache
import app.androidrik.rikkahub.ui.components.ui.ChainOfThought
import app.androidrik.rikkahub.ui.components.ui.ChainOfThoughtScope
import app.androidrik.rikkahub.ui.components.charts.HostedChartBlock
import app.androidrik.rikkahub.data.model.isHtmlCardRenderingEnabled
import app.androidrik.rikkahub.ui.components.ui.Favicon
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalWorkspaceId
import app.androidrik.rikkahub.ui.modifier.shimmer
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.chat.isDenseContinuation
import app.androidrik.rikkahub.ui.theme.ChatMessageLayoutHost
import app.androidrik.rikkahub.ui.theme.ChatLayoutSection
import me.rerere.bettertext.markdown.MarkdownRenderDocument
import app.androidrik.rikkahub.ui.theme.LocalChatFontFamily
import app.androidrik.rikkahub.ui.theme.LocalChatTextGradient
import app.androidrik.rikkahub.data.datastore.ChainOfThoughtStyle
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.adaptiveContentColor
import app.androidrik.rikkahub.ui.theme.rememberChatFontFamily
import app.androidrik.rikkahub.ui.theme.extendColors
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.openUrl
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

@Composable
fun ChatMessage(
    node: MessageNode,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    model: Model? = null,
    assistant: Assistant? = null,
    depth: Int? = null,
    lastMessage: Boolean = false,
    onFork: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    /** 多文本段消息按段编辑（工具轮续跑形状「文本-工具卡-文本」）；null 时动作面板只给整体编辑入口 */
    onEditSegment: ((UIMessage, Int) -> Unit)? = null,
    /** 手动「继续生成」：把被截断的消息接着写下去（仅末条消息显示该按钮）。 */
    onContinue: () -> Unit = {},
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onForkBranch: () -> Unit = {},
    onQuote: () -> Unit = {},
    onQuoteSelection: ((UIMessage, String) -> Unit)? = null,
    onQuoteClick: ((Uuid) -> Unit)? = null,
    onUpdate: (MessageNode) -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    slice: ChatMessageSlice? = null,
    streamingText: State<String>? = null,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToolSkip: ((toolCallId: String) -> Unit)? = null,
    onApproveAll: (() -> Unit)? = null,
    /** #1929 编辑思考过程（原地改推理文本）；null = 不显示编辑入口 */
    onEditReasoning: ((messageId: Uuid, reasoning: UIMessagePart.Reasoning, text: String) -> Unit)? = null,
) {
    val message = node.messages[node.safeSelectIndex]
    val messageAssistant = if (message.groupSpeakerId != null) {
        val actual = LocalSettings.current.assistants.find { it.id == message.groupSpeakerId }
        (actual ?: Assistant(id = requireNotNull(message.groupSpeakerId))).copy(
            name = message.groupSpeakerName ?: actual?.name.orEmpty(), useAssistantAvatar = true, workspaceId = null, extraWorkspaceIds = emptySet(),
        )
    } else assistant
    val followUp = message.annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>().firstOrNull { it.proactive }
    if (followUp != null) {
        Surface(modifier = modifier.fillMaxWidth(), shape = appSkinRoundedShape(12f),
            color = MaterialTheme.colorScheme.tertiaryContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (followUp.naturalContact) "主动消息" else stringResource(R.string.chat_message_proactive_followup),
                    style = MaterialTheme.typography.labelLarge)
                Text(followUp.followUpTitle.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                Text(if (followUp.naturalContact) "来源：你在主动消息中心授权的主题"
                    else stringResource(R.string.chat_message_proactive_source),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        return
    }
    val notice = message.annotations.filterIsInstance<UIMessageAnnotation.SubagentNotice>().firstOrNull()
    val externalNotice = message.annotations.filterIsInstance<UIMessageAnnotation.ExternalNotice>().firstOrNull()
    if (notice != null || externalNotice != null) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = appSkinRoundedShape(12f),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (externalNotice != null) {
                    stringResource(
                        if (externalNotice.source == "subagent") R.string.chat_message_external_subagent_result
                        else R.string.chat_message_external_command_result
                    )
                } else stringResource(R.string.subagent_notice_title, notice!!.runIds.size), style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Text(message.parts.mapNotNull { when(it) { is UIMessagePart.Text -> it.text; is UIMessagePart.Notice -> it.text; else -> null } }.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        return
    }
    val settings = LocalSettings.current.displaySetting
    // A split reply has one persistent header. Observe haptics once here, not once per body row.
    if (slice == ChatMessageSlice.Header && loading && settings.enableMessageGenerationHapticEffect) {
        val currentParts by rememberUpdatedState(message.parts)
        val feedback = LocalHapticFeedback.current
        LaunchedEffect(message.id) { snapshotFlow { currentParts }.collect {
            if (it.isNotEmpty()) feedback.performHapticFeedback(HapticFeedbackType.KeyboardTap)
        } }
    }
    val appearance = rememberChatAppearance(settings)
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    val textStyle = LocalTextStyle.current.copy(
        fontSize = LocalTextStyle.current.fontSize * appearance.typography.sizeRatio,
        lineHeight = LocalTextStyle.current.lineHeight * appearance.typography.sizeRatio,
        fontFamily = chatFontFamily
    )
    var showActionsSheet by remember { mutableStateOf(false) }
    var showSelectCopySheet by remember { mutableStateOf(false) }
    // Keep the callback identity stable so settled slices can skip their body composition.
    val openSelectCopySheet: () -> Unit = remember { { showSelectCopySheet = true } }
    // #1929 正在编辑的推理 part。**remember 而非 rememberSaveable**：编辑器内容不进
    // saved state（大文本切后台 TransactionTooLargeException，上游 ed3569c7 同款）。
    var editingReasoning by remember { mutableStateOf<UIMessagePart.Reasoning?>(null) }
    val pinnable = LocalPinnableContainer.current
    DisposableEffect(showActionsSheet, showSelectCopySheet, editingReasoning != null, pinnable) {
        val pin = if (showActionsSheet || showSelectCopySheet || editingReasoning != null) pinnable?.pin() else null
        onDispose { pin?.release() }
    }
    val navController = LocalNavController.current
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val currentNodeForTikz = androidx.compose.runtime.rememberUpdatedState(node)
    val loadingForTikz = androidx.compose.runtime.rememberUpdatedState(loading)
    val onUpdateForTikz = androidx.compose.runtime.rememberUpdatedState(onUpdate)
    val targetMessageIdForTikz = message.id
    val inlineTikzSolidify = remember(node.id, targetMessageIdForTikz, context) {
        app.androidrik.rikkahub.ui.components.richtext.TikzInlineSolidifyAction(node.id) { code ->
            val snapshot = currentNodeForTikz.value
            if (loadingForTikz.value) return@TikzInlineSolidifyAction false
            val targetIdx = snapshot.messages.indexOfFirst { it.id == targetMessageIdForTikz }
            if (targetIdx < 0) return@TikzInlineSolidifyAction false
            val targetMsg = snapshot.messages[targetIdx]
            var changedCount = 0
            val computedParts: List<app.androidrik.ai.ui.UIMessagePart> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                targetMsg.parts.map { part ->
                    if (part is app.androidrik.ai.ui.UIMessagePart.Text) {
                        val (after, count) = app.androidrik.rikkahub.tikz.TikzCardConversion.solidifyText(part.text) { blockCode ->
                            if (blockCode.trim() == code.trim()) {
                                app.androidrik.rikkahub.tikz.TikzSvgCache.get(context, blockCode)
                                    ?.takeIf { svg -> app.androidrik.rikkahub.tikz.parseValidTikzSvg(svg) != null }
                            } else null
                        }
                        if (count > 0) {
                            changedCount += count
                            part.copy(text = after)
                        } else part
                    } else part
                }
            }
            if (changedCount == 0) return@TikzInlineSolidifyAction false
            // 若计算期间正文又被编辑过，放弃本次落库避免覆盖新输入
            if (currentNodeForTikz.value.messages.getOrNull(targetIdx) != targetMsg) return@TikzInlineSolidifyAction false
            val newMessages = snapshot.messages.toMutableList().apply { set(targetIdx, targetMsg.copy(parts = computedParts)) }
            onUpdateForTikz.value(snapshot.copy(messages = newMessages))
            true
        }
    }
    val workspaceId = messageAssistant?.workspaceId?.toString()
    CompositionLocalProvider(
        LocalWorkspaceId provides workspaceId,
        LocalUriHandler provides rememberWorkspaceUriHandler(workspaceId),
        app.androidrik.rikkahub.ui.components.richtext.LocalTikzInlineSolidifyAction provides inlineTikzSolidify,
        LocalChatTextGradient provides appearance.typography.gradient,
    ) {
    ChatMessageLayoutHost(
        layout = appearance.layout,
        isUser = message.role == MessageRole.USER,
        modifier = modifier,
        section = when (slice) {
            null, is ChatMessageSlice.Prepared -> ChatLayoutSection.ALL
            ChatMessageSlice.Header -> ChatLayoutSection.HEADER
            ChatMessageSlice.Footer -> ChatLayoutSection.FOOTER
            else -> ChatLayoutSection.BODY
        },
        leading = {
            val invokedSkills = message.annotations
                .filterIsInstance<UIMessageAnnotation.InvokedSkill>()
                .distinctBy { it.name }
            if (invokedSkills.isNotEmpty()) {
                val label = invokedSkills.joinToString(" ") { "/${it.name}" }
                if ((message.parts.singleOrNull() as? UIMessagePart.Text)?.text?.trim() != label) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.primary,
                    )
                }
            }

            // #1812：半截生成失败的草稿横幅——放置在消息上方，重试复用现有 regenerate
            if (message.annotations.any { it is UIMessageAnnotation.PartialFailure }) {
                PartialFailureBanner(
                    onRegenerate = onRegenerate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 输出不完整提示（本批）：仅末条可续写。保留部分内容的拒答在历史中也要标明截断原因。
            // 三档成因分开表述（成本/可续性不同）：裸断流与撞上限可续写，内容拦截不提供续写按钮。
            // DeepSeek 内置 web tools 官方约束（配料 01 §8 W10）：用过内置工具的轮次续写 400 ⇒
            // 无论哪档成因都不提供「继续生成」入口（自动续写已在 GenerationHandler 同步禁用）。
            val canContinueMessage = message.parts.none { it is UIMessagePart.ServerTool }
            if (message.role == MessageRole.ASSISTANT &&
                (lastMessage || isContentFilterTruncation(message.finishReason))
            ) {
                when {
                    message.finishIncomplete -> IncompleteOutputBanner(
                        text = stringResource(R.string.message_incomplete_output_stream_cut),
                        onContinue = if (canContinueMessage) onContinue else null,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    isOutputLimitTruncation(message.finishReason) -> IncompleteOutputBanner(
                        text = stringResource(R.string.message_incomplete_output_limit),
                        onContinue = if (canContinueMessage) onContinue else null,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    isContentFilterTruncation(message.finishReason) -> IncompleteOutputBanner(
                        text = stringResource(
                            if (message.isEmptyRefusal) R.string.message_content_refused
                            else R.string.message_incomplete_output_filtered
                        ),
                        onContinue = null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // #1906：引用块——显示这条消息发出时引用的历史消息快照（不随原消息后续编辑而变）。
            // 点击跳转原消息；onQuoteClick 为 null 时（如下拉预览）卡片不可点。
            message.annotations.filterIsInstance<UIMessageAnnotation.QuotedMessage>()
                .forEach { quote ->
                    MessageQuoteCard(
                        quote = quote,
                        onClick = onQuoteClick?.let { jump -> { jump(quote.messageId) } },
                    )
                }

        },
        header = {
            if (!message.parts.isEmptyUIMessage()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        ChatMessageAssistantAvatar(
                            message = message,
                            model = model,
                            assistant = messageAssistant,
                            loading = loading,
                            modifier = Modifier.weight(1f)
                        )
                        ChatMessageUserAvatar(
                            message = message,
                            avatar = settings.userAvatar,
                            nickname = settings.userNickname,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (message.role == MessageRole.ASSISTANT && message.groupSpeakerId != null) {
                        message.annotations.filterIsInstance<UIMessageAnnotation.GroupTurnDecision>().firstOrNull()?.let { decision ->
                            val moderatorFallback = stringResource(R.string.group_turn_badge_moderator_fallback)
                            val badgeText = when (decision.mode) {
                                app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_ROUND_ROBIN -> {
                                    val roundIndex = decision.roundIndex
                                    val maxRounds = decision.maxRounds
                                    val roundPart = if (roundIndex != null && maxRounds != null) {
                                        stringResource(R.string.group_turn_badge_round, roundIndex, maxRounds)
                                    } else {
                                        stringResource(R.string.group_turn_badge_turn, decision.turnIndex, decision.maxTurns)
                                    }
                                    stringResource(
                                        R.string.group_turn_badge_round_robin,
                                        roundPart,
                                        decision.turnIndex,
                                        decision.maxTurns,
                                        decision.reason,
                                    )
                                }
                                app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_MODERATED_SUMMARY ->
                                    stringResource(
                                        R.string.group_turn_badge_moderated_summary,
                                        decision.decidedByName ?: moderatorFallback,
                                        decision.turnIndex,
                                        decision.maxTurns,
                                        decision.reason,
                                    )
                                else ->
                                    stringResource(
                                        R.string.group_turn_badge_moderated_call,
                                        decision.decidedByName ?: moderatorFallback,
                                        decision.turnIndex,
                                        decision.maxTurns,
                                        decision.reason,
                                    )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.testTag("group_turn_decision_badge"),
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        body = {
            ProvideTextStyle(textStyle) {
                if (slice == ChatMessageSlice.Preparing) Text(stringResource(R.string.chat_message_loading_body), style = MaterialTheme.typography.bodySmall)
                else if (slice is ChatMessageSlice.Citations) {
                    MessageCitations(slice.items, !loading || settings.enableGenerationSizeAnimation)
                } else if (slice != ChatMessageSlice.Translation) {
                    if (message.role == MessageRole.ASSISTANT && message.parts.isEmptyUIMessage()) {
                        // #2317 体验层：空候选不再渲染成「整条消失」——给一行占位说明。
                        // 切换箭头已由 footer 保底（空候选也显示），用户可以切回有效候选；
                        // 生成中不占位：流式首轮内容未到时保持安静，避免闪烁。
                        if (!loading && !message.isEmptyRefusal) Text(
                            text = stringResource(R.string.message_empty_candidate_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else MessagePartsBlock(
                        messageId = message.id,
                        assistant = messageAssistant,
                        conversationAllowsCards = isHtmlCardRenderingEnabled(settings, assistant),
                        role = message.role,
                        parts = message.parts,
                        streamingText = streamingText,
                        loading = loading,
                        model = model,
                        depth = depth,
                        slice = slice,
                        onReadFullText = openSelectCopySheet,
                        onToolApproval = onToolApproval,
                        onToolAnswer = onToolAnswer,
                        onToolSkip = onToolSkip,
                        onApproveAll = onApproveAll,
                        onUserMessageClick = if (message.role == MessageRole.USER) onEdit else null,
                        onReasoningEditRequest = if (onEditReasoning != null) {
                            { editingReasoning = it }
                        } else null,
                    )
                }

                if (slice == null || slice is ChatMessageSlice.Prepared) {
                    val citations = remember(message.annotations) { displayableCitations(message.annotations) }
                    MessageCitations(citations, !loading || settings.enableGenerationSizeAnimation)
                }
                message.translation?.takeIf { slice == null || slice is ChatMessageSlice.Prepared || slice == ChatMessageSlice.Translation }?.let { translation ->
                    CollapsibleTranslationText(
                        content = translation,
                        onClickCitation = {}
                    )
                }
            }

        },
        footer = {
            val showActions = if (lastMessage) {
                !loading
            } else {
                message.parts.isEmptyUIMessage().not()
            }

            if (!showActions && !lastMessage) {
                // An empty historical candidate still needs a way to switch back.
                ChatMessageBranchSelector(node = node, onUpdate = onUpdate)
            } else {
                AnimatedVisibility(
                    visible = showActions,
                    enter = slideInVertically { it / 2 } + fadeIn(),
                    exit = slideOutVertically { it / 2 } + fadeOut()
                ) {
                    Column(
                        modifier = Modifier.animateContentSize()
                    ) {
                        ChatMessageActionButtons(
                            message = message,
                            onRegenerate = onRegenerate,
                            node = node,
                            onUpdate = onUpdate,
                            onOpenActionSheet = {
                                showActionsSheet = true
                            },
                            onTranslate = onTranslate,
                            onClearTranslation = onClearTranslation
                        )
                    }
                }
            }

            if (lastMessage && !loading) {
                app.androidrik.rikkahub.ui.pages.chat.FollowUpSuggestionCard(message.id)
            }
            EditedFilesList(
                parts = message.parts,
                assistant = messageAssistant,
            )

            ProvideTextStyle(textStyle) {
                ChatMessageNerdLine(message = message, loading = loading)
            }
        },
    )
    if (showActionsSheet) {
        ChatMessageActionsSheet(
            message = message,
            onEdit = onEdit,
            onEditSegment = onEditSegment,
            onDelete = onDelete,
            onShare = onShare,
            onFork = onFork,
            onForkBranch = onForkBranch,
            onQuote = onQuote,
            model = model,
            onSelectAndCopy = {
                showSelectCopySheet = true
            },
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onWebViewPreview = {
                val textContent = message.parts
                    .filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                    .trim()
                if (textContent.isNotBlank()) {
                    val htmlContent = buildMarkdownPreviewHtml(
                        context = context,
                        markdown = textContent,
                        colorScheme = colorScheme
                    )
                    val contentId = WebViewContentCache.store(context.cacheDir, htmlContent)
                    navController.navigate(Screen.WebView(contentId = contentId))
                }
            },
            onDismissRequest = {
                showActionsSheet = false
            }
        )
    }

    if (showSelectCopySheet) {
        ChatMessageCopySheet(
            message = message,
            onQuoteText = if (!loading && onQuoteSelection != null) {
                { selected -> onQuoteSelection(message, selected) }
            } else {
                null
            },
            onDismissRequest = {
                showSelectCopySheet = false
            }
        )
    }

    if (editingReasoning != null) {
        val target = editingReasoning!!
        ReasoningEditDialog(
            initialText = target.reasoning,
            providerSigned = target.isProviderSigned(),
            onDismissRequest = { editingReasoning = null },
            onConfirm = { text ->
                editingReasoning = null
                onEditReasoning?.invoke(message.id, target, text)
            },
        )
    }
    }
}

/** Shared text renderer; static units bypass message grouping and streaming observers entirely. */
@Composable
private fun MessageTextContent(
    role: MessageRole,
    content: String,
    documentKey: Any?,
    loading: Boolean,
    onClickCitation: (String) -> Unit,
    onUserMessageClick: (() -> Unit)?,
    markdownSlice: ChatMessageSlice.Markdown? = null,
    selectionGroup: Any? = null,
    prepared: MarkdownRenderDocument? = null,
    onReadFullText: (() -> Unit)? = null,
    preprocessKey: Any? = null,
    preprocess: ((String) -> String)? = null,
    messageId: Uuid? = null,
    partIndex: Int = 0,
    assistant: Assistant? = null,
    messageDepth: Int = 0,
) {
    val settings = LocalSettings.current.displaySetting
    val appearance = rememberChatAppearance(settings)
    val density = LocalDensity.current
    val fontSize = LocalTextStyle.current.fontSize
    val continuation = markdownSlice?.unit?.isDenseContinuation == true
    val segment = markdownSlice?.let {
        val spacing = when {
            continuation -> 0.dp
            fontSize.isSp -> with(density) { fontSize.toDp() }
            else -> 12.dp
        }
        BubbleSegment(it.first, it.last, spacing, it.group, it.unit.id)
    }
    val user = role == MessageRole.USER
    val baseColor = chatBubbleBaseColor(user)
    val cardConfig = remember(settings, assistant) { resolveCardRenderConfig(settings, assistant) }
    val plainText = markdownSlice == null && prepared == null && content.isNotBlank()
    val cardEligible = cardConfig.enabled && !loading && plainText
    val splitEligible = !user && plainText && appearance.assistantBubble.visible &&
        settings.splitAssistantBubbleByParagraph
    // A transform may depend on the whole source. Evaluate once, then reuse for cards,
    // paragraph splitting and the single-bubble fallback (which keeps the original line endings).
    val processed = remember(content, cardEligible || splitEligible, preprocessKey) {
        if (cardEligible || splitEligible) preprocess?.invoke(content) ?: content else null
    }
    val preprocessedCardText = if (cardEligible) processed.orEmpty() else ""
    val cardPieces = remember(
        preprocessedCardText,
        cardEligible,
        cardConfig.autoRenderFencedHtml,
        cardConfig.autoRenderRawHtml,
    ) {
        if (!cardEligible) {
            emptyList()
        } else {
            HtmlCardSplitter.split(
                text = preprocessedCardText,
                autoRenderFencedHtml = cardConfig.autoRenderFencedHtml,
                autoRenderRawHtml = cardConfig.autoRenderRawHtml,
            )
        }
    }
    val hasHtmlCards = remember(cardPieces) { cardPieces.any { it is MessagePiece.HtmlCard } }
    val frame = if (splitEligible && !hasHtmlCards) {
        key(documentKey, preprocessKey) {
            rememberBubbleParagraphs(content, processed ?: content, loading, keepFootnotesTogether = true)
        }
    } else null
    val paragraphs = frame?.paragraphs.orEmpty()
    SelectableContent(
        group = markdownSlice?.group ?: selectionGroup,
        separatorBefore = if (continuation) "" else "\n",
    ) {
        if (hasHtmlCards) {
            val cardMessageId = messageId ?: remember(content) { Uuid.random() }
            ChatBubbleSurface(
                style = if (user) appearance.userBubble else appearance.assistantBubble,
                defaultColor = baseColor,
                defaultContentColor = if (user) adaptiveContentColor(baseColor) else MaterialTheme.colorScheme.onSurface,
                padWhenHidden = user,
                onClick = if (user) ({ onUserMessageClick?.invoke() }) else null,
                tailAtEnd = user == appearance.layout.userAlignEnd,
                modifier = Modifier.animateContentSize(
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()
                ),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cardPieces.fastForEachIndexed { pieceIndex, piece ->
                        key("$cardMessageId:$partIndex:piece:$pieceIndex") {
                            when (piece) {
                                is MessagePiece.Markdown -> {
                                    if (piece.content.isNotBlank()) {
                                        MarkdownBlock(
                                            content = piece.content,
                                            onClickCitation = onClickCitation,
                                            streaming = false,
                                        )
                                    }
                                }
                                is MessagePiece.HtmlCard -> {
                                    ChatCardBlock(
                                        cardKey = "$cardMessageId:$partIndex:card:$pieceIndex",
                                        messageId = cardMessageId,
                                        html = piece.html,
                                        title = piece.title,
                                        sourceLanguage = piece.sourceLanguage,
                                        collapsedByDefault = piece.collapsedByDefault,
                                        allowExternalResources = cardConfig.allowExternalResources,
                                        enableInteraction = cardConfig.enableInteraction,
                                        enableCommunityCompat = cardConfig.enableCommunityCompat,
                                        messageDepth = messageDepth,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (paragraphs.size > 1) {
            // 拆段只影响显示，消息本身仍是一条：每段独立气泡（完整圆角+尾角），段间 4.dp
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                paragraphs.fastForEachIndexed { index, paragraph ->
                    key(index) {
                        ChatBubbleSurface(
                            style = appearance.assistantBubble,
                            defaultColor = baseColor,
                            tailAtEnd = user == appearance.layout.userAlignEnd,
                        ) {
                            MarkdownBlock(
                                content = paragraph,
                                onClickCitation = onClickCitation,
                                // 流式时只有最后一段还在生长，其余段已定型
                                streaming = loading && index == paragraphs.lastIndex,
                                blockFadeIn = loading && settings.enableGenerationSizeAnimation,
                            )
                        }
                    }
                }
            }
        } else {
            ChatBubbleSurface(
                style = if (user) appearance.userBubble else appearance.assistantBubble,
                defaultColor = baseColor,
                defaultContentColor = if (user) adaptiveContentColor(baseColor) else MaterialTheme.colorScheme.onSurface,
                padWhenHidden = user,
                onClick = if (user) ({ onUserMessageClick?.invoke() }) else null,
                tailAtEnd = user == appearance.layout.userAlignEnd,
                modifier = if (markdownSlice != null) Modifier.fillMaxWidth()
                    else if (!loading || settings.enableGenerationSizeAnimation) Modifier.animateContentSize(
                        // MotionScheme 快弹簧统一 Expressive 动效（方向 F②）；默认 spring 未纳入主题动效体系
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()
                    ) else Modifier,
                segment = segment,
            ) {
                // Do not collapse an already visible streamed block as it crosses the threshold.
                val expandedState = androidx.compose.runtime.saveable.rememberSaveable(markdownSlice?.unit?.id) {
                    mutableStateOf(markdownSlice?.preview == null)
                }
                val expanded by expandedState
                val preview = markdownSlice?.preview
                if (preview != null && !expanded) {
                    CollapsedMarkdownPreview(preview, expandedState, onReadFullText)
                } else {
                    if (preview != null) TextButton(onClick = { expandedState.value = false }) { Text(stringResource(R.string.chat_message_long_collapse)) }
                    MarkdownBlock(documentKey = documentKey, content = frame?.text ?: processed ?: content,
                        renderUnit = markdownSlice?.unit, renderDocument = prepared,
                        unitFootnotes = markdownSlice?.footnotes.orEmpty(),
                        onClickCitation = onClickCitation, streaming = loading,
                        blockFadeIn = loading && settings.enableGenerationSizeAnimation,
                        preprocessKey = preprocessKey, preprocess = if (processed == null) preprocess else null)
                }
            }
        }
    }
}

/** Keeps an unchanged collapsed fallback out of the streaming tail's recomposition path. */
@Composable
private fun CollapsedMarkdownPreview(
    preview: String,
    expandedState: androidx.compose.runtime.MutableState<Boolean>,
    onReadFullText: (() -> Unit)?,
) {
    // Keep the long, unchanged preview display list when the streaming bubble redraws.
    Column(Modifier.graphicsLayer()) {
        Text(stringResource(R.string.chat_message_long_collapsed_title), style = MaterialTheme.typography.labelLarge)
        Row {
            if (onReadFullText != null) {
                TextButton(onClick = onReadFullText) { Text(stringResource(R.string.chat_message_long_view_raw)) }
            }
            TextButton(onClick = { expandedState.value = true }) { Text(stringResource(R.string.chat_message_long_expand_formatted)) }
        }
        me.rerere.bettertext.text.BetterText(preview, style = LocalTextStyle.current, maxLines = 64)
    }
}

@Composable
private fun rememberMessageCitationClick(parts: List<UIMessagePart>): (String) -> Unit {
    val context = LocalContext.current
    val currentParts by rememberUpdatedState(parts)
    return remember(context) {
        handler@{ citationId ->
            currentParts.forEach { part ->
                if (part is UIMessagePart.Tool && part.toolName == "search_web" && part.isExecuted) {
                    val outputText = part.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                    val items = runCatching { JsonInstant.parseToJsonElement(outputText).jsonObject["items"]?.jsonArray }.getOrNull()
                        ?: return@forEach
                    items.forEach { item ->
                        val id = item.jsonObject["id"]?.jsonPrimitive?.content ?: return@forEach
                        val url = item.jsonObject["url"]?.jsonPrimitive?.content ?: return@forEach
                        if (citationId == id) { context.openUrl(url); return@handler }
                    }
                }
            }
        }
    }
}

/** Imported non-assistant steps stay in the body. Never offer approval or execution for these records. */
@Composable
internal fun ReadOnlyMessageStep(part: UIMessagePart, expandReasoning: Boolean) {
    val label = when (part) {
        is UIMessagePart.Reasoning -> stringResource(R.string.deep_thinking)
        is UIMessagePart.Tool -> stringResource(R.string.chat_message_tool_call_label, part.toolName)
        is UIMessagePart.ServerTool -> stringResource(R.string.chat_message_tool_call_label, part.toolName)
        else -> error("Expected a reasoning or tool step")
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = appSkinRoundedShape(12f)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            if (expandReasoning && part is UIMessagePart.Reasoning) {
                Text(part.reasoning, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, FlowPreview::class)
@Composable
private fun MessagePartsBlock(
    messageId: Uuid,
    assistant: Assistant?,
    conversationAllowsCards: Boolean,
    role: MessageRole,
    model: Model?,
    parts: List<UIMessagePart>,
    streamingText: State<String>?,
    loading: Boolean,
    depth: Int? = null,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToolSkip: ((toolCallId: String) -> Unit)? = null,
    onApproveAll: (() -> Unit)? = null,
    onUserMessageClick: (() -> Unit)? = null,
    onReasoningEditRequest: ((UIMessagePart.Reasoning) -> Unit)? = null,
    slice: ChatMessageSlice? = null,
    onReadFullText: (() -> Unit)? = null,
) {
    if (slice is ChatMessageSlice.Markdown) {
        MessageTextContent(role = role, content = "", documentKey = null,
            loading = false, onClickCitation = rememberMessageCitationClick(parts),
            onUserMessageClick = onUserMessageClick, markdownSlice = slice, onReadFullText = onReadFullText)
        return
    }
    val context = LocalContext.current

    // 消息输出HapticFeedback
    val hapticFeedback = LocalHapticFeedback.current
    val settings = LocalSettings.current
    val userNickname = settings.displaySetting.userNickname
    val promptPresets = settings.promptPresets
    val displayMacroResolver = remember(assistant, model, userNickname) {
        buildDisplayRegexMacroResolver(assistant, userNickname, model)
    }
    val appearance = rememberChatAppearance(settings.displaySetting)
    val animateSizeChanges = !loading || settings.displaySetting.enableGenerationSizeAnimation
    val partsState by rememberUpdatedState(parts)

    val handleClickCitation = rememberMessageCitationClick(parts)
    if (loading) LaunchedEffect(settings.displaySetting) {
        snapshotFlow { partsState }
            .debounce(50.milliseconds)
            .collect { parts ->
                if (parts.isNotEmpty() && loading && settings.displaySetting.enableMessageGenerationHapticEffect) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                }
            }
    }

    // Render parts in original order (group thinking/tool as chain-of-thought)
    // 整轮折叠只控制显式思考/工具步骤，普通文本始终保留为正文。
    val wholeTurnFolding = settings.displaySetting.wholeTurnFolding
    val displayDocument = remember(messageId, parts, role, wholeTurnFolding) {
        messageDisplayDocument(messageId, parts, role, wholeTurnFolding)
    }
    displayDocument.body.fastForEachIndexed { bodyIndex, section ->
        if (slice is ChatMessageSlice.Part && slice.bodyIndex != bodyIndex) return@fastForEachIndexed
        if (slice is ChatMessageSlice.Markdown && section.textDocumentId?.partIndex != slice.partIndex) return@fastForEachIndexed
        val block = section.block
        when (block) {
            is MessagePartBlock.ThinkingBlock -> {
                if (block.steps.isNotEmpty()) {
                    // 纯“思考 + 解说”链仍是自适应宽度（加入解说步骤后这个判断不修会恒为 false）
                    val isReasoningOnlyBlock = block.steps.fastAll {
                        it is ThinkingStep.ReasoningStep || it is ThinkingStep.NarrationStep
                    }
                    // 折叠块与回答同色时看起来就是一段正文 ⇒ 折叠块用低一档的容器色
                    // 思维链样式（轻量个性化）：非 CARD 档容器转透明（引用条/极简在
                    // ChainOfThought 内部用左缘竖线/无装饰表达层级），LocalCardColor 仍
                    // 走原容器色供步骤图标遮线
                    val cotStyle = settings.displaySetting.chainOfThoughtStyle
                    val cotCustom = settings.displaySetting.chainOfThoughtCustomStyle
                        ?.takeIf { cotStyle == ChainOfThoughtStyle.CUSTOM }
                    val cardColors = CardDefaults.cardColors(
                        containerColor = (if (block.canCollapse) {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }).let {
                            if (cotStyle == ChainOfThoughtStyle.CARD) {
                                it.copy(alpha = settings.displaySetting.bubbleOpacity)
                            } else {
                                Color.Transparent
                            }
                        },
                    )
                    val stepContent: @Composable ChainOfThoughtScope.(ThinkingStep) -> Unit = { step ->
                        when (step) {
                            is ThinkingStep.ReasoningStep -> {
                                key(step.reasoning.createdAt) {
                                    ChatMessageReasoningStep(
                                        reasoning = step.reasoning,
                                        model = model,
                                        assistant = assistant,
                                        depth = depth,
                                        macroResolver = displayMacroResolver,
                                        promptPresets = promptPresets,
                                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                        onEditRequest = onReasoningEditRequest?.let { cb ->
                                            { cb(step.reasoning) }
                                        },
                                        // 签名块（Claude thinking / Gemini thoughtSignature）禁用编辑
                                        editDisabled = step.reasoning.isProviderSigned(),
                                        selectionGroup = MessageSelectionGroup(
                                            messageId = messageId,
                                            slot = "reasoning:${step.reasoning.createdAt}",
                                        ),
                                    )
                                }
                            }

                            is ThinkingStep.ToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageToolStep(
                                        tool = step.tool,
                                        loading = loading && !step.tool.isExecuted,
                                        onToolApproval = onToolApproval,
                                        onToolAnswer = onToolAnswer,
                                        onToolSkip = onToolSkip,
                                        onApproveAll = onApproveAll,
                                        workspaceId = assistant?.workspaceId?.toString(),
                                        workspaceAssistant = assistant,
                                        memoryStoreId = assistant?.memoryId(),
                                    )
                                }
                            }

                            is ThinkingStep.ServerToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.tool.toolName }) {
                                    ChatMessageServerToolStep(tool = step.tool)
                                }
                            }

                            is ThinkingStep.NarrationStep -> {
                                key("narration_${step.index}") {
                                    ChatMessageNarrationStep(text = step.text)
                                }
                            }
                        }
                    }
                    val innerBubbles = LocalRoleplayInnerBubbles.current && settings.displaySetting.showThinkingContent
                    // key 让折叠/展开后的槽位不串位（步骤级状态按位置错配）
                    key(block.steps.first().stableKey()) {
                        if (innerBubbles) {
                            // 沉浸模式叙事层：Reasoning 拆成内心独白多泡；工具/ServerTool/Narration
                            // 按连续区间交给 MINIMAL 思维链渲染（审批/问答入口绝不吞掉）。
                            val runs = remember(block.steps) { roleplayStepRuns(block.steps) }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                runs.fastForEachIndexed { runIndex, run ->
                                    key("$runIndex:${run.first().stableKey()}") {
                                        if (run.first() is ThinkingStep.ReasoningStep) {
                                            run.fastForEach { step ->
                                                if (step is ThinkingStep.ReasoningStep) {
                                                    key(step.reasoning.createdAt) {
                                                        RoleplayInnerReasoningBubbles(
                                                            reasoning = step.reasoning,
                                                            loading = loading,
                                                            assistant = assistant,
                                                            depth = depth,
                                                            macroResolver = displayMacroResolver,
                                                            promptPresets = promptPresets,
                                                            messageId = messageId,
                                                            bubbleStyle = appearance.assistantBubble,
                                                            tailAtEnd = !appearance.layout.userAlignEnd,
                                                            onEditRequest = onReasoningEditRequest,
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            ChainOfThought(
                                                cardColors = CardDefaults.cardColors(
                                                    containerColor = Color.Transparent,
                                                ),
                                                steps = run,
                                                collapsedVisibleCount = if (run.any { it.isPendingStep() }) {
                                                    run.size
                                                } else {
                                                    6
                                                },
                                                collapsedAdaptiveWidth = false,
                                                style = ChainOfThoughtStyle.MINIMAL,
                                                custom = null,
                                                animateSizeChanges = animateSizeChanges,
                                                content = stepContent,
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (block.canCollapse || block.forceExpand) {
                            WholeTurnFoldBlock(
                                steps = block.steps,
                                canCollapse = block.canCollapse,
                                forceExpand = block.forceExpand,
                                loading = loading,
                                cardColors = cardColors,
                                collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                style = cotStyle,
                                custom = cotCustom,
                                animateSizeChanges = animateSizeChanges,
                                content = stepContent,
                            )
                        } else {
                            ChainOfThought(
                                modifier = if (animateSizeChanges) Modifier.animateContentSize() else Modifier,
                                steps = block.steps,
                                collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                cardColors = cardColors,
                                style = cotStyle,
                                custom = cotCustom,
                                animateSizeChanges = animateSizeChanges,
                                content = stepContent,
                            )
                        }
                    }
                }
            }

            is MessagePartBlock.ChartBlock -> key(block.index) {
                // 历史坏数据也必须可见；解析失败显示错误与原始数据，绝不静默跳过。
                HostedChartBlock(
                    rawArguments = block.tool.input,
                    messageId = messageId,
                    partIndex = block.index,
                    messageDepth = depth ?: 0,
                    useWebCharts = conversationAllowsCards &&
                        resolveCardRenderConfig(settings.displaySetting, assistant).useWebCharts,
                )
            }

            is MessagePartBlock.ContentBlock -> key(block.index) {
                @Suppress("DEPRECATION")
                when (val part = block.part) {
                    is UIMessagePart.Tool, is UIMessagePart.ServerTool, is UIMessagePart.Reasoning ->
                        SelectionContainer { ReadOnlyMessageStep(part, expandReasoning = true) }
                    is UIMessagePart.Notice -> Surface(color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = appSkinRoundedShape(12f), modifier = Modifier.fillMaxWidth()) {
                        SelectionContainer { Text(part.text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
                    }
                    is UIMessagePart.Text -> {
                        val truncatedNotice = stringResource(R.string.chat_message_truncated_notice, MAX_RENDER_TEXT_LENGTH)
                        val prepared = when (slice) {
                            is ChatMessageSlice.Part -> slice.prepared[block.index]
                            is ChatMessageSlice.Prepared -> slice.documents[block.index]
                            else -> null
                        }
                        val effectiveRegexes = remember(assistant, promptPresets) {
                            assistant?.effectiveRegexes(promptPresets)
                        }
                        val preprocessKey = remember(
                            effectiveRegexes, role, truncatedNotice, depth, displayMacroResolver,
                        ) {
                            listOf(effectiveRegexes, role, truncatedNotice, depth, displayMacroResolver)
                        }
                        MessageTextContent(role = role,
                            content = when {
                                prepared != null -> ""
                                block.index == parts.lastIndex -> streamingText?.value ?: part.text
                                else -> part.text
                            },
                            documentKey = section.textDocumentId,
                            loading = loading || (block.index == parts.lastIndex && streamingText != null),
                            onClickCitation = handleClickCitation,
                            onUserMessageClick = onUserMessageClick,
                            selectionGroup = MessageSelectionGroup(
                                messageId = messageId,
                                slot = "text:${block.index}",
                            ),
                            prepared = prepared,
                            preprocessKey = preprocessKey,
                            preprocess = { raw ->
                                messageMarkdownText(
                                    text = raw,
                                    truncatedNotice = truncatedNotice,
                                    assistant = assistant,
                                    role = role,
                                    depth = depth,
                                    macroResolver = displayMacroResolver,
                                    promptPresets = promptPresets,
                                )
                            },
                            messageId = messageId,
                            partIndex = block.index,
                            assistant = assistant,
                            messageDepth = depth ?: 0,
                        )
                    }

                    is UIMessagePart.Video -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    context.normalizeLocalFileUrl(part.url).toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = appSkinRoundedShape(8f),
                        ) {
                            Box(modifier = Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                                Icon(HugeIcons.Video01, null)
                            }
                        }
                    }

                    is UIMessagePart.Audio -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    context.normalizeLocalFileUrl(part.url).toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = appSkinButtonShape(),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.MusicNote03,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    is UIMessagePart.Image -> {
                        val isImageLoading =
                            part.url.isBlank() || part.url.matches(Regex("^data:image/[^;]*;base64,\\s*$"))
                        if (isImageLoading) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .shimmer(isLoading = true)
                            )
                        } else {
                            ZoomableAsyncImage(
                                model = context.normalizeLocalFileUrl(part.url),
                                contentDescription = null,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.medium)
                                    .height(72.dp)
                            )
                        }
                    }

                    is UIMessagePart.Document -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    context.normalizeLocalFileUrl(part.url).toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = appSkinButtonShape(),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    when (part.mime) {
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.docx),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        "application/pdf" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.pdf),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        else -> {
                                            Icon(
                                                imageVector = HugeIcons.File02,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = part.fileName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 200.dp)
                                    )
                                }
                            }
                        }
                    }

                    is UIMessagePart.ToolCall, is UIMessagePart.ToolResult, is UIMessagePart.Search -> Unit
                }
            }
        }
    }

}

@Composable
private fun MessageCitations(urlAnnotations: List<UIMessageAnnotation.UrlCitation>, animateSizeChanges: Boolean) {
    val contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)

    // Annotations (always rendered at the end)
    if (urlAnnotations.isNotEmpty()) {
        Column(
            modifier = if (animateSizeChanges) Modifier.animateContentSize() else Modifier,
        ) {
            var expand by remember { mutableStateOf(false) }
            if (expand) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.extendColors.gray8.copy(alpha = 0.65f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .drawWithContent {
                                drawContent()
                                drawRoundRect(
                                    color = contentColor.copy(alpha = 0.2f),
                                    size = Size(width = 10f, height = size.height),
                                )
                            }
                            .padding(start = 16.dp)
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        urlAnnotations.fastForEachIndexed { index, annotation ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Favicon(annotation.url, modifier = Modifier.size(20.dp))
                                Text(
                                    text = buildAnnotatedString {
                                        append("${index + 1}. ")
                                        withLink(LinkAnnotation.Url(annotation.url)) {
                                            append(annotation.title)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            TextButton(
                onClick = {
                    expand = !expand
                }
            ) {
                Text(stringResource(R.string.citations_count, urlAnnotations.size))
            }
        }
    }
}

/**
 * #1812：半截生成失败草稿的警示横幅。
 *
 * 提示「生成中断，已保留部分内容」，提供「重新生成」入口（复用现有 regenerate 管道，
 * 成功后原草稿成为候选 #0、新回复成为候选 #1，无需新 UI 分支）。
 */
@Composable
private fun PartialFailureBanner(
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = appSkinRoundedShape(12f),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.message_partial_failure_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRegenerate) {
                Text(stringResource(R.string.message_partial_failure_regenerate))
            }
        }
    }
}


/**
 * 输出不完整横幅（本批）：裸断流 / 撞输出上限 / 内容拦截三种成因共用一套外观，文案由调用方给。
 *
 * 与 [PartialFailureBanner] 的区别：后者是「生成**失败**留下的草稿」（#1812 异常路径），
 * 这里是「生成**正常收尾但内容不完整**」——不会自动重发，用户可选择接着写（续写追加到同一条消息，
 * 不新建候选，故按钮文案是「继续生成」而非「重新生成」）。
 */
@Composable
private fun IncompleteOutputBanner(
    text: String,
    onContinue: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = appSkinRoundedShape(12f),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            if (onContinue != null) {
                TextButton(onClick = onContinue) {
                    Text(stringResource(R.string.message_incomplete_output_continue))
                }
            }
        }
    }
}

/** 渲染前保护：超长消息文本截断，避免 Compose 测量高度溢出 Int.MAX（vet 图极长空白消息曾触发） */
internal const val MAX_RENDER_TEXT_LENGTH = 1_100_000
internal fun messageMarkdownText(
    text: String,
    truncatedNotice: String,
    assistant: Assistant?,
    role: MessageRole,
    depth: Int? = null,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
) = text.renderSafe(truncatedNotice).runAssistantRegexes(
    assistant = assistant,
    placement = if (role == MessageRole.USER) RegexPlacement.USER_INPUT else RegexPlacement.AI_OUTPUT,
    isMarkdown = true,
    isPrompt = false,
    depth = depth,
    macroResolver = macroResolver,
    promptPresets = promptPresets,
)

private fun String.renderSafe(truncatedNotice: String): String {
    if (length <= MAX_RENDER_TEXT_LENGTH) return this
    // 按码点截断（UTF-16 length 会劈开 emoji/代理对/组合字符）
    val sb = StringBuilder()
    var i = 0
    var count = 0
    while (i < length && count < MAX_RENDER_TEXT_LENGTH) {
        val cp = codePointAt(i)
        sb.appendCodePoint(cp)
        i += Character.charCount(cp)
        count++
    }
    return sb.append(truncatedNotice).toString()
}
