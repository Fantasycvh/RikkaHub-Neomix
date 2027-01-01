package app.androidrik.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isProviderSigned
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.runAssistantRegexes
import app.androidrik.rikkahub.ui.components.richtext.MessageSelectionGroup
import app.androidrik.rikkahub.ui.components.richtext.SelectableContent
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import me.rerere.bettertext.text.BetterText
import kotlin.uuid.Uuid

/**
 * 角色扮演「内心独白多泡」开关（由 ChatPage 按角色扮演舞台 + 子开关注入）。
 * 默认 false：导出图片、设置预览、悬浮窗等其它调用方保持原有思维链样式完全不变。
 */
val LocalRoleplayInnerBubbles = staticCompositionLocalOf { false }

/** [InnerBubbleWindow.indices] 中的占位值：代表「展开其余想法」气泡槽位。 */
internal const val ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX = -1

internal const val ROLEPLAY_INNER_BUBBLE_MAX_VISIBLE = 30
internal const val ROLEPLAY_INNER_BUBBLE_HEAD = 8
internal const val ROLEPLAY_INNER_BUBBLE_TAIL = 14

internal data class InnerBubbleWindow(
    val indices: List<Int>,
    val hiddenCount: Int,
)

/**
 * 长思考折叠窗口：思考拆出的段落过多时只露开头 [head] 段与结尾 [tail] 段，中间插入一个
 * [ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX] 占位供渲染层放展开气泡；避免上万字推理刷屏。
 */
internal fun innerBubbleWindow(
    total: Int,
    showAll: Boolean,
    maxVisible: Int = ROLEPLAY_INNER_BUBBLE_MAX_VISIBLE,
    head: Int = ROLEPLAY_INNER_BUBBLE_HEAD,
    tail: Int = ROLEPLAY_INNER_BUBBLE_TAIL,
): InnerBubbleWindow {
    if (total <= 0) return InnerBubbleWindow(emptyList(), hiddenCount = 0)
    val headCount = head.coerceAtLeast(0)
    val tailCount = tail.coerceAtLeast(0)
    if (showAll || total <= maxVisible.coerceAtLeast(1) || headCount + tailCount >= total) {
        return InnerBubbleWindow((0 until total).toList(), hiddenCount = 0)
    }
    val hidden = total - headCount - tailCount
    val indices = (0 until headCount).toList() +
        listOf(ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX) +
        ((total - tailCount) until total).toList()
    return InnerBubbleWindow(indices, hiddenCount = hidden)
}

/**
 * 将思考链步骤切分为「连续内心独白段」与「连续工具/解说段」两类连续区间，保持原始先后顺序。
 * 工具与待审批步骤绝不混入内心泡，也不会被吞掉。
 */
internal fun roleplayStepRuns(steps: List<ThinkingStep>): List<List<ThinkingStep>> {
    if (steps.isEmpty()) return emptyList()
    val runs = mutableListOf<MutableList<ThinkingStep>>()
    steps.forEach { step ->
        val isReasoning = step is ThinkingStep.ReasoningStep
        val last = runs.lastOrNull()
        if (last != null && (last.first() is ThinkingStep.ReasoningStep) == isReasoning) {
            last.add(step)
        } else {
            runs.add(mutableListOf(step))
        }
    }
    return runs
}

/**
 * 单段 Reasoning 拆成多个「内心独白泡」：先流式平滑 + REASONING 正则，再按空行拆段，
 * 用纯文本 BetterText 渲染（避免内心戏里的颜文字、星号、大于号触发 Markdown 误解析）。
 * 与正文泡的区分只靠：更深一档的实色底（surfaceContainerHighest）+ 小一号且更淡的 onSurfaceVariant 文字。
 */
