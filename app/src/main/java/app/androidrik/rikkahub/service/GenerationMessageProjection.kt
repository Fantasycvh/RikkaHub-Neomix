package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.rikkahub.data.model.Conversation
import java.time.Instant

/** 收尾所有候选的思考计时。空候选摘除和通知预览分别使用此快照，二者的读取时机由调用方控制。 */
internal fun Conversation.finishGenerationReasoning(): Conversation = copy(
    messageNodes = messageNodes.map { node ->
        node.copy(messages = node.messages.map { it.finishReasoning() })
    },
    updateAt = Instant.now(),
)

/** 半截输出只有末条助手消息标记为草稿，末条为其他角色时不回溯。 */
internal fun List<UIMessage>.annotatePartialDraft(): List<UIMessage> = mapIndexed { index, message ->
    if (index == lastIndex && message.role == MessageRole.ASSISTANT) {
        message.copy(annotations = message.annotations + UIMessageAnnotation.PartialFailure)
    } else {
        message
    }
}
