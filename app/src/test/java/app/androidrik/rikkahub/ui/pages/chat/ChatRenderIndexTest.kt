package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.ChatLayout
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.message.ChatMessageSlice
import app.androidrik.rikkahub.ui.components.message.plainTextChunks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class ChatRenderIndexTest {
    @Test fun `preview projection reuses only an unchanged prefix and handles surrogate boundaries`() = runBlocking {
        val message = UIMessage.assistant("")
        val session = MessageDocumentSession(17)
        val nodeId = Uuid.random()
        suspend fun preview(text: String): AtomicPreview {
            val input = StaticMessageInput(nodeId, message.copy(parts = listOf(UIMessagePart.Text(text))),
                null, false, "", streaming = true)
            val doc = session.prepare(input)
            return requireNotNull(doc.previewEntry(0, doc.lazyUnits(0)!!.first().id))
        }
        val prefix = "```text\n".padEnd(2999, 'a')
        val source = prefix + "🌱" + "b".repeat(25_000)
        val original = preview(source)
        assertEquals(prefix, original.display)
        assertSame(original, preview(source + "tail"))
        val changed = preview(source.replaceFirst("aaa", "xyz"))
        assertNotSame(original, changed)
        assertTrue(changed.display.contains("xyz"))
    }

    @Test fun largeContainerPreviewKeepsReadableMarkerAndOriginalDocument() {
        val calloutSource = "::: warning\n" + "text ".repeat(6000) + "\n:::"
        val calloutDoc = me.rerere.bettertext.markdown.MarkdownStreamParser().parseRenderDocument(calloutSource)
        assertTrue(atomicBlockPreview(calloutDoc, calloutDoc.units.single())!!.startsWith("> [!warning]"))
        assertEquals(calloutSource, calloutDoc.document.source)

        val tabsSource = "::: tabs\n::: tab Main\n" + "step ".repeat(5500) + "\n:::\n:::"
        val tabsDoc = me.rerere.bettertext.markdown.MarkdownStreamParser().parseRenderDocument(tabsSource)
        val preview = atomicBlockPreview(tabsDoc, tabsDoc.units.single())!!
        assertTrue(preview.startsWith("> [!tabs]"))
        assertFalse("\\!" in preview)
        assertEquals(tabsSource, tabsDoc.document.source)
    }

    @Test fun `pacing changes only the active parser prefix and finalizes the entire source`() = runBlocking {
        val prefix = "early paragraph\n\n".repeat(600)
        val text = prefix + "end of reply"
        val input = StaticMessageInput(Uuid.random(), UIMessage.assistant(text), null, false, "", streaming = true)
        val inputs = listOf(input)
        val shown = inputs.withStreamingPrefix(prefix).single()
        assertEquals(text, input.message.toText())
        assertTrue(input.canRetain(shown))
        val session = MessageDocumentSession(42)
        val doc = session.prepare(shown)
        assertEquals(prefix, doc.markdown.getValue(0).document.source)
        val documents = StaticDocuments(inputs, mapOf(input.nodeId to doc), emptySet())
        val group = StaticTextGroup(input.message.id, 0, doc.epoch, input.nodeId)
        val messages = mapOf(input.message.id to input.message)
        assertEquals(text, documents.originalText(group, messages))
        assertNull(documents.originalText(group.copy(epoch = 41), messages))
        assertNull(documents.originalText(group.copy(partIndex = 1), messages))
        assertNull(documents.originalText(group.copy(nodeId = Uuid.random()), messages))
        assertNull(documents.originalText(group, emptyMap()))
        assertEquals(text, session.prepare(input.copy(streaming = false)).markdown.getValue(0).document.source)
        assertSame(inputs, inputs.withStreamingPrefix(null))
        assertSame(inputs, inputs.withStreamingPrefix("stale branch"))
        val finished = listOf(input.copy(streaming = false))
        assertSame(finished, finished.withStreamingPrefix(prefix))
    }

    @Test fun `stream session retains prefix identity and finalizes syntax without changing epoch`() = runBlocking {
        val message = UIMessage.assistant(("early paragraph\n\n".repeat(600)))
        val input = StaticMessageInput(Uuid.random(), message, null, false, "truncated", streaming = true)
        val session = MessageDocumentSession(72)
        val first = session.prepare(input)
        val nextInput = input.copy(message = message.copy(parts = listOf(UIMessagePart.Text(message.toText() + "\n\n```kotlin\nval a = 1"))))
        val next = session.prepare(nextInput)
        assertSame(first.markdown.getValue(0).units.first(), next.markdown.getValue(0).units.first())
        assertEquals(first.epoch, next.epoch)
        assertTrue(nextInput.canRetain(input))
        val finished = session.prepare(nextInput.copy(streaming = false))
        assertEquals(next.epoch, finished.epoch)
        assertEquals(nextInput.message.toText(), finished.markdown.getValue(0).document.source)
        assertFalse(nextInput.copy(message = UIMessage.assistant("different branch")).canRetain(input))
        assertFalse(nextInput.copy(message = message.copy(parts = listOf(UIMessagePart.Text("edited")))).canRetain(input))
    }

    @Test fun `settled slices keep identity and equal value across stream snapshots`() = runBlocking {
        val message = UIMessage.assistant("").toMessageNode()
        fun input(text: String) = StaticMessageInput(
            nodeId = message.id, message = message.currentMessage.copy(parts = listOf(UIMessagePart.Text(text))),
            assistant = null, folding = false, notice = "", streaming = true,
        )
        for (source in listOf(longText, "See note[^a].\n\n[^a]: explanation\n\n" + longText)) {
            val session = MessageDocumentSession(1)
            val first = index(listOf(message), session.prepare(input(source)))
                .rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            val next = index(listOf(message), session.prepare(input(source + "\n\nappended tail")))
                .rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            assertTrue(first.size > 10)
            val nextById = next.associateBy { it.unit.id }
            val settled = first.filter { it.unit.id in nextById }.dropLast(2)
            assertTrue(settled.isNotEmpty())
            for (old in settled) {
                val new = nextById.getValue(old.unit.id)
                assertEquals(old, new)
                assertSame(old.unit, new.unit)
                assertSame(old.footnotes, new.footnotes)
            }
        }
    }

    @Test fun `same length changes invalidate packed text and shared footnote definitions`() = runBlocking {
        val session = MessageDocumentSession(1)
        val input = StaticMessageInput(Uuid.random(), UIMessage.assistant(""), null, false, "", streaming = true)
        suspend fun prepare(word: String, note: String): StaticMessageDocument {
            val text = "$word[^1].\n\n[^1]: $note\n\n" + longText
            return session.prepare(input.copy(message = input.message.copy(parts = listOf(UIMessagePart.Text(text)))))
        }
        val first = prepare("start", "first")
        val changed = prepare("other", "later")
        assertNotEquals(first.lazyUnits(0)!!.first(), changed.lazyUnits(0)!!.first())
        assertNotEquals(first.footnotes(0).getValue("1"), changed.footnotes(0).getValue("1"))
        assertEquals(prepare("other", "later").footnotes(0), changed.footnotes(0))
    }

    @Test fun `stream session retains prefix markdown documents across appended tool calls and results`() = runBlocking {
        val longPrefix = "early paragraph\n\n".repeat(600)
        val baseMessage = UIMessage.assistant(longPrefix)
        val input1 = StaticMessageInput(Uuid.random(), baseMessage, null, false, "truncated", streaming = true)
        val session = MessageDocumentSession(99)
        val doc1 = session.prepare(input1)

        val pendingTool = UIMessagePart.Tool(toolCallId = "call-1", toolName = "read_file", input = "{\"path\":\"a.kt\"}")
        val input2 = input1.copy(message = baseMessage.copy(parts = listOf(UIMessagePart.Text(longPrefix), pendingTool)))
        assertTrue(input2.canRetain(input1))
        val doc2 = session.prepare(input2)
        assertEquals(doc1.epoch, doc2.epoch)
        assertSame(doc1.markdown.getValue(0), doc2.markdown.getValue(0))

        val executedTool = pendingTool.copy(output = listOf(UIMessagePart.Text("file content")))
        val input3 = input2.copy(
            message = baseMessage.copy(
                parts = listOf(
                    UIMessagePart.Text(longPrefix),
                    executedTool,
                    UIMessagePart.Text("after tool"),
                )
            )
        )
        assertTrue(input3.canRetain(input2))
        val doc3 = session.prepare(input3)
        assertEquals(doc1.epoch, doc3.epoch)
        assertSame(doc1.markdown.getValue(0), doc3.markdown.getValue(0))
    }

    private val longText = (0..149).joinToString("\n\n") { "段落 $it：" + "正文与内容。".repeat(18) }
    private val appearance = ChatAppearance()

    @Test fun proactiveFollowUpCardIsNotRepeatedForEachMarkdownSlice() {
        val message = UIMessage.user(longText).copy(
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger("run", proactive = true))
        )
        assertFalse(canPrepareStaticMessage(message, appearance, enabled = true, loading = false))
    }

    @Test fun paragraphBubblesSurviveLongMessageProjectionAndCitationsAppearOnce() = runBlocking {
        val text = "a".repeat(8100) + "\n\n```kt\none\n\ntwo\n```\n\n# title\ntext\n\nend"
        val node = UIMessage.assistant(text).copy(annotations = listOf(
            UIMessageAnnotation.UrlCitation("source", "https://example.org")
        )).toMessageNode()
        val input = StaticMessageInput(node.id, node.currentMessage, null, false, "", splitParagraphs = true)
        assertFalse(input.canRetain(input.copy(splitParagraphs = false)))
        for (streaming in listOf(true, false)) {
            val doc = prepareStaticMessage(input.copy(streaming = streaming), 1)
            val rows = index(listOf(node), doc).rows
            val slices = rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            assertEquals(4, slices.count { it.first })
            assertEquals(4, slices.count { it.last })
            val gaps = rows.filter { it.slice is ChatMessageSlice.Markdown }.drop(1).map { it.topGapDp }
            assertEquals(3, gaps.count { it == 4f })
            assertEquals(doc.markdown.getValue(0).document.blocks, slices.flatMap { it.unit.blocks })
            assertEquals(1, rows.count { it.slice is ChatMessageSlice.Citations })
            assertTrue(rows[rows.lastIndex - 1].slice is ChatMessageSlice.Citations)
        }
    }

    @Test fun mixedToolRepliesFilterPlaceholdersAndKeepOneCitationRowBeforeTranslation() = runBlocking {
        val placeholder = UIMessageAnnotation.UrlCitation("placeholder", "")
        val valid = UIMessageAnnotation.UrlCitation("source", "https://example.org")
        for (annotations in listOf(listOf(placeholder), listOf(placeholder, valid))) {
            val node = UIMessage.assistant(longText).copy(
                parts = listOf(
                    UIMessagePart.Text(longText),
                    UIMessagePart.Tool("call", "lookup", "{}", output = listOf(UIMessagePart.Text("ok"))),
                    UIMessagePart.Text("summary"),
                ),
                annotations = annotations,
                translation = "translation",
            ).toMessageNode()
            val rows = index(listOf(node), prepared(node)).rows
            val citations = rows.mapNotNull { it.slice as? ChatMessageSlice.Citations }
            if (valid in annotations) {
                assertEquals(listOf(valid), citations.single().items)
                val translationIndex = rows.indexOfFirst { it.slice == ChatMessageSlice.Translation }
                assertEquals(citations.single(), rows[translationIndex - 1].slice)
            } else assertTrue(citations.isEmpty())
        }
    }

    @Test fun `card preflight only scans eligible changed messages in the latest window`() {
        var scans = 0
        val cache = CardPreflight { message, config ->
            scans++
            config.autoRenderRawHtml && message.toText().endsWith("card")
        }
        val cfg = CardRenderConfig(enabled = true, autoRenderFencedHtml = true, autoRenderRawHtml = true,
            allowExternalResources = false, maxActiveCards = 2)
        fun check(message: UIMessage, config: CardRenderConfig = cfg, live: Boolean = false) =
            canPrepareStaticMessage(message, appearance, true, live, config, preflight = cache)
        val old = UIMessage.assistant(longText)
        assertFalse(check(UIMessage.assistant("short")))
        assertTrue(check(old, live = true))
        assertEquals(0, scans)
        repeat(40) { assertTrue(check(old)) }
        assertEquals(1, scans)
        val changed = old.copy(parts = listOf(UIMessagePart.Text(longText + "card")))
        repeat(2) { assertFalse(check(changed)) }
        assertEquals(2, scans)
        assertTrue(check(changed, cfg.copy(autoRenderRawHtml = false)))
        val fencedOff = cfg.copy(autoRenderFencedHtml = false, autoRenderRawHtml = false)
        assertTrue(check(changed, fencedOff))
        assertEquals(4, scans)
        cache.retain(emptySet())
        assertTrue(check(changed, fencedOff))
        assertEquals(5, scans)
    }

    @Test fun `each sliced reply shares its own definitions even when footnote ids coincide`() = runBlocking {
        suspend fun definition(note: String): List<me.rerere.bettertext.markdown.MarkdownBlock> {
            val message = UIMessage.assistant("ref[^1]\n\n$longText\n\n[^1]: $note")
            val node = message.toMessageNode()
            val doc = prepareStaticMessage(StaticMessageInput(node.id, message, null, false, ""), 1)
            val rows = index(listOf(node), doc).rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            assertTrue(rows.size > 1)
            assertSame(rows.first().footnotes, rows.last().footnotes)
            return rows.first().footnotes.getValue("1").children.also { assertTrue(it.isNotEmpty()) }
        }
        assertNotEquals(definition("first"), definition("second"))
    }

    @Test fun longBubblesKeepFootnotesAndDoNotApplyToUserText() = runBlocking {
        for (message in listOf(UIMessage.assistant("$longText\n\nref[^1]\n\n[^1]: note"), UIMessage.user(longText))) {
            val node = message.toMessageNode()
            val input = StaticMessageInput(node.id, message, null, false, "", splitParagraphs = true)
            val rows = index(listOf(node), prepareStaticMessage(input, 1)).rows
            val slices = rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            assertEquals(1, slices.count { it.first })
            assertEquals(1, slices.count { it.last })
            assertTrue(rows.none { it.slice is ChatMessageSlice.Citations })
        }
    }
    private fun prepared(node: MessageNode, epoch: Long = 1) = runBlocking {
        prepareStaticMessage(StaticMessageInput(node.id, node.currentMessage, null, false, "TRUNCATED"), epoch)
    }
    private fun index(nodes: List<MessageNode>, document: StaticMessageDocument?, checkpoint: Boolean = false): ChatRenderIndex {
        val ready = document?.let { mapOf(it.input.nodeId to it) }.orEmpty()
        return buildChatRenderIndex(nodes, StaticDocuments(document?.let { listOf(it.input) }.orEmpty(), ready, emptySet()),
            appearance, checkpoint, listOf("ConversationGoal", "ScrollBottomKey"))
    }

    @Test fun `logical message and alternate branch targets account for every unit and checkpoint`() {
        val first = UIMessage.user("question").toMessageNode()
        val long = UIMessage.assistant(longText).toMessageNode()
        val alternative = UIMessage.assistant("other branch")
        val last = MessageNode(messages = listOf(UIMessage.user("last"), alternative))
        val result = index(listOf(first, long, last), prepared(long), checkpoint = true)
        assertEquals(1, result.target(first.currentMessage.id))
        assertEquals(2, result.target(long.id))
        assertTrue(result.target(last.id) > 10)
        assertEquals(result.target(last.id), result.target(alternative.id))
        assertEquals(-1, result.target(Uuid.random()))
        assertEquals(result.rows.size + 3, result.totalCount)
        assertEquals(result.totalCount - 1, result.keyToIndex["ScrollBottomKey"])
        assertEquals(result.rows.size, result.rows.map { it.key }.distinct().size)
    }

    @Test fun `jump arrows navigate messages instead of individual paragraphs`() {
        val first = UIMessage.user("question").toMessageNode()
        val long = UIMessage.assistant(longText).toMessageNode()
        val last = UIMessage.user("last").toMessageNode()
        val result = index(listOf(first, long, last), prepared(long))
        val middle = result.nodeRanges.getValue(long.id).first + 5
        assertEquals(result.target(first.id), result.previousMessage(middle))
        assertEquals(result.target(last.id), result.nextMessage(middle))
        assertEquals(result.lastIndex, result.nextMessage(result.target(last.id)))
        assertEquals(result.target(last.id), result.previousMessage(result.lastIndex))
    }

    @Test fun `reply anchoring ignores hidden candidates and locates the first visible slice`() {
        val shown = UIMessage.assistant(longText)
        val hidden = UIMessage.assistant("other")
        val tail = MessageNode(messages = listOf(shown, hidden), selectIndex = 0)
        val result = index(listOf(UIMessage.user("question").toMessageNode(), tail), prepared(tail), checkpoint = true)
        assertTrue(result.nodeRanges.getValue(tail.id).count() > 1)
        assertEquals(2, result.replyStart(shown.id))
        assertEquals(-1, result.replyStart(hidden.id))
        assertEquals(2, result.target(hidden.id))
    }

    @Test fun `approval follow survives consuming the dock request but yields to new navigation`() {
        val controller = ChatListScrollController()
        val node = Uuid.random()
        controller.scrollToApproval(node)
        controller.consume(requireNotNull(controller.request).serial)
        assertNull(controller.request)
        assertEquals(node, controller.approvalNode)
        controller.scrollToMessage(node)
        assertNull(controller.approvalNode)
        controller.scrollToApproval(node)
        controller.cancel()
        assertNull(controller.approvalNode)
        controller.scrollToApproval(node)
        controller.scrollToBottomAfter(Uuid.random())
        assertNull(controller.approvalNode)
    }

    @Test fun `surviving unit keys and offsets remain anchored when earlier messages are inserted`() {
        val long = UIMessage.assistant(longText).toMessageNode()
        val document = prepared(long)
        val before = index(listOf(long), document)
        val row = before.rows[5]
        val anchor = before.anchor(row.key, 37)!!
        val after = index(listOf(UIMessage.user("inserted").toMessageNode(), long), document)
        assertEquals(before.keyToIndex.getValue(row.key) + 1 to 37, after.restore(anchor))
        assertEquals(row.key, after.rows[after.restore(anchor)!!.first].key)
    }

    @Test fun `reparsed document epochs restore by display offset and branch switches restore to node header`() {
        val long = UIMessage.assistant(longText).toMessageNode()
        val before = index(listOf(long), prepared(long, 1))
        val row = before.rows[5]
        val anchor = before.anchor(row.key, 12)!!
        val after = index(listOf(long), prepared(long, 2))
        val restored = after.restore(anchor)!!
        assertEquals(12, restored.second)
        assertEquals((row.slice as ChatMessageSlice.Markdown).unit.sourceRange,
            (after.rows[restored.first].slice as ChatMessageSlice.Markdown).unit.sourceRange)
        val branch = long.copy(messages = listOf(UIMessage.assistant("replacement")))
        assertEquals(0 to 0, index(listOf(branch), null).restore(anchor))
    }

    @Test fun `long stream mounts in background but a previously rendered host stays until ready`() = runBlocking {
        val node = UIMessage.assistant("## Sample\n\nBody with **emphasis**.\n\n".repeat(160)).toMessageNode()
        val input = StaticMessageInput(node.id, node.currentMessage, null, false, "", streaming = true)
        assertTrue(node.currentMessage.toText().length in STREAM_PREPARE_CHARS until LONG_MESSAGE_MIN_CHARS)
        assertFalse(canPrepareStaticMessage(input.message, appearance, true, false))
        assertTrue(canPrepareStaticMessage(input.message, appearance, true, true, minChars = input.minChars))
        fun waiting(value: StaticMessageInput) = buildChatRenderIndex(
            listOf(node), StaticDocuments(listOf(value), emptyMap(), emptySet()), appearance, false, emptyList(),
        ).rows
        assertTrue(waiting(input).any { it.slice is ChatMessageSlice.Preparing })
        assertNull(waiting(input.copy(retainHostWhilePreparing = true)).single().slice)
        val session = MessageDocumentSession(1)
        val showing = session.prepare(input)
        assertTrue(index(listOf(node), showing).rows.any { it.slice is ChatMessageSlice.Markdown })
        val finished = session.prepare(input.copy(streaming = false))
        assertEquals(input.message.toText(), finished.markdown.getValue(0).document.source)
        assertEquals(showing.lazyUnits(0)?.first()?.id, finished.lazyUnits(0)?.first()?.id)
    }

    @Test fun `placeholder does not duplicate parsing in a giant atomic paragraph fallback`() {
        val long = UIMessage.assistant("文".repeat(16_000)).toMessageNode()
        val document = prepared(long)
        val pending = buildChatRenderIndex(listOf(long), StaticDocuments(listOf(document.input), emptyMap(), emptySet()),
            appearance, false, listOf("ScrollBottomKey"))
        assertEquals(3, pending.rows.size)
        assertTrue(pending.rows[1].slice is ChatMessageSlice.Preparing)
        val ready = index(listOf(long), document)
        assertEquals(1, ready.rows.size)
        assertTrue(ready.rows.single().slice is ChatMessageSlice.Prepared)
        assertSame(document.markdown[0], (ready.rows.single().slice as ChatMessageSlice.Prepared).documents[0])
    }

    @Test fun `all layouts prepare while slicing requires standard solid geometry`() {
        val message = UIMessage.assistant(longText)
        assertTrue(canPrepareStaticMessage(message, appearance, true, false))
        assertTrue(canPrepareStaticMessage(message, appearance.copy(assistantBubble = ChatBubble()), true, false))
        assertTrue(canPrepareStaticMessage(message, appearance, true, true))
        assertFalse(canPrepareStaticMessage(message, appearance, false, false))
        assertTrue(canPrepareStaticMessage(message, appearance.copy(layout = ChatLayout(rendererId = "builtin.card")), true, false))
        assertFalse(canSliceMessage(message, appearance.copy(layout = ChatLayout(rendererId = "builtin.card"))))
        assertFalse(canSliceMessage(message, appearance.copy(assistantBubble = ChatBubble(material = BubbleMaterial.GRADIENT))))
    }

    @Test fun previewRowKeysSeparateParserLocalIdsAcrossMessagesAndParts() {
        val code = "```kotlin\n" + "val a = 1\n".repeat(3000) + "```"
        val first = UIMessage.assistant(code).copy(parts = listOf(
            UIMessagePart.Text(code), UIMessagePart.Tool("id", "tool", "{}"), UIMessagePart.Text(code),
        )).toMessageNode()
        val second = UIMessage.assistant(code).toMessageNode()
        val nodes = listOf(first, second)
        val docs = nodes.associate { it.id to prepared(it) }
        val rows = buildChatRenderIndex(
            nodes, StaticDocuments(docs.values.map { it.input }, docs, emptySet()), appearance, false, emptyList(),
        ).rows.filter { (it.slice as? ChatMessageSlice.Markdown)?.preview != null }
        assertEquals(3, rows.size)
        assertEquals(1, rows.map { (it.slice as ChatMessageSlice.Markdown).unit.id }.distinct().size)
        assertEquals(3, rows.map { it.key }.distinct().size)
    }

    @Test fun `giant atoms preview literal source without changing parsed nodes or original data`() {
        for (source in listOf("文".repeat(100_000), "```kotlin\n" + "val a = 1\n".repeat(5000) + "```",
            "- item\n".repeat(5000), "|a|b|\n|---|---|\n" + "|one|two|\n".repeat(5000))) {
            val node = UIMessage.assistant(source).toMessageNode()
            val document = prepared(node)
            val result = index(listOf(node), document)
            val slices = result.rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
            if (source == "文".repeat(100_000)) {
                assertTrue(slices.size > 1)
                assertTrue(slices.all { it.preview == null })
                assertEquals(source, slices.joinToString("") { source.substring(it.unit.syntaxRange.start, it.unit.syntaxRange.end) })
                assertEquals(source, document.markdown.getValue(0).document.source)
                continue
            }
            assertTrue(slices.any { it.preview != null })
            assertTrue(slices.filter { it.preview != null }.all { it.preview!!.length <= 3000 })
            assertEquals(source, document.markdown.getValue(0).document.source)
            assertEquals(document.markdown.getValue(0).document.blocks, slices.flatMap { it.unit.blocks })
            assertEquals(source, node.currentMessage.toText())
        }
    }

    @Test fun `reading whole message can defer promotion without dropping prepared content`() {
        val node = UIMessage.assistant(longText).toMessageNode()
        val document = prepared(node)
        val result = buildChatRenderIndex(listOf(node), StaticDocuments(listOf(document.input), mapOf(node.id to document), emptySet()),
            appearance, false, listOf("ScrollBottomKey"), deferredNodes = setOf(node.id))
        assertEquals(1, result.rows.size)
        assertTrue(result.rows.single().slice is ChatMessageSlice.Prepared)
    }

    @Test fun `multiple text parts and original attachments stay in order without losing source`() {
        val message = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Text(longText),
            UIMessagePart.Image("file:///image.png"), UIMessagePart.Text(longText)))
        val node = message.toMessageNode()
        val document = prepared(node)
        val result = index(listOf(node), document)
        val markdown = result.rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
        assertEquals(setOf(0, 2), markdown.map { it.partIndex }.toSet())
        val imageRow = result.rows.indexOfFirst { it.slice is ChatMessageSlice.Part }
        assertTrue(imageRow > 10)
        assertTrue(result.rows.drop(imageRow + 1).any { (it.slice as? ChatMessageSlice.Markdown)?.partIndex == 2 })
        assertSame(message.parts, document.display.sourceParts)
        for (part in listOf(0, 2)) {
            val parsed = document.markdown.getValue(part)
            assertEquals(longText, parsed.document.source)
            assertEquals(parsed.document.blocks, markdown.filter { it.partIndex == part }.flatMap { it.unit.blocks })
        }
    }

    @Test fun `plain source chunks retain CRLF Markdown emoji and boundaries exactly`() {
        val text = ("line\r\n😀\n```raw```\n".repeat(5_000)) + "end"
        val chunks = plainTextChunks(text, 41)
        assertEquals(text, chunks.joinToString("") { text.substring(it.start, it.end) })
        assertTrue(chunks.all { it.end - it.start <= 41 })
        assertTrue(chunks.drop(1).none { text[it.start].isLowSurrogate() })
        assertEquals(emptyList<Any>(), plainTextChunks(""))
    }

    @Test fun `small static syntax units share bounded rows without splitting or dropping nodes`() {
        val node = UIMessage.assistant(longText + "\n\n```kotlin\n" + "val a = 1\n".repeat(300) + "```\n\nlast").toMessageNode()
        val document = prepared(node)
        val original = document.markdown.getValue(0).units.filter { it.blocks.isNotEmpty() }
        val rows = document.lazyUnits(0)!!
        assertTrue(rows.size < original.size / 2)
        assertEquals(original.flatMap { it.blocks }, rows.flatMap { it.blocks })
        assertEquals(original.filter { it.sourceRange.end - it.sourceRange.start > 1024 },
            rows.filter { it.sourceRange.end - it.sourceRange.start > 1024 })
        for (row in rows) {
            val first = original.first { it.id == row.id }
            assertEquals(first.firstBlockIndex, row.firstBlockIndex)
            assertEquals(first.sourceRange.start, row.sourceRange.start)
            assertTrue(original.any { it.sourceRange.end == row.sourceRange.end })
        }
    }

    @Test fun `scroll requests replace stale commands and distinguish an empty conversation before send`() {
        val controller = ChatListScrollController()
        controller.scrollToBottomAfter(null)
        val waiting = controller.request as ChatListScrollController.Request.Bottom
        assertTrue(waiting.waitForChange)
        controller.scrollToMessage(Uuid.random())
        controller.consume(waiting.serial)
        assertTrue(controller.request is ChatListScrollController.Request.Message)
        controller.cancel()
        assertNull(controller.request)
        controller.scrollToBottom()
        assertFalse((controller.request as ChatListScrollController.Request.Bottom).waitForChange)
    }

    @Test fun `large html and svg card blocks bypass static slicing and literal preview truncation`() = runBlocking {
        val hugeHtmlCard = "Intro paragraph\n\n```html-card\n<!-- title: Big Plot -->\n<div>" +
            "<p>row</p>".repeat(3_500) +
            "</div>\n```"
        val msg = UIMessage.assistant(hugeHtmlCard)
        val cfg = CardRenderConfig(
            enabled = true,
            autoRenderFencedHtml = true,
            autoRenderRawHtml = true,
            allowExternalResources = false,
            maxActiveCards = 2,
        )
        assertFalse(canPrepareStaticMessage(msg, appearance, true, loading = false, cardConfig = cfg))
        assertTrue(canPrepareStaticMessage(msg, appearance, true, loading = false, cardConfig = null))

        val hugeHtmlFence = "```html-card\n<div>" + "x".repeat(26_000) + "</div>\n```"
        val node = UIMessage.assistant(hugeHtmlFence).toMessageNode()
        val doc = prepareStaticMessage(StaticMessageInput(node.id, node.currentMessage, null, false, "TRUNCATED"), 1)
        val slices = index(listOf(node), doc).rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
        assertTrue(slices.all { it.preview == null })
    }

    @Test fun `buildChatRenderIndex reuses unchanged rows and lookup maps when previous is supplied`() = runBlocking {
        val base = UIMessage.assistant(longText).toMessageNode()
        val session = MessageDocumentSession(1)
        val doc1 = session.prepare(StaticMessageInput(base.id, base.currentMessage, null, false, "", streaming = true))
        val docs1 = StaticDocuments(listOf(doc1.input), mapOf(base.id to doc1), emptySet())
        val first = buildChatRenderIndex(listOf(base), docs1, appearance, false, listOf("ScrollBottomKey"))

        // A raw unpaced node update while the prepared document stays identical must keep the exact rows list.
        val updatedNode = base.copy(
            messages = listOf(base.currentMessage.copy(parts = listOf(UIMessagePart.Text(longText + "raw")))),
        )
        val sameDoc = buildChatRenderIndex(
            listOf(updatedNode), docs1, appearance, false, listOf("ScrollBottomKey"), previous = first,
        )
        assertSame(first.rows, sameDoc.rows)
        assertSame(first.keyToIndex, sameDoc.keyToIndex)
        assertSame(first.nodeRanges, sameDoc.nodeRanges)

        // When a new tail slice arrives, settled earlier rows retain their exact instances.
        val doc2 = session.prepare(
            StaticMessageInput(
                base.id,
                base.currentMessage.copy(parts = listOf(UIMessagePart.Text(longText + "\n\nappended paragraph"))),
                null, false, "", streaming = true,
            ),
        )
        val docs2 = StaticDocuments(listOf(doc2.input), mapOf(base.id to doc2), emptySet())
        val grown = buildChatRenderIndex(
            listOf(updatedNode), docs2, appearance, false, listOf("ScrollBottomKey"), previous = sameDoc,
        )
        assertSame(first.rows[0], grown.rows[0])
        assertSame(first.rows[1], grown.rows[1])
    }
}
