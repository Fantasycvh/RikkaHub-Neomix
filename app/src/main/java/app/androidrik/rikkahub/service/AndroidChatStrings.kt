package app.androidrik.rikkahub.service

import android.content.Context
import app.androidrik.rikkahub.R

/**
 * 动态读取本地化文案的统一实现（供各个纯 JVM 业务组件共用，避免缓存旧语言）。
 */
internal class AndroidChatStrings(
    private val context: Context,
) : CompressionStrings,
    GroupChatStrings,
    GenerationRequestStrings,
    MessageDispatcherStrings,
    AuxGenerationStrings,
    MessageTranslationStrings {
    override val translating: String
        get() = context.getString(R.string.translating)
    override val translationErrorTitle: String
        get() = context.getString(R.string.error_title_translate_message)

    override val compressErrorTitle: String
        get() = context.getString(R.string.error_title_compress_conversation)
    override val compressing: String
        get() = context.getString(R.string.chat_page_compressing)
    override val notEnoughMessages: String
        get() = context.getString(R.string.chat_page_compress_not_enough_messages)
    override val notEnoughMessagesKeepRecent: String
        get() = context.getString(R.string.chat_page_compress_not_enough_messages_keep_recent)
    override val thinkingContextLockedAnthropic: String
        get() = context.getString(R.string.chat_page_compress_thinking_locked_anthropic)
    override val thinkingContextLockedGemini: String
        get() = context.getString(R.string.chat_page_compress_thinking_locked_gemini)

    override val deleteBusyCompressing: String
        get() = context.getString(R.string.group_delete_busy_compressing)
    override val deleteNotGroup: String
        get() = context.getString(R.string.group_delete_not_group)

    override val noModelError: String
        get() = context.getString(R.string.agent_run_error_no_model)
    override val generationErrorTitle: String
        get() = context.getString(R.string.error_title_generation)
    override val defaultAssistantName: String
        get() = context.getString(R.string.assistant_page_default_assistant)
    override val toolsWarning: String
        get() = context.getString(R.string.tools_warning)
    override val toolUnavailableTitle: String
        get() = context.getString(R.string.error_title_tool_unavailable)
    override val pluginToolConflictTitle: String
        get() = "插件工具名称冲突，该插件的工具本轮未启用"

    override val voiceEmpty: String
        get() = context.getString(R.string.chat_page_voice_empty)
    override val voiceResumeQueue: String
        get() = context.getString(R.string.chat_page_voice_resume_queue)
    override val voiceToolsBeforeResume: String
        get() = context.getString(R.string.chat_page_voice_tools_before_resume)
    override val voiceGenerationFailed: String
        get() = context.getString(R.string.chat_page_voice_generation_failed)
    override val voiceToolApproval: String
        get() = context.getString(R.string.chat_page_voice_tool_approval)
    override val sendMessageErrorTitle: String
        get() = context.getString(R.string.error_title_send_message)

    override val modelUnconfiguredTitle: String
        get() = context.getString(R.string.error_title_model_unconfigured)
    override val modelUnconfiguredDesc: String
        get() = context.getString(R.string.error_title_model_unconfigured_desc)
    override val generateTitleFailedTitle: String
        get() = context.getString(R.string.error_title_generate_title)
}
