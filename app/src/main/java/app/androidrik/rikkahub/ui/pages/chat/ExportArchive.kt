package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.util.Log
import java.io.File
import java.io.OutputStream
import org.koin.java.KoinJavaComponent.getKoin
import app.androidrik.rikkahub.data.export.ArchiveStreamPackResult
import app.androidrik.rikkahub.data.export.AttachmentPlan
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.buildConversationExportFileName
import app.androidrik.rikkahub.data.export.packConversationArchiveToStream
import app.androidrik.rikkahub.data.export.planAttachments
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Conversation

private const val TAG = "ChatExport"

/**
 * 导出为**可导入的自家归档**（zip：`conversation.json` + `attachments/`）。
 *
 * 与 Markdown/HTML/PNG 不同：那三种只出不能回填。**始终 zip**（阶段 2 决策——本功能未发布，
 * 无裸 JSON 的历史包袱），见 `docs/design/design-conversation-import-export.md` §六 阶段 2。
 *
 * 落点 = **留存区 `files/exports`**（流式原子写入，避免大附件归档堆内存翻倍），随后由调用方分享或另存。
 * 缺失附件**跳过并计数**（导出照常成功）——挡死导出会让人连文字部分都导不出。
 */
internal suspend fun exportToConversationArchive(
    context: Context,
    conversation: Conversation,
): ExportedFile {
    var packResult: ArchiveStreamPackResult? = null
    val exported = writeExportStream(
        displayName = buildConversationExportFileName(conversation.title, "zip"),
        mimeType = "application/zip",
    ) { output ->
        packResult = packConversationArchiveToStream(
            context = context,
            conversation = conversation,
            exportData = ConversationSerializer.export(conversation),
            output = output,
        )
    }
    packResult?.let { packed ->
        if (packed.missingUrls.isNotEmpty() || packed.oversizedUrls.isNotEmpty()) {
            Log.i(
                TAG,
                "exportConversationArchive: skipped ${packed.missingUrls.size} missing, " +
                    "${packed.oversizedUrls.size} oversized attachment(s)",
            )
        }
    }
    return exported
}

/** 供 UI 在打包前决定是否提示软上限（只 stat，不读内容；内部切 IO 线程）。 */
internal suspend fun conversationAttachmentPlan(
    context: Context,
    conversation: Conversation,
): AttachmentPlan = planAttachments(context, conversation)

/** 一次导出在留存区的落点。 */
internal data class ExportedFile(
    val file: File,
    val displayName: String,
    val mimeType: String,
)

/**
 * 把导出内容**流式原子地写进留存区**（`files/exports`）。
 */
internal suspend fun writeExportStream(
    displayName: String,
    mimeType: String,
    writer: suspend (OutputStream) -> Unit,
): ExportedFile {
    val filesManager = getKoin().get<FilesManager>()
    val entity = filesManager.saveExportAtomically(
        displayName = displayName,
        mimeType = mimeType,
        writer = writer,
    )
    return ExportedFile(
        file = filesManager.getFile(entity),
        displayName = displayName,
        mimeType = mimeType,
    )
}

/**
 * 把导出内容**原子地写进留存区**（`files/exports`）。
 *
 * **为什么不是 `cache/temp`**：那里由 [app.androidrik.rikkahub.RikkaHubApp.deleteTempFiles] 在每次冷启动整目录清空，
 * 留存物活不过一次重启——而「先导出再继续」的语义是"留一份"，必须跨重启。
 *
 * **为什么不用 `saveManagedFromBytes`**：后者直接写最终名；导出会复用同名（JSON 按标题命名），
 * "先删旧再写新"在中途失败时会毁掉前一份。[FilesManager.saveExportAtomically] 改为
 * "写临时文件 + rename"，故最终名始终完好。见 `docs/design/design-export-retention.md` §4.2。
 */
internal suspend fun writeExportBytes(
    displayName: String,
    bytes: ByteArray,
    mimeType: String,
): ExportedFile {
    val filesManager = getKoin().get<FilesManager>()
    val entity = filesManager.saveExportAtomically(
        bytes = bytes,
        displayName = displayName,
        mimeType = mimeType,
    )
    return ExportedFile(
        file = filesManager.getFile(entity),
        displayName = displayName,
        mimeType = mimeType,
    )
}
