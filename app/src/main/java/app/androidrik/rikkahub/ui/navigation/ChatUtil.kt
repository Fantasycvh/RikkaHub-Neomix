package app.androidrik.rikkahub.ui.navigation

import android.content.Context
import android.net.Uri
import android.util.Log
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.utils.writeClipboardText
import app.androidrik.rikkahub.ui.context.Navigator
import kotlin.uuid.Uuid

private const val TAG = "ChatUtil"

fun navigateToChatPage(
    navigator: Navigator,
    chatId: Uuid = Uuid.random(),
    initText: String? = null,
    initFiles: List<Uri> = emptyList(),
    nodeId: Uuid? = null,
    assistantId: Uuid? = null,
) {
    Log.i(TAG, "navigateToChatPage: navigate to $chatId")
    navigator.navigateToChat(
        Screen.Chat(
            id = chatId.toString(),
            text = initText,
            files = initFiles.map { it.toString() },
            nodeId = nodeId?.toString(),
            assistantId = assistantId?.toString(),
        )
    )
}

fun Context.copyMessageToClipboard(message: UIMessage) {
    this.writeClipboardText(message.toText())
}

private val ALLOWED_MIME_TYPES = setOf(
    "text/plain", "text/html", "text/css", "text/javascript", "text/csv", "text/xml",
    "application/json", "application/javascript", "application/pdf",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/epub+zip"
)

/** 文档格式按 MIME 放行；其他文件的 MIME 和扩展名都不可靠，看内容是不是文本（上游 f9b7ba02c，Fixes #2469/#2492） */
fun isAllowedFileType(mime: String, isText: () -> Boolean): Boolean =
    mime in ALLOWED_MIME_TYPES || mime.startsWith("text/") || isText()
