package app.androidrik.rikkahub.data.ai.transformers

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.messagesForRequest
import app.androidrik.ai.ui.isGroupChatProjection
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import kotlin.uuid.Uuid

class TransformerContext(
    val context: Context,
    val model: Model,
    val assistant: Assistant,
    val settings: Settings,
    val conversationModeInjectionIds: Set<Uuid> = emptySet(),
    val conversationLorebookIds: Set<Uuid> = emptySet(),
    val processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
    val workspaceCwd: String? = null,
    val tavernMacroVars: MutableMap<String, String> = mutableMapOf(),
    /** Request-local worldbook timing state; null keeps the legacy stateless path. */
    val worldBookTimingSession: WorldBookTimingSession? = null,
    /** 这次请求带了 read_document 读取附件工具，长附件可以只附开头一段 */
    val canReadDocuments: Boolean = false,
)

interface MessageTransformer {
    /**
     * 消息转换器，用于对消息进行转换
     *
     * 对于输入消息，消息会转换被提供给API模块
     *
     * 对于输出消息，会对消息输出chunk进行转换
     */
    suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }

    /**
     * 本 transformer 在**输出**里标记的"易变区段"（时间、占位符替换值这类每轮都不同的片段）。
     *
     * 计数侧将至少 16 字符的变化窗口扩展到完整 tokenizer 边界，稳定块查缓存，变化块直接计数。
     * 返回与 [transformed] 等长、按消息索引对齐的 UTF-16 字符区间；坐标为 Text parts 用单个换行
     * 拼接后的正文，不含附件或工具输出。`null`（默认）= 本转换器未提供优化标注，并不证明内容稳定。
     *
     * 不实现它不会影响任何现有 transformer：默认等价于"没有易变区段"。
     */
    fun volatileSpans(
        ctx: TransformerContext,
        original: List<UIMessage>,
        transformed: List<UIMessage>,
    ): List<List<IntRange>>? = null
}

interface InputMessageTransformer : MessageTransformer

interface OutputMessageTransformer : MessageTransformer {
    /**
     * 流式生成过程中是否仅需处理最后一条消息。
     *
     * 为 true 时，`streamOutputTransforms` / `streamVisualTransforms` 只把末条消息传给
     * 本转换器并在原地替换回列表末尾，避免长会话每个刷新窗对全部历史消息重扫。
     * 生成结束（`onGenerationFinish`）和最终收尾仍走全量列表。
     */
    val affectsOnlyLatestOnStream: Boolean
        get() = false

    /**
     * 一个视觉的转换，例如转换think tag为reasoning parts
     * 但是不实际转换消息，因为流式输出需要处理消息delta chunk
     * 不能还没结束生成就transform，因此提供一个visualTransform
     */
    suspend fun visualTransform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }

    /**
     * 消息生成完成后调用
     */
    suspend fun onGenerationFinish(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }
}

suspend fun List<UIMessage>.transforms(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
    conversationModeInjectionIds: Set<Uuid> = emptySet(),
    conversationLorebookIds: Set<Uuid> = emptySet(),
    processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
    workspaceCwd: String? = null,
    onTransformerTiming: ((index: Int, name: String, nanos: Long) -> Unit)? = null,
    worldBookTimingSession: WorldBookTimingSession? = null,
    canReadDocuments: Boolean = false,
): List<UIMessage> {
    val ctx = TransformerContext(
        context = context,
        model = model,
        assistant = assistant,
        settings = settings,
        conversationModeInjectionIds = conversationModeInjectionIds,
        conversationLorebookIds = conversationLorebookIds,
        processingStatus = processingStatus,
        workspaceCwd = workspaceCwd,
        worldBookTimingSession = worldBookTimingSession,
        canReadDocuments = canReadDocuments,
    )
    return transformsCollectingVolatileSpans(
        ctx = ctx,
        transformers = transformers,
        onTransformerTiming = onTransformerTiming,
        collectAnnotations = false,
    ).messages
}

/** [transforms] 的带易变区段版本：输出消息 + 每条消息内已合并的易变区间。 */
class TransformedMessages(
    val messages: List<UIMessage>,
    /** 与 messages 等长；无标记的消息是空列表。 */
    val volatileSpans: List<List<IntRange>>,
)

suspend fun List<UIMessage>.transformsCollectingVolatileSpans(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
    conversationModeInjectionIds: Set<Uuid> = emptySet(),
    conversationLorebookIds: Set<Uuid> = emptySet(),
    processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
    workspaceCwd: String? = null,
    onTransformerTiming: ((index: Int, name: String, nanos: Long) -> Unit)? = null,
    worldBookTimingSession: WorldBookTimingSession? = null,
    canReadDocuments: Boolean = false,
): TransformedMessages = transformsCollectingVolatileSpans(
    ctx = TransformerContext(
        context = context,
        model = model,
        assistant = assistant,
        settings = settings,
        conversationModeInjectionIds = conversationModeInjectionIds,
        conversationLorebookIds = conversationLorebookIds,
        processingStatus = processingStatus,
        workspaceCwd = workspaceCwd,
        worldBookTimingSession = worldBookTimingSession,
        canReadDocuments = canReadDocuments,
    ),
    transformers = transformers,
    onTransformerTiming = onTransformerTiming,
)

