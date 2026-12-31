package app.androidrik.rikkahub.ui.hooks

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatInputStateDraftTest {

    private val imgA = UIMessagePart.Image("file:///files/upload/a.png")
    private val imgB = UIMessagePart.Image("file:///files/upload/b.png")
    private val imgNew = UIMessagePart.Image("file:///files/upload/a-new.png")
    private val docMissing = UIMessagePart.Document("file:///files/upload/missing.pdf", "missing.pdf", "application/pdf")

    @Test
    fun `2522 编辑期间移除重复引用不删原草稿文件且外部分享追加到原草稿`() {
        val state = ChatInputState()
        state.messageContent = listOf(imgB)
        state.setMessageText("草稿")
        state.editingMessage = Uuid.random()
        state.setContents(listOf(imgA, UIMessagePart.Text("历史正文")))

        val restored = ChatInputState().apply { restoreDraft(state.toDraft()) }
        for (input in listOf(state, restored)) {
            assertFalse(input.shouldDeleteFileOnRemove(imgB))
            assertTrue(input.shouldDeleteFileOnRemove(imgNew))
            input.exitEditingMode()
            input.appendText("分享")
            assertEquals("草稿\n分享", input.textContent.text.toString())
            assertEquals(listOf(imgB), input.messageContent)
        }
    }

    @Test
    fun `toDraft与restoreDraft完整往返编辑态分段下标替换映射与keepFollowing`() {
        val state = ChatInputState()
        val msgId = Uuid.random()
        val toolPart = UIMessagePart.Tool(toolCallId = "t1", toolName = "search", input = "{}")
        val originalParts = listOf(
            imgA,
            UIMessagePart.Text("首段"),
            toolPart,
            UIMessagePart.Text("尾段"),
            imgB,
        )
        state.editingMessage = msgId
        state.setContents(originalParts, textPartIndex = 1)
        state.editKeepFollowing = false
        state.replaceImage(imgA, imgNew.url)
        state.setMessageText("修改后的首段")

        val draft = state.toDraft()
        val restored = ChatInputState()
        restored.restoreDraft(draft)

        assertEquals(msgId, restored.editingMessage)
        assertFalse(restored.editKeepFollowing)
        assertEquals(
            listOf(
                imgNew,
                UIMessagePart.Text("修改后的首段"),
                toolPart,
                UIMessagePart.Text("尾段"),
                imgB,
            ),
            restored.getContents(),
        )
        // 原附件不允许就地删盘，替换后的新图允许就地删盘
        assertFalse(restored.shouldDeleteFileOnRemove(imgA))
        assertFalse(restored.shouldDeleteFileOnRemove(imgB))
        assertTrue(restored.shouldDeleteFileOnRemove(imgNew))
    }

    @Test
    fun `restoreDraft过滤磁盘不存在的本地附件并保留引用与技能`() {
        val quote = UIMessageAnnotation.QuotedMessage(
            messageId = Uuid.random(),
            role = MessageRole.USER,
            content = "quoted",
        )
        val state = ChatInputState()
        state.setMessageText("草稿正文")
        state.messageContent = listOf(imgA, docMissing)
        state.pendingQuote = quote
        state.pendingSkills = listOf("skill-a", "skill-b")

        val draft = state.toDraft()
        val restored = ChatInputState()
        restored.restoreDraft(draft) { url -> url != docMissing.url }

        assertEquals("草稿正文", restored.textContent.text.toString())
        assertEquals(listOf(imgA), restored.messageContent)
        assertEquals(quote, restored.pendingQuote)
        assertEquals(listOf("skill-a", "skill-b"), restored.pendingSkills)
        assertFalse(restored.isEditing())
    }

    @Test
    fun `reconcileDeletedEditingTarget 未修改则清空_已修改则退出编辑态保留内容`() {
        val originalParts = listOf(imgA, UIMessagePart.Text("原内容"))

        val untouched = ChatInputState()
        untouched.editingMessage = Uuid.random()
        untouched.setContents(originalParts)
        untouched.reconcileDeletedEditingTarget()
        assertFalse(untouched.isEditing())
        assertTrue(untouched.isEmpty())

        val edited = ChatInputState()
        edited.pendingQuote = UIMessageAnnotation.QuotedMessage(
            messageId = Uuid.random(),
            role = MessageRole.USER,
            content = "旧引用不应残留",
        )
        edited.editingMessage = Uuid.random()
        edited.setContents(originalParts)
        assertNull(edited.pendingQuote)
        edited.setMessageText("用户改写了很长一段")
        edited.reconcileDeletedEditingTarget()
        assertFalse(edited.isEditing())
        assertNull(edited.pendingQuote)
        assertEquals("用户改写了很长一段", edited.textContent.text.toString())
        assertEquals(listOf(imgA), edited.messageContent)
    }

    @Test
    fun `exitEditingMode 清理全部编辑内部字段并恢复原草稿`() {
        val state = ChatInputState()
        state.setMessageText("编辑前的草稿")
        state.editingMessage = Uuid.random()
        state.setContents(listOf(imgA, UIMessagePart.Text("原文")))
        state.editKeepFollowing = false
        state.replaceImage(imgA, imgNew.url)

        state.exitEditingMode()

        assertNull(state.editingMessage)
        assertTrue(state.editKeepFollowing)
        assertTrue(state.shouldDeleteFileOnRemove(imgA))
        assertEquals("编辑前的草稿", state.textContent.text.toString())
        assertTrue(state.messageContent.isEmpty())
    }

    @Test
    fun `2522 编辑前未发送草稿在取消或提交编辑后完整恢复且不污染草稿仓库`() {
        val quote = UIMessageAnnotation.QuotedMessage(
            messageId = Uuid.random(),
            role = MessageRole.USER,
            content = "原引用",
        )
        val state = ChatInputState()
        state.setMessageText("写到一半的新消息")
        state.messageContent = listOf(imgB)
        state.pendingQuote = quote
        state.pendingSkills = listOf("skill-a")
        val beforeEdit = state.toDraft()

        val msgId = Uuid.random()
        state.editingMessage = msgId
        state.setContents(listOf(imgA, UIMessagePart.Text("被编辑的历史正文")))
        state.setMessageText("正在改写历史正文")

        val editingDraft = state.toDraft()
        assertEquals("正在改写历史正文", editingDraft.text)
        assertEquals(beforeEdit.text, editingDraft.editing?.previousDraft?.text)
        assertEquals(listOf(imgB), editingDraft.editing?.previousDraft?.attachments)
        // 暂存草稿的附件必须计入本地文件引用保护，防清理误删
        assertTrue(imgB.url in editingDraft.referencedLocalFileUrls())
        assertTrue(imgA.url in editingDraft.referencedLocalFileUrls())

        // 模拟退出编辑 / 提交编辑后调用 exitEditingMode
        state.exitEditingMode()

        assertFalse(state.isEditing())
        assertNull(state.toDraft().editing)
        assertEquals(beforeEdit.text, state.toDraft().text)
        assertEquals(beforeEdit.attachments, state.toDraft().attachments)
        assertEquals(beforeEdit.pendingQuote, state.toDraft().pendingQuote)
        assertEquals(beforeEdit.pendingSkills, state.toDraft().pendingSkills)
    }

    @Test
    fun `2522 连续切换编辑目标保留首次进入前的草稿快照`() {
        val state = ChatInputState()
        state.setMessageText("最初的草稿")
        val firstId = Uuid.random()
        state.editingMessage = firstId
        state.setContents(listOf(UIMessagePart.Text("消息A")))
        state.setMessageText("改写消息A")

        // 切到第二条消息编辑（模拟 ChatPage 先赋 editingMessage 再 setContents）
        val secondId = Uuid.random()
        state.editingMessage = secondId
        state.setContents(listOf(UIMessagePart.Text("消息B")))
        assertEquals("最初的草稿", state.toDraft().editing?.previousDraft?.text)

        state.exitEditingMode()
        assertEquals("最初的草稿", state.textContent.text.toString())
        assertEquals("最初的草稿", state.toDraft().text)
        assertNull(state.toDraft().editing)
    }

    @Test
    fun `2522 previousDraft 序列化兼容旧草稿且跨进程恢复后仍可还原`() {
        val state = ChatInputState()
        state.setMessageText("跨进程草稿")
        state.editingMessage = Uuid.random()
        state.setContents(listOf(UIMessagePart.Text("历史消息")))
        state.setMessageText("改过的历史消息")

        val encoded = JsonInstant.encodeToString(state.toDraft())
        val decoded = JsonInstant.decodeFromString<app.androidrik.rikkahub.data.draft.ChatDraft>(encoded)
        val prevObj = decoded.editing!!.previousDraft!!
        assertEquals("跨进程草稿", prevObj.text)
        assertNull(prevObj.editing)

        val restored = ChatInputState()
        restored.restoreDraft(decoded)
        assertTrue(restored.isEditing())
        assertEquals("改过的历史消息", restored.textContent.text.toString())
        restored.exitEditingMode()
        assertEquals("跨进程草稿", restored.textContent.text.toString())
        assertFalse(restored.isEditing())

        // 旧版本落盘 JSON 无 previousDraft 字段：解码默认 null，恢复编辑后退出回退为空草稿而非残留编辑文本
        val legacyJson = JsonInstant.parseToJsonElement(encoded)
        assertTrue(legacyJson is kotlinx.serialization.json.JsonObject)
        val withoutPrev = (legacyJson.jsonObject.toMutableMap()).toMutableMap()
        val editObj = withoutPrev["editing"]!!.jsonObject.toMutableMap().apply { remove("previousDraft") }
        withoutPrev["editing"] = kotlinx.serialization.json.buildJsonObject { editObj.forEach { (k, v) -> put(k, v) } }
        val legacyDraft = JsonInstant.decodeFromJsonElement(
            app.androidrik.rikkahub.data.draft.ChatDraft.serializer(),
            kotlinx.serialization.json.JsonObject(withoutPrev),
        )
        assertNull(legacyDraft.editing?.previousDraft)
        val legacyRestored = ChatInputState()
        legacyRestored.restoreDraft(legacyDraft)
        legacyRestored.exitEditingMode()
        assertEquals("", legacyRestored.textContent.text.toString())
        assertFalse(legacyRestored.isEditing())
    }

    @Test
    fun `2522 reconcileDeletedEditingTarget 未修改恢复暂存草稿_已修改保留改写内容`() {
        val untouched = ChatInputState()
        untouched.setMessageText("暂存的新草稿")
        untouched.editingMessage = Uuid.random()
        untouched.setContents(listOf(UIMessagePart.Text("原内容")))
        untouched.reconcileDeletedEditingTarget()
        assertFalse(untouched.isEditing())
        assertEquals("暂存的新草稿", untouched.textContent.text.toString())

        val edited = ChatInputState()
        edited.setMessageText("暂存的新草稿")
        edited.editingMessage = Uuid.random()
        edited.setContents(listOf(UIMessagePart.Text("原内容")))
        edited.setMessageText("用户在编辑框里改写的内容")
        edited.reconcileDeletedEditingTarget()
        assertFalse(edited.isEditing())
        assertEquals("用户在编辑框里改写的内容", edited.textContent.text.toString())
        assertEquals("用户在编辑框里改写的内容", edited.toDraft().text)
    }
}
