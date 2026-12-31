package app.androidrik.rikkahub.data.ai.transformers

import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.DOCUMENT_PREVIEW_CHARS
import app.androidrik.rikkahub.data.ai.tools.MAX_INLINE_DOCUMENT_CHARS
import app.androidrik.rikkahub.data.ai.tools.READ_DOCUMENT_TOOL
import app.androidrik.rikkahub.data.ai.tools.documentPageCount
import app.androidrik.rikkahub.data.ai.tools.takeWholeChars
import app.androidrik.rikkahub.data.files.AttachmentDocumentReader
import app.androidrik.rikkahub.data.files.DocumentContent
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.data.files.shortId

/**
 * 把附件变成文字发给模型：短的附上全文，长的在有读取工具（`canReadDocuments`）时只附开头一段，
 * 模型用 `read_document` 按 offset 或关键词按需读取（吸收上游 `194e83f1b`）。
 *
 * 保持 `object` 以兼容 [TransformerChainRegistry] 的静态注册；读取器通过 [readerProvider] 解析以便单测注入。
 * 同时不再使用 `trimMargin()`，避免其默认把 Markdown 表格行首的 `|` 当缩进符剥掉。
 */
object DocumentAsPromptTransformer : InputMessageTransformer {

    internal var readerProvider: () -> AttachmentDocumentReader = {
        GlobalContext.get().get<AttachmentDocumentReader>()
    }

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = withContext(Dispatchers.IO) {
        messages.map { message ->
            val documents = message.parts.filterIsInstance<UIMessagePart.Document>()
            if (documents.isEmpty()) return@map message
            val prompts = documents.map { document ->
                UIMessagePart.Text(
                    buildDocumentPrompt(
                        document = document,
                        content = readerProvider().read(document),
                        path = resolveWorkspacePath(document),
                        canReadMore = shouldAllowDocumentPreview(ctx),
                    )
                )
            }
            message.copy(parts = prompts.asReversed() + message.parts)
        }
    }

    // 上传文件保存在 filesDir/upload 下, 该目录通过 proot 挂载到 workspace 的 /upload
    // 返回文件在 workspace 内的绝对路径, 便于 AI 用 workspace 工具直接读取原始文件
    private fun resolveWorkspacePath(document: UIMessagePart.Document): String? {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull() ?: return null
        if (file.parentFile?.name != FileFolders.UPLOAD) return null
        return "/upload/${file.name}"
    }

    // DeepSeekDocumentOcrTransformer 复用同一读取逻辑做「本地有没有文本」判定（配料 03 §2.4）；
    // 错误文本为 "[ERROR, …]" 格式由调用方自行识别
    internal fun readDocumentContent(document: UIMessagePart.Document): String =
        when (val content = readerProvider().read(document)) {
            is DocumentContent.Text -> content.text
            is DocumentContent.Unreadable -> content.reason
        }
}

/** 长附件是否只附预览：请求带 `read_document` 工具且全局「长文档按需读取」开关开启（issue #2517）。 */
internal fun shouldAllowDocumentPreview(ctx: TransformerContext): Boolean =
    ctx.canReadDocuments && ctx.settings.documentOnDemandRead

internal fun buildDocumentPrompt(
    document: UIMessagePart.Document,
    content: DocumentContent,
    path: String?,
    canReadMore: Boolean,
): String {
    val text = when (content) {
        is DocumentContent.Text -> content.text
        is DocumentContent.Unreadable -> content.reason
    }
    val previewOnly = canReadMore && text.length > MAX_INLINE_DOCUMENT_CHARS
    return buildString {
        append("<UploadFile")
        if (previewOnly) append(" id=\"${document.shortId}\"")
        append(" name=\"${document.fileName}\"")
        if (path != null) append(" path=\"$path\"")
        if (previewOnly) {
            append(" chars=\"${text.length}\"")
            documentPageCount(text)?.let { append(" pages=\"$it\"") }
        }
        appendLine(">")
        appendLine("```")
        appendLine(if (previewOnly) text.takeWholeChars(DOCUMENT_PREVIEW_CHARS) else text)
        appendLine("```")
        if (previewOnly) appendLine("[Preview only. Use $READ_DOCUMENT_TOOL with this id to read or search the rest.]")
        append("</UploadFile>")
    }
}
