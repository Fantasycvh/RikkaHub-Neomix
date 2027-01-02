package app.androidrik.rikkahub.ui.pages.chat

import android.os.Trace
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.rikkahub.data.ai.transformers.buildDisplayRegexMacroResolver
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.message.ChatMessageSlice
import app.androidrik.rikkahub.ui.components.message.MessageDisplayDocument
import app.androidrik.rikkahub.ui.components.message.MessagePartBlock
import app.androidrik.rikkahub.ui.components.message.displayableCitations
import app.androidrik.rikkahub.ui.components.message.messageDisplayDocument
import app.androidrik.rikkahub.ui.components.message.messageMarkdownText
import app.androidrik.rikkahub.ui.components.richtext.normalizeMarkdownForDisplay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.conflate
import me.rerere.bettertext.markdown.MarkdownFootnotes
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownRenderDocument
import me.rerere.bettertext.markdown.MarkdownRenderRange
import me.rerere.bettertext.markdown.MarkdownRenderUnit
import me.rerere.bettertext.markdown.MarkdownStreamParser
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.uuid.Uuid

internal const val LONG_MESSAGE_MIN_CHARS = 8_000
// Promote live replies before a mid-sized mixed document becomes expensive to lay out as one row.
// History keeps the higher threshold; never lower it just because the last message is loading.
internal const val STREAM_PREPARE_CHARS = 4_096
private const val MIN_LAZY_UNITS = 4
internal const val LARGE_ATOMIC_BLOCK_CHARS = 24_000
private val LARGE_ATOMIC_CARD_EXEMPT_LANGUAGES = setOf(
    "html", "htm", "html-card", "rikka-card", "rikka-status", "svg", "svg-card", "mermaid",
)

internal data class AtomicPreview(val prefix: String, val container: Boolean, val display: String)

private fun MarkdownRenderUnit.needsPreview(): Boolean {
    if (sourceRange.end - sourceRange.start <= LARGE_ATOMIC_BLOCK_CHARS) return false
    val block = blocks.singleOrNull()
    if (block is MarkdownBlock.Paragraph && block.content.all { it is me.rerere.bettertext.markdown.MarkdownInline.Text }) {
        return false
    }
    return block !is MarkdownBlock.CodeBlock || block.language?.lowercase() !in LARGE_ATOMIC_CARD_EXEMPT_LANGUAGES
}

/** Literal preview only. Keep a bounded prefix, never the previous document or a parsed fragment. */
private fun MarkdownRenderUnit.projectPreview(source: String, previous: AtomicPreview?): AtomicPreview? {
    if (!needsPreview()) return null
    val start = sourceRange.start
    var end = start + 3000
    if (source[end].isLowSurrogate() && source[end - 1].isHighSurrogate()) end--
    val block = blocks.singleOrNull()
    val container = block is MarkdownBlock.Callout || block is MarkdownBlock.CustomContainer ||
        block is MarkdownBlock.Details
    if (previous != null && previous.container == container && previous.prefix.length == end - start &&
        source.regionMatches(start, previous.prefix, 0, end - start)
    ) return previous
    val prefix = source.substring(start, end)
    val readable = MarkdownFootnotes.readablePreview(prefix)
    val display = if (container) {
        me.rerere.bettertext.markdown.MarkdownContainers.readablePreview(readable)
    } else readable
    return AtomicPreview(prefix, container, display)
}

internal fun atomicBlockPreview(document: MarkdownRenderDocument, unit: MarkdownRenderUnit): String? =
    unit.projectPreview(document.renderSource, null)?.display

// Keep just the most recently composed window. No content hashes or retained document chains.
internal class CardPreflight(
    private val scan: (UIMessage, CardRenderConfig) -> Boolean = UIMessage::containsCard,
) {
    private data class Entry(
        val parts: List<UIMessagePart>, val fenced: Boolean, val raw: Boolean, val hasCard: Boolean,
    )

    private val entries = mutableMapOf<Uuid, Entry>()

    fun retain(ids: Set<Uuid>) { entries.keys.retainAll(ids) }

    fun hasCard(message: UIMessage, config: CardRenderConfig): Boolean {
        val fenced = config.autoRenderFencedHtml
        val raw = config.autoRenderRawHtml
        val cached = entries[message.id]
        val entry = if (cached != null && cached.parts === message.parts &&
            cached.fenced == fenced && cached.raw == raw
        ) cached else Entry(message.parts, fenced, raw, scan(message, config))
        entries[message.id] = entry
        return entry.hasCard
    }
}

private fun UIMessage.containsCard(config: CardRenderConfig) = parts.any {
    it is UIMessagePart.Text &&
        HtmlCardSplitter.hasHtmlCard(it.text, config.autoRenderFencedHtml, config.autoRenderRawHtml)
}

