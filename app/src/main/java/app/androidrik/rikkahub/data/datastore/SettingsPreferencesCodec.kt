package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.asr.ASRProviderSetting
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.rikkahub.data.ai.DEFAULT_LOREBOOK_BUDGET_TOKENS
import app.androidrik.rikkahub.data.ai.DEFAULT_MEMORY_BUDGET_TOKENS
import app.androidrik.rikkahub.data.ai.MEMORY_CONSOLIDATION_SYSTEM_PROMPT
import app.androidrik.rikkahub.data.ai.MemoryTriggerConfig
import app.androidrik.rikkahub.data.ai.compression.CompressPreset
import app.androidrik.rikkahub.data.ai.compression.DEFAULT_AUTO_COMPRESS_RETAIN_PERCENT
import app.androidrik.rikkahub.data.ai.compression.DEFAULT_AUTO_COMPRESS_TARGET_TOKENS
import app.androidrik.rikkahub.data.ai.compression.DEFAULT_AUTO_COMPRESS_THRESHOLD_PERCENT
import app.androidrik.rikkahub.data.ai.mcp.McpServerConfig
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_COMPRESS_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.export.ExportDisplayScheme
import app.androidrik.rikkahub.data.files.DEFAULT_EXPORT_RETENTION_DAYS
import app.androidrik.rikkahub.data.model.DEFAULT_SUBAGENT_PRESETS
import app.androidrik.rikkahub.data.model.ImportSourceRecord
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.SubagentPreset
import app.androidrik.rikkahub.data.model.Tag
import app.androidrik.rikkahub.data.model.asSinglePreset
import app.androidrik.rikkahub.data.sync.BackupItem
import app.androidrik.rikkahub.data.sync.BackupScope
import app.androidrik.rikkahub.data.sync.s3.S3Config
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.search.SearchCommonOptions
import app.androidrik.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

