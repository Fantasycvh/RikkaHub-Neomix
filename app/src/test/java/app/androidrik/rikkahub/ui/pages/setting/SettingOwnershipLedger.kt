package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation

/** SPEC IA-RoundA §7.1：所有权台账作用域（写回存储归属，与导航入口位置分开）。 */
enum class SettingOwnershipScope {
    GLOBAL,
    ASSISTANT,
    SESSION_ONLY,
}

/**
 * SPEC IA-RoundA §7.1 防漏项台账（测试源码集纯数据）。
 *
 * - [canonicalRoute] 使用目标 `Screen` 的 simpleName（兼容带参路由如 `AssistantBasic`），
 *   会话专属项使用所在面板容器名（如 `ChatConfigSheet`）。
 * - [backingFields] 支持 `Settings.` / `DisplaySetting.` / `Assistant.` / `Conversation.` 前缀；
 *   无前缀时按 [scope] 解析默认根类（GLOBAL→Settings，ASSISTANT→Assistant，SESSION_ONLY→Conversation）。
 * - [sharedPreferenceKey] 用于写 SharedPreferences 而非 Settings 全局字段的行。
 * - [searchableInGlobal] 只对参数无关的全局设置行开启；带 assistantId 的助手子页、SESSION_ONLY 恒为 false。
 */
data class SettingOwnershipEntry(
    val ownershipKey: String,
    val scope: SettingOwnershipScope,
    val canonicalRoute: String,
    val foldId: String? = null,
    val anchorId: String = ownershipKey,
    val parentOwnershipKey: String? = null,
    val fallbackAnchorId: String = parentOwnershipKey ?: "$canonicalRoute.top",
    val backingFields: Set<String> = emptySet(),
    val sharedPreferenceKey: String? = null,
    val localTool: LocalToolOption? = null,
    val searchableInGlobal: Boolean = false,
    val readOnly: Boolean = false,
)

data class SettingOwnershipExclusion(
    val fieldPath: String,
    val reason: String,
)

object SettingOwnershipLedger {
    private fun g(
        key: String,
        route: String,
        fold: String? = null,
        fields: Set<String>,
        parent: String? = null,
        fallback: String? = null,
        searchable: Boolean = true,
        pref: String? = null,
        readOnly: Boolean = false,
    ) = SettingOwnershipEntry(
        ownershipKey = key,
        scope = SettingOwnershipScope.GLOBAL,
        canonicalRoute = route,
        foldId = fold,
        fallbackAnchorId = fallback ?: parent ?: "$route.top",
        parentOwnershipKey = parent,
        backingFields = fields,
        sharedPreferenceKey = pref,
        searchableInGlobal = searchable,
        readOnly = readOnly,
    )

    private fun a(
        key: String,
        route: String,
        fold: String? = null,
        fields: Set<String>,
        parent: String? = null,
        fallback: String? = null,
        tool: LocalToolOption? = null,
        readOnly: Boolean = false,
    ) = SettingOwnershipEntry(
        ownershipKey = key,
        scope = SettingOwnershipScope.ASSISTANT,
        canonicalRoute = route,
        foldId = fold,
        fallbackAnchorId = fallback ?: parent ?: "$route.top",
        parentOwnershipKey = parent,
        backingFields = fields,
        localTool = tool,
        searchableInGlobal = false,
        readOnly = readOnly,
    )

    private fun s(
        key: String,
        fields: Set<String>,
        container: String = "ChatConfigSheet",
        fallback: String? = null,
    ) = SettingOwnershipEntry(
        ownershipKey = key,
        scope = SettingOwnershipScope.SESSION_ONLY,
        canonicalRoute = container,
        fallbackAnchorId = fallback ?: "$container.top",
        backingFields = fields,
        searchableInGlobal = false,
    )

