package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.MAX_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.datastore.MIN_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import app.androidrik.rikkahub.data.model.isHtmlCardRenderingEnabled

data class CardRenderConfig(
    val enabled: Boolean,
    val autoRenderFencedHtml: Boolean,
    val autoRenderRawHtml: Boolean,
    val allowExternalResources: Boolean,
    val maxActiveCards: Int,
    /** Package 4: expose `window.RikkaCard` (guarded, tap-authorized) to cards. */
    val enableInteraction: Boolean = false,
    /** Package 4: also expose the controlled `window.TavernHelper` subset. */
    val enableCommunityCompat: Boolean = false,
    val useWebCharts: Boolean = false,
)

/**
 * Resolves effective HTML/SVG card rendering policy from global [DisplaySetting]
 * and optional per-[Assistant] override while preserving [DisplaySetting.codeBlockAutoPreview].
 */
fun resolveCardRenderConfig(
    displaySetting: DisplaySetting,
    assistant: Assistant? = null,
): CardRenderConfig {
    val mode = assistant?.htmlCardMode ?: AssistantHtmlCardMode.FOLLOW_GLOBAL
    val enabled = isHtmlCardRenderingEnabled(displaySetting, assistant)
    val autoRenderFencedHtml = enabled && when (mode) {
        AssistantHtmlCardMode.FOLLOW_GLOBAL -> displaySetting.codeBlockAutoPreview
        AssistantHtmlCardMode.RENDER_ALL -> true
        AssistantHtmlCardMode.EXPLICIT_OR_RAW_ONLY,
        AssistantHtmlCardMode.DISABLED -> false
    }
    return CardRenderConfig(
        enabled = enabled,
        useWebCharts = enabled && displaySetting.chartBackend == ChartBackendPreference.WEB,
        autoRenderFencedHtml = autoRenderFencedHtml,
        autoRenderRawHtml = autoRenderFencedHtml,
        allowExternalResources = enabled && displaySetting.allowHtmlCardExternalResources,
        maxActiveCards = displaySetting.maxActiveHtmlCards.coerceIn(
            MIN_ACTIVE_HTML_CARDS,
            MAX_ACTIVE_HTML_CARDS,
        ),
        enableInteraction = enabled && displaySetting.enableHtmlCardInteraction,
        enableCommunityCompat = enabled &&
            displaySetting.enableHtmlCardInteraction &&
            displaySetting.enableHtmlCardCommunityCompat,
    )
}