/** Preference values only. SettingsStore owns keys, migration, locking and publication. */
internal fun SettingsStore.Companion.encodeSettingsFields(
    preferences: MutablePreferences,
    settings: Settings,
    corrected: Settings,
) {
    preferences[DYNAMIC_COLOR] = settings.dynamicColor
    preferences[DYNAMIC_COLOR_SEED] = settings.dynamicColorSeedColor?.toString() ?: ""
    preferences[THEME_ID] = settings.themeId
    preferences[CUSTOM_THEMES] = JsonInstant.encodeToString(settings.customThemes)
    preferences[DISPLAY_SETTING] = JsonInstant.encodeToString(settings.displaySetting)
    preferences[INPUT_PILL_MIGRATION_DONE] = true
    preferences[AVATAR_FRAME_SCHEMES] = JsonInstant.encodeToString(settings.avatarFrameSchemes)
    preferences[COT_STYLE_SCHEMES] = JsonInstant.encodeToString(settings.cotStyleSchemes)

    preferences[CATALOG_AUTO_REFRESH] = settings.catalogAutoRefresh
    preferences[SKILL_UPDATE_CHECKS] = JsonInstant.encodeToString(settings.skillUpdateChecks)
    preferences[FAVORITE_MODELS] = JsonInstant.encodeToString(corrected.favoriteModels)
    preferences[SELECT_MODEL] = settings.chatModelId.toString()
    settings.fallbackChatModelId?.let {
        preferences[FALLBACK_CHAT_MODEL] = it.toString()
    } ?: preferences.remove(FALLBACK_CHAT_MODEL)
    settings.fastModelId?.let {
        preferences[FAST_MODEL] = it.toString()
    } ?: preferences.remove(FAST_MODEL)
    preferences[SettingsStore.TOOL_AUTO_APPROVAL] = settings.enableToolAutoApproval
    preferences[MEMORY_EXTRACTION] = JsonInstant.encodeToString(settings.memoryExtraction)
    settings.memoryConsolidationModelId?.let {
        preferences[MEMORY_CONSOLIDATION_MODEL] = it.toString()
    } ?: preferences.remove(MEMORY_CONSOLIDATION_MODEL)
    settings.memoryConsolidationReasoningLevel?.let {
        preferences[MEMORY_CONSOLIDATION_REASONING] = JsonInstant.encodeToString(it)
    } ?: preferences.remove(MEMORY_CONSOLIDATION_REASONING)
    preferences[MEMORY_CONSOLIDATION_PROMPT] = settings.memoryConsolidationPrompt
    preferences[MEMORY_TRIGGER_CONFIG] = JsonInstant.encodeToString(settings.memoryTriggerConfig)
    settings.titleModelId?.let {
        preferences[TITLE_MODEL] = it.toString()
    } ?: preferences.remove(TITLE_MODEL)
    preferences[TRANSLATE_MODEL] = settings.translateModeId.toString()
    preferences[ENABLE_SUGGESTION] = settings.enableSuggestion
    preferences[ENABLE_AUTO_TITLE] = settings.enableAutoTitle
    settings.suggestionModelId?.let {
        preferences[SUGGESTION_MODEL] = it.toString()
    } ?: preferences.remove(SUGGESTION_MODEL)
    preferences[IMAGE_GENERATION_MODEL] = settings.imageGenerationModelId.toString()
    preferences[TITLE_PROMPT] = settings.titlePrompt
    preferences[TRANSLATION_PROMPT] = settings.translatePrompt
    preferences[TRANSLATE_THINKING_BUDGET] = settings.translateThinkingBudget
    preferences[SUGGESTION_PROMPT] = settings.suggestionPrompt
    preferences[OCR_MODEL] = settings.ocrModelId.toString()
    preferences[OCR_PROMPT] = settings.ocrPrompt
    preferences[OCR_BACKEND] = settings.ocrBackend.name
    settings.ocrDeepSeekProviderId?.let {
        preferences[OCR_DEEPSEEK_PROVIDER_ID] = it.toString()
    } ?: preferences.remove(OCR_DEEPSEEK_PROVIDER_ID)
    preferences[OCR_DEEPSEEK_BASE_URL] = settings.ocrDeepSeekBaseUrl
    preferences[OCR_DEEPSEEK_PURPOSE] = settings.ocrDeepSeekPurpose.name
    preferences[OCR_DEEPSEEK_INCLUDE_LAYOUT] = settings.ocrDeepSeekIncludeLayout
    preferences[OCR_DEEPSEEK_MAX_PAGES] = settings.ocrDeepSeekMaxPages
    preferences[COMPRESS_MODEL] = settings.compressModelId?.toString() ?: ""
    preferences[COMPRESS_PROMPT] = settings.compressPrompt
    preferences[TOOL_SCHEMA_COMPACT_LEVEL] = settings.toolSchemaCompactLevel

    preferences[PROVIDERS] = JsonInstant.encodeToString(corrected.providers)
    preferences[CHATGPT_REGISTRATIONS] = JsonInstant.encodeToString(corrected.chatGPTRegistrations)
    preferences.writeRemovedIds(REMOVED_BUILTIN_PROVIDERS, settings.removedBuiltInProviderIds)
    preferences.writeRemovedIds(REMOVED_ASSISTANTS, corrected.removedAssistantIds)
    preferences[LEGACY_DEFAULT_ASSISTANT_MERGED] = corrected.legacyDefaultAssistantMerged
    preferences.writeRemovedIds(REMOVED_TTS_PROVIDERS, settings.removedTtsProviderIds)
    preferences[RETRY_SETTING] = JsonInstant.encodeToString(settings.retrySetting)

    preferences[ASSISTANTS] = JsonInstant.encodeToString(corrected.assistants)
    preferences[SELECT_ASSISTANT] = corrected.assistantId.toString()
    preferences[ASSISTANT_TAGS] = JsonInstant.encodeToString(settings.assistantTags)
    preferences[FAVORITE_TAGS] = JsonInstant.encodeToString(settings.favoriteTags)
    preferences[GROUP_TEMPLATES] = JsonInstant.encodeToString(corrected.groupTemplates)

    preferences[SEARCH_SERVICES] = JsonInstant.encodeToString(settings.searchServices)
    preferences[SEARCH_COMMON] = JsonInstant.encodeToString(settings.searchCommonOptions)
    preferences[SEARCH_SELECTED] = sanitizeSearchServiceSelected(settings.searchServiceSelected, settings.searchServices.size)

    preferences[MCP_SERVERS] = JsonInstant.encodeToString(settings.mcpServers)
    preferences[MCP_DYNAMIC_SCHEMA_LOADING] = settings.mcpDynamicSchemaLoading
    preferences[NATIVE_DEFERRED_TOOL_LOADING] = settings.nativeDeferredToolLoading
    preferences[DEFERRED_TOOL_SCOPES] = JsonInstant.encodeToString(settings.deferredToolScopes)
    preferences[WEBDAV_CONFIG] = JsonInstant.encodeToString(settings.webDavConfig)
    preferences[S3_CONFIG] = JsonInstant.encodeToString(settings.s3Config)
    preferences[UPLOAD_S3_CONFIG] = JsonInstant.encodeToString(settings.uploadS3Config)
    preferences[BACKUP_ITEMS] = JsonInstant.encodeToString(settings.backupItems)
    preferences[BACKUP_SCOPE] = JsonInstant.encodeToString(settings.backupScope)
    preferences[MEDIA_GENERATION_PROVIDERS] =
        JsonInstant.encodeToString(settings.mediaGenerationProviders)
    preferences[TTS_PROVIDERS] = JsonInstant.encodeToString(settings.ttsProviders)
    settings.selectedTTSProviderId?.let {
        preferences[SELECTED_TTS_PROVIDER] = it.toString()
    } ?: preferences.remove(SELECTED_TTS_PROVIDER)
    preferences[DEFAULT_TTS_PLAYBACK_SPEED] = settings.defaultTTSPlaybackSpeed.coerceIn(0.5f, 2.0f)
    preferences[ASR_PROVIDERS] = JsonInstant.encodeToString(settings.asrProviders)
    settings.selectedASRProviderId?.let {
        preferences[SELECTED_ASR_PROVIDER] = it.toString()
    } ?: preferences.remove(SELECTED_ASR_PROVIDER)
    preferences[PROMPT_PRESETS] = JsonInstant.encodeToString(settings.promptPresets)
    preferences[LOREBOOKS] = JsonInstant.encodeToString(settings.lorebooks)
    preferences[QUICK_MESSAGES] = JsonInstant.encodeToString(settings.quickMessages)
    preferences[WEB_SERVER_ENABLED] = settings.webServerEnabled
    preferences[WEB_SERVER_PORT] = settings.webServerPort
    // 安全策略：Web 鉴权恒开，不落盘 false（读路径也会强制纠正）。
    preferences[WEB_SERVER_JWT_ENABLED] = true
    preferences[WEB_SERVER_ACCESS_PASSWORD] = settings.webServerAccessPassword
    preferences[WEB_SERVER_LOCALHOST_ONLY] = settings.webServerLocalhostOnly
    preferences[MEMORY_INJECT_BUDGET_TOKENS] = settings.memoryInjectBudgetTokens
    preferences[MEMORY_CONSOLIDATION_BUDGET] = JsonInstant.encodeToString(settings.memoryConsolidationBudget)
    preferences[TOOL_CONTEXT_BUDGET] = JsonInstant.encodeToString(settings.toolContextBudget)
    preferences[LOREBOOK_INJECT_BUDGET_TOKENS] = settings.lorebookInjectBudgetTokens
    preferences[BACKUP_REMINDER_CONFIG] = JsonInstant.encodeToString(settings.backupReminderConfig)
    preferences[LOCAL_SNAPSHOT_CONFIG] = JsonInstant.encodeToString(settings.localSnapshotConfig)
    // 防回退：整份快照可能早于 incrementLaunchCount()，取盘内现值与新值的较大者
    preferences[LAUNCH_COUNT] = maxOf(settings.launchCount, preferences[LAUNCH_COUNT] ?: 0)
    // 累计口径同理防回退（恢复可能带来更大的值，见 BackupPortability max 合并）
    preferences[TOTAL_LAUNCH_COUNT] = maxOf(
        settings.totalLaunchCount,
        preferences[TOTAL_LAUNCH_COUNT] ?: 0,
    )
    settings.contextLengthOverride?.let {
        preferences[CONTEXT_LENGTH_OVERRIDE] = it
    } ?: preferences.remove(CONTEXT_LENGTH_OVERRIDE)
    preferences[AUTO_COMPRESS_ENABLED] = settings.autoCompressEnabled
    preferences[DOCUMENT_ON_DEMAND_READ] = settings.documentOnDemandRead
    preferences[CONTEXT_IMAGE_LIMIT] = settings.contextImageLimit
    preferences[LOOP_GUARD_SENSITIVITY] = settings.loopGuardSensitivity
    preferences[LOOP_GUARD_ENABLED] = settings.loopGuardEnabled
    preferences[LOOP_GUARD_REPEAT_LIMIT] = settings.loopGuardRepeatLimit.coerceIn(0, 1000)
    preferences[LOOP_GUARD_FAILURE_REPEAT_LIMIT] = settings.loopGuardFailureRepeatLimit.coerceIn(0, 1000)
    preferences[RULE_REMINDER_ENABLED] = settings.ruleReminderEnabled
    preferences[RULE_REMINDER_SENSITIVITY] = settings.ruleReminderSensitivity
    preferences[WORKSPACE_TURN_BUDGET_CHARS] = settings.workspaceTurnBudgetChars
    preferences[WORKSPACE_TURN_MAX_STEPS] = settings.workspaceTurnMaxSteps
    preferences[PHONE_USE_TURN_MAX_STEPS] = settings.phoneUseTurnMaxSteps
    preferences[PHONE_USE_SPEED] = settings.phoneUseSpeed.name
    preferences[SUBAGENT_MAX_CONCURRENT_RUNS] = settings.subagentMaxConcurrentRuns
    preferences[WORKSPACE_TASK_MAX_DURATION_MINUTES] = settings.workspaceTaskMaxDurationMinutes
    preferences[AUTO_COMPRESS_THRESHOLD_PERCENT] = settings.autoCompressThresholdPercent
    preferences[AUTO_COMPRESS_RETAIN_PERCENT] = settings.autoCompressRetainPercent
    preferences[EXPORT_RETENTION_DAYS] = settings.exportRetentionDays
    preferences[EXPORT_DISPLAY_CONFIG] = JsonInstant.encodeToString(settings.exportDisplayConfig)
    preferences[EXPORT_DISPLAY_SCHEMES] = JsonInstant.encodeToString(settings.exportDisplaySchemes)
    preferences[EXPORT_REDACT_ENABLED] = settings.exportRedactEnabled
    preferences[AUTO_COMPRESS_TARGET_TOKENS] = settings.autoCompressTargetTokens
    preferences[PRUNE_COMPRESSED_PREFIX] = settings.pruneCompressedPrefix
    preferences[COMPRESS_PRESETS] = JsonInstant.encodeToString(settings.compressPresets)
    preferences[IMPORTED_SOURCES] = JsonInstant.encodeToString(settings.importedSources)
    preferences[LOG_TO_FILE_ENABLED] = settings.logToFileEnabled
    preferences[GLOBAL_PROXY] = JsonInstant.encodeToString(settings.globalProxy)
    preferences[GLOBAL_USER_AGENT] = settings.globalUserAgent
    preferences[PURE_REQUEST_ENABLED] = settings.pureRequestEnabled
    preferences[PURE_REQUEST_KEEP_TOOLS] = settings.pureRequestKeepTools
    settings.activeLanguagePackId?.takeIf { it.isNotBlank() }?.let {
        preferences[ACTIVE_LANGUAGE_PACK_ID] = it
    } ?: preferences.remove(ACTIVE_LANGUAGE_PACK_ID)
    preferences[LANGUAGE_PACK_FALLBACK_BUILTIN] = settings.languagePackFallbackBuiltin
    preferences[USAGE_DISPLAY_MODE] = settings.usageDisplayMode.name
    preferences[RECORD_REQUESTS_ENABLED] = settings.recordRequestsEnabled
    preferences[NOTICE_CARRIER] = settings.noticeCarrier.storageValue
    preferences[ENABLE_BACKGROUND_SUBAGENT] = settings.enableBackgroundSubagent
    preferences[WORKSPACE_TASK_NOTICE_ENABLED] = settings.workspaceTaskNoticeEnabled
    preferences[ENABLE_SUBAGENT_DISPATCH] = settings.enableSubagentDispatch
    preferences[TASK_CENTER_ENABLED] = settings.taskCenterEnabled
    preferences[NAMESPACED_NOTIFICATIONS] = settings.namespacedNotifications
    preferences[DYNAMIC_RUN_GATE] = settings.dynamicRunGate
    preferences[KILL_SHELL_TASKS_ON_RUN_CANCEL] = settings.killShellTasksOnRunCancel
    preferences[SCHEDULED_HEADLESS_ENABLED] = settings.scheduledHeadlessEnabled
    preferences[FOLLOW_UP_PAUSED] = settings.followUpLimits.paused
    preferences[FOLLOW_UP_COOLDOWN_MINUTES] = settings.followUpLimits.cooldownMinutes
    preferences[FOLLOW_UP_DAILY_MAX] = settings.followUpLimits.dailyMax
    preferences[SUBAGENT_PRESETS] = JsonInstant.encodeToString(settings.subagentPresets)
    preferences[APP_LOCK] = JsonInstant.encodeToString(settings.appLock)
}

