package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import app.androidrik.rikkahub.data.datastore.DEFAULT_MAX_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import app.androidrik.rikkahub.data.model.AssistantVisualGuidanceMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBlockPreviewSettingsTest {
    @Test fun calloutsKeepLegacyDefaultsAndPersistAppearance() = runBlocking {
        val legacy = Json.decodeFromString<DisplaySetting>("{}")
        assertEquals(CalloutStyle.SOFT_CARD, legacy.calloutStyle)
        assertEquals(CalloutAppearanceConfig(), legacy.calloutConfig)
        assertEquals(MarkdownVisualGuidanceMode.OFF, legacy.markdownVisualGuidanceMode)
        val custom = legacy.copy(
            calloutStyle = CalloutStyle.COMPACT_INLINE,
            calloutConfig = CalloutAppearanceConfig(
                cornerRadiusDp = 9f, showBorder = false, backgroundIntensity = .7f, showHeaderIcon = false,
                collapsePolicy = CalloutCollapsePolicy.EXPAND_ALL,
            ),
            markdownVisualGuidanceMode = MarkdownVisualGuidanceMode.MODERATE,
        )
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, Settings(displaySetting = custom))
        val decoded = flowOf(preferences).decodeSettings().first().displaySetting
        assertEquals(custom.calloutConfig, decoded.calloutConfig)
        assertEquals(custom.calloutStyle, decoded.calloutStyle)
        assertEquals(custom.markdownVisualGuidanceMode, decoded.markdownVisualGuidanceMode)
        assertEquals(custom, Json.decodeFromString<DisplaySetting>(Json.encodeToString(custom)))
    }

    @Test
    fun `legacy settings preserve automatic preview and html card defaults`() = runBlocking {
        val decoded = Json.decodeFromString<DisplaySetting>("{}")
        assertTrue(decoded.codeBlockAutoPreview)
        assertTrue(decoded.enableHtmlCards)
        assertFalse(decoded.allowHtmlCardExternalResources)
        assertEquals(DEFAULT_MAX_ACTIVE_HTML_CARDS, decoded.maxActiveHtmlCards)
        assertFalse("可视化引导默认关闭（保护存量用户前缀缓存）", decoded.enableVisualCardGuidance)

        val prefDecoded = flowOf(emptyPreferences()).decodeSettings().first().displaySetting
        assertTrue(prefDecoded.codeBlockAutoPreview)
        assertTrue(prefDecoded.enableHtmlCards)
        assertFalse(prefDecoded.allowHtmlCardExternalResources)
        assertEquals(DEFAULT_MAX_ACTIVE_HTML_CARDS, prefDecoded.maxActiveHtmlCards)
        assertFalse(prefDecoded.enableVisualCardGuidance)

        assertEquals(AssistantHtmlCardMode.FOLLOW_GLOBAL, Json.decodeFromString<Assistant>("{}").htmlCardMode)
        assertEquals(
            AssistantVisualGuidanceMode.FOLLOW_GLOBAL,
            Json.decodeFromString<Assistant>("{}").visualCardGuidanceMode,
        )
    }

    @Test
    fun `source default and html card settings survive preferences and backup round trips`() = runBlocking {
        val customId = Uuid.random()
        val settings = Settings(
            displaySetting = DisplaySetting(
                codeBlockAutoPreview = false,
                enableHtmlCards = false,
                allowHtmlCardExternalResources = true,
                maxActiveHtmlCards = 4,
                enableVisualCardGuidance = true,
            ),
            assistants = listOf(
                Assistant(
                    id = customId,
                    htmlCardMode = AssistantHtmlCardMode.EXPLICIT_OR_RAW_ONLY,
                    visualCardGuidanceMode = AssistantVisualGuidanceMode.ENABLED,
                ),
            ),
        )
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, settings)
        val decoded = flowOf(preferences).decodeSettings().first()
        assertFalse(decoded.displaySetting.codeBlockAutoPreview)
        assertFalse(decoded.displaySetting.enableHtmlCards)
        assertTrue(decoded.displaySetting.allowHtmlCardExternalResources)
        assertEquals(4, decoded.displaySetting.maxActiveHtmlCards)
        assertTrue(decoded.displaySetting.enableVisualCardGuidance)
        assertEquals(
            AssistantHtmlCardMode.EXPLICIT_OR_RAW_ONLY,
            decoded.assistants.first { it.id == customId }.htmlCardMode,
        )
        assertEquals(
            AssistantVisualGuidanceMode.ENABLED,
            decoded.assistants.first { it.id == customId }.visualCardGuidanceMode,
        )

        val backup = Json.encodeToString(settings)
        val restored = Json.decodeFromString<Settings>(backup)
        assertFalse(restored.displaySetting.codeBlockAutoPreview)
        assertFalse(restored.displaySetting.enableHtmlCards)
        assertTrue(restored.displaySetting.allowHtmlCardExternalResources)
        assertEquals(4, restored.displaySetting.maxActiveHtmlCards)
        assertTrue(restored.displaySetting.enableVisualCardGuidance)
        assertEquals(
            AssistantHtmlCardMode.EXPLICIT_OR_RAW_ONLY,
            restored.assistants.first { it.id == customId }.htmlCardMode,
        )
        assertEquals(
            AssistantVisualGuidanceMode.ENABLED,
            restored.assistants.first { it.id == customId }.visualCardGuidanceMode,
        )
    }
}
