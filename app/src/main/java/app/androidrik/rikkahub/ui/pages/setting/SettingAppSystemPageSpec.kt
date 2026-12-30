package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §2.3 / §6.3 / §7.1：应用与系统页 canonical 搜索目录（8 个台账键全覆盖）。 */
val appSystemPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingPreferences,
        pageTitleRes = R.string.setting_system_page_title,
        folds = setOf("system.notification_keepalive"),
        anchorIds = setOf("SettingPreferences.top", "system.app_lock_enabled", "system.app_lock_timeout", "system.app_lock_device_credential", "system.export_redact", "system.notification_message_generated", "system.live_update_notification", "system.floating_chat_window", "system.keep_alive", "system.language_link"),
        items = listOf(
            SettingItemSpec(
                            id = "system.app_lock_enabled",
                            title = R.string.app_lock_enable,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_APP_LOCK_ENABLED,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                anchorId = "system.app_lock_enabled",
                                fallbackAnchorId = "SettingPreferences.top",
                            ),
                            backingFields = setOf("Settings.appLock.enabled"),
                            ownershipKey = "system.app_lock_enabled",
                        ),
            SettingItemSpec(
                            id = "system.app_lock_timeout",
                            title = R.string.app_lock_timeout_title,
                            description = R.string.app_lock_timeout_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_APP_LOCK_TIMEOUT,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                anchorId = "system.app_lock_timeout",
                                fallbackAnchorId = "system.app_lock_enabled",
                            ),
                            backingFields = setOf("Settings.appLock.timeoutSeconds"),
                            visibleWhen = { it.appLock.isActive },
                            parentSwitchTitle = R.string.app_lock_enable,
                            ownershipKey = "system.app_lock_timeout",
                        ),
            SettingItemSpec(
                            id = "system.app_lock_device_credential",
                            title = R.string.app_lock_device_credential,
                            description = R.string.app_lock_device_credential_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_APP_LOCK_CREDENTIAL,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                anchorId = "system.app_lock_device_credential",
                                fallbackAnchorId = "system.app_lock_enabled",
                            ),
                            backingFields = setOf("Settings.appLock.allowDeviceCredential"),
                            visibleWhen = { it.appLock.isActive },
                            parentSwitchTitle = R.string.app_lock_enable,
                            ownershipKey = "system.app_lock_device_credential",
                        ),
            SettingItemSpec(
                            id = "system.export_redact",
                            title = R.string.setting_export_redact_title,
                            description = R.string.setting_export_redact_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_EXPORT_REDACT,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                anchorId = "system.export_redact",
                                fallbackAnchorId = "SettingPreferences.top",
                            ),
                            backingFields = setOf("Settings.exportRedactEnabled"),
                            ownershipKey = "system.export_redact",
                        ),
            SettingItemSpec(
                            id = "system.notification_message_generated",
                            title = R.string.setting_display_page_notification_message_generated,
                            description = R.string.setting_display_page_notification_message_generated_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_NOTIFICATION_MESSAGE_GENERATED,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                foldId = "system.notification_keepalive",
                                anchorId = "system.notification_message_generated",
                                fallbackAnchorId = "SettingPreferences.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableNotificationOnMessageGeneration"),
                            ownershipKey = "system.notification_message_generated",
                        ),
            SettingItemSpec(
                            id = "system.live_update_notification",
                            title = R.string.setting_display_page_live_update_notification,
                            description = R.string.setting_display_page_live_update_notification_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_LIVE_UPDATE_NOTIFICATION,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                foldId = "system.notification_keepalive",
                                anchorId = "system.live_update_notification",
                                fallbackAnchorId = "system.notification_message_generated",
                            ),
                            backingFields = setOf("DisplaySetting.enableLiveUpdateNotification"),
                            visibleWhen = { it.displaySetting.enableNotificationOnMessageGeneration },
                            parentSwitchTitle = R.string.setting_display_page_notification_message_generated,
                            ownershipKey = "system.live_update_notification",
                        ),
            SettingItemSpec(
                            id = "system.floating_chat_window",
                            title = R.string.setting_page_preferences_notification_floating_window,
                            description = R.string.setting_page_preferences_notification_floating_window_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_FLOATING_CHAT_WINDOW,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                foldId = "system.notification_keepalive",
                                anchorId = "system.floating_chat_window",
                                fallbackAnchorId = "SettingPreferences.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableFloatingChatWindow"),
                            ownershipKey = "system.floating_chat_window",
                        ),
            SettingItemSpec(
                            id = "system.keep_alive",
                            title = R.string.setting_keep_alive_title,
                            description = R.string.setting_keep_alive_desc,
                            keywords = SettingSearchKeywordData.KW_SYSTEM_KEEP_ALIVE,
                            target = SettingDestination(
                                route = Screen.SettingPreferences,
                                foldId = "system.notification_keepalive",
                                anchorId = "system.keep_alive",
                                fallbackAnchorId = "SettingPreferences.top",
                            ),
                            ownershipKey = "system.keep_alive",
                        ),
            SettingItemSpec(
                id = "system.page_overview",
                title = R.string.setting_system_page_title,
                description = R.string.setting_page_preferences_desc,
                keywords = SettingSearchKeywordData.KW_B5_SYSTEM_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingPreferences,
                    anchorId = "SettingPreferences.top",
                    fallbackAnchorId = "SettingPreferences.top",
                ),
            ),
            SettingItemSpec(
                id = "system.language_link",
                title = R.string.setting_page_preferences_language,
                description = R.string.setting_page_preferences_language_desc,
                keywords = SettingSearchKeywordData.KW_B5_SYSTEM_LANGUAGE_LINK,
                target = SettingDestination(
                    route = Screen.SettingPreferences,
                    anchorId = "system.language_link",
                    fallbackAnchorId = "SettingPreferences.top",
                ),
            ),
        ),
        ownershipKeys = setOf("system.app_lock_enabled", "system.app_lock_timeout", "system.app_lock_device_credential", "system.export_redact", "system.notification_message_generated", "system.live_update_notification", "system.floating_chat_window", "system.keep_alive"),
    )
}