internal fun hasMessageFooter(message: UIMessage): Boolean =
    !message.isContextCheckpoint && message.annotations.none {
        it is UIMessageAnnotation.SubagentNotice || it is UIMessageAnnotation.ExternalNotice ||
            (it is UIMessageAnnotation.ScheduledTrigger && it.proactive)
    }

@Suppress("UNUSED_PARAMETER") // Layout/loading constrain slicing, not background preparation.
internal fun canPrepareStaticMessage(
    message: UIMessage,
    appearance: ChatAppearance,
    enabled: Boolean,
    loading: Boolean,
    cardConfig: CardRenderConfig? = null,
    minChars: Int = LONG_MESSAGE_MIN_CHARS,
    preflight: CardPreflight? = null,
): Boolean {
    if (!enabled || !hasMessageFooter(message)) return false
    if (message.role !in setOf(MessageRole.USER, MessageRole.ASSISTANT)) return false
    if (message.parts.none { it is UIMessagePart.Text && it.text.length >= minChars }) return false
    if (loading || cardConfig?.enabled != true) return true
    return !(preflight?.hasCard(message, cardConfig) ?: message.containsCard(cardConfig))
}

internal fun canSliceMessage(message: UIMessage, appearance: ChatAppearance): Boolean {
    val bubble = if (message.role == MessageRole.USER) appearance.userBubble else appearance.assistantBubble
    return appearance.layout.rendererId == "builtin.standard" &&
        (!bubble.visible || bubble.opacity <= 0f || bubble.material == BubbleMaterial.SOLID)
}

internal data class StaticMessageInput(val nodeId: Uuid, val message: UIMessage, val assistant: Assistant?, val folding: Boolean, val notice: String,
    val streaming: Boolean = false, val retainHostWhilePreparing: Boolean = false,
    val depth: Int? = null, val userNickname: String = "", val promptPresets: List<PromptPreset> = emptyList(),
    val cardConfig: CardRenderConfig? = null,
    val splitParagraphs: Boolean = false,
    val minChars: Int = if (streaming) STREAM_PREPARE_CHARS else LONG_MESSAGE_MIN_CHARS,
)
internal data class StaticTextGroup(val messageId: Uuid, val partIndex: Int, val epoch: Long, val nodeId: Uuid)
internal data class StaticMessageDocument(
    val input: StaticMessageInput,
    val epoch: Long,
    val display: MessageDisplayDocument,
    val markdown: Map<Int, MarkdownRenderDocument>,
    private val lazyRows: Map<Int, LazyTextRows?> = prepareLazyRows(input, markdown),
    private val selectionGroups: Map<Int, StaticTextGroup> = buildSelectionGroups(input, epoch, markdown, null),
) {
    val citations = displayableCitations(input.message.annotations)
    fun lazyUnits(part: Int) = lazyRows[part]?.units
    fun footnotes(part: Int) = lazyRows[part]?.footnotes.orEmpty()
    fun previewEntry(part: Int, id: Long) = lazyRows[part]?.previews?.get(id)
    fun preview(part: Int, unit: MarkdownRenderUnit) = previewEntry(part, unit.id)?.display
    fun startsBubble(part: Int, unit: MarkdownRenderUnit) = lazyRows[part]?.bubbleStarts?.contains(unit.id) == true
    fun selectionGroup(part: Int): StaticTextGroup =
        selectionGroups[part] ?: StaticTextGroup(input.message.id, part, epoch, input.nodeId)
}

private fun buildSelectionGroups(
    input: StaticMessageInput,
    epoch: Long,
    markdown: Map<Int, MarkdownRenderDocument>,
    reusable: StaticMessageDocument?,
): Map<Int, StaticTextGroup> {
    if (markdown.isEmpty()) return emptyMap()
    val canReuse = reusable != null &&
        reusable.epoch == epoch &&
        reusable.input.nodeId == input.nodeId &&
        reusable.input.message.id == input.message.id
    return buildMap(markdown.size) {
        for (part in markdown.keys) {
            put(
                part,
                if (canReuse) reusable.selectionGroup(part)
                else StaticTextGroup(input.message.id, part, epoch, input.nodeId),
            )
        }
    }
}

internal data class LazyTextRows(
    val units: List<MarkdownRenderUnit>,
    val bubbleStarts: Set<Long>,
    val footnotes: Map<String, MarkdownBlock.FootnoteItem>,
    val previews: Map<Long, AtomicPreview>,
)

