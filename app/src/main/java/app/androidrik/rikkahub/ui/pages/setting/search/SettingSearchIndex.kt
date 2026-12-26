package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen

/**
 * 设置项搜索索引（人工维护）。
 *
 * 新增/改名设置项时在这里补一条，否则搜索不到。条目是「页面 + 分组 + 标题」三元组：
 * - [SettingSearchEntry.route] 决定点结果跳到哪一页；
 * - [SettingSearchEntry.pageTitle] / [SettingSearchEntry.section] 用于结果列表显示「页面 › 分组」；
 * - [SettingSearchEntry.keywords] 补中英别名与拼音，让「theme」「zhuti」「皮肤」都能命中主题。
 *
 * 顺序 = 页面顺序（匹配同分时靠这个保持分组稳定），不要按字母排序。
 * 只放用户能改/能点的设置项；只读展示行、提示文案不放进来。
 */
object SettingSearchIndex {

    private fun entry(
        title: Int,
        route: Screen,
        pageTitle: Int = title,
        description: Int? = null,
        section: Int? = null,
        keywords: List<String> = emptyList(),
        advancedSection: String? = null,
    ) = SettingSearchEntry(
        id = "%d/%d".format(route.hashCode(), title),
        title = title,
        description = description,
        pageTitle = pageTitle,
        section = section,
        route = route,
        keywords = keywords,
        advancedSection = advancedSection,
    )

