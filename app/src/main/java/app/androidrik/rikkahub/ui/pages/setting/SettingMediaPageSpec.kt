package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.MediaTab
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val mediaPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingMedia,
        pageTitleRes = R.string.setting_page_media_and_speech,
        supportedTabs = setOf(MediaTab.PROVIDERS, MediaTab.ASSET_STORAGE, MediaTab.SPEECH),
        folds = setOf("media.speech_inner_tts", "media.speech_inner_asr"),
        anchorIds = setOf("SettingMedia.top", "media.add_provider", "media.providers_list", "media.s3.endpoint", "media.s3.access_key_id", "media.s3.secret_access_key", "media.s3.bucket", "media.s3.path_style", "media.s3.region", "media.s3.test_connection", "media.speech_tts_tab", "media.tts_only_quoted", "media.tts_outside_brackets", "media.tts_auto_play", "media.tts_playback_speed", "media.tts_add_provider", "media.asr_add_provider"),
        items = listOf(
            SettingItemSpec(
                id = "media.page_overview",
                title = R.string.setting_page_media_and_speech,
                description = R.string.setting_page_media_and_speech_desc,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    anchorId = "SettingMedia.top",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.add_provider",
                title = R.string.setting_media_page_add_provider,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_ADD_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.PROVIDERS,
                    anchorId = "media.add_provider",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.edit_provider",
                title = R.string.setting_media_page_edit_provider,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_EDIT_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.PROVIDERS,
                    anchorId = "media.providers_list",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.endpoint",
                title = R.string.backup_page_s3_endpoint,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_ENDPOINT,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.endpoint",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.access_key_id",
                title = R.string.backup_page_s3_access_key_id,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_ACCESS_KEY_ID,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.access_key_id",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.secret_access_key",
                title = R.string.backup_page_s3_secret_access_key,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_SECRET_ACCESS_KEY,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.secret_access_key",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.bucket",
                title = R.string.backup_page_s3_bucket,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_BUCKET,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.bucket",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.path_style",
                title = R.string.backup_page_s3_path_style,
                description = R.string.backup_page_s3_path_style_desc,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_PATH_STYLE,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.path_style",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.region",
                title = R.string.backup_page_s3_region,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_REGION,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.region",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.s3.test_connection",
                title = R.string.backup_page_test_connection,
                description = R.string.setting_media_page_upload_test_hint,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_S3_TEST_CONNECTION,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.ASSET_STORAGE,
                    anchorId = "media.s3.test_connection",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.speech_page",
                title = R.string.speech_page_title,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_SPEECH_PAGE,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.speech_tts_tab",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
            SettingItemSpec(
                id = "media.tts_only_quoted",
                title = R.string.setting_display_page_tts_only_read_quoted_title,
                description = R.string.setting_display_page_tts_only_read_quoted_desc,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_TTS_ONLY_QUOTED,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.tts_only_quoted",
                    fallbackAnchorId = "media.speech_tts_tab",
                ),
            ),
            SettingItemSpec(
                id = "media.tts_outside_brackets",
                title = R.string.setting_display_page_tts_read_outside_brackets_title,
                description = R.string.setting_display_page_tts_read_outside_brackets_desc,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_TTS_OUTSIDE_BRACKETS,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.tts_outside_brackets",
                    fallbackAnchorId = "media.speech_tts_tab",
                ),
            ),
            SettingItemSpec(
                id = "media.tts_auto_play",
                title = R.string.setting_display_page_auto_play_tts_title,
                description = R.string.setting_display_page_auto_play_tts_desc,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_TTS_AUTO_PLAY,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.tts_auto_play",
                    fallbackAnchorId = "media.speech_tts_tab",
                ),
            ),
            SettingItemSpec(
                id = "media.tts_speed",
                title = R.string.setting_tts_page_default_playback_speed,
                description = R.string.setting_tts_page_default_playback_speed_description,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_TTS_SPEED,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.tts_playback_speed",
                    fallbackAnchorId = "media.speech_tts_tab",
                ),
            ),
            SettingItemSpec(
                id = "media.tts_add_provider",
                title = R.string.setting_tts_page_add_provider,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_TTS_ADD_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_tts",
                    anchorId = "media.tts_add_provider",
                    fallbackAnchorId = "media.speech_tts_tab",
                ),
            ),
            SettingItemSpec(
                id = "media.asr_add_provider",
                title = R.string.setting_asr_page_add_provider,
                keywords = SettingSearchKeywordData.KW_B5_MEDIA_ASR_ADD_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingMedia,
                    tab = MediaTab.SPEECH,
                    foldId = "media.speech_inner_asr",
                    anchorId = "media.asr_add_provider",
                    fallbackAnchorId = "SettingMedia.top",
                ),
            ),
        ),
    )
}