// Prepare off-thread with the document. Pack small parser units first, so a short continuation
// can never be merged into a real paragraph and lose its spacing/selection boundary.
internal fun prepareLazyRows(
    input: StaticMessageInput,
    markdown: Map<Int, MarkdownRenderDocument>,
    reusable: StaticMessageDocument? = null,
): Map<Int, LazyTextRows?> = markdown.mapValues { (part, document) ->
    val source = document.renderSource
    val long = source.length >= input.minChars
    if (!input.splitParagraphs && !long) return@mapValues null
    val units = document.units.filter { it.blocks.isNotEmpty() }
    val starts = if (input.splitParagraphs && input.message.role == MessageRole.ASSISTANT &&
        !MarkdownFootnotes.hasDefinitions(document.document.source)
    ) units.filterToBubbleStarts(source) else emptySet()
    val lazy = starts.isNotEmpty() || (long &&
        (units.size >= MIN_LAZY_UNITS || units.any { it.needsPreview() }))
    val packed = if (lazy) {
        packStaticUnits(units, starts, reusable?.lazyUnits(part)?.associateBy { it.id }.orEmpty())
    } else units
    val rows = if (long && source.length > LARGE_ATOMIC_BLOCK_CHARS) {
        splitDenseParagraphs(source, packed, reusable, part)
    } else packed
    if (!lazy && rows === packed) return@mapValues null
    val previousNotes = reusable?.footnotes(part)
    val freshNotes = buildMap {
        for (block in document.document.blocks) if (block is MarkdownBlock.Footnotes) {
            for (item in block.items) putIfAbsent(item.id, item)
        }
    }
    // Stable map identity matters to Compose: a newly constructed equal lookup table still
    // invalidates an otherwise unchanged Markdown slice's slot.
    val notes = previousNotes?.takeIf { it == freshNotes } ?: freshNotes
    val previews = if (source.length <= LARGE_ATOMIC_BLOCK_CHARS) emptyMap() else buildMap {
        for (row in rows) {
            row.projectPreview(source, reusable?.previewEntry(part, row.id))?.let { put(row.id, it) }
        }
    }
    LazyTextRows(rows, starts, notes, previews)
}

// Use only parser-safe boundaries in the projected source. Never split a list, fence or container internally.
private fun List<MarkdownRenderUnit>.filterToBubbleStarts(source: String): Set<Long> = buildSet {
    for (index in 1 until this@filterToBubbleStarts.size) {
        val unit = this@filterToBubbleStarts[index]
        var offset = unit.syntaxRange.start - 1
        var breaks = 0
        while (offset >= 0 && source[offset].isWhitespace()) {
            if (source[offset--] == '\n') breaks++
            if (breaks == 2) {
                add(unit.id)
                break
            }
        }
    }
}

internal fun packStaticUnits(
    units: List<MarkdownRenderUnit>,
    bubbleStarts: Set<Long> = emptySet(),
    reusable: Map<Long, MarkdownRenderUnit> = emptyMap(),
): List<MarkdownRenderUnit> = buildList {
    val batch = mutableListOf<MarkdownRenderUnit>()
    fun flush() {
        if (batch.isEmpty()) return
        val first = batch.first()
        val candidate = if (batch.size == 1) first else first.copy(
            sourceRange = MarkdownRenderRange(first.sourceRange.start, batch.last().sourceRange.end),
            syntaxRange = MarkdownRenderRange(first.syntaxRange.start, batch.last().syntaxRange.end),
            blocks = batch.flatMap { it.blocks },
        )
        add(candidate.reusePacked(reusable[candidate.id]))
        batch.clear()
    }
    for (unit in units) {
        if (batch.isNotEmpty() && (unit.id in bubbleStarts || batch.size >= 8 ||
                unit.sourceRange.end - batch.first().sourceRange.start > 1024)) flush()
        batch += unit
    }
    flush()
}

// Packing creates a display-only row. Retain its identity while its source range and every
// contained block are unchanged, so settled Lazy rows keep equal slice parameters.
private fun MarkdownRenderUnit.reusePacked(old: MarkdownRenderUnit?): MarkdownRenderUnit {
    if (old == null || old.id != id || old.sourceRange != sourceRange || old.syntaxRange != syntaxRange ||
        old.firstBlockIndex != firstBlockIndex || old.blocks.size != blocks.size
    ) return this
    // A footnote pass may rebuild equal nodes. This runs off the UI thread, so value
    // comparison is acceptable there and keeps the settled display row's identity stable.
    return if (old == this) old else this
}

