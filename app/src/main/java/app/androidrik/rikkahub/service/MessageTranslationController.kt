package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import java.util.Locale
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal interface MessageTranslationStrings {
    val translating: String
    val translationErrorTitle: String
}

/** 更新所有节点中匹配的候选，保留分支和选择状态。手动清除与翻译回调共用此投影。 */
internal fun Conversation.withMessageTranslation(messageId: Uuid, text: String?): Conversation =
    copy(messageNodes = messageNodes.map { node ->
        if (node.messages.none { it.id == messageId }) node
        else node.copy(messages = node.messages.map { message ->
            if (message.id == messageId) message.copy(translation = text) else message
        })
    })

internal class MessageTranslationController(
    private val appScope: CoroutineScope,
    private val sessions: ChatSessionStore,
    private val loadSettings: suspend () -> Settings,
    private val translateText: (Settings, String, Locale, (String) -> Unit) -> Flow<String>,
    private val strings: MessageTranslationStrings,
    private val errorReporter: ChatErrorReporter,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun translateMessage(conversationId: Uuid, message: UIMessage, targetLanguage: Locale) {
        appScope.launch(dispatcher) {
            try {
                val settings = loadSettings()
                val text = message.parts.filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                    .trim()
                if (text.isBlank()) return@launch

                updateTranslationField(conversationId, message.id, strings.translating)
                // 回调给出当前完整译文。Flow 收集完成后再保存最新会话。
                translateText(settings, text, targetLanguage) { translated ->
                    updateTranslationField(conversationId, message.id, translated)
                }.collect { /* Final translation already handled in onStreamUpdate */ }
                sessions.saveConversation(conversationId, sessions.currentConversation(conversationId))
            } catch (e: Exception) {
                clearTranslationField(conversationId, message.id)
                errorReporter.addError(e, conversationId, title = strings.translationErrorTitle)
            }
        }
    }

    fun clearTranslationField(conversationId: Uuid, messageId: Uuid) =
        updateTranslationField(conversationId, messageId, null)

    private fun updateTranslationField(conversationId: Uuid, messageId: Uuid, text: String?) {
        sessions.updateConversationState(conversationId) { it.withMessageTranslation(messageId, text) }
    }
}
