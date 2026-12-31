package app.androidrik.rikkahub.ui.hooks

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.draft.ChatDraft
import app.androidrik.rikkahub.data.draft.EditingDraftState
import app.androidrik.rikkahub.data.draft.ReplacedAttachmentDraft
import kotlin.uuid.Uuid

class ChatInputState {
    var segmentedDraft: app.androidrik.rikkahub.ui.components.ai.SegmentedEditSession? = null
    val textContent = TextFieldState()
    var messageContent by mutableStateOf(listOf<UIMessagePart>())
    var editingMessage by mutableStateOf<Uuid?>(null)
    /** 编辑「保留后续」开关（树形分支 P1 §四.4）：随输入草稿一起持久化。 */
    var editKeepFollowing by mutableStateOf(true)
    private var stateVersion by mutableLongStateOf(0L)

    /**
     * #1906：输入框待发的引用（引用某条历史消息后，在输入框上方显示预览卡）。
     *
     * 与 [editingMessage] 是**两件独立的事**：编辑一条历史消息时，引用来自被编辑消息
     * 自身的注解（见 `ChatService.editMessage`），不由这里承载；此字段只描述「下一条
     * 新消息引用谁」。发送或清空输入时置 null。
     */
    var pendingQuote by mutableStateOf<UIMessageAnnotation.QuotedMessage?>(null)
    var pendingSkills by mutableStateOf<List<String>>(emptyList())

    fun addPendingSkill(name: String) {
        if (isEditing() || name.isBlank() || name in pendingSkills) return
        pendingSkills = pendingSkills + name
    }

    fun removePendingSkill(name: String) {
        if (name !in pendingSkills) return
        pendingSkills = pendingSkills.filterNot { it == name }
    }

    private var editingParts: List<UIMessagePart>? = null
    private var editingAttachmentUrls: Set<String> = emptySet()

    /**
     * 编辑目标 Text part 在 [editingParts] 里的下标。
     *
     * 工具轮（如记忆编辑）续跑按同角色追加，会把「文本-工具卡-文本」拼进**同一条**消息
     * ——此时编辑必须指明改哪一段文本，否则永远只能改最后一段（回复1 改不了的现象）。
     * null = 取最后一个 Text part（单文本消息的历史行为）。
     */
    private var editingTextIndex: Int? = null
    private var loadedEditingMessage: Uuid? = null

    /**
     * 编辑历史消息时「原附件 → 替换后的附件」。
     *
     * 替换必须记这层映射，否则 [getContents] 按原 parts 顺序回填时找不到原附件，
     * 新图会被当成「新增附件」追加到序列末尾——纯图片消息里看不出差别，但
     * `[图片, 文本]` 这类顺序会当场变成 `[文本, 图片]`。
     */
    private var replacedAttachments: Map<UIMessagePart, UIMessagePart> = emptyMap()

    /**
     * #2522：进入历史消息编辑前的原输入草稿快照（`editing` 恒为 null）。
     * 非 null 代表当前处于受管理的编辑会话（原草稿为空时为 `ChatDraft()`），
     * 连续切换编辑目标时不会把上一条被编辑消息正文误存为「原草稿」。
     */
    private var previousDraft: ChatDraft? = null

    fun clearInput() {
        segmentedDraft = null
        textContent.setTextAndPlaceCursorAtEnd("")
        messageContent = emptyList()
        pendingQuote = null
        pendingSkills = emptyList()
        clearEditingFields()
        stateVersion++
    }

    /**
     * 退出历史消息编辑态并清理编辑元数据，恢复进入编辑前暂存的原输入草稿（#2522）；
     * 无快照时回退为空输入，不把被编辑消息正文残留在普通输入框里。
     */
    fun exitEditingMode() {
        if (editingMessage == null && editingParts == null && replacedAttachments.isEmpty()) return
        val restore = previousDraft ?: ChatDraft()
        clearEditingFields()
        segmentedDraft = null
        textContent.undoState.clearHistory()
        applyDraftFields(restore, fileExists = { true })
        stateVersion++
    }

    private fun clearEditingFields() {
        editingMessage = null
        editKeepFollowing = true
        editingParts = null
        editingAttachmentUrls = emptySet()
        replacedAttachments = emptyMap()
        editingTextIndex = null
        loadedEditingMessage = null
        previousDraft = null
    }

    private fun currentDraftSnapshot(): ChatDraft = ChatDraft(
        text = textContent.text.toString(),
        attachments = messageContent.toList(),
        pendingQuote = pendingQuote,
        pendingSkills = pendingSkills.toList(),
        editing = null,
    )