/** Called off the UI thread. No message copies, persistence changes or per-slice reparsing. */
internal suspend fun prepareStaticMessage(
    input: StaticMessageInput,
    epoch: Long,
    parsers: MutableMap<Int, MarkdownStreamParser> = mutableMapOf(),
    reusable: StaticMessageDocument? = null,
): StaticMessageDocument {
    val markdown = linkedMapOf<Int, MarkdownRenderDocument>()
    val canReusePartDoc = reusable != null &&
        input.streaming == reusable.input.streaming &&
        input.assistant == reusable.input.assistant &&
        input.notice == reusable.input.notice &&
        input.depth == reusable.input.depth &&
        input.userNickname == reusable.input.userNickname &&
        input.promptPresets == reusable.input.promptPresets &&
        input.cardConfig == reusable.input.cardConfig
    val displayMacroResolver by lazy(LazyThreadSafetyMode.NONE) {
        buildDisplayRegexMacroResolver(input.assistant, input.userNickname)
    }
    input.message.parts.forEachIndexed { index, part ->
        coroutineContext.ensureActive()
        if (part is UIMessagePart.Text && part.text.length >= input.minChars) {
            val previousPart = if (canReusePartDoc) {
                reusable.input.message.parts.getOrNull(index) as? UIMessagePart.Text
            } else {
                null
            }
            val cachedDoc = if (previousPart != null && previousPart.text == part.text) {
                reusable?.markdown?.get(index)
            } else {
                null
            }
            if (cachedDoc != null) {
                markdown[index] = cachedDoc
            } else {
                val source = messageMarkdownText(
                    text = part.text,
                    truncatedNotice = input.notice,
                    assistant = input.assistant,
                    role = input.message.role,
                    depth = input.depth,
                    macroResolver = displayMacroResolver,
                    promptPresets = input.promptPresets,
                )
                val cfg = input.cardConfig
                if (!input.streaming && cfg?.enabled == true &&
                    HtmlCardSplitter.hasHtmlCard(source, cfg.autoRenderFencedHtml, cfg.autoRenderRawHtml)
                ) {
                    return@forEachIndexed
                }
                markdown[index] = parsers.getOrPut(index) { MarkdownStreamParser() }
                    .parseRenderDocument(normalizeMarkdownForDisplay(source), streaming = input.streaming)
            }
        }
    }
    return StaticMessageDocument(input, epoch,
        messageDisplayDocument(input.message.id, input.message.parts, input.message.role, input.folding), markdown,
        prepareLazyRows(input, markdown, reusable),
        buildSelectionGroups(input, epoch, markdown, reusable),
    )
}

/**
 * Safe to keep the preceding display while an append is parsed.
 * 允许同一条消息在末尾追加工具调用、回填工具结果或追加新文本段时复用既有解析会话；非追加改写仍重建。
 */
internal fun StaticMessageInput.canRetain(previous: StaticMessageInput): Boolean =
    nodeId == previous.nodeId && message.id == previous.message.id && message.role == previous.message.role &&
        assistant == previous.assistant && folding == previous.folding && notice == previous.notice &&
        depth == previous.depth && userNickname == previous.userNickname &&
        promptPresets == previous.promptPresets && cardConfig == previous.cardConfig &&
        splitParagraphs == previous.splitParagraphs &&
        message.parts.size >= previous.message.parts.size &&
        previous.message.parts.indices.all { index ->
            val next = message.parts[index]
            val old = previous.message.parts[index]
            when {
                next is UIMessagePart.Text && old is UIMessagePart.Text -> next.text.startsWith(old.text)
                next is UIMessagePart.Tool && old is UIMessagePart.Tool -> next.toolCallId == old.toolCallId
                next is UIMessagePart.Reasoning && old is UIMessagePart.Reasoning ->
                    next.createdAt == old.createdAt && next.reasoning.startsWith(old.reasoning)
                else -> next == old
            }
        }

/** Owned exclusively by one serial background collector; parsers are never shared across jobs. */
internal class MessageDocumentSession(private val epoch: Long) {
    private val parsers = mutableMapOf<Int, MarkdownStreamParser>()
    private var previous: StaticMessageDocument? = null
    suspend fun prepare(input: StaticMessageInput): StaticMessageDocument {
        previous?.takeIf { it.input == input }?.let { return it }
        return prepareStaticMessage(input, epoch, parsers, reusable = previous).also { previous = it }
    }
}

internal data class StaticDocuments(
    val inputs: List<StaticMessageInput>,
    val ready: Map<Uuid, StaticMessageDocument>,
    val failed: Set<Uuid>,
    val pending: Set<Uuid> = computePendingNodes(inputs, ready, failed),
    val retainHostNodes: Set<Uuid> = computeRetainHostNodes(inputs),
) {
    fun originalText(group: Any?, messages: Map<Uuid, UIMessage>): String? {
        if (group !is StaticTextGroup) return null
        val doc = ready[group.nodeId] ?: return null
        if (doc.epoch != group.epoch || doc.input.message.id != group.messageId ||
            group.partIndex !in doc.markdown
        ) return null
        // The prepared document can still be a paced prefix. Always copy the current raw part.
        return (messages[group.messageId]?.parts?.getOrNull(group.partIndex) as? UIMessagePart.Text)?.text
    }
}