@Composable
internal fun RoleplayInnerReasoningBubbles(
    reasoning: UIMessagePart.Reasoning,
    loading: Boolean,
    assistant: Assistant?,
    depth: Int?,
    macroResolver: RegexMacroResolver,
    promptPresets: List<PromptPreset>,
    messageId: Uuid,
    bubbleStyle: ChatBubble,
    tailAtEnd: Boolean,
    onEditRequest: ((UIMessagePart.Reasoning) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val stepLoading = loading && reasoning.finishedAt == null
    val visible = rememberStreamingText(
        source = reasoning.reasoning,
        identity = reasoning.createdAt,
        enabled = stepLoading && assistant?.streamOutput != false &&
            LocalSettings.current.displaySetting.enableGenerationSizeAnimation,
    )?.value ?: reasoning.reasoning
    val displayContent = remember(visible, assistant, depth, macroResolver, promptPresets) {
        visible.runAssistantRegexes(
            assistant = assistant,
            placement = RegexPlacement.REASONING,
            isMarkdown = true,
            isPrompt = false,
            depth = depth,
            macroResolver = macroResolver,
            promptPresets = promptPresets,
        )
    }
    val showEdit = reasoning.finishedAt != null && onEditRequest != null
    val frame = key(messageId, reasoning.createdAt, assistant, depth, macroResolver, promptPresets) {
        rememberBubbleParagraphs(visible, displayContent, stepLoading, keepFootnotesTogether = false)
    }
    val paragraphs = remember(frame, showEdit) {
        frame.paragraphs.filter { it.isNotBlank() }
            // 正则隐藏全部正文时仍保留原思考块的编辑入口。
            .ifEmpty { if (showEdit) listOf("") else emptyList() }
    }
    if (paragraphs.isEmpty()) return

    var showAll by rememberSaveable(reasoning.createdAt.toString()) { mutableStateOf(false) }
    val window = remember(paragraphs.size, showAll) { innerBubbleWindow(paragraphs.size, showAll) }

    val sizeRatio = rememberChatAppearance(LocalSettings.current.displaySetting).typography.sizeRatio
    val bodySmallStyle = MaterialTheme.typography.bodySmall
    val innerTextStyle = bodySmallStyle.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = bodySmallStyle.fontSize * sizeRatio,
        lineHeight = bodySmallStyle.lineHeight * sizeRatio,
        fontWeight = FontWeight.Normal,
        fontFamily = LocalTextStyle.current.fontFamily,
    )
    val innerBubbleStyle = bubbleStyle.copy(
        visible = true,
        opacity = 1f,
        colorHex = null,
        material = BubbleMaterial.SOLID,
        stack = null,
    )
    val innerColor = MaterialTheme.colorScheme.surfaceContainerHighest

    SelectableContent(
        group = MessageSelectionGroup(
            messageId = messageId,
            slot = "inner_reasoning:${reasoning.createdAt}",
        )
    ) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            window.indices.fastForEach { paragraphIndex ->
                if (paragraphIndex == ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX) {
                    key("expand_${reasoning.createdAt}") {
                        ChatBubbleSurface(
                            style = innerBubbleStyle,
                            defaultColor = innerColor,
                            defaultContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { showAll = true },
                            tailAtEnd = tailAtEnd,
                        ) {
                            Text(
                                text = stringResource(R.string.roleplay_inner_bubbles_expand_more, window.hiddenCount),
                                style = innerTextStyle.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                } else {
                    key("${reasoning.createdAt}:$paragraphIndex") {
                        ChatBubbleSurface(
                            style = innerBubbleStyle,
                            defaultColor = innerColor,
                            defaultContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            tailAtEnd = tailAtEnd,
                        ) {
                            val text = paragraphs[paragraphIndex]
                            if (showEdit && paragraphIndex == paragraphs.lastIndex) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (text.isNotEmpty()) {
                                        BetterText(text, Modifier.weight(1f, fill = false), style = innerTextStyle)
                                    }
                                    ReasoningEditIcon(
                                        onEditRequest = { onEditRequest(reasoning) },
                                        editDisabled = reasoning.isProviderSigned(),
                                    )
                                }
                            } else {
                                BetterText(text = text, style = innerTextStyle)
                            }
                        }
                    }
                }
            }
            if (showAll && paragraphs.size > ROLEPLAY_INNER_BUBBLE_MAX_VISIBLE) {
                TextButton(
                    onClick = { showAll = false },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text(stringResource(R.string.chat_message_long_collapse))
                }
            }
        }
    }
}