internal fun SettingsStore.Companion.decodePreferenceFields(preferences: Preferences): Settings {
    // 搜索提供方是**持久化**的多态列表（`search_services` 单 key 存整份列表），
    // 已退役的类型必须在多态解码前剔除，否则存量 JSON 会让整份 settings 加载抛异常。
    // 详见 loadSearchServices 的 kdoc。
    val searchServicesLoad = loadSearchServices(
        raw = preferences[SEARCH_SERVICES],
        storedSelected = preferences[SEARCH_SELECTED] ?: 0,
    )
    val ttsProvidersLoad = decodePolymorphicListLeniently(
        raw = preferences[TTS_PROVIDERS],
        serializer = TTSProviderSetting.serializer(),
        fieldName = "ttsProviders",
    )
    val asrProvidersLoad = decodePolymorphicListLeniently(
        raw = preferences[ASR_PROVIDERS],
        serializer = ASRProviderSetting.serializer(),
        fieldName = "asrProviders",
    )
    val rawSelectedTtsId = preferences[SELECTED_TTS_PROVIDER]
    val rawSelectedAsrId = preferences[SELECTED_ASR_PROVIDER]
    return Settings(
        catalogAutoRefresh = preferences[CATALOG_AUTO_REFRESH] ?: false,
        skillUpdateChecks = preferences[SKILL_UPDATE_CHECKS]?.let { JsonInstant.decodeFromString(it) }
            ?: app.androidrik.rikkahub.data.files.SkillUpdateCheckSettings(),
        favoriteModels = preferences[FAVORITE_MODELS]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        chatModelId = preferences[SELECT_MODEL]?.let { Uuid.parse(it) }
            ?: DEFAULT_AUTO_MODEL_ID,
        fallbackChatModelId = preferences[FALLBACK_CHAT_MODEL]?.let { Uuid.parse(it) },
        fastModelId = preferences[FAST_MODEL]?.let { Uuid.parse(it) }
            // 旧版本「未配置」会落成 AUTO 哨兵（无清除入口时代的默认值），视为未配置
            ?.takeIf { it != DEFAULT_AUTO_MODEL_ID },
        enableToolAutoApproval = preferences[SettingsStore.TOOL_AUTO_APPROVAL] ?: false,
        memoryExtraction = preferences[MEMORY_EXTRACTION]?.let {
            runCatching { JsonInstant.decodeFromString<app.androidrik.rikkahub.data.ai.MemoryExtractionConfig>(it) }.getOrNull()
        } ?: app.androidrik.rikkahub.data.ai.MemoryExtractionConfig(),
        memoryConsolidationModelId = preferences[MEMORY_CONSOLIDATION_MODEL]?.let { Uuid.parse(it) },
        memoryConsolidationReasoningLevel = preferences[MEMORY_CONSOLIDATION_REASONING]
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JsonInstant.decodeFromString<ReasoningLevel>(it) }.getOrNull() },
        memoryConsolidationPrompt = preferences[MEMORY_CONSOLIDATION_PROMPT]
            ?: MEMORY_CONSOLIDATION_SYSTEM_PROMPT,
        memoryTriggerConfig = preferences[MEMORY_TRIGGER_CONFIG]?.let { raw ->
            runCatching { JsonInstant.decodeFromString<MemoryTriggerConfig>(raw) }.getOrNull()
        } ?: MemoryTriggerConfig(),
        titleModelId = preferences[TITLE_MODEL]?.let { Uuid.parse(it) },
        translateModeId = preferences[TRANSLATE_MODEL]?.let { Uuid.parse(it) }
            ?: DEFAULT_AUTO_MODEL_ID,
        enableSuggestion = preferences[ENABLE_SUGGESTION] != false,
        // 缺键 = 开（老数据零变化）
        enableAutoTitle = preferences[ENABLE_AUTO_TITLE] != false,
        suggestionModelId = preferences[SUGGESTION_MODEL]?.let { Uuid.parse(it) },
        imageGenerationModelId = preferences[IMAGE_GENERATION_MODEL]?.let { Uuid.parse(it) } ?: Uuid.random(),
        titlePrompt = preferences[TITLE_PROMPT] ?: DEFAULT_TITLE_PROMPT,
        translatePrompt = preferences[TRANSLATION_PROMPT] ?: DEFAULT_TRANSLATION_PROMPT,
        translateThinkingBudget = preferences[TRANSLATE_THINKING_BUDGET] ?: 0,
        suggestionPrompt = preferences[SUGGESTION_PROMPT] ?: DEFAULT_SUGGESTION_PROMPT,
        ocrModelId = preferences[OCR_MODEL]?.let { Uuid.parse(it) } ?: Uuid.random(),
        ocrPrompt = preferences[OCR_PROMPT] ?: DEFAULT_OCR_PROMPT,
        ocrBackend = preferences[OCR_BACKEND]?.let {
            runCatching { OcrBackend.valueOf(it) }.getOrNull()
        } ?: OcrBackend.MODEL,
        ocrDeepSeekProviderId = preferences[OCR_DEEPSEEK_PROVIDER_ID]?.let {
            runCatching { Uuid.parse(it) }.getOrNull()
        },
        ocrDeepSeekBaseUrl = preferences[OCR_DEEPSEEK_BASE_URL] ?: DEFAULT_OCR_DEEPSEEK_BASE_URL,
        ocrDeepSeekPurpose = preferences[OCR_DEEPSEEK_PURPOSE]?.let {
            runCatching { OcrDeepSeekPurpose.valueOf(it) }.getOrNull()
        } ?: OcrDeepSeekPurpose.TEXT,
        ocrDeepSeekIncludeLayout = preferences[OCR_DEEPSEEK_INCLUDE_LAYOUT] ?: false,
        ocrDeepSeekMaxPages = preferences[OCR_DEEPSEEK_MAX_PAGES] ?: OCR_DEEPSEEK_MAX_PAGES_LIMIT,
        // 空串哨兵 = 用户显式选择「跟随对话模型」；key 不存在 = 默认显式模型
        compressModelId = preferences[COMPRESS_MODEL]
            ?.let { raw -> if (raw.isBlank()) null else Uuid.parse(raw) }
            ?: DEFAULT_AUTO_MODEL_ID,
        compressPrompt = preferences[COMPRESS_PROMPT] ?: DEFAULT_COMPRESS_PROMPT,
        assistantId = preferences[SELECT_ASSISTANT]?.let { Uuid.parse(it) }
            ?: DEFAULT_ASSISTANT_ID,
        favoriteTags = preferences[FAVORITE_TAGS]?.let {
            JsonInstant.decodeFromString<List<Tag>>(it)
        } ?: emptyList(),
        assistantTags = preferences[ASSISTANT_TAGS]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        providers = decodePolymorphicListLeniently(
            raw = preferences[PROVIDERS],
            serializer = ProviderSetting.serializer(),
            fieldName = "providers",
        ).items,
        chatGPTRegistrations = preferences[CHATGPT_REGISTRATIONS]?.let {
            JsonInstant.decodeFromString<List<app.androidrik.ai.provider.ChatGPTRegistration>>(it)
        } ?: emptyList(),
        removedBuiltInProviderIds = preferences.readRemovedIds(REMOVED_BUILTIN_PROVIDERS),
        removedTtsProviderIds = preferences.readRemovedIds(REMOVED_TTS_PROVIDERS),
        removedAssistantIds = preferences.readRemovedIds(REMOVED_ASSISTANTS),
        legacyDefaultAssistantMerged = preferences[LEGACY_DEFAULT_ASSISTANT_MERGED] ?: false,
        retrySetting = preferences[RETRY_SETTING]?.let { JsonInstant.decodeFromString(it) }
            ?: RetrySetting(),
        assistants = JsonInstant.decodeFromString(preferences[ASSISTANTS] ?: "[]"),
        groupTemplates = preferences[GROUP_TEMPLATES]?.let { raw ->
            runCatching {
                JsonInstant.decodeFromString<List<app.androidrik.rikkahub.data.model.GroupChatTemplate>>(raw)
            }.getOrDefault(emptyList())
        } ?: emptyList(),
        dynamicColor = preferences[DYNAMIC_COLOR] != false,
        dynamicColorSeedColor = preferences[DYNAMIC_COLOR_SEED]?.takeIf { it.isNotBlank() }?.toLongOrNull(),
        themeId = preferences[THEME_ID] ?: DEFAULT_THEME_ID,
        customThemes = preferences[CUSTOM_THEMES]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        displaySetting = decodeDisplaySetting(preferences),
        avatarFrameSchemes = preferences[AVATAR_FRAME_SCHEMES]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        cotStyleSchemes = preferences[COT_STYLE_SCHEMES]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        searchServices = searchServicesLoad.services,
        searchCommonOptions = preferences[SEARCH_COMMON]?.let {
            JsonInstant.decodeFromString(it)
        } ?: SearchCommonOptions(),
        // 索引随剔除元素左移并 clamp（见 loadSearchServices）；不能直接读原始值
        searchServiceSelected = searchServicesLoad.selected,
        mcpServers = decodePolymorphicListLeniently(
            raw = preferences[MCP_SERVERS],
            serializer = McpServerConfig.serializer(),
            fieldName = "mcpServers",
        ).items,
        mcpDynamicSchemaLoading = preferences[MCP_DYNAMIC_SCHEMA_LOADING] != false,
        nativeDeferredToolLoading = preferences[NATIVE_DEFERRED_TOOL_LOADING] != false,
        deferredToolScopes = preferences[DEFERRED_TOOL_SCOPES]?.let { raw ->
            runCatching {
                JsonInstant.decodeFromString<Set<app.androidrik.rikkahub.data.ai.tools.DeferredToolScope>>(raw)
            }.getOrNull()
        } ?: app.androidrik.rikkahub.data.ai.tools.DEFAULT_DEFERRED_TOOL_SCOPES,
        webDavConfig = preferences[WEBDAV_CONFIG]?.let {
            JsonInstant.decodeFromString(it)
        } ?: WebDavConfig(),
        s3Config = preferences[S3_CONFIG]?.let {
            JsonInstant.decodeFromString(it)
        } ?: S3Config(),
        uploadS3Config = preferences[UPLOAD_S3_CONFIG]?.let {
            JsonInstant.decodeFromString(it)
        } ?: S3Config(),
        backupItems = preferences[BACKUP_ITEMS]?.let {
            JsonInstant.decodeFromString<List<BackupItem>>(it)
        } ?: DEFAULT_BACKUP_ITEMS,
        backupScope = preferences[BACKUP_SCOPE]?.let { raw ->
            runCatching { JsonInstant.decodeFromString<BackupScope>(raw) }.getOrNull()
        } ?: BackupScope(),
        toolSchemaCompactLevel = (preferences[TOOL_SCHEMA_COMPACT_LEVEL] ?: 0).coerceIn(0, 2),
        ttsProviders = ttsProvidersLoad.items,
        mediaGenerationProviders = decodePolymorphicListLeniently(
            raw = preferences[MEDIA_GENERATION_PROVIDERS],
            serializer = MediaGenerationProviderSetting.serializer(),
            fieldName = "mediaGenerationProviders",
        ).items,
        selectedTTSProviderId = if (rawSelectedTtsId in ttsProvidersLoad.droppedIds) {
            DEFAULT_SYSTEM_TTS_ID
        } else {
            rawSelectedTtsId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                ?: DEFAULT_SYSTEM_TTS_ID
        },
        defaultTTSPlaybackSpeed = preferences[DEFAULT_TTS_PLAYBACK_SPEED]?.coerceIn(0.5f, 2.0f) ?: 1.0f,
        asrProviders = asrProvidersLoad.items,
        selectedASRProviderId = if (rawSelectedAsrId in asrProvidersLoad.droppedIds) {
            null
        } else {
            rawSelectedAsrId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
        },
        // 预设容器只读新 key；旧扁平 key 已由 DataStore V8 迁移折叠进新 key 后删除。
        // 解码后跑种子迁移（peer ⑤①）：内置条目的未改动旧副本自动升级到最新版。
        promptPresets = run {
            val decodedPresets = preferences[PROMPT_PRESETS]?.let {
                JsonInstant.decodeFromString<List<PromptPreset>>(it)
            } ?: listOf(DEFAULT_MODE_INJECTIONS.asSinglePreset())
            migrateSeedPresetEntries(decodedPresets) ?: decodedPresets
        },
        lorebooks = preferences[LOREBOOKS]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        quickMessages = preferences[QUICK_MESSAGES]?.let {
            JsonInstant.decodeFromString(it)
        } ?: emptyList(),
        webServerEnabled = preferences[WEB_SERVER_ENABLED] == true,
        webServerPort = preferences[WEB_SERVER_PORT] ?: 8080,
        // 安全策略：Web 鉴权**恒开**，不再提供「不鉴权」模式。存量偏好里
        // `web_server_jwt_enabled=false`（旧版本默认值）也在这里被强制纠正，
        // 否则老用户升级后仍会以无鉴权方式暴露整个 Web API。
        webServerJwtEnabled = true,
        webServerAccessPassword = preferences[WEB_SERVER_ACCESS_PASSWORD] ?: "",
        // 安全策略：默认只听回环（`localhostOnly=true`）。用户仍可显式开启
        // 局域网模式，但旧偏好里缺失该 key 时不再默认暴露到 LAN。
        webServerLocalhostOnly = preferences[WEB_SERVER_LOCALHOST_ONLY] ?: true,
        memoryInjectBudgetTokens = preferences[MEMORY_INJECT_BUDGET_TOKENS]
            ?: DEFAULT_MEMORY_BUDGET_TOKENS,
        memoryConsolidationBudget = preferences[MEMORY_CONSOLIDATION_BUDGET]?.let {
            JsonInstant.decodeFromString<app.androidrik.rikkahub.data.ai.MemoryConsolidationBudget>(it)
        } ?: app.androidrik.rikkahub.data.ai.MemoryConsolidationBudget(),
        toolContextBudget = preferences[TOOL_CONTEXT_BUDGET]?.let {
            JsonInstant.decodeFromString<app.androidrik.rikkahub.data.ai.ToolContextBudgetSettings>(it)
        } ?: app.androidrik.rikkahub.data.ai.ToolContextBudgetSettings(),
        phoneUseSpeed = preferences[PHONE_USE_SPEED]?.let { value ->
            PhoneUseSpeed.entries.firstOrNull { it.name == value }
        } ?: PhoneUseSpeed.STANDARD,
        lorebookInjectBudgetTokens = preferences[LOREBOOK_INJECT_BUDGET_TOKENS]
            ?: DEFAULT_LOREBOOK_BUDGET_TOKENS,
        backupReminderConfig = preferences[BACKUP_REMINDER_CONFIG]?.let {
            JsonInstant.decodeFromString(it)
        } ?: BackupReminderConfig(),
        localSnapshotConfig = preferences[LOCAL_SNAPSHOT_CONFIG]?.let {
            JsonInstant.decodeFromString<LocalSnapshotConfig>(it)
        } ?: LocalSnapshotConfig(),
        // 存量安装无 TOTAL pref：回填为本机计数（升级后统计口径连续，无需迁移脚本）
        launchCount = preferences[LAUNCH_COUNT] ?: 0,
        totalLaunchCount = maxOf(
            preferences[TOTAL_LAUNCH_COUNT] ?: 0,
            preferences[LAUNCH_COUNT] ?: 0,
        ),
        contextLengthOverride = preferences[CONTEXT_LENGTH_OVERRIDE],
        autoCompressEnabled = preferences[AUTO_COMPRESS_ENABLED] ?: false,
        documentOnDemandRead = preferences[DOCUMENT_ON_DEMAND_READ] ?: true,
        contextImageLimit = (preferences[CONTEXT_IMAGE_LIMIT] ?: DEFAULT_CONTEXT_IMAGE_LIMIT)
            .coerceIn(0, 500),
        loopGuardSensitivity = preferences[LOOP_GUARD_SENSITIVITY]
            ?: app.androidrik.rikkahub.data.ai.LoopGuardSensitivity.STANDARD.name,
        loopGuardEnabled = preferences[LOOP_GUARD_ENABLED] ?: true,
        loopGuardRepeatLimit = (preferences[LOOP_GUARD_REPEAT_LIMIT] ?: 0).coerceIn(0, 1000),
        loopGuardFailureRepeatLimit = (preferences[LOOP_GUARD_FAILURE_REPEAT_LIMIT] ?: 0).coerceIn(0, 1000),
        ruleReminderEnabled = preferences[RULE_REMINDER_ENABLED] ?: true,
        ruleReminderSensitivity = preferences[RULE_REMINDER_SENSITIVITY]
            ?: app.androidrik.rikkahub.data.ai.RuleReminderSensitivity.STANDARD.name,
        workspaceTurnBudgetChars = (preferences[WORKSPACE_TURN_BUDGET_CHARS]
            ?: DEFAULT_WORKSPACE_TURN_BUDGET_CHARS).unlimitedOrCoerce(32_000, 2_000_000),
        workspaceTurnMaxSteps = (preferences[WORKSPACE_TURN_MAX_STEPS]
            ?: DEFAULT_WORKSPACE_TURN_MAX_STEPS).unlimitedOrCoerce(8, 512),
        phoneUseTurnMaxSteps = (preferences[PHONE_USE_TURN_MAX_STEPS]
            ?: DEFAULT_PHONE_USE_TURN_MAX_STEPS).unlimitedOrCoerce(5, 200),
        subagentMaxConcurrentRuns = (preferences[SUBAGENT_MAX_CONCURRENT_RUNS]
            ?: DEFAULT_SUBAGENT_MAX_CONCURRENT_RUNS).coerceIn(1, 8),
        workspaceTaskMaxDurationMinutes = (preferences[WORKSPACE_TASK_MAX_DURATION_MINUTES]
            ?: DEFAULT_WORKSPACE_TASK_MAX_DURATION_MINUTES).unlimitedOrCoerce(5, 1440),
        logToFileEnabled = preferences[LOG_TO_FILE_ENABLED] ?: false,
        globalProxy = preferences[GLOBAL_PROXY]?.let {
            JsonInstant.decodeFromString<GlobalProxySetting>(it)
        } ?: GlobalProxySetting(),
        globalUserAgent = preferences[GLOBAL_USER_AGENT] ?: "",
        pureRequestEnabled = preferences[PURE_REQUEST_ENABLED] ?: false,
        pureRequestKeepTools = preferences[PURE_REQUEST_KEEP_TOOLS] ?: false,
        activeLanguagePackId = preferences[ACTIVE_LANGUAGE_PACK_ID]?.takeIf { it.isNotBlank() },
        languagePackFallbackBuiltin = preferences[LANGUAGE_PACK_FALLBACK_BUILTIN] ?: "en",
        usageDisplayMode = preferences[USAGE_DISPLAY_MODE]?.let {
            runCatching { UsageDisplayMode.valueOf(it) }.getOrNull()
        } ?: UsageDisplayMode.USED,
        recordRequestsEnabled = preferences[RECORD_REQUESTS_ENABLED] ?: false,
        autoCompressThresholdPercent = preferences[AUTO_COMPRESS_THRESHOLD_PERCENT]
            ?: DEFAULT_AUTO_COMPRESS_THRESHOLD_PERCENT,
        autoCompressRetainPercent = preferences[AUTO_COMPRESS_RETAIN_PERCENT]
            ?: DEFAULT_AUTO_COMPRESS_RETAIN_PERCENT,
        exportRetentionDays = preferences[EXPORT_RETENTION_DAYS]
            ?: DEFAULT_EXPORT_RETENTION_DAYS,
        exportDisplayConfig = preferences[EXPORT_DISPLAY_CONFIG]?.let {
            JsonInstant.decodeFromString<ExportDisplayConfig>(it)
        } ?: ExportDisplayConfig(),
        exportDisplaySchemes = preferences[EXPORT_DISPLAY_SCHEMES]?.let {
            JsonInstant.decodeFromString<List<ExportDisplayScheme>>(it)
        } ?: emptyList(),
        exportRedactEnabled = preferences[EXPORT_REDACT_ENABLED] ?: true,
        autoCompressTargetTokens = preferences[AUTO_COMPRESS_TARGET_TOKENS]
            ?: DEFAULT_AUTO_COMPRESS_TARGET_TOKENS,
        pruneCompressedPrefix = preferences[PRUNE_COMPRESSED_PREFIX] ?: false,
        compressPresets = preferences[COMPRESS_PRESETS]?.let {
            JsonInstant.decodeFromString<List<CompressPreset>>(it)
        } ?: emptyList(),
        importedSources = preferences[IMPORTED_SOURCES]?.let {
            JsonInstant.decodeFromString<Map<String, ImportSourceRecord>>(it)
        } ?: emptyMap(),
        noticeCarrier = app.androidrik.rikkahub.data.task.NoticeCarrier.fromStorage(preferences[NOTICE_CARRIER]),
        enableBackgroundSubagent = preferences[ENABLE_BACKGROUND_SUBAGENT] ?: false,
        workspaceTaskNoticeEnabled = preferences[WORKSPACE_TASK_NOTICE_ENABLED] ?: false,
        enableSubagentDispatch = preferences[ENABLE_SUBAGENT_DISPATCH] ?: false,
        taskCenterEnabled = preferences[TASK_CENTER_ENABLED] ?: true,
        namespacedNotifications = preferences[NAMESPACED_NOTIFICATIONS] ?: true,
        dynamicRunGate = preferences[DYNAMIC_RUN_GATE] ?: true,
        killShellTasksOnRunCancel = preferences[KILL_SHELL_TASKS_ON_RUN_CANCEL] ?: true,
        scheduledHeadlessEnabled = preferences[SCHEDULED_HEADLESS_ENABLED] ?: false,
        followUpLimits = app.androidrik.rikkahub.data.scheduled.FollowUpLimits(
            paused = preferences[FOLLOW_UP_PAUSED] ?: false,
            cooldownMinutes = preferences[FOLLOW_UP_COOLDOWN_MINUTES] ?: 30,
            dailyMax = preferences[FOLLOW_UP_DAILY_MAX] ?: 5,
        ).normalized(),
        subagentPresets = preferences[SUBAGENT_PRESETS]?.let {
            JsonInstant.decodeFromString<List<SubagentPreset>>(it)
        } ?: DEFAULT_SUBAGENT_PRESETS,
        appLock = preferences[APP_LOCK]?.let { raw ->
            runCatching {
                JsonInstant.decodeFromString<app.androidrik.rikkahub.security.AppLockSetting>(raw)
            }.getOrNull()
        } ?: app.androidrik.rikkahub.security.AppLockSetting(),
    )
}