/** Only the parser sees a paced prefix. Actions, selection and indexing keep the source snapshot. */
internal fun List<StaticMessageInput>.withStreamingPrefix(prefix: String?): List<StaticMessageInput> {
    if (prefix == null) return this
    val tail = lastOrNull()?.takeIf { it.streaming } ?: return this
    val parts = tail.message.parts
    val text = parts.lastOrNull() as? UIMessagePart.Text ?: return this
    if (text.text.length < tail.minChars || prefix == text.text || !text.text.startsWith(prefix)) return this
    val shown = parts.dropLast(1) + text.copy(text = prefix)
    return dropLast(1) + tail.copy(message = tail.message.copy(parts = shown))
}

@Composable
internal fun rememberStaticDocuments(
    conversationId: Uuid,
    nodes: List<MessageNode>,
    assistant: Assistant?,
    appearance: ChatAppearance,
    enabled: Boolean,
    loading: Boolean,
    folding: Boolean,
    notice: String,
    nodeDepths: List<Int?> = emptyList(),
    userNickname: String = "",
    promptPresets: List<PromptPreset> = emptyList(),
    assistants: List<Assistant> = emptyList(),
    streamingText: State<String>? = null,
    displaySetting: DisplaySetting? = null,
    cardConfig: CardRenderConfig? = null,
): StaticDocuments {
    // A restored long reply has no existing host to preserve. Avoid composing the whole
    // Markdown tree synchronously while its lazy rows are already being prepared.
    val streamed = remember(conversationId) { mutableMapOf<Uuid, Boolean>() }
    val live = nodes.lastOrNull()?.currentMessage?.takeIf { loading && it.role == MessageRole.ASSISTANT }
    if (live != null) SideEffect {
        if (live.parts.any { it is UIMessagePart.Text && it.text.isNotEmpty() && it.text.length < STREAM_PREPARE_CHARS } &&
            live.parts.none { it is UIMessagePart.Text && it.text.length >= STREAM_PREPARE_CHARS }
        ) streamed[live.id] = true else streamed.putIfAbsent(live.id, false)
    }
    val preflight = remember(conversationId) { CardPreflight() }
    val inputs = remember(conversationId, nodes, assistant, assistants, appearance, enabled, loading, folding, notice, nodeDepths, userNickname, promptPresets, displaySetting, cardConfig) {
        preflight.retain(nodes.mapTo(mutableSetOf()) { it.currentMessage.id })
        nodes.mapIndexedNotNull { index, node ->
            val current = node.currentMessage
            val minChars = if (current.id == live?.id || current.id in streamed) {
                STREAM_PREPARE_CHARS
            } else LONG_MESSAGE_MIN_CHARS
            val effectiveAssistant = if (current.groupSpeakerId != null) {
                val actual = assistants.find { candidate -> candidate.id == current.groupSpeakerId }
                (actual ?: Assistant(id = requireNotNull(current.groupSpeakerId))).copy(
                    name = current.groupSpeakerName ?: actual?.name.orEmpty(),
                    useAssistantAvatar = true,
                    workspaceId = null,
                    extraWorkspaceIds = emptySet(),
                )
            } else {
                assistant
            }
            val effectiveCardConfig = displaySetting?.let { resolveCardRenderConfig(it, effectiveAssistant) } ?: cardConfig
            val splitParagraphs = displaySetting?.splitAssistantBubbleByParagraph == true &&
                current.role == MessageRole.ASSISTANT && appearance.assistantBubble.visible
            if (splitParagraphs && !canSliceMessage(current, appearance)) return@mapIndexedNotNull null
            current.takeIf {
                canPrepareStaticMessage(
                    message = it,
                    appearance = appearance,
                    enabled = enabled,
                    loading = loading && index == nodes.lastIndex,
                    cardConfig = effectiveCardConfig,
                    minChars = minChars,
                    preflight = preflight,
                )
            }?.let {
                StaticMessageInput(
                    nodeId = node.id,
                    message = it,
                    assistant = effectiveAssistant,
                    folding = folding,
                    notice = notice,
                    streaming = loading && index == nodes.lastIndex && it.role == MessageRole.ASSISTANT,
                    retainHostWhilePreparing = streamed[it.id] == true,
                    minChars = minChars,
                    depth = nodeDepths.getOrNull(index),
                    userNickname = userNickname,
                    promptPresets = promptPresets,
                    cardConfig = effectiveCardConfig,
                    splitParagraphs = splitParagraphs,
                )
            }
        }
    }
    val sequence = remember(conversationId) { AtomicLong() }
    val latestInputs by rememberUpdatedState(inputs)
    val latestStreamingText by rememberUpdatedState(streamingText)
    var result by remember(conversationId) { mutableStateOf(emptyMap<Uuid, StaticMessageDocument>() to emptySet<Uuid>()) }
    LaunchedEffect(conversationId) {
        val sessions = mutableMapOf<Uuid, Pair<StaticMessageInput, MessageDocumentSession>>()
        snapshotFlow {
            val inputsNow = latestInputs
            val last = inputsNow.lastOrNull()?.takeIf { it.streaming }
            val part = last?.message?.parts?.lastOrNull() as? UIMessagePart.Text
            if (part != null && part.text.length >= last.minChars) {
                inputsNow.withStreamingPrefix(latestStreamingText?.value)
            } else inputsNow
        }.conflate().collect { snapshot ->
            result = withContext(Dispatchers.Default) {
                sessions.keys.retainAll(snapshot.map { it.nodeId }.toSet())
                val prepared = linkedMapOf<Uuid, StaticMessageDocument>()
                val failed = mutableSetOf<Uuid>()
                for (input in snapshot) {
                    ensureActive()
                    val session = sessions[input.nodeId]?.takeIf { input.canRetain(it.first) }?.second
                        ?: MessageDocumentSession(sequence.incrementAndGet())
                    sessions[input.nodeId] = input to session
                    Trace.beginSection("Chat.prepareDocument")
                    try {
                        prepared[input.nodeId] = session.prepare(input)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed += input.nodeId
                        sessions.remove(input.nodeId)
                    } finally {
                        Trace.endSection()
                    }
                }
                prepared to failed
            }
        }
    }
    val previousValid = remember(conversationId) { arrayOfNulls<Map<Uuid, StaticMessageDocument>>(1) }
    val valid = remember(inputs, result) {
        val next = inputs.mapNotNull { input -> result.first[input.nodeId]?.takeIf { input.canRetain(it.input) }
            ?.let { input.nodeId to it } }.toMap()
        val old = previousValid[0]
        if (old != null && old.size == next.size && next.entries.all { (k, v) -> old[k] === v }) {
            old
        } else {
            previousValid[0] = next
            next
        }
    }
    val failed = remember(inputs, result.second) {
        if (result.second.isEmpty() || inputs.isEmpty()) emptySet()
        else result.second.intersect(inputs.mapTo(mutableSetOf()) { it.nodeId })
    }
    val pending = remember(inputs, valid, failed) {
        computePendingNodes(inputs, valid, failed)
    }
    val retainHostNodes = remember(inputs) {
        computeRetainHostNodes(inputs)
    }
    return StaticDocuments(inputs, valid, failed, pending, retainHostNodes)
}

