package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.messagesForAuxGeneration
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import app.androidrik.rikkahub.data.ai.shouldGenerateTitle
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.utils.applyPlaceholders
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

internal interface AuxGenerationStrings {
    val modelUnconfiguredTitle: String
    val modelUnconfiguredDesc: String
    val generateTitleFailedTitle: String
}

internal interface AuxMetadataStore {
    suspend fun clearSuggestionsInMemory(conversationId: Uuid)
    suspend fun updateTitle(conversationId: Uuid, title: String)
    suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>)
}

internal fun interface AuxTextCompleter {
    suspend fun generateText(
        provider: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
        tag: UsageTag,
    ): TextGenerationResult
}

/**
 * 标题与快捷建议生成控制器（第四轮 P9 从 [ChatService] 拆出）。
 *
 * 保持 `AuxJobRegistry` 单飞取消、配置缺失去重错误卡与单列写回契约不变。
 */
internal class ChatAuxiliaryGenerator(
    private val loadSettings: suspend () -> Settings,
    private val completeText: AuxTextCompleter,
    private val errorReporter: ChatErrorReporter,
    private val strings: AuxGenerationStrings,
    private val metadataStore: AuxMetadataStore,
) {
    suspend fun generateTitle(
        conversationId: Uuid,
        conversation: Conversation,
        force: Boolean = false,
    ): Boolean {
        // 开关关着时不生成自动标题（判定是纯函数，见 TitleGenerationPolicy）。
        // runCatching + 默认 true：读设置失败时保持"照旧尝试"的老行为，不让读盘抖动改变语义。
        val autoTitleEnabled = runCatching { loadSettings().enableAutoTitle }
            .getOrDefault(true)
        val shouldGenerate = shouldGenerateTitle(
            force = force,
            autoEnabled = autoTitleEnabled,
            currentTitle = conversation.title,
        )
        if (!shouldGenerate) return true

        // 「模型没配好」必须给出反馈（#1975）：返回 false 让调用方能补即时 toast。
        var started = false
        runCatching {
            val settings = loadSettings()
            val model = settings.findModelById(settings.titleModelId, fallback = settings.fastModelId)
            if (model == null) {
                Log.w(
                    TAG,
                    "generateTitle: no title model (titleModelId=${settings.titleModelId}, " +
                        "fastModelId=${settings.fastModelId}); 提示用户去配置",
                )
                errorReporter.addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(strings.modelUnconfiguredDesc),
                    title = strings.modelUnconfiguredTitle,
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }
            val provider = model.findProvider(settings.providers)
            if (provider == null) {
                Log.w(TAG, "generateTitle: model ${model.id} has no provider; 提示用户去配置")
                errorReporter.addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(strings.modelUnconfiguredDesc),
                    title = strings.modelUnconfiguredTitle,
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }

            started = true
            val result = completeText.generateText(
                provider = provider,
                messages = listOf(
                    UIMessage.user(
                        prompt = settings.titlePrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages.messagesForAuxGeneration()
                                .takeLast(4).joinToString("\n\n") { it.summaryAsText(maxLength = 500) },
                        ),
                    ),
                ),
                params = backgroundTextGenerationParams(model),
                tag = UsageTag(UsageSource.TITLE, assistantId = conversation.assistantId, conversationId = conversationId),
            )

            // 生成完只写 title 一列、且基线是当前内存值，避免覆盖流式接收中的正文。
            metadataStore.updateTitle(conversationId, result.message.toText().trim())
        }.onFailure {
            it.printStackTrace()
            errorReporter.addError(
                error = it,
                conversationId = conversationId,
                title = strings.generateTitleFailedTitle,
                solution = ChatErrorSolution.CheckTitleModelSettings,
            )
        }
        return started
    }

    suspend fun generateSuggestion(conversationId: Uuid, conversation: Conversation) {
        runCatching {
            val settings = loadSettings()
            if (!settings.enableSuggestion) return
            val model = settings.findModelById(settings.suggestionModelId, fallback = settings.fastModelId)
            if (model == null) {
                Log.w(TAG, "generateSuggestion: no suggestion model; 已按去重规则提示用户")
                errorReporter.addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(strings.modelUnconfiguredDesc),
                    title = strings.modelUnconfiguredTitle,
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }
            val provider = model.findProvider(settings.providers)
            if (provider == null) {
                Log.w(TAG, "generateSuggestion: model ${model.id} has no provider; 已按去重规则提示用户")
                errorReporter.addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(strings.modelUnconfiguredDesc),
                    title = strings.modelUnconfiguredTitle,
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }

            // 清掉旧建议：只做内存态字段变换，落库留到拿到新建议时单列写入。
            metadataStore.clearSuggestionsInMemory(conversationId)

            val result = completeText.generateText(
                provider = provider,
                messages = listOf(
                    UIMessage.user(
                        settings.suggestionPrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages.messagesForAuxGeneration()
                                .takeLast(8).joinToString("\n\n") { it.summaryAsText(maxLength = 500) },
                        ),
                    ),
                ),
                params = backgroundTextGenerationParams(model),
                tag = UsageTag(
                    UsageSource.SUGGESTION,
                    assistantId = conversation.assistantId,
                    conversationId = conversationId,
                ),
            )
            val suggestions = result.message.toText().split("\n").map { it.trim() }
                .filter { it.isNotBlank() }

            val finalized = suggestions.take(10)
            metadataStore.updateSuggestions(conversationId, finalized)
        }.onFailure {
            it.printStackTrace()
        }
    }
}