    private val chatInputEntries = listOf(
        g("chat.send_on_enter", "SettingPreferencesGeneral", fields = setOf("DisplaySetting.sendOnEnter")),
        g("chat.config_box", "SettingPreferencesGeneral", fields = setOf("DisplaySetting.chatInputConfigBox")),
        g(
            "chat.auto_scroll_mode", "SettingPreferencesGeneral",
            fields = setOf("DisplaySetting.chatListScrollMode", "DisplaySetting.enableAutoScroll"),
        ),
        g("chat.show_message_jumper", "SettingPreferencesGeneral", fields = setOf("DisplaySetting.showMessageJumper")),
        g(
            "chat.message_jumper_on_left", "SettingPreferencesGeneral",
            fields = setOf("DisplaySetting.messageJumperOnLeft"), parent = "chat.show_message_jumper",
        ),
        g("chat.paste_long_text_as_file", "SettingPreferencesGeneral", fields = setOf("DisplaySetting.pasteLongTextAsFile")),
        g(
            "chat.paste_long_text_threshold", "SettingPreferencesGeneral",
            fields = setOf("DisplaySetting.pasteLongTextThreshold"), parent = "chat.paste_long_text_as_file",
        ),
        // 同级折叠 1：阅读、附件与浏览细节
        g(
            "chat.skip_crop_image", "SettingPreferencesGeneral", fold = "chat.reading_details",
            fields = setOf("DisplaySetting.skipCropImage"),
        ),
        g(
            "chat.lazy_long_message", "SettingPreferencesGeneral", fold = "chat.reading_details",
            fields = setOf("DisplaySetting.enableLongMessageLazyRendering"),
        ),
        g(
            "chat.volume_key_scroll", "SettingPreferencesGeneral", fold = "chat.reading_details",
            fields = setOf("DisplaySetting.enableVolumeKeyScroll"),
        ),
        g(
            "chat.volume_key_scroll_ratio", "SettingPreferencesGeneral", fold = "chat.reading_details",
            fields = setOf("DisplaySetting.volumeKeyScrollRatio"), parent = "chat.volume_key_scroll",
        ),
        g(
            "chat.create_new_conversation_on_start", "SettingPreferencesGeneral", fold = "chat.reading_details",
            fields = emptySet(), pref = "create_new_conversation_on_start",
        ),
        // 同级折叠 2：输入模式与外壳
        g(
            "chat.input_interaction_mode", "SettingPreferencesGeneral", fold = "chat.input_mode_shell",
            fields = setOf("DisplaySetting.chatInputInteractionMode"),
        ),
        g(
            "chat.hub_ring_double_tap", "SettingPreferencesGeneral", fold = "chat.input_mode_shell",
            fields = setOf("DisplaySetting.hubRingDoubleTapEnabled"),
        ),
        // IM 主开关只保留一个主控件在 SettingAppearanceInteraction；此处为非 Switch 摘要跳转行（readOnly）。
        g(
            "chat.im_mode_link", "SettingPreferencesGeneral", fold = "chat.input_mode_shell",
            fields = emptySet(), pref = "im_mode", searchable = false, readOnly = true,
        ),
        // 原常规页迁往外观与个性化子页的生成动效/加载/触觉三项
        g(
            "appearance.generation_size_animation", "SettingAppearanceMessage", fold = "appearance.generation_motion",
            fields = setOf("DisplaySetting.enableGenerationSizeAnimation"),
        ),
        g(
            "appearance.app_icon_loading_indicator", "SettingAppearanceMessage", fold = "appearance.generation_motion",
            fields = setOf("DisplaySetting.useAppIconStyleLoadingIndicator"),
        ),
        g(
            "appearance.generation_haptic_effect", "SettingAppearanceMessage", fold = "appearance.generation_motion",
            fields = setOf("DisplaySetting.enableMessageGenerationHapticEffect"),
        ),
    )