private fun computePendingNodes(
    inputs: List<StaticMessageInput>,
    ready: Map<Uuid, StaticMessageDocument>,
    failed: Set<Uuid>,
): Set<Uuid> {
    if (inputs.isEmpty()) return emptySet()
    var result: MutableSet<Uuid>? = null
    for (input in inputs) {
        val id = input.nodeId
        if (id !in ready && id !in failed) {
            if (result == null) result = LinkedHashSet()
            result.add(id)
        }
    }
    return result ?: emptySet()
}

private fun computeRetainHostNodes(inputs: List<StaticMessageInput>): Set<Uuid> {
    if (inputs.isEmpty()) return emptySet()
    var result: MutableSet<Uuid>? = null
    for (input in inputs) {
        if (input.retainHostWhilePreparing) {
            if (result == null) result = LinkedHashSet()
            result.add(input.nodeId)
        }
    }
    return result ?: emptySet()
}

internal fun defaultRowContentType(slice: ChatMessageSlice?, isCheckpoint: Boolean): String = when {
    isCheckpoint -> "checkpoint"
    slice is ChatMessageSlice.Markdown && slice.preview != null -> "md_preview"
    slice is ChatMessageSlice.Markdown -> "md_slice"
    slice == ChatMessageSlice.Header -> "header"
    slice == ChatMessageSlice.Footer -> "footer"
    else -> "message"
}

internal data class ChatRenderRow(
    val key: String,
    val nodeIndex: Int,
    val nodeId: Uuid,
    val messageId: Uuid,
    val slice: ChatMessageSlice?,
    val topGapDp: Float,
    val firstInMessage: Boolean,
    val contentType: String = defaultRowContentType(slice, isCheckpoint = false),
)

internal data class ChatReadAnchor(val key: String, val nodeId: Uuid?, val messageId: Uuid?, val partIndex: Int?, val sourceOffset: Int?, val pixelOffset: Int)