    /** 全部可搜索设置项。 */
    val entries: List<SettingSearchEntry> = listOf(
        // D2-1 清偿后补入：应用锁 / 界面缩放 / 请求守卫（此前中文硬编码，搜不到）
        entry(
            title = R.string.app_lock_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            keywords = listOf("应用锁", "PIN", "解锁", "隐私锁", "app lock", "lock"),
        ),
        entry(
            title = R.string.setting_ui_scale_title,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            keywords = listOf("界面缩放", "缩放", "密度", "字号比例", "ui scale", "density"),
        ),
        entry(
            title = R.string.provider_guard_title,
            route = Screen.SettingProvider,
            pageTitle = R.string.setting_provider_page_title,
            keywords = listOf("请求守卫", "限流", "RPM", "TPM", "锁定", "时段", "guard", "rate limit"),
        ),
        entry(title = R.string.setting_tool_context_budget_title, route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            keywords = listOf("工具输出", "上下文预算", "限幅", "卸载", "回答预留", "context budget")),
        entry(title = R.string.setting_memory_consolidation_budget_title, route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            keywords = listOf("记忆整理预算", "做梦步数", "记忆限流", "consolidation budget")),
        entry(title = R.string.setting_kb_indexing_title, route = Screen.SettingKnowledgeBase,
            pageTitle = R.string.setting_page_kb_title,
            keywords = listOf("分块", "重叠", "索引", "嵌入批次", "chunk", "embedding batch")),
        entry(
            title = R.string.setting_pure_request,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            keywords = listOf("请求兼容性", "保留工具", "酒馆模式", "角色扮演", "clean requests", "keep tools"),
        ),
        entry(
            title = R.string.setting_generation_behavior_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            keywords = listOf("超时", "首段", "断流", "续写次数", "等待", "timeout", "continuation"),
        ),
        entry(
            title = R.string.setting_phone_use_speed_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            keywords = listOf("手机操控", "快速", "慢速", "phone use", "speed"),
        ),
        entry(
            title = R.string.setting_memory_inject_budget_title,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            keywords = listOf("记忆预算", "记忆注入", "token", "memory budget"),
        ),
        entry(
            title = R.string.about_page_title,
            route = Screen.SettingAbout,
            keywords = listOf("关于", "关于我们")
        ),
        entry(
            title = R.string.about_page_github,
            route = Screen.SettingAbout,
            pageTitle = R.string.about_page_title
        ),
        entry(
            title = R.string.about_page_license,
            route = Screen.SettingAbout,
            pageTitle = R.string.about_page_title
        ),
        entry(
            title = R.string.setting_page_storage_hub,
            route = Screen.SettingFiles,
        ),
        entry(
            title = R.string.setting_display_page_chat_config_box_title,
            description = R.string.setting_display_page_chat_config_box_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
        ),
        entry(
            title = R.string.setting_files_page_title,
            route = Screen.SettingFiles,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf("聊天存储", "文件管理", "存储与缓存", "chat storage", "wenjian")
        ),
        entry(
            title = R.string.setting_storage_page_title,
            route = Screen.SettingStorage,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf(
                "缓存管理", "缓存空间", "缓存", "清理缓存", "清缓存",
                "storage", "cache", "huancun",
                // 兼容旧叫法，避免习惯「存储管理」的用户搜不到
                "存储管理", "存储空间", "存储与缓存",
            )
        ),
        entry(
            title = R.string.shared_memory_title,
            route = Screen.SharedMemories(),
            keywords = listOf("shared memory", "memory sharing", "共享记忆库", "共享記憶庫", "记忆共享"),
        ),
        entry(
            title = R.string.setting_page_kb_title,
            route = Screen.SettingKnowledgeBase,
            keywords = listOf("知识库", "知识库管理", "rag", "knowledge base", "zhishiku")
        ),
        entry(
            title = R.string.scheduled_task_page_title,
            route = Screen.SettingScheduledTasks,
            keywords = listOf("定时任务", "周期任务", "自动运行", "cron", "scheduled", "dingshi")
        ),
        entry(
            title = R.string.memory_trigger_page_title,
            route = Screen.SettingMemoryTrigger,
            keywords = listOf(
                "记忆", "记忆整理", "触发", "做梦", "整理",
                "memory", "trigger", "consolidation", "zhenli", "jiyi",
            )
        ),
        entry(
            title = R.string.setting_mcp_page_title,
            route = Screen.SettingMcp,
            keywords = listOf("mcp", "工具服务器")
        ),
        entry(
            title = R.string.setting_mcp_page_dynamic_schema_title,
            description = R.string.setting_mcp_page_dynamic_schema_desc,
            route = Screen.SettingMcp,
            pageTitle = R.string.setting_mcp_page_title
        ),
        entry(
            title = R.string.setting_page_media_and_speech,
            route = Screen.SettingMedia,
            keywords = listOf("图片", "图像", "视频", "语音生成", "媒体")
        ),
        entry(
            title = R.string.backup_page_s3_endpoint,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_s3_access_key_id,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_s3_secret_access_key,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_s3_bucket,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_s3_path_style,
            description = R.string.backup_page_s3_path_style_desc,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_s3_region,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.backup_page_test_connection,
            description = R.string.setting_media_page_upload_test_hint,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_asset_storage
        ),
        entry(
            title = R.string.setting_model_page_title,
            route = Screen.SettingModels
        ),
        entry(
            title = R.string.setting_model_page_enable_auto_title,
            description = R.string.setting_model_page_enable_auto_title_desc,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            section = R.string.setting_model_page_title_model
        ),
        entry(
            title = R.string.setting_model_page_auto_compress_enable,
            description = R.string.setting_model_page_auto_compress_enable_desc,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            section = R.string.setting_model_page_auto_compress
        ),
        entry(
            title = R.string.setting_model_page_enable_suggestion,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            section = R.string.setting_model_page_suggestion_model
        ),
        entry(
            title = R.string.setting_model_page_context_length_override,
            description = R.string.setting_model_page_context_length_override_hint,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            keywords = listOf("上下文长度", "上下文窗口", "context length", "context window", "token"),
            advancedSection = SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE,
        ),
        entry(
            title = R.string.setting_model_page_ocr_backend,
            description = R.string.setting_model_page_ocr_backend_desc,
            route = Screen.SettingModels,
            pageTitle = R.string.setting_model_page_title,
            keywords = listOf("ocr", "文字识别", "deepseek ocr", "ocr 后端"),
            advancedSection = SettingAdvancedSection.MODEL_OCR_BACKEND,
        ),
        entry(
            title = R.string.settings,
            route = Screen.Setting,
            keywords = listOf("设置", "settings")
        ),
        entry(
            title = R.string.setting_page_color_mode,
            route = Screen.SettingAppearance,
            pageTitle = R.string.setting_appearance_title,
            keywords = listOf("深色", "浅色", "dark mode", "light mode", "夜间模式", "yese")
        ),
        entry(
            title = R.string.setting_page_preferences,
            description = R.string.setting_page_preferences_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_general_settings
        ),
        entry(
            title = R.string.setting_page_user_profile,
            description = R.string.setting_page_user_profile_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_general_settings,
            keywords = listOf(
                "用户名", "用户名称", "昵称", "个人资料", "用户资料", "用户头像", "我的",
                "user", "username", "nickname", "profile", "avatar", "{{user}}",
            ),
            advancedSection = SettingAdvancedSection.USER_PROFILE,
        ),
        entry(
            title = R.string.setting_page_assistant,
            description = R.string.setting_page_assistant_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_general_settings
        ),
        entry(
            title = R.string.setting_page_extensions,
            description = R.string.setting_page_extensions_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_general_settings
        ),
        entry(
            title = R.string.setting_page_default_model,
            description = R.string.setting_page_default_model_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_ai_and_generation,
            keywords = listOf("模型", "model", "默认模型")
        ),
        entry(
            title = R.string.setting_page_providers,
            description = R.string.setting_page_providers_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_ai_and_generation,
            keywords = listOf("api key", "apikey", "服务商", "provider")
        ),
        entry(
            title = R.string.setting_page_media_and_speech,
            description = R.string.setting_page_media_and_speech_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_ai_and_generation
        ),
        entry(
            title = R.string.setting_page_search_service,
            description = R.string.setting_page_search_service_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_ai_and_generation,
            keywords = listOf("联网搜索", "web search", "搜索服务", "联网")
        ),
        entry(
            title = R.string.setting_page_kb,
            description = R.string.setting_page_kb_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_ai_and_generation,
            keywords = listOf("知识库", "rag", "knowledge base", "向量")
        ),
        entry(
            title = R.string.setting_page_mcp,
            description = R.string.setting_page_mcp_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_connection_and_data
        ),
        entry(
            title = R.string.setting_page_web_server,
            description = R.string.setting_page_web_server_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_connection_and_data
        ),
        entry(
            title = R.string.setting_page_data_backup,
            description = R.string.setting_page_data_backup_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_connection_and_data,
            keywords = listOf("备份", "backup", "导出", "导入", "还原")
        ),
        entry(
            title = R.string.setting_page_chat_storage,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_connection_and_data,
            keywords = listOf("存储", "清理", "storage", "占空间")
        ),
        entry(
            title = R.string.setting_page_about,
            description = R.string.setting_page_about_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_about,
            keywords = listOf("关于", "版本", "about", "version")
        ),
        entry(
            title = R.string.setting_page_request_logs,
            description = R.string.setting_page_request_logs_desc,
            route = Screen.Setting,
            pageTitle = R.string.settings,
            section = R.string.setting_page_about,
            keywords = listOf("日志", "log", "请求记录")
        ),
        entry(
            title = R.string.setting_page_preferences_general,
            route = Screen.SettingPreferencesGeneral,
            keywords = listOf("通用", "general", "保活", "护栏")
        ),
        entry(
            title = R.string.setting_page_preferences_language,
            description = R.string.setting_page_preferences_language_desc,
            route = Screen.SettingPreferencesLanguage,
            pageTitle = R.string.setting_page_preferences,
            keywords = listOf("语言", "语言包", "外置语言包", "翻译", "locale", "language", "i18n", "strings.xml", "yuyan")
        ),
        entry(
            title = R.string.setting_page_preferences_app_identity,
            route = Screen.SettingPreferencesAppIdentity,
            keywords = listOf("应用名", "显示名", "改名", "图标", "桌面", "快捷方式", "app name", "icon", "shortcut", "yingyongming")
        ),
        entry(
            title = R.string.setting_page_app_identity_display_name,
            description = R.string.setting_page_app_identity_display_name_desc,
            route = Screen.SettingPreferencesAppIdentity,
            pageTitle = R.string.setting_page_preferences_app_identity
        ),
        entry(
            title = R.string.setting_page_app_identity_launcher,
            route = Screen.SettingPreferencesAppIdentity,
            pageTitle = R.string.setting_page_preferences_app_identity
        ),
        entry(
            title = R.string.setting_page_app_identity_shortcut,
            description = R.string.setting_page_app_identity_shortcut_desc,
            route = Screen.SettingPreferencesAppIdentity,
            pageTitle = R.string.setting_page_preferences_app_identity
        ),
        entry(
            title = R.string.setting_page_im_mode,
            description = R.string.setting_page_im_mode_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_create_new_conversation_on_start_title,
            description = R.string.setting_display_page_create_new_conversation_on_start_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_send_on_enter_title,
            description = R.string.setting_display_page_send_on_enter_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_show_message_jumper_title,
            description = R.string.setting_display_page_show_message_jumper_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_message_jumper_position_title,
            description = R.string.setting_display_page_message_jumper_position_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_enable_auto_scroll_title,
            description = R.string.setting_display_page_enable_auto_scroll_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_use_app_icon_style_loading_indicator_title,
            description = R.string.setting_display_page_use_app_icon_style_loading_indicator_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_enable_blur_effect_title,
            description = R.string.setting_display_page_enable_blur_effect_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title
        ),
        entry(
            title = R.string.setting_display_page_chat_input_interaction_mode_title,
            description = R.string.setting_display_page_chat_input_interaction_mode_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("中心圆环", "圆环输入", "hub ring", "输入交互", "标准模式", "工具环"),
        ),
        entry(
            title = R.string.setting_display_page_hub_ring_double_tap_title,
            description = R.string.setting_display_page_hub_ring_double_tap_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("圆环双击", "双击回主页", "double tap", "hub ring"),
        ),
        entry(
            title = R.string.setting_display_page_chat_input_pill_title,
            description = R.string.setting_display_page_chat_input_pill_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("浮动输入栏", "胶囊输入栏", "pill", "floating input"),
            advancedSection = SettingAdvancedSection.UI_GLASS,
        ),
        entry(
            title = R.string.setting_display_page_chat_input_icon_fade_title,
            description = R.string.setting_display_page_chat_input_icon_fade_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("输入栏图标", "淡入淡出", "icon fade"),
            advancedSection = SettingAdvancedSection.UI_GLASS,
        ),
        entry(
            title = R.string.setting_display_page_enable_glass_theme_title,
            description = R.string.setting_display_page_enable_glass_theme_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            advancedSection = SettingAdvancedSection.UI_GLASS,
        ),
        entry(
            title = R.string.setting_display_page_enable_top_bar_blur_title,
            description = R.string.setting_display_page_enable_top_bar_blur_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            advancedSection = SettingAdvancedSection.UI_GLASS,
        ),
        entry(
            title = R.string.setting_display_page_enable_page_glass_theme_title,
            description = R.string.setting_display_page_enable_page_glass_theme_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("页面玻璃", "顶栏玻璃", "page glass"),
            advancedSection = SettingAdvancedSection.UI_GLASS,
        ),
        entry(
            title = R.string.setting_appearance_shell_mode_title,
            description = R.string.setting_page_im_mode_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_interaction_title,
            keywords = listOf("主壳模式", "IM 模式", "经典抽屉", "shell mode", "drawer", "hub"),
        ),
        entry(
            title = R.string.setting_display_page_enable_message_generation_haptic_effect_title,
            description = R.string.setting_display_page_enable_message_generation_haptic_effect_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_skip_crop_image_title,
            description = R.string.setting_display_page_skip_crop_image_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_paste_long_text_as_file_title,
            description = R.string.setting_display_page_paste_long_text_as_file_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_paste_long_text_threshold_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_volume_key_scroll_title,
            description = R.string.setting_display_page_volume_key_scroll_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_display_page_volume_key_scroll_ratio,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general
        ),
        entry(
            title = R.string.setting_retry_title,
            description = R.string.setting_retry_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_retry_delays_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_retry_keep_partial_title,
            description = R.string.setting_retry_keep_partial_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_retry_after_partial_title,
            description = R.string.setting_retry_after_partial_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_retry_auto_continue_title,
            description = R.string.setting_retry_auto_continue_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_retry_partial_chars_title,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_retry_title
        ),
        entry(
            title = R.string.setting_display_page_tts_only_read_quoted_title,
            description = R.string.setting_display_page_tts_only_read_quoted_desc,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.setting_page_tts_settings
        ),
        entry(
            title = R.string.setting_display_page_tts_read_outside_brackets_title,
            description = R.string.setting_display_page_tts_read_outside_brackets_desc,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.setting_page_tts_settings
        ),
        entry(
            title = R.string.setting_display_page_auto_play_tts_title,
            description = R.string.setting_display_page_auto_play_tts_desc,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.setting_page_tts_settings
        ),
        entry(
            title = R.string.setting_page_guardrails_loop_guard,
            description = R.string.setting_page_guardrails_loop_guard_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title,
            keywords = listOf("LoopGuard", "loop guard", "重复工具", "重复调用", "关闭护栏", "失败重试", "重复上限"),
        ),
        entry(
            title = R.string.setting_page_guardrails_rule_reminder,
            description = R.string.setting_page_guardrails_rule_reminder_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_rule_reminder_level,
            description = R.string.setting_page_guardrails_rule_reminder_level_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_turn_budget_chars,
            description = R.string.setting_page_guardrails_turn_budget_chars_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_turn_budget_steps,
            description = R.string.setting_page_guardrails_turn_budget_steps_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_phone_use_steps,
            description = R.string.setting_page_guardrails_phone_use_steps_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_subagent_concurrency,
            description = R.string.setting_page_guardrails_subagent_concurrency_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_page_guardrails_task_duration,
            description = R.string.setting_page_guardrails_task_duration_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_page_guardrails_title
        ),
        entry(
            title = R.string.setting_keep_alive_title,
            description = R.string.setting_keep_alive_desc,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_keep_alive_title
        ),
        entry(
            title = R.string.setting_keep_alive_notification_missing,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_keep_alive_title
        ),
        entry(
            title = R.string.setting_keep_alive_battery_request,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_keep_alive_title
        ),
        entry(
            title = R.string.setting_keep_alive_battery_ok,
            route = Screen.SettingPreferencesGeneral,
            pageTitle = R.string.setting_page_preferences_general,
            section = R.string.setting_keep_alive_title
        ),
        entry(
            title = R.string.setting_page_preferences_network,
            route = Screen.SettingPreferencesNetwork,
            keywords = listOf("网络", "network", "代理", "proxy", "翻墙", "科学上网", "daili", "User-Agent", "UA", "请求头")
        ),
        entry(
            title = R.string.setting_page_preferences_notification,
            description = R.string.setting_page_preferences_notification_desc,
            route = Screen.SettingPreferencesNotification,
            keywords = listOf("通知", "notification", "推送", "tongzhi")
        ),
        entry(
            title = R.string.setting_display_page_notification_message_generated,
            description = R.string.setting_display_page_notification_message_generated_desc,
            route = Screen.SettingPreferencesNotification,
            pageTitle = R.string.setting_page_preferences_notification
        ),
        entry(
            title = R.string.setting_display_page_live_update_notification,
            description = R.string.setting_display_page_live_update_notification_desc,
            route = Screen.SettingPreferencesNotification,
            pageTitle = R.string.setting_page_preferences_notification
        ),
        entry(
            title = R.string.setting_page_preferences,
            route = Screen.SettingPreferences,
            keywords = listOf("偏好", "preferences", "通用设置")
        ),
        entry(
            title = R.string.setting_page_preferences_theme,
            route = Screen.SettingTheme,
            keywords = listOf("主题", "theme", "配色", "颜色", "动态配色", "zhuti")
        ),
        entry(
            title = R.string.setting_page_dynamic_color,
            description = R.string.setting_page_dynamic_color_desc,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("主题色", "theme color", "取色")
        ),
        entry(
            title = R.string.setting_display_page_amoled_dark_mode_title,
            description = R.string.setting_display_page_amoled_dark_mode_desc,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("暗色", "dark", "省电", "amoled")
        ),
        entry(
            title = R.string.setting_appearance_title,
            description = R.string.setting_appearance_entry_desc,
            route = Screen.SettingAppearance,
            keywords = listOf("界面", "ui", "外观", "字体", "皮肤", "主题", "appearance")
        ),
        entry(
            title = R.string.setting_appearance_message_title,
            description = R.string.setting_appearance_message_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_title,
            keywords = listOf("消息外观", "气泡", "头像框", "思维链", "skin", "bubble", "avatar frame")
        ),
        entry(
            title = R.string.setting_appearance_typography_title,
            description = R.string.setting_appearance_typography_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_title,
            keywords = listOf("字体", "排版", "字号", "缩放", "代码块", "typography", "font", "code block")
        ),
        entry(
            title = R.string.setting_appearance_interaction_title,
            description = R.string.setting_appearance_interaction_desc,
            route = Screen.SettingAppearanceInteraction,
            pageTitle = R.string.setting_appearance_title,
            keywords = listOf("交互", "玻璃", "圆环", "主壳", "interaction", "glass", "hub ring", "shell")
        ),
        entry(
            title = R.string.setting_skin_section_title,
            description = R.string.setting_skin_global_desc_1,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            keywords = listOf(
                "皮肤", "全局皮肤", "风格", "设计语言", "Material You", "Expressive",
                "极简", "Minimal", "布局密度", "动效偏好", "skin", "pifu",
                "theme pack", "design language",
            ),
        ),
        entry(
            title = R.string.setting_chat_appearance_title,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            keywords = listOf("聊天外观", "气泡", "布局", "chat appearance", "bubble", "layout"),
        ),
        entry(
            title = R.string.setting_display_page_show_user_avatar_title,
            description = R.string.setting_display_page_show_user_avatar_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_show_assistant_bubble_title,
            description = R.string.setting_display_page_show_assistant_bubble_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_bubble_opacity_title,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_chat_list_model_icon_title,
            description = R.string.setting_display_page_chat_list_model_icon_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_show_model_name_title,
            description = R.string.setting_display_page_show_model_name_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_show_generation_source_title,
            description = R.string.setting_display_page_show_generation_source_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_export_model_title,
            description = R.string.setting_display_page_export_model_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            keywords = listOf("导出", "export", "模型名", "提供商", "隐私", "privacy", "markdown", "html", "png")
        ),
        entry(
            title = R.string.setting_display_page_show_datetime_in_message_title,
            description = R.string.setting_display_page_show_datetime_in_message_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_show_token_usage_title,
            description = R.string.setting_display_page_show_token_usage_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_show_thinking_content_title,
            description = R.string.setting_display_page_show_thinking_content_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_whole_turn_folding_title,
            description = R.string.setting_display_page_whole_turn_folding_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_auto_collapse_thinking_title,
            description = R.string.setting_display_page_auto_collapse_thinking_taken_over,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_enable_latex_rendering_title,
            description = R.string.setting_display_page_enable_latex_rendering_desc,
            route = Screen.SettingAppearanceMessage,
            pageTitle = R.string.setting_appearance_message_title,
            section = R.string.setting_page_message_display_settings
        ),
        entry(
            title = R.string.setting_display_page_chat_font_family_title,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section
        ),
        entry(
            title = R.string.setting_display_page_custom_font_title,
            description = R.string.setting_display_page_custom_font_not_imported,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section
        ),
        entry(
            title = R.string.setting_font_split_cjk_title,
            description = R.string.setting_font_split_slot_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section,
            keywords = listOf("中文字体", "CJK", "汉字字体", "分语种字体", "chinese font"),
        ),
        entry(
            title = R.string.setting_font_split_latin_title,
            description = R.string.setting_font_split_slot_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section,
            keywords = listOf("英文字体", "西文字体", "Latin", "分语种字体", "english font"),
        ),
        entry(
            title = R.string.setting_display_page_font_size_title,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section
        ),
        entry(
            title = R.string.setting_display_page_code_font_size_title,
            description = R.string.setting_display_page_code_font_size_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section,
            keywords = listOf("代码字号", "代码块字号", "code font", "monospace", "sp"),
        ),
        entry(
            title = R.string.setting_display_page_terminal_font_size_title,
            description = R.string.setting_display_page_terminal_font_size_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_appearance_typography_section,
            keywords = listOf("终端字号", "终端字体", "terminal font", "pty", "sp"),
        ),
        entry(
            title = R.string.setting_display_page_enable_html_cards_title,
            description = R.string.setting_display_page_enable_html_cards_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("HTML", "SVG", "卡片", "交互式卡片", "沙箱", "cards", "sandbox", "kapian"),
        ),
        entry(
            title = R.string.setting_display_page_code_block_auto_preview_title,
            description = R.string.setting_display_page_code_block_auto_preview_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("HTML", "SVG", "自动预览", "源码", "auto preview", "source code"),
        ),
        entry(
            title = R.string.setting_chart_backend,
            description = R.string.setting_chart_backend_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("图表", "圖表", "chart_display", "Chart.js", "WebView"),
        ),
        entry(
            title = R.string.setting_display_page_max_active_html_cards_title,
            description = R.string.setting_display_page_max_active_html_cards_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("卡片", "活跃", "休眠", "WebView", "max active cards", "huoyue"),
        ),
        entry(
            title = R.string.setting_display_page_allow_card_external_resources_title,
            description = R.string.setting_display_page_allow_card_external_resources_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("卡片", "外部资源", "图片", "字体", "CSS", "external resources", "https"),
        ),
        entry(
            title = R.string.setting_display_page_enable_visual_card_guidance_title,
            description = R.string.setting_display_page_enable_visual_card_guidance_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("可视化", "引导", "图表", "函数图像", "visual card", "guidance", "chart", "tulip"),
        ),
        entry(
            title = R.string.setting_display_page_enable_card_interaction_title,
            description = R.string.setting_display_page_enable_card_interaction_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("交互", "点击", "按钮", "卡片状态", "interaction", "bridge", "card state"),
        ),
        entry(
            title = R.string.setting_display_page_enable_card_community_compat_title,
            description = R.string.setting_display_page_enable_card_community_compat_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
            keywords = listOf("酒馆", "社区兼容", "Tavern", "TavernHelper", "compat", "ST"),
        ),
        entry(
            title = R.string.setting_display_page_code_block_auto_wrap_title,
            description = R.string.setting_display_page_code_block_auto_wrap_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
        ),
        entry(
            title = R.string.setting_display_page_code_block_auto_collapse_title,
            description = R.string.setting_display_page_code_block_auto_collapse_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
        ),
        entry(
            title = R.string.setting_display_page_show_line_numbers_title,
            description = R.string.setting_display_page_show_line_numbers_desc,
            route = Screen.SettingAppearanceTypography,
            pageTitle = R.string.setting_appearance_typography_title,
            section = R.string.setting_page_code_display_settings,
            advancedSection = SettingAdvancedSection.UI_CODE_DISPLAY,
        ),
        entry(
            title = R.string.setting_provider_page_title,
            route = Screen.SettingProvider,
            keywords = listOf("ai 提供商", "服务商", "api", "provider", "tigongshang")
        ),
        entry(
            title = R.string.setting_page_search_title,
            route = Screen.SettingSearch,
            keywords = listOf("搜索服务", "联网搜索", "web search", "sousuo")
        ),
        entry(
            title = R.string.speech_page_title,
            route = Screen.SettingSpeech,
            keywords = listOf("语音", "tts", "asr", "朗读", "听写", "语音识别", "语音合成", "yuyin")
        ),
        entry(
            title = R.string.setting_page_web_server,
            route = Screen.SettingWeb,
            keywords = listOf("网页服务", "web", "服务器")
        ),
        entry(
            title = R.string.setting_page_web_server_port,
            description = R.string.setting_page_web_server_port_desc,
            route = Screen.SettingWeb,
            pageTitle = R.string.setting_page_web_server
        ),
        entry(
            title = R.string.setting_page_web_server_localhost_only,
            description = R.string.setting_page_web_server_localhost_only_desc,
            route = Screen.SettingWeb,
            pageTitle = R.string.setting_page_web_server
        ),
        entry(
            title = R.string.setting_page_web_server_jwt_enable,
            description = R.string.setting_page_web_server_jwt_enable_desc,
            route = Screen.SettingWeb,
            pageTitle = R.string.setting_page_web_server
        ),
        entry(
            title = R.string.setting_page_web_server_password,
            description = R.string.setting_page_web_server_password_desc,
            route = Screen.SettingWeb,
            pageTitle = R.string.setting_page_web_server
        ),
        entry(
            title = R.string.setting_tts_page_default_playback_speed,
            description = R.string.setting_tts_page_default_playback_speed_description,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.speech_tab_tts,
            keywords = listOf("语速", "播放速度", "朗读速度", "tts speed", "playback speed")
        ),
        entry(
            title = R.string.setting_tts_page_add_provider,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.speech_tab_tts,
            keywords = listOf("新增语音引擎", "语音合成", "朗读", "tts", "文字转语音", "yuyin")
        ),
        entry(
            title = R.string.setting_asr_page_add_provider,
            route = Screen.SettingSpeech,
            pageTitle = R.string.speech_page_title,
            section = R.string.speech_tab_asr,
            keywords = listOf("语音识别", "听写", "录音转文字", "asr", "speech recognition")
        ),
        entry(
            title = R.string.setting_page_search_add_provider,
            route = Screen.SettingSearch,
            pageTitle = R.string.setting_page_search_title,
            keywords = listOf("新增搜索服务", "搜索提供商", "联网搜索", "web search", "搜索引擎")
        ),
        entry(
            title = R.string.setting_page_search_result_size,
            route = Screen.SettingSearch,
            pageTitle = R.string.setting_page_search_title,
            section = R.string.setting_page_search_common_options,
            keywords = listOf("搜索结果条数", "返回数量", "result size", "top-k")
        ),
        entry(
            title = R.string.setting_provider_page_add_provider,
            route = Screen.SettingProvider,
            pageTitle = R.string.setting_provider_page_title,
            keywords = listOf("新增提供商", "接入", "add provider", "tigongshang")
        ),
        entry(
            title = R.string.setting_page_export_retention,
            description = R.string.setting_page_export_retention_desc,
            route = Screen.SettingFiles,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf("留存", "保留天数", "过期", "清理", "retention", "ttl")
        ),
        entry(
            title = R.string.setting_files_page_clean_title,
            description = R.string.setting_files_page_clean_confirmation,
            route = Screen.SettingFiles,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf("清空", "删除全部", "清理缓存", "clean all")
        ),
        entry(
            title = R.string.setting_files_page_folder_upload,
            route = Screen.SettingFiles,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf("聊天文件", "附件", "上传文件", "upload")
        ),
        entry(
            title = R.string.setting_files_page_folder_exports,
            route = Screen.SettingFiles,
            pageTitle = R.string.setting_page_storage_hub,
            keywords = listOf("导出文件", "产物", "exports")
        ),
        entry(
            title = R.string.setting_network_user_agent_title,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            keywords = listOf("User-Agent", "user agent", "UA", "请求头", "用户代理", "全局请求头")
        ),
        entry(
            title = R.string.setting_network_proxy_title,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            keywords = listOf("代理", "代理类型", "proxy", "proxy type", "翻墙", "科学上网", "daili")
        ),
        entry(
            title = R.string.setting_provider_page_proxy_host,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            section = R.string.setting_network_proxy_title,
            keywords = listOf("代理地址", "服务器地址", "host", "proxy host")
        ),
        entry(
            title = R.string.setting_provider_page_proxy_port,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            section = R.string.setting_network_proxy_title,
            keywords = listOf("代理端口", "port", "proxy port")
        ),
        entry(
            title = R.string.setting_provider_page_proxy_username,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            section = R.string.setting_network_proxy_title,
            keywords = listOf("代理账号", "账号", "username", "proxy user")
        ),
        entry(
            title = R.string.setting_provider_page_proxy_password,
            route = Screen.SettingPreferencesNetwork,
            pageTitle = R.string.setting_page_preferences_network,
            section = R.string.setting_network_proxy_title,
            keywords = listOf("代理密码", "password", "proxy password", "proxy pass")
        ),
        entry(
            title = R.string.setting_page_kb_add,
            route = Screen.SettingKnowledgeBase,
            pageTitle = R.string.setting_page_kb_title,
            keywords = listOf("新建", "创建知识库", "知识库", "rag", "knowledge base", "zhishiku")
        ),
        entry(
            title = R.string.setting_page_kb_name,
            route = Screen.SettingKnowledgeBase,
            pageTitle = R.string.setting_page_kb_title,
            keywords = listOf("知识库名称", "名称", "name", "kb name")
        ),
        entry(
            title = R.string.setting_media_page_add_provider,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_providers,
            keywords = listOf("新增生图服务商", "生视频", "图像生成", "视频生成", "image gen", "video gen")
        ),
        entry(
            title = R.string.setting_media_page_edit_provider,
            route = Screen.SettingMedia,
            pageTitle = R.string.setting_page_media_and_speech,
            section = R.string.setting_media_page_providers,
            keywords = listOf("编辑", "edit provider")
        ),
        entry(
            title = R.string.theme_name_sakura,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("樱花", "粉色", "sakura", "pink")
        ),
        entry(
            title = R.string.theme_name_ocean,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("海洋", "蓝色", "ocean", "blue")
        ),
        entry(
            title = R.string.theme_name_spring,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("春天", "绿色", "spring", "green", "草地")
        ),
        entry(
            title = R.string.theme_name_autumn,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("秋天", "黄色", "autumn", "yellow", "秋季")
        ),
        entry(
            title = R.string.theme_name_black,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("黑色", "纯黑", "black", "dark")
        ),
        entry(
            title = R.string.theme_name_minimal,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("极简", "白色", "minimal", "white")
        ),
        entry(
            title = R.string.theme_name_claude,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_preset_themes,
            keywords = listOf("claude", "克劳德")
        ),
        entry(
            title = R.string.setting_theme_page_add_theme,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_custom_themes,
            keywords = listOf("新建主题", "创建主题", "add theme", "自定义主题")
        ),
        entry(
            title = R.string.setting_theme_page_import_theme,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            section = R.string.setting_theme_page_custom_themes,
            keywords = listOf("导入主题", "导入json", "import theme", "json")
        ),
        entry(
            title = R.string.setting_theme_page_theme_name,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("名称", "主题名", "name")
        ),
        entry(
            title = R.string.setting_theme_page_primary_color,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("主色调", "主要颜色", "primary", "color")
        ),
        entry(
            title = R.string.setting_theme_page_secondary_color,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("次要色", "辅助色", "secondary", "color")
        ),
        entry(
            title = R.string.setting_theme_page_tertiary_color,
            route = Screen.SettingTheme,
            pageTitle = R.string.setting_page_theme_setting,
            keywords = listOf("第三种颜色", "tertiary", "color")
        ),
        // ── 扩展与任务中心 ────────────────────────────────────────────────────────
        entry(
            title = R.string.extensions_page_title,
            description = R.string.setting_page_extensions_desc,
            route = Screen.Extensions,
            keywords = listOf("扩展", "extensions", "kuozhan"),
        ),
        entry(
            title = R.string.assistant_page_quick_messages,
            description = R.string.extensions_page_quick_messages_desc,
            route = Screen.QuickMessages,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("快捷消息", "预设消息", "quick messages", "templates"),
        ),
        entry(
            title = R.string.extensions_page_prompts,
            description = R.string.extensions_page_prompts_desc,
            route = Screen.Prompts,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("提示词", "模式注入", "prompts", "mode injection"),
        ),
        entry(
            title = R.string.prompt_page_lorebook_tab,
            description = R.string.prompt_page_lorebook_budget_desc,
            route = Screen.Worldbooks,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("世界书", "lorebook", "worldbook", "world info"),
        ),
        entry(
            title = R.string.extensions_page_agent_skills,
            description = R.string.extensions_page_agent_skills_desc,
            route = Screen.Skills,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("技能", "agent skills", "skills", "jineng"),
        ),
        entry(
            title = R.string.extensions_page_workspace,
            description = R.string.extensions_page_workspace_desc,
            route = Screen.Workspaces,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("工作区", "沙盒", "workspace", "gongzuoqu"),
        ),
        entry(
            title = R.string.task_center_title,
            description = R.string.task_center_desc,
            route = Screen.TaskCenter,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("任务中心", "后台任务", "agent run", "task center", "renwu"),
        ),
        entry(
            title = R.string.subagent_page_title,
            description = R.string.subagent_page_desc,
            route = Screen.SubagentPresets,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("子代理", "subagent", "preset"),
        ),
        entry(
            title = R.string.extensions_page_plugins,
            description = R.string.extensions_page_plugins_desc,
            route = Screen.Plugins,
            pageTitle = R.string.extensions_page_title,
            keywords = listOf("插件", "plugins", "chajian"),
        ),
    )
}