private suspend fun List<UIMessage>.transformsCollectingVolatileSpans(
    ctx: TransformerContext,
    transformers: List<MessageTransformer>,
    onTransformerTiming: ((index: Int, name: String, nanos: Long) -> Unit)? = null,
    collectAnnotations: Boolean = true,
): TransformedMessages {
    val inputChain = transformers.any { it is InputMessageTransformer }
    val notices = if (inputChain) filter { it.isExternalNotice || it.isGroupChatProjection }.associateBy { it.id } else emptyMap()
    var result = this
    var spans: List<List<IntRange>> = List(result.size) { emptyList() }
    transformers.forEachIndexed { index, transformer ->
        val before = result
        if (onTransformerTiming == null) {
            result = transformer.transform(ctx, before)
        } else {
            val started = System.nanoTime()
            try {
                result = transformer.transform(ctx, before)
            } finally {
                onTransformerTiming(index, transformer.javaClass.simpleName, System.nanoTime() - started)
            }
        }
        // 外部结果不套用户模板/宏/插件改写；只在最终请求副本上增加兼容 framing。
        if (notices.isNotEmpty()) result = result.map { notices[it.id] ?: it }
        if (!collectAnnotations) return@forEachIndexed
        // Match by message id, not list index: transformers may insert/delete/reorder messages.
        val previous = before.withIndex().associateBy { it.value.id }
        val declared = runCatching { transformer.volatileSpans(ctx, before, result) }.getOrNull()
            ?.takeIf { it.size == result.size }
        spans = result.mapIndexed { outputIndex, output ->
            val prior = previous[output.id]
            val retained = prior?.let {
                val oldRanges = spans.getOrElse(it.index) { emptyList() }
                if (oldRanges.isEmpty()) emptyList() else
                    rebaseVolatileRanges(it.value.countingBody(), output.countingBody(), oldRanges)
            }.orEmpty()
            val extra = declared?.get(outputIndex).orEmpty()
            if (retained.isEmpty() && extra.isEmpty()) emptyList() else
                mergeVolatileRanges(retained + extra, output.countingBody().length)
        }
    }
    return TransformedMessages(if (inputChain) result.messagesForRequest() else result, spans)
}

/** Each participant may transform only the reply being generated, never an earlier speaker's text. */
internal suspend fun List<UIMessage>.transformGroupReply(
    assistant: Assistant,
    transform: suspend (List<UIMessage>) -> List<UIMessage>,
): List<UIMessage> = if (assistant.groupChatContext != null && size > 1) {
    dropLast(1) + transform(listOf(last()))
} else transform(this)

suspend fun List<UIMessage>.visualTransforms(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    val ctx = TransformerContext(context, model, assistant, settings)
    return transformGroupReply(assistant) { scoped -> transformers.fold(scoped) { acc, transformer ->
        if (transformer is OutputMessageTransformer) transformer.visualTransform(ctx, acc) else acc
    } }
}

/**
 * 流式增量输出转换：对声明 [OutputMessageTransformer.affectsOnlyLatestOnStream] 的内置转换器
 * 仅传入末条消息，未变化时直接复用原列表实例。
 */
internal suspend fun List<UIMessage>.streamOutputTransforms(
    transformers: List<OutputMessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    if (isEmpty() || transformers.isEmpty()) return this
    val ctx = TransformerContext(context, model, assistant, settings)
    return applyStreamOutputChain(ctx, transformers, visual = false)
}

/**
 * 流式增量视觉转换：对声明 [OutputMessageTransformer.affectsOnlyLatestOnStream] 的内置转换器
 * 仅传入末条消息，未变化时直接复用原列表实例。
 */
internal suspend fun List<UIMessage>.streamVisualTransforms(
    transformers: List<OutputMessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    if (isEmpty() || transformers.isEmpty()) return this
    val ctx = TransformerContext(context, model, assistant, settings)
    return applyStreamOutputChain(ctx, transformers, visual = true)
}

private suspend fun List<UIMessage>.applyStreamOutputChain(
    ctx: TransformerContext,
    transformers: List<OutputMessageTransformer>,
    visual: Boolean,
): List<UIMessage> {
    var acc = this
    for (transformer in transformers) {
        if ((transformer.affectsOnlyLatestOnStream || ctx.assistant.groupChatContext != null) && acc.isNotEmpty()) {
            val tail = acc.last()
            val single = listOf(tail)
            val updated = if (visual) transformer.visualTransform(ctx, single) else transformer.transform(ctx, single)
            if (updated.size == 1) {
                val updatedTail = updated[0]
                if (updatedTail !== tail && updatedTail != tail) {
                    acc = acc.dropLast(1) + updatedTail
                }
            } else {
                acc = acc.dropLast(1) + updated
            }
        } else {
            acc = if (visual) transformer.visualTransform(ctx, acc) else transformer.transform(ctx, acc)
        }
    }
    return acc
}

suspend fun List<UIMessage>.onGenerationFinish(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    val ctx = TransformerContext(context, model, assistant, settings)
    return transformGroupReply(assistant) { scoped -> transformers.fold(scoped) { acc, transformer ->
        if (transformer is OutputMessageTransformer) transformer.onGenerationFinish(ctx, acc) else acc
    } }
}