    private fun applyDraftFields(
        draft: ChatDraft,
        fileExists: (String) -> Boolean,
    ) {
        setMessageText(draft.text)
        val validAttachments = draft.attachments.filter { part ->
            val url = part.attachmentUrlOrNull()
            url == null || !url.startsWith("file:") || fileExists(url)
        }
        messageContent = validAttachments
        pendingQuote = draft.pendingQuote
        pendingSkills = draft.pendingSkills.distinct()
    }

    fun isEditing() = editingMessage != null

    fun setMessageText(text: String) {
        if (!textContent.text.contentEquals(text)) textContent.setTextAndPlaceCursorAtEnd(text)
    }

    fun appendText(content: String) {
        if (content.isEmpty()) return
        val current = textContent.text.toString()
        textContent.edit {
            // 追加到已有文本之后；已有内容且不以换行结尾时自动补一个换行
            if (current.isNotBlank() && !current.endsWith('\n')) append("\n")
            append(content)
            placeCursorAtEnd()
        }
    }

    /**
     * 进入编辑态并装载 [contents]。
     *
     * [textPartIndex] 指定编辑哪一个 Text part（多文本段消息——工具轮续跑会产生
     * 「文本-工具卡-文本」形状——由动作面板按段选择传入）；缺省取最后一个 Text part
     * （单文本消息的历史行为）。附件装载按「可编辑附件」过滤，Tool/Reasoning 等
     * 非附件 part 不进输入框，提交时由 [mergeEditedParts] 原样保留。
     */
    fun setContents(contents: List<UIMessagePart>, textPartIndex: Int? = null) {
        val resolvedIndex = textPartIndex
            ?.takeIf { contents.getOrNull(it) is UIMessagePart.Text }
            ?: contents.indexOfLast { it is UIMessagePart.Text }
        val text = (resolvedIndex.takeIf { it >= 0 }?.let { contents[it] } as? UIMessagePart.Text)?.text ?: ""
        if (previousDraft == null) {
            previousDraft = currentDraftSnapshot()
        }
        // Equal text may skip the buffer update, but must not carry undo across editing targets.
        if (editingMessage != loadedEditingMessage || resolvedIndex.takeIf { it >= 0 } != editingTextIndex) {
            segmentedDraft = null
            textContent.undoState.clearHistory()
        }
        pendingQuote = null
        pendingSkills = emptyList()
        editKeepFollowing = true
        setMessageText(text)
        loadedEditingMessage = editingMessage
        messageContent = contents.filter { it.isEditableAttachment() }
        editingParts = contents
        editingTextIndex = resolvedIndex.takeIf { it >= 0 }
        editingAttachmentUrls = contents.mapNotNull { it.attachmentUrlOrNull() }.toSet()
        replacedAttachments = emptyMap()
        stateVersion++
    }

    fun getContents(): List<UIMessagePart> {
        val text = textContent.text.toString()
        if (!isEditing()) {
            return mergeEditedParts(text = text, attachments = messageContent, originalParts = null)
        }
        return mergeEditedParts(
            text = text,
            attachments = messageContent,
            originalParts = editingParts,
            replacements = replacedAttachments,
            editedTextIndex = editingTextIndex,
        )
    }

    fun isEmpty(): Boolean {
        // 纯图片/纯附件消息：无文本但有内容时不算空（对齐 5902feab）
        return textContent.text.isBlank() && messageContent.isEmpty()
    }

    internal fun canSend(): Boolean = !isEmpty() || pendingSkills.isNotEmpty()