/** 订阅用量窗口的展示口径，见 [Settings.usageDisplayMode]。 */
/** 墓碑集合读：JSON 字符串数组 → Uuid 集（与 [writeRemovedIds] 成对；**pref key 与 JSON 结构一个都不能动**——存量数据兼容硬约束）。 */
private fun Preferences.readRemovedIds(key: Preferences.Key<String>): Set<Uuid> =
    this[key]?.let {
        JsonInstant.decodeFromString<List<String>>(it).map { raw -> Uuid.parse(raw) }.toSet()
    } ?: emptySet()

/** 墓碑集合写：Uuid 集 → JSON 字符串数组。 */
private fun MutablePreferences.writeRemovedIds(key: Preferences.Key<String>, ids: Set<Uuid>) {
    this[key] = JsonInstant.encodeToString(ids.map { it.toString() })
}

/** 护栏类设置项的通用口径：`0` = 不受限（原样保留），其余值夹进 [min]..[max]。 */
private fun Int.unlimitedOrCoerce(min: Int, max: Int): Int = if (this == 0) 0 else coerceIn(min, max)

// Both startup migration and the first read use the same snapshot and independent migration flags.
internal fun SettingsStore.Companion.decodeDisplaySetting(preferences: Preferences): DisplaySetting =
    JsonInstant.decodeFromString<DisplaySetting>(preferences[DISPLAY_SETTING] ?: "{}")
        .migrateScrollMode()
        .let { if (preferences[CHAT_LINK_MIGRATION_DONE] == true) it else it.migrateChatLink() }
        .let { if (preferences[INPUT_PILL_MIGRATION_DONE] == true) it else it.migrateFloatingInputPill() }