    private val modelAndRetryEntries = listOf(
        g("model.chat_model", "SettingModels", fields = setOf("Settings.chatModelId")),
        g("model.fallback_chat_model", "SettingModels", fields = setOf("Settings.fallbackChatModelId")),
        g("model.fast_model", "SettingModels", fields = setOf("Settings.fastModelId")),
        g("model.auto_compress_enabled", "SettingModels", fields = setOf("Settings.autoCompressEnabled")),
        g("model.document_on_demand_read", "SettingModels", fields = setOf("Settings.documentOnDemandRead")),
        // 1 标题生成
        g("model.enable_auto_title", "SettingModels", fold = "model.title_generation", fields = setOf("Settings.enableAutoTitle")),
        g(
            "model.title_model", "SettingModels", fold = "model.title_generation",
            fields = setOf("Settings.titleModelId"), parent = "model.enable_auto_title",
        ),
        g("model.title_prompt", "SettingModels", fold = "model.title_generation", fields = setOf("Settings.titlePrompt")),
        // 2 聊天建议
        g("model.enable_suggestion", "SettingModels", fold = "model.chat_suggestions", fields = setOf("Settings.enableSuggestion")),
        g(
            "model.suggestion_model", "SettingModels", fold = "model.chat_suggestions",
            fields = setOf("Settings.suggestionModelId"), parent = "model.enable_suggestion",
        ),
        g("model.suggestion_prompt", "SettingModels", fold = "model.chat_suggestions", fields = setOf("Settings.suggestionPrompt")),
        // 3 翻译
        g("model.translate_model", "SettingModels", fold = "model.translate", fields = setOf("Settings.translateModeId")),
        g(
            "model.translate_thinking_budget", "SettingModels", fold = "model.translate",
            fields = setOf("Settings.translateThinkingBudget"),
        ),
        g("model.translate_prompt", "SettingModels", fold = "model.translate", fields = setOf("Settings.translatePrompt")),
        // 4 OCR 识别
        g("model.ocr_model", "SettingModels", fold = "model.ocr", fields = setOf("Settings.ocrModelId")),
        g("model.ocr.backend", "SettingModels", fold = "model.ocr", fields = setOf("Settings.ocrBackend")),
        g(
            "model.ocr.deepseek_purpose", "SettingModels", fold = "model.ocr",
            fields = setOf("Settings.ocrDeepSeekPurpose"), fallback = "model.ocr.backend",
        ),
        g(
            "model.ocr.deepseek_include_layout", "SettingModels", fold = "model.ocr",
            fields = setOf("Settings.ocrDeepSeekIncludeLayout"), fallback = "model.ocr.backend",
        ),
        g(
            "model.ocr.deepseek_provider", "SettingModels", fold = "model.ocr",
            fields = setOf("Settings.ocrDeepSeekProviderId"), fallback = "model.ocr.backend",
        ),
        g(
            "model.ocr.deepseek_base_url", "SettingModels", fold = "model.ocr",
            fields = setOf("Settings.ocrDeepSeekBaseUrl"), fallback = "model.ocr.backend",
        ),
        g(
            "model.ocr.deepseek_max_pages", "SettingModels", fold = "model.ocr",
            fields = setOf("Settings.ocrDeepSeekMaxPages"), fallback = "model.ocr.backend",
        ),
        g("model.ocr_prompt", "SettingModels", fold = "model.ocr", fields = setOf("Settings.ocrPrompt")),
        // 5 压缩与上下文窗口细节
        g("model.compress_model", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.compressModelId")),
        g("model.compress_prompt", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.compressPrompt")),
        g(
            "model.compress_threshold", "SettingModels", fold = "model.compress_context",
            fields = setOf("Settings.autoCompressThresholdPercent"), fallback = "model.compress_model",
        ),
        g("model.auto_compress_retain", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.autoCompressRetainPercent")),
        g("model.auto_compress_target", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.autoCompressTargetTokens")),
        g("model.context_image_limit", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.contextImageLimit")),
        g("model.context_length_override", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.contextLengthOverride")),
        g("model.prune_compressed_prefix", "SettingModels", fold = "model.compress_context", fields = setOf("Settings.pruneCompressedPrefix")),
        // 6 重试、超时与请求兼容（合回同一个 RetrySetting）
        g("model.retry.enabled", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.enabled")),
        g(
            "model.retry.delays", "SettingModels", fold = "model.retry_request_compat",
            fields = setOf("Settings.retrySetting.delaysSeconds"), parent = "model.retry.enabled",
        ),
        g(
            "model.retry.keep_partial", "SettingModels", fold = "model.retry_request_compat",
            fields = setOf("Settings.retrySetting.keepPartialOnFailure"), parent = "model.retry.enabled",
        ),
        g(
            "model.retry.after_partial", "SettingModels", fold = "model.retry_request_compat",
            fields = setOf("Settings.retrySetting.retryAfterPartial"), parent = "model.retry.enabled",
        ),
        g(
            "model.retry.partial_min_chars", "SettingModels", fold = "model.retry_request_compat",
            fields = setOf("Settings.retrySetting.partialOutputMinChars"), parent = "model.retry.enabled",
        ),
        g("model.retry.first_chunk_timeout", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.firstChunkTimeoutSeconds")),
        g("model.retry.stream_idle_timeout", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.streamIdleTimeoutSeconds")),
        g("model.retry.auto_continue_incomplete", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.autoContinueOnIncomplete")),
        // 真实存在的能力 Switch（label = setting_gen_behavior_continue_length），承接旧幽灵标题关键词
        g("model.retry.auto_continue_length", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.autoContinueOnLengthTruncation")),
        g("model.retry.max_auto_continuations", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.retrySetting.maxAutoContinuations")),
        g("model.pure_request", "SettingModels", fold = "model.retry_request_compat", fields = setOf("Settings.pureRequestEnabled")),
        g(
            "model.pure_request_keep_tools", "SettingModels", fold = "model.retry_request_compat",
            fields = setOf("Settings.pureRequestKeepTools"), parent = "model.pure_request",
        ),
        // 4 个模型卡片大小滑杆迁外观-字体与缩放
        g("typography.model_picker_card_scale", "SettingAppearanceTypography", fold = "typography.card_density", fields = setOf("DisplaySetting.modelPickerCardScale")),
        g("typography.model_manage_card_scale", "SettingAppearanceTypography", fold = "typography.card_density", fields = setOf("DisplaySetting.modelManageCardScale")),
        g("typography.model_add_card_scale", "SettingAppearanceTypography", fold = "typography.card_density", fields = setOf("DisplaySetting.modelAddCardScale")),
        g("typography.provider_card_scale", "SettingAppearanceTypography", fold = "typography.card_density", fields = setOf("DisplaySetting.providerCardScale")),
    )

    private val memoryEntries = listOf(
        g("memory.inject_budget", "SettingMemory", fields = setOf("Settings.memoryInjectBudgetTokens")),
        g("memory.extraction_enabled", "SettingMemory", fields = setOf("Settings.memoryExtraction.enabled")),
        g(
            "memory.extraction_model", "SettingMemory", fold = "memory.extraction_details",
            fields = setOf("Settings.memoryExtraction.modelId"), parent = "memory.extraction_enabled",
        ),
        g(
            "memory.extraction_reuse_cache", "SettingMemory", fold = "memory.extraction_details",
            fields = setOf("Settings.memoryExtraction.reusePromptCache"), parent = "memory.extraction_enabled",
        ),
        g("memory.consolidation_model", "SettingMemory", fields = setOf("Settings.memoryConsolidationModelId")),
        g("memory.consolidation_reasoning", "SettingMemory",
            fields = setOf("Settings.memoryConsolidationReasoningLevel"), fallback = "memory.consolidation_model",
        ),
        g("memory.consolidation_prompt", "SettingMemory", fold = "memory.dream_prompt", fields = setOf("Settings.memoryConsolidationPrompt")),
        // MemoryConsolidationBudgetSettingsCard 的 9 个预算参数
        g("memory.budget_auto_max_steps", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.autoMaxSteps")),
        g("memory.budget_manual_max_steps", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.manualMaxSteps")),
        g("memory.budget_transcript_tokens", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.transcriptTokens")),
        g("memory.budget_library_tokens", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.libraryTokens")),
        g("memory.budget_manual_input_percent", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.manualInputPercent")),
        g("memory.budget_manual_max_window", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.manualMaxWindowTokens")),
        g("memory.budget_auto_min_interval", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.autoMinIntervalHours")),
        g("memory.budget_file_page_size", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.filePageSize")),
        g("memory.budget_file_max_proposals", "SettingMemory", fold = "memory.consolidation_budget", fields = setOf("Settings.memoryConsolidationBudget.fileMaxProposals")),
        // 整理触发方式区（自 SettingMemoryTrigger 抽取）
        g("memory.trigger_mode", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.mode")),
        g("memory.trigger_idle_delay", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.idleDelayMinutes")),
        g("memory.trigger_every_n_turns", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.everyNTurns")),
        g("memory.trigger_turn", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.triggerTurn")),
        g("memory.trigger_schedule", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.schedule")),
        g("memory.trigger_cron", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.cronExpression")),
        g("memory.trigger_scope_assistants", "SettingMemory", fold = "memory.trigger", fields = setOf("Settings.memoryTriggerConfig.scopeAssistantIds")),
    )

    private val toolAndAutomationEntries = listOf(
        g("tools.dynamic_schema_loading", "Extensions", fold = "tools.loading_schema", fields = setOf("Settings.mcpDynamicSchemaLoading")),
        g("tools.native_deferred_loading", "Extensions", fold = "tools.loading_schema", fields = setOf("Settings.nativeDeferredToolLoading")),
        g(
            "tools.deferred_scopes", "Extensions", fold = "tools.loading_schema",
            fields = setOf("Settings.deferredToolScopes"), parent = "tools.native_deferred_loading",
        ),
        g("tools.context_budget_preset", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.toolContextBudget.preset")),
        g("tools.context_budget_reply_reserve", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.toolContextBudget.replyReserveTokens")),
        g("tools.schema_compact_level", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.toolSchemaCompactLevel")),
        g("tools.loop_guard_enabled", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.loopGuardEnabled")),
        g("tools.loop_guard_sensitivity", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.loopGuardSensitivity")),
        g(
            "tools.loop_guard_repeat_limit", "Extensions", fold = "tools.budget_guardrails",
            fields = setOf("Settings.loopGuardRepeatLimit"), parent = "tools.loop_guard_enabled",
        ),
        g(
            "tools.loop_guard_failure_limit", "Extensions", fold = "tools.budget_guardrails",
            fields = setOf("Settings.loopGuardFailureRepeatLimit"), parent = "tools.loop_guard_enabled",
        ),
        g("tools.rule_reminder_enabled", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.ruleReminderEnabled")),
        g("tools.rule_reminder_sensitivity", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.ruleReminderSensitivity")),
        g("tools.workspace_turn_budget_chars", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.workspaceTurnBudgetChars")),
        g("tools.workspace_turn_max_steps", "Extensions", fold = "tools.budget_guardrails", fields = setOf("Settings.workspaceTurnMaxSteps")),
        g("tools.enable_auto_approval", "Extensions", fold = "tools.approval", fields = setOf("Settings.enableToolAutoApproval")),
        g("tools.subagent_max_concurrent", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.subagentMaxConcurrentRuns")),
        g("tools.workspace_task_max_duration", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.workspaceTaskMaxDurationMinutes")),
        g("tools.task_center_enabled", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.taskCenterEnabled")),
        g("tools.namespaced_notifications", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.namespacedNotifications")),
        g("tools.dynamic_run_gate", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.dynamicRunGate")),
        g("tools.kill_shell_on_cancel", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.killShellTasksOnRunCancel")),
        g("tools.workspace_task_notice_enabled", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.workspaceTaskNoticeEnabled")),
        g("tools.scheduled_headless_enabled", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.scheduledHeadlessEnabled")),
        g("tools.phone_use_speed", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.phoneUseSpeed")),
        g("tools.phone_use_turn_max_steps", "Extensions", fold = "tools.background_automation", fields = setOf("Settings.phoneUseTurnMaxSteps")),
    )

    private val systemAndNetworkEntries = listOf(
        // 应用与系统（Screen.SettingPreferences）
        g("system.app_lock_enabled", "SettingPreferences", fields = setOf("Settings.appLock.enabled"), fold = null),
        g(
            "system.app_lock_timeout", "SettingPreferences",
            fields = setOf("Settings.appLock.timeoutSeconds"), parent = "system.app_lock_enabled",
        ),
        g(
            "system.app_lock_device_credential", "SettingPreferences",
            fields = setOf("Settings.appLock.allowDeviceCredential"), parent = "system.app_lock_enabled",
        ),
        g("system.export_redact", "SettingPreferences", fields = setOf("Settings.exportRedactEnabled")),
        g(
            "system.notification_message_generated", "SettingPreferences", fold = "system.notification_keepalive",
            fields = setOf("DisplaySetting.enableNotificationOnMessageGeneration"),
        ),
        g(
            "system.live_update_notification", "SettingPreferences", fold = "system.notification_keepalive",
            fields = setOf("DisplaySetting.enableLiveUpdateNotification"),
            parent = "system.notification_message_generated",
        ),
        g(
            "system.floating_chat_window", "SettingPreferences", fold = "system.notification_keepalive",
            fields = setOf("DisplaySetting.enableFloatingChatWindow"),
        ),
        g(
            "system.keep_alive", "SettingPreferences", fold = "system.notification_keepalive",
            fields = emptySet(), pref = "keep_alive",
        ),
        // 网络与远程访问
        g("network.proxy_type", "SettingPreferencesNetwork", fields = setOf("Settings.globalProxy.type")),
        g("network.proxy_host", "SettingPreferencesNetwork", fields = setOf("Settings.globalProxy.host"), fallback = "network.proxy_type"),
        g("network.proxy_port", "SettingPreferencesNetwork", fields = setOf("Settings.globalProxy.port"), fallback = "network.proxy_type"),
        g("network.proxy_username", "SettingPreferencesNetwork", fields = setOf("Settings.globalProxy.username"), fallback = "network.proxy_type"),
        g("network.proxy_password", "SettingPreferencesNetwork", fields = setOf("Settings.globalProxy.password"), fallback = "network.proxy_type"),
        g("network.user_agent", "SettingPreferencesNetwork", fields = setOf("Settings.globalUserAgent")),
        g("network.force_http1", "SettingPreferencesNetwork", fields = emptySet(), pref = "network_force_http1"),
    )

    private val assistantEntries = listOf(
        // AssistantBasic
        a("assistant.basic.chat_model", "AssistantBasic", fields = setOf("Assistant.chatModelId")),
        a("assistant.basic.stream_output", "AssistantBasic", fields = setOf("Assistant.streamOutput")),
        a("assistant.basic.reasoning", "AssistantBasic", fields = setOf("Assistant.reasoningLevel", "Assistant.reasoningPresetId")),
        a("assistant.basic.temperature", "AssistantBasic", fields = setOf("Assistant.temperature")),
        a("assistant.basic.fallback_model", "AssistantBasic", fold = "assistant.basic.sampling_limits", fields = setOf("Assistant.fallbackChatModelId")),
        a("assistant.basic.top_p", "AssistantBasic", fold = "assistant.basic.sampling_limits", fields = setOf("Assistant.topP")),
        a("assistant.basic.context_limit", "AssistantBasic", fold = "assistant.basic.sampling_limits", fields = setOf("Assistant.contextMessageLimit")),
        a("assistant.basic.max_tokens", "AssistantBasic", fold = "assistant.basic.sampling_limits", fields = setOf("Assistant.maxTokens")),
        a("assistant.basic.name", "AssistantBasic", fold = "assistant.basic.identity_workspace", fields = setOf("Assistant.name")),
        a("assistant.basic.tags", "AssistantBasic", fold = "assistant.basic.identity_workspace", fields = setOf("Assistant.tags")),
        a("assistant.basic.workspace", "AssistantBasic", fold = "assistant.basic.identity_workspace", fields = setOf("Assistant.workspaceId", "Assistant.extraWorkspaceIds")),
        a("assistant.basic.use_avatar", "AssistantBasic", fold = "assistant.basic.appearance", fields = setOf("Assistant.useAssistantAvatar")),
        a("assistant.basic.gradient_background", "AssistantBasic", fold = "assistant.basic.appearance", fields = setOf("Assistant.useGradientBackground")),
        a("assistant.basic.background_opacity", "AssistantBasic", fold = "assistant.basic.appearance", fields = setOf("Assistant.backgroundOpacity")),
        a(
            "assistant.basic.roleplay_mode",
            "AssistantBasic",
            fold = "assistant.basic.appearance",
            fields = setOf("Assistant.roleplayMode"),
        ),
        a("assistant.basic.html_card_mode", "AssistantBasic", fold = "assistant.basic.cards", fields = setOf("Assistant.htmlCardMode")),
        a("assistant.basic.visual_guidance_mode", "AssistantBasic", fold = "assistant.basic.cards", fields = setOf("Assistant.visualCardGuidanceMode")),
        // AssistantPrompt
        a("assistant.prompt.system_prompt", "AssistantPrompt", fields = setOf("Assistant.systemPrompt")),
        a("assistant.prompt.allow_conv_system", "AssistantPrompt", fold = "assistant.prompt.conversation_overrides", fields = setOf("Assistant.allowConversationSystemPrompt")),
        a("assistant.prompt.allow_conv_injection", "AssistantPrompt", fold = "assistant.prompt.conversation_overrides", fields = setOf("Assistant.allowConversationPromptInjection")),
        a("assistant.prompt.message_template", "AssistantPrompt", fold = "assistant.prompt.templates", fields = setOf("Assistant.messageTemplate")),
        a("assistant.prompt.system_template", "AssistantPrompt", fold = "assistant.prompt.templates", fields = setOf("Assistant.systemMessageTemplate")),
        a("assistant.prompt.preset_messages", "AssistantPrompt", fold = "assistant.prompt.greetings_cards", fields = setOf("Assistant.presetMessages", "Assistant.alternateGreetings")),
        a("assistant.prompt.card_slots", "AssistantPrompt", fold = "assistant.prompt.greetings_cards", fields = setOf("Assistant.cardSlotOrder", "Assistant.disabledCardSlots")),
        a("assistant.prompt.regexes", "AssistantPrompt", fold = "assistant.prompt.regex", fields = setOf("Assistant.regexes")),
        // AssistantMemory（条目与文件记忆两个分支共用字段所有权）
        a("assistant.memory.enable", "AssistantMemory", fields = setOf("Assistant.enableMemory")),
        a("assistant.memory.use_global", "AssistantMemory", fields = setOf("Assistant.useGlobalMemory"), parent = "assistant.memory.enable"),
        a("assistant.memory.create_approval", "AssistantMemory", fields = setOf("Assistant.memoryCreateApproval"), parent = "assistant.memory.enable"),
        a("assistant.memory.modify_approval", "AssistantMemory", fields = setOf("Assistant.memoryModifyApproval"), parent = "assistant.memory.enable"),
        a("assistant.memory.mode", "AssistantMemory", fields = setOf("Assistant.memoryMode")),
        a(
            "assistant.memory.consolidation", "AssistantMemory", fold = "assistant.memory.auto_consolidation",
            fields = setOf("Assistant.memoryConsolidationSince"),
            fallback = "assistant.memory.enable",
        ),
        a(
            "assistant.memory.consolidation_reclassify", "AssistantMemory", fold = "assistant.memory.auto_consolidation",
            fields = setOf("Assistant.memoryConsolidationReclassify"), fallback = "assistant.memory.consolidation",
        ),
        a(
            "assistant.memory.file_consolidation", "AssistantMemory", fold = "assistant.memory.auto_consolidation",
            fields = setOf("Assistant.fileMemoryConsolidationSince"), fallback = "assistant.memory.consolidation",
        ),
        a("assistant.memory.recent_chats", "AssistantMemory", fold = "assistant.memory.reference_reminder", fields = setOf("Assistant.enableRecentChatsReference")),
        a("assistant.memory.time_reminder", "AssistantMemory", fold = "assistant.memory.reference_reminder", fields = setOf("Assistant.enableTimeReminder")),
        a(
            "assistant.memory.time_reminder_interval", "AssistantMemory", fold = "assistant.memory.reference_reminder",
            fields = setOf("Assistant.timeReminderIntervalMinutes"), parent = "assistant.memory.time_reminder",
        ),
        // AssistantLocalTool：11 个 LocalToolOption 显式穷举（sealed class 无 entries）
        a("assistant.tool.time_info", "AssistantLocalTool", fields = setOf("Assistant.localTools"), tool = LocalToolOption.TimeInfo),
        a("assistant.tool.calendar", "AssistantLocalTool", fields = setOf("Assistant.localTools"), tool = LocalToolOption.Calendar),
        a("assistant.tool.clipboard", "AssistantLocalTool", fields = setOf("Assistant.localTools"), tool = LocalToolOption.Clipboard),
        a("assistant.tool.ask_user", "AssistantLocalTool", fields = setOf("Assistant.localTools"), tool = LocalToolOption.AskUser),
        a("assistant.tool.tts", "AssistantLocalTool", fold = "assistant.tools.expression_script", fields = setOf("Assistant.localTools"), tool = LocalToolOption.Tts),
        a("assistant.tool.javascript_engine", "AssistantLocalTool", fold = "assistant.tools.expression_script", fields = setOf("Assistant.localTools"), tool = LocalToolOption.JavascriptEngine),
        a("assistant.tool.chart_display", "AssistantLocalTool", fold = "assistant.tools.expression_script", fields = setOf("Assistant.localTools"), tool = LocalToolOption.ChartDisplay),
        a("assistant.tool.screen_time", "AssistantLocalTool", fold = "assistant.tools.expression_script", fields = setOf("Assistant.localTools"), tool = LocalToolOption.ScreenTime),
        a("assistant.tool.todo_plan", "AssistantLocalTool", fold = "assistant.tools.plan_goal", fields = setOf("Assistant.localTools"), tool = LocalToolOption.TodoPlan),
        a("assistant.tool.goal", "AssistantLocalTool", fold = "assistant.tools.plan_goal", fields = setOf("Assistant.localTools"), tool = LocalToolOption.Goal),
        a("assistant.tool.phone_use", "AssistantLocalTool", fold = "assistant.tools.phone_use_assistant", fields = setOf("Assistant.localTools"), tool = LocalToolOption.PhoneUse),
        a("assistant.tool.task_manage", "AssistantLocalTool", fold = "assistant.tools.task_manage", fields = setOf("Assistant.taskManageEnabled")),
        a("assistant.tool.task_create_approval", "AssistantLocalTool", fold = "assistant.tools.task_manage", fields = setOf("Assistant.taskCreateApproval"), parent = "assistant.tool.task_manage"),
        a("assistant.tool.task_modify_approval", "AssistantLocalTool", fold = "assistant.tools.task_manage", fields = setOf("Assistant.taskModifyApproval"), parent = "assistant.tool.task_manage"),
        a("assistant.tool.task_delete_approval", "AssistantLocalTool", fold = "assistant.tools.task_manage", fields = setOf("Assistant.taskDeleteApproval"), parent = "assistant.tool.task_manage"),
        a("assistant.tool.phone_use_approval", "AssistantLocalTool", fold = "assistant.tools.phone_use_assistant", fields = setOf("Assistant.phoneUseApproval"), parent = "assistant.tool.phone_use"),
        // 设备级共享（写 DisplaySetting，scope = GLOBAL；B4 改为不受本助手 phoneUseEnabled 限制）
        SettingOwnershipEntry(
            ownershipKey = "assistant.tool.device_phone_target_mode",
            scope = SettingOwnershipScope.GLOBAL,
            canonicalRoute = "AssistantLocalTool",
            foldId = "assistant.tools.phone_use_device",
            fallbackAnchorId = "assistant.tool.phone_use",
            backingFields = setOf("DisplaySetting.phoneUseTargetMode"),
            searchableInGlobal = false,
        ),
        SettingOwnershipEntry(
            ownershipKey = "assistant.tool.device_phone_intent",
            scope = SettingOwnershipScope.GLOBAL,
            canonicalRoute = "AssistantLocalTool",
            foldId = "assistant.tools.phone_use_device",
            fallbackAnchorId = "assistant.tool.device_phone_target_mode",
            backingFields = setOf("DisplaySetting.phoneUseIntentEnabled"),
            searchableInGlobal = false,
        ),
        SettingOwnershipEntry(
            ownershipKey = "assistant.tool.device_phone_blocked_apps",
            scope = SettingOwnershipScope.GLOBAL,
            canonicalRoute = "AssistantLocalTool",
            foldId = "assistant.tools.phone_use_device",
            fallbackAnchorId = "assistant.tool.device_phone_target_mode",
            backingFields = setOf("DisplaySetting.phoneUseBlockedPackages"),
            searchableInGlobal = false,
        ),
        // AssistantRequest / AssistantImage / AssistantMcp / Injections / KB 绑定入口
        a("assistant.request.headers", "AssistantRequest", fields = setOf("Assistant.customHeaders")),
        a("assistant.request.bodies", "AssistantRequest", fields = setOf("Assistant.customBodies")),
        a("assistant.image.approval", "AssistantImage", fields = setOf("Assistant.imageGenApproval")),
        a("assistant.image.max_images_per_call", "AssistantImage", fields = setOf("Assistant.imageToolSettings.maxImagesPerCall")),
        a("assistant.image.max_generations_per_turn", "AssistantImage", fields = setOf("Assistant.imageToolSettings.maxGenerationsPerTurn")),
        a("assistant.image.max_attempts_per_turn", "AssistantImage", fields = setOf("Assistant.imageToolSettings.maxAttemptsPerTurn")),
        a("assistant.image.timeout_seconds", "AssistantImage", fields = setOf("Assistant.imageToolSettings.timeoutSeconds")),
        a("assistant.image.model_readonly", "AssistantImage", fields = emptySet(), readOnly = true),
    )

    private val sessionOnlyEntries = listOf(
        s("session.permission_mode", setOf("Conversation.permissionMode")),
        s("session.memory_disabled", setOf("Conversation.memoryDisabled")),
        s("session.workspace_cwd", setOf("Conversation.workspaceCwd")),
        s("session.custom_system_prompt", setOf("Conversation.customSystemPrompt")),
        s("session.goal", setOf("Conversation.goal")),
        s("session.mode_injections", setOf("Conversation.modeInjectionIds")),
        s("session.lorebook_injections", setOf("Conversation.lorebookIds")),
        s("session.built_in_search_subscription", setOf("Conversation.upstreamConfig.builtInSearch")),
        // session_overrides 的 5 组覆写（可被顶部横幅重置）
        s("session.override.web_search", setOf("Conversation.sessionOverrides.enableWebSearch")),
        s("session.override.reasoning", setOf("Conversation.sessionOverrides.reasoningLevel", "Conversation.sessionOverrides.reasoningPresetId")),
        s("session.override.local_tools", setOf("Conversation.sessionOverrides.localTools")),
        s("session.override.mcp", setOf("Conversation.sessionOverrides.mcpServers")),
        s("session.override.skills", setOf("Conversation.sessionOverrides.enabledSkills")),
    )

    val entries: List<SettingOwnershipEntry> =
        chatInputEntries + modelAndRetryEntries + memoryEntries + toolAndAutomationEntries +
            systemAndNetworkEntries + assistantEntries + sessionOnlyEntries

    /** SPEC §7.1 显式排除的内部字段及原因（测试会验证这些字段真实存在、原因非空）。 */
    val exclusions: List<SettingOwnershipExclusion> = listOf(
        SettingOwnershipExclusion("DisplaySetting.chatInputConfigBoxHintShown", "一次性提示已展示标记，非用户设置"),
        SettingOwnershipExclusion("DisplaySetting.hubRingFirstRunHintShown", "一次性提示已展示标记，非用户设置"),
        SettingOwnershipExclusion("Settings.removedBuiltInProviderIds", "删除墓碑标记，由删除流程维护"),
        SettingOwnershipExclusion("Settings.removedAssistantIds", "删除墓碑标记，由删除流程维护"),
        SettingOwnershipExclusion("Settings.legacyDefaultAssistantMerged", "默认助手合并迁移标记"),
        SettingOwnershipExclusion("Settings.removedTtsProviderIds", "删除墓碑标记，由删除流程维护"),
        SettingOwnershipExclusion("Settings.webServerJwtEnabled", "强制恒 true 的安全不变量"),
        SettingOwnershipExclusion("DisplaySetting.enableDiagramRendering", "T1 原生 TeX 移除后仅为反序列化兼容保留，不在设置页暴露"),
        SettingOwnershipExclusion("Settings.memoryTriggerConfig.nextRunAt", "排程器运行态游标，非用户编辑项"),
        SettingOwnershipExclusion("Settings.memoryTriggerConfig.onceFired", "ONCE 触发认领运行态标记，非用户编辑项"),
    )
}

/** 按台账规则解析点分字段路径并返回末端 Java Field；任何拼错立即抛 NoSuchFieldException。 */
internal fun resolveOwnershipFieldPath(path: String): java.lang.reflect.Field {
    val parts = path.split('.')
    var cls: Class<*> = when (parts.first()) {
        "Settings" -> Settings::class.java
        "DisplaySetting" -> DisplaySetting::class.java
        "Assistant" -> Assistant::class.java
        "Conversation" -> Conversation::class.java
        else -> throw IllegalArgumentException("Unknown backingFields root in '$path' (use Settings./DisplaySetting./Assistant./Conversation.)")
    }
    val startIndex = 1
    var field: java.lang.reflect.Field? = null
    for (i in startIndex until parts.size) {
        val name = parts[i]
        field = findDeclaredField(cls, name)
            ?: throw NoSuchFieldException("Field '${parts.subList(0, i + 1).joinToString(".")}' not found on ${cls.simpleName} (path '$path')")
        cls = field.type
    }
    return requireNotNull(field)
}

private fun findDeclaredField(cls: Class<*>, name: String): java.lang.reflect.Field? {
    var current: Class<*>? = cls
    while (current != null && current != Any::class.java) {
        runCatching { return current.getDeclaredField(name) }
        current = current.superclass
    }
    return null
}
