package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Conversation

private const val TAG = "ChatService"

/** 普通会话更新的附件差集与中断保存的单消息图片转换。排队附件由派发器单独管理。 */
internal class ChatSessionFiles(
    private val filesManager: FilesManager,
    private val chatDraftStore: ChatDraftStore?,
) {
    fun checkFilesDelete(newConversation: Conversation, oldConversation: Conversation) {
        val newFiles = newConversation.files
        val oldFiles = oldConversation.files
        val deletedFiles = oldFiles.filter { file ->
            newFiles.none { it == file } &&
                chatDraftStore?.referencesLocalFile(file.toString(), filesManager.getFilesDir()) != true
        }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "checkFilesDelete: $deletedFiles")
        }
    }

    suspend fun convertBase64ImagePartToLocalFile(message: UIMessage): UIMessage =
        filesManager.convertBase64ImagePartToLocalFile(message)
}