    fun addImages(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Image(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addMediaReference(uris: List<Uri>, recordId: String?) {
        messageContent = messageContent + uris.map { uri ->
            UIMessagePart.Image(uri.toString(), metadata = recordId?.let {
                kotlinx.serialization.json.buildJsonObject {
                    put("media_record_id", kotlinx.serialization.json.JsonPrimitive(it))
                }
            })
        }
    }

    fun addVideos(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Video(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addAudios(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Audio(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addFiles(uris: List<UIMessagePart.Document>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach {
            newMessage.add(it)
        }
        messageContent = newMessage
    }

    /**
     * 原地替换一张图片附件（编辑历史消息 = 替换，编辑新消息 = 换图）。
     *
     * 旧图片**不在这里删盘**：历史分支可能仍引用它（与 [shouldDeleteFileOnRemove]
     * 同一约定，落盘清理沿用会话层的既有策略）。新图片 URL 不在
     * `editingAttachmentUrls` 里，所以之后把它移除时会按「本次新增」清理。
     */
    fun replaceImage(target: UIMessagePart.Image, newUrl: String) {
        if (newUrl.isBlank()) return
        val index = messageContent.indexOf(target)
        if (index < 0) return
        val replacement = UIMessagePart.Image(newUrl)
        messageContent = messageContent.toMutableList().also { it[index] = replacement }
        if (isEditing()) {
            replacedAttachments = replacedAttachments + (target to replacement)
            stateVersion++
        }
    }

    fun toDraft(updatedAt: Long = 0L): ChatDraft {
        // 读取 stateVersion 确保非 MutableState 的编辑内部字段变动也能触发 snapshotFlow 采集
        @Suppress("UNUSED_VARIABLE")
        val version = stateVersion
        val editingId = editingMessage
        val editingState = editingId?.let { id ->
            EditingDraftState(
                messageId = id,
                originalParts = editingParts.orEmpty(),
                textIndex = editingTextIndex,
                replacedAttachments = replacedAttachments.entries.map { (original, replacement) ->
                    ReplacedAttachmentDraft(original = original, replacement = replacement)
                },
                keepFollowing = editKeepFollowing,
                previousDraft = previousDraft?.copy(editing = null, updatedAt = 0L),
            )
        }
        return ChatDraft(
            text = textContent.text.toString(),
            attachments = messageContent.toList(),
            pendingQuote = pendingQuote,
            pendingSkills = pendingSkills.toList(),
            editing = editingState,
            updatedAt = updatedAt,
        )
    }

    fun restoreDraft(
        draft: ChatDraft,
        fileExists: (String) -> Boolean = { true },
    ) {
        segmentedDraft = null
        textContent.undoState.clearHistory()
        applyDraftFields(draft, fileExists)
        val validAttachmentSet = messageContent.toSet()

        val edit = draft.editing
        if (edit != null) {
            val prev = edit.previousDraft ?: ChatDraft()
            this.previousDraft = prev.copy(
                editing = null,
                updatedAt = 0L,
                attachments = prev.attachments.filter { part ->
                    val url = part.attachmentUrlOrNull()
                    url == null || !url.startsWith("file:") || fileExists(url)
                },
            )
            editingMessage = edit.messageId
            loadedEditingMessage = edit.messageId
            editingParts = edit.originalParts
            editingTextIndex = edit.textIndex?.takeIf { edit.originalParts.getOrNull(it) is UIMessagePart.Text }
                ?: edit.originalParts.indexOfLast { it is UIMessagePart.Text }.takeIf { it >= 0 }
            editingAttachmentUrls = edit.originalParts.mapNotNull { it.attachmentUrlOrNull() }.toSet()
            replacedAttachments = edit.replacedAttachments
                .filter { (_, replacement) ->
                    replacement in validAttachmentSet &&
                        replacement.attachmentUrlOrNull()?.let { !it.startsWith("file:") || fileExists(it) } != false
                }
                .associate { it.original to it.replacement }
            editKeepFollowing = edit.keepFollowing
        } else {
            clearEditingFields()
        }
        stateVersion++
    }

    /**
     * 当历史编辑态对应的原消息已从会话中删除时，决定保留或丢弃草稿：
     * - 未修改原消息文本与附件 ⇒ 恢复编辑前暂存的原草稿（无则清空，不留幽灵内容）；
     * - 用户已改写文本或附件 ⇒ 退出编辑态、保留当前输入转为普通新消息草稿。
     */
    fun reconcileDeletedEditingTarget() {
        val original = editingParts ?: run {
            exitEditingMode()
            return
        }
        val targetTextIndex = editingTextIndex
            ?.takeIf { original.getOrNull(it) is UIMessagePart.Text }
            ?: original.indexOfLast { it is UIMessagePart.Text }
        val originalText = (targetTextIndex.takeIf { it >= 0 }?.let { original[it] } as? UIMessagePart.Text)?.text.orEmpty()
        val originalAttachments = original.filter { it.isEditableAttachment() }
        val unchanged = textContent.text.toString() == originalText &&
            messageContent == originalAttachments &&
            replacedAttachments.isEmpty()
        if (unchanged) {
            exitEditingMode()
        } else {
            clearEditingFields()
            stateVersion++
        }
    }

    /**
     * 仅删除当前输入组件临时新增的本地文件。
     * 编辑历史消息时，原有附件不在这里删除，由会话层统一做差异清理。
     */
    fun shouldDeleteFileOnRemove(part: UIMessagePart): Boolean {
        val url = part.attachmentUrlOrNull() ?: return false
        if (!url.startsWith("file:")) return false
        if (!isEditing()) return true
        if (previousDraft?.attachments?.any { it.attachmentUrlOrNull() == url } == true) return false
        return url !in editingAttachmentUrls
    }

    private fun UIMessagePart.attachmentUrlOrNull(): String? {
        return when (this) {
            is UIMessagePart.Image -> this.url
            is UIMessagePart.Video -> this.url
            is UIMessagePart.Audio -> this.url
            is UIMessagePart.Document -> this.url
            else -> null
        }
    }
}

/**
 * 把「输入框当前状态」合并成要提交的 parts 序列（[ChatInputState.getContents] 的纯逻辑部分）。
 *
 * 单独抽出来是为了单测：附件删除 / 替换 / 追加都靠它决定最终顺序，而 Compose 的
 * `TextFieldState` 在 JVM 单测里不好构造。
 *
 * 语义（沿用既有编辑路径，勿改）：
 * - [originalParts] 为 null（新消息）⇒ 文本在最前，附件按 [attachments] 顺序跟随；
 * - 编辑历史消息 ⇒ 严格按**原 parts 顺序**回填：文本槽位用当前输入框文本替换
 *   （为空则整条 Text part 消失，对齐纯图片消息），附件槽位按原顺序取出仍在的附件，
 *   被替换过的附件取替换后的那份（保持位置），删掉的原附件直接消失；
 *   **Tool / Reasoning 等非附件 part 原样保留**（工具轮消息被编辑时不能丢掉工具调用记录
 *   ——它们不是附件，丢失即破坏会话历史）；
 * - 不在原消息里的附件（本次新追加的）按插入顺序追加到末尾。
 *
 * [editedTextIndex] 指定被编辑的 Text part 下标（多文本段消息按段编辑）；缺省取
 * 最后一个 Text part（单文本消息的历史行为）。传入了不指向 Text part 的值时按缺省处理。
 */
internal fun mergeEditedParts(
    text: String,
    attachments: List<UIMessagePart>,
    originalParts: List<UIMessagePart>?,
    replacements: Map<UIMessagePart, UIMessagePart> = emptyMap(),
    editedTextIndex: Int? = null,
): List<UIMessagePart> {
    if (originalParts == null) {
        return if (text.isBlank()) attachments else listOf(UIMessagePart.Text(text)) + attachments
    }
    val editedTextIndex = editedTextIndex
        ?.takeIf { originalParts.getOrNull(it) is UIMessagePart.Text }
        ?: originalParts.indexOfLast { it is UIMessagePart.Text }
    val remainingAttachments = attachments.toMutableList()
    val merged = mutableListOf<UIMessagePart>()

    originalParts.forEachIndexed { index, part ->
        when {
            index == editedTextIndex -> {
                // 纯图片消息：编辑文本为空时不生成空 Text part（对齐 5902feab）
                if (text.isNotBlank()) {
                    merged.add(UIMessagePart.Text(text))
                }
            }

            part is UIMessagePart.Text -> {
                if (part.text.isNotBlank()) {
                    merged.add(part)
                }
            }

            part.isEditableAttachment() -> {
                val currentIndex = remainingAttachments.indexOf(part).takeIf { it >= 0 }
                    ?: replacements[part]?.let { replacement -> remainingAttachments.indexOf(replacement) }
                        ?.takeIf { it >= 0 }
                    ?: -1
                if (currentIndex >= 0) {
                    merged.add(remainingAttachments.removeAt(currentIndex))
                }
            }

            // Tool / Reasoning 等非附件 part：编辑不触及，原样保留（此前会被当附件查找失败而丢弃）
            else -> {
                merged.add(part)
            }
        }
    }
    // 原消息无文本（纯图片编辑）且新文本非空：文本放最前
    if (editedTextIndex < 0 && text.isNotBlank()) {
        merged.add(0, UIMessagePart.Text(text))
    }
    // Newly added attachments are appended in insertion order.
    merged.addAll(remainingAttachments)
    return merged
}

private fun UIMessagePart.isEditableAttachment(): Boolean {
    return when (this) {
        is UIMessagePart.Image, is UIMessagePart.Video, is UIMessagePart.Audio, is UIMessagePart.Document -> true
        else -> false
    }
}