/** The only mapping from logical messages to actual list indices (including checkpoint/tail rows). */
internal class ChatRenderIndex(
    val nodes: List<MessageNode>,
    val rows: List<ChatRenderRow>,
    val hasCheckpoint: Boolean,
    val tailKeys: List<String>,
    /** 稀疏加载的「加载更早」行（列表最顶部的显式入口） */
    val hasLoadEarlier: Boolean = false,
    reusedKeyToIndex: Map<String, Int>? = null,
    reusedNodeRanges: Map<Uuid, IntRange>? = null,
) {
    val leadingCount = (if (hasLoadEarlier) 1 else 0) + (if (hasCheckpoint) 1 else 0)
    val totalCount = leadingCount + rows.size + tailKeys.size
    val lastIndex = (totalCount - 1).coerceAtLeast(0)
    val hasSlicedTail: Boolean get() = rows.lastOrNull()?.slice == ChatMessageSlice.Footer
    val keyToIndex = reusedKeyToIndex ?: buildMap {
        if (hasLoadEarlier) put(LOAD_EARLIER_KEY, 0)
        if (hasCheckpoint) put("CompactionCheckpoint", if (hasLoadEarlier) 1 else 0)
        rows.forEachIndexed { index, row -> put(row.key, leadingCount + index) }
        tailKeys.forEachIndexed { index, key -> put(key, leadingCount + rows.size + index) }
    }
    val nodeRanges: Map<Uuid, IntRange> = reusedNodeRanges ?: rows.withIndex().groupBy { it.value.nodeId }.mapValues { (_, entries) ->
        leadingCount + entries.first().index..leadingCount + entries.last().index
    }
    fun target(id: Uuid): Int = nodes.firstOrNull { it.id == id || it.messages.any { message -> message.id == id } }
        ?.let { nodeRanges[it.id]?.first } ?: -1
    // Navigation accepts inactive candidate IDs. Automatic scrolling must only target the displayed candidate.
    fun replyStart(id: Uuid): Int {
        val tail = rows.lastOrNull() ?: return -1
        if (tail.messageId == id) return nodeRanges.getValue(tail.nodeId).first
        val row = rows.indexOfFirst { it.messageId == id }
        return if (row < 0) -1 else leadingCount + row
    }
    fun previousMessage(index: Int): Int {
        val current = nodes.indexOfLast { (nodeRanges[it.id]?.first ?: Int.MAX_VALUE) <= index }
        if (index >= leadingCount + rows.size) return nodes.lastOrNull()?.let { nodeRanges[it.id]?.first } ?: 0
        return if (current <= 0) 0 else nodeRanges.getValue(nodes[current - 1].id).first
    }
    fun nextMessage(index: Int): Int {
        val current = nodes.indexOfLast { (nodeRanges[it.id]?.first ?: Int.MAX_VALUE) <= index }
        return nodes.getOrNull(current + 1)?.let { nodeRanges[it.id]?.first } ?: lastIndex
    }
    fun anchor(key: Any?, pixelOffset: Int): ChatReadAnchor? {
        val stringKey = key?.toString() ?: return null
        val row = keyToIndex[stringKey]?.let { rows.getOrNull(it - leadingCount) }
        val unit = row?.slice as? ChatMessageSlice.Markdown
        return ChatReadAnchor(stringKey, row?.nodeId, row?.messageId, unit?.partIndex, unit?.unit?.sourceRange?.start, pixelOffset)
    }
    fun restore(anchor: ChatReadAnchor): Pair<Int, Int>? {
        keyToIndex[anchor.key]?.let { return it to anchor.pixelOffset }
        val matching = rows.withIndex().filter { it.value.nodeId == anchor.nodeId && it.value.messageId == anchor.messageId }
        if (anchor.partIndex != null && anchor.sourceOffset != null) matching.firstOrNull { (_, row) ->
            val unit = row.slice as? ChatMessageSlice.Markdown
            unit?.partIndex == anchor.partIndex && anchor.sourceOffset in unit.unit.sourceRange.start until unit.unit.sourceRange.end
        }?.let { return leadingCount + it.index to anchor.pixelOffset }
        return anchor.nodeId?.let { nodeRanges[it]?.first }?.let { it to 0 }
    }
}

