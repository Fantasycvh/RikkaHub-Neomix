package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.web.WebServerState

internal enum class SettingBackupSummaryMode {
    AUTO_SNAPSHOT,
    REMINDER,
    MANUAL,
}

internal data class SettingHomeSummaries(
    val skinName: String?,
    val userNickname: String?,
    val assistantCount: Int,
    val defaultModelName: String?,
    val enabledProviderCount: Int,
    val mediaSpeechProviderCount: Int,
    val selectedSearchServiceName: String?,
    val enabledMcpCount: Int,
    val webServerRunning: Boolean,
    val webServerPort: Int,
    val backupMode: SettingBackupSummaryMode,
)

internal fun resolveSettingHomeSummaries(
    settings: Settings,
    webServerState: WebServerState,
    skinName: String?,
): SettingHomeSummaries {
    val defaultModel = settings.findModelById(settings.chatModelId)
    val selectedSearch = settings.searchServices.getOrNull(settings.searchServiceSelected)
        ?: settings.searchServices.firstOrNull { it.enabled }
    val backupMode = when {
        settings.localSnapshotConfig.enabled -> SettingBackupSummaryMode.AUTO_SNAPSHOT
        settings.backupReminderConfig.enabled -> SettingBackupSummaryMode.REMINDER
        else -> SettingBackupSummaryMode.MANUAL
    }
    return SettingHomeSummaries(
        skinName = skinName?.takeIf { it.isNotBlank() },
        userNickname = settings.displaySetting.userNickname.trim().takeIf { it.isNotEmpty() },
        assistantCount = settings.assistants.size,
        defaultModelName = defaultModel?.displayName?.takeIf { it.isNotBlank() }
            ?: defaultModel?.modelId?.takeIf { it.isNotBlank() },
        enabledProviderCount = settings.providers.count { it.enabled },
        mediaSpeechProviderCount = settings.mediaGenerationProviders.size +
            settings.ttsProviders.size +
            settings.asrProviders.size,
        selectedSearchServiceName = selectedSearch?.displayName?.takeIf { it.isNotBlank() },
        enabledMcpCount = settings.mcpServers.count { it.commonOptions.enable },
        webServerRunning = webServerState.isRunning,
        webServerPort = webServerState.port,
        backupMode = backupMode,
    )
}