internal fun buildChatRenderIndex(
    nodes: List<MessageNode>,
    documents: StaticDocuments,
    appearance: ChatAppearance,
    hasCheckpoint: Boolean,
    tailKeys: List<String>,
    deferredNodes: Set<Uuid> = emptySet(),
    hasLoadEarlier: Boolean = false,
    previous: ChatRenderIndex? = null,
): ChatRenderIndex {
    val rows = mutableListOf<ChatRenderRow>()
    val pending = documents.pending
    nodes.forEachIndexed { nodeIndex, node ->
        val message = node.currentMessage
        val document = documents.ready[node.id]
        val lazy = node.id !in deferredNodes && canSliceMessage(message, appearance) &&
            document?.display?.body?.any { it.textDocumentId?.partIndex?.let(document::lazyUnits) != null } == true
        val boundaryGap = if (nodeIndex > 0 || hasCheckpoint || hasLoadEarlier) appearance.layout.listSpacingDp else 0f
        fun add(suffix: String, slice: ChatMessageSlice?, gap: Float, first: Boolean = false) {
            val key = if (first) node.id.toString() else "${node.id}:${message.id}:$suffix"
            val candidate = ChatRenderRow(
                key = key,
                nodeIndex = nodeIndex,
                nodeId = node.id,
                messageId = message.id,
                slice = slice,
                topGapDp = gap,
                firstInMessage = first,
                contentType = defaultRowContentType(slice, isCheckpoint = message.isContextCheckpoint),
            )
            val reused = previous?.keyToIndex?.get(key)?.let { oldIndex ->
                previous.rows.getOrNull(oldIndex - previous.leadingCount)
            }?.takeIf { it == candidate }
            rows += reused ?: candidate
        }
        if (!lazy && (node.id !in pending || node.id in deferredNodes ||
                node.id in documents.retainHostNodes || !canSliceMessage(message, appearance))) {
            val prepared = document?.takeUnless { node.id in deferredNodes && it.input.splitParagraphs }
            add("full", prepared?.let { ChatMessageSlice.Prepared(it.markdown) }, boundaryGap, true)
            return@forEachIndexed
        }
        add("header", ChatMessageSlice.Header, boundaryGap, true)
        val leading = message.annotations.any {
            it is UIMessageAnnotation.QuotedMessage || it is UIMessageAnnotation.PartialFailure ||
                it is UIMessageAnnotation.InvokedSkill
        } ||
            (message.role == MessageRole.ASSISTANT && (isContentFilterTruncation(message.finishReason) ||
                (nodeIndex == nodes.lastIndex && (message.finishIncomplete || isOutputLimitTruncation(message.finishReason)))))
        val firstBodyGap = if (appearance.layout.showHeader || leading) appearance.layout.messageGapDp else 0f
        if (document == null) add("preparing", ChatMessageSlice.Preparing, firstBodyGap)
        else document.display.body.forEachIndexed { bodyIndex, section ->
            val partIndex = section.textDocumentId?.partIndex
            val units = partIndex?.let(document::lazyUnits)
            val gap = if (bodyIndex == 0) firstBodyGap else appearance.layout.messageGapDp
            if (partIndex != null && units != null) {
                val group = document.selectionGroup(partIndex)
                units.forEachIndexed { index, unit ->
                    val newBubble = document.startsBubble(partIndex, unit)
                    val last = index == units.lastIndex || document.startsBubble(partIndex, units[index + 1])
                    val rowGap = if (index == 0) gap else if (newBubble) 4f else 0f
                    add("text:$partIndex:${document.epoch}:${unit.id}", ChatMessageSlice.Markdown(partIndex, unit,
                        first = index == 0 || newBubble, last = last, group = group,
                        preview = document.preview(partIndex, unit), footnotes = document.footnotes(partIndex),
                    ), rowGap)
                }
            } else add("part:${section.key}", ChatMessageSlice.Part(bodyIndex, document.markdown), gap)
        }
        if (document != null && document.citations.isNotEmpty()) {
            add("citations", ChatMessageSlice.Citations(document.citations), 0f)
        }
        if (message.translation != null && document != null) add("translation", ChatMessageSlice.Translation, appearance.layout.messageGapDp)
        add("footer", ChatMessageSlice.Footer, appearance.layout.messageGapDp)
    }
    if (previous != null &&
        previous.hasCheckpoint == hasCheckpoint &&
        previous.hasLoadEarlier == hasLoadEarlier &&
        previous.tailKeys == tailKeys &&
        previous.rows.size == rows.size &&
        rows.indices.all { rows[it] === previous.rows[it] }
    ) {
        val sameNodeIds = previous.nodes.size == nodes.size && nodes.indices.all { idx ->
            val oldNode = previous.nodes[idx]
            val newNode = nodes[idx]
            oldNode.id == newNode.id &&
                oldNode.messages.size == newNode.messages.size &&
                oldNode.messages.indices.all { m -> oldNode.messages[m].id == newNode.messages[m].id }
        }
        if (sameNodeIds) return previous
        return ChatRenderIndex(
            nodes = nodes,
            rows = previous.rows,
            hasCheckpoint = hasCheckpoint,
            tailKeys = previous.tailKeys,
            hasLoadEarlier = hasLoadEarlier,
            reusedKeyToIndex = previous.keyToIndex,
            reusedNodeRanges = previous.nodeRanges,
        )
    }
    return ChatRenderIndex(nodes, rows, hasCheckpoint, tailKeys, hasLoadEarlier)
}

/** 稀疏加载「加载更早」行在渲染索引里的键（与 LazyColumn item key 一致）。 */
internal const val LOAD_EARLIER_KEY = "LoadEarlierNodes"
