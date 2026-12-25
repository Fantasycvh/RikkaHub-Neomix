package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.CustomHeader
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.appEntryProvider
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.ImageToolSettings
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.ui.pages.assistant.detail.resolveAssistantDetailSummaries
import app.androidrik.rikkahub.ui.components.ui.compactModelChipLabel
import app.androidrik.rikkahub.ui.components.ui.resolveTrailingValueMaxWidthPx
import app.androidrik.rikkahub.web.WebServerState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SettingPhase4CharacterizationTest {

    @Test
    fun `resolveSettingHomeSummaries keeps stable contract`() {
        val settings = Settings(
            providers = emptyList(),
            assistants = listOf(Assistant(name = "Main")),
        )
        val summary = resolveSettingHomeSummaries(
            settings = settings,
            webServerState = WebServerState(isRunning = false, port = 8080),
            skinName = "Default",
        )
        assertEquals("Default", summary.skinName)
        assertEquals(1, summary.assistantCount)
        assertEquals(0, summary.enabledProviderCount)
        assertEquals(SettingBackupSummaryMode.MANUAL, summary.backupMode)
    }

    @Test
    fun `parseHslCode and formatHslCode round trip cleanly`() {
        val formatted = formatHslCode(hue = 210f, saturation = 0.5f, lightness = 0.4f)
        val parsed = parseHslCode(formatted)
        assertNotNull(parsed)
        assertEquals(210f, parsed!![0], 0.5f)
        assertEquals(0.5f, parsed[1], 0.01f)
        assertEquals(0.4f, parsed[2], 0.01f)

        assertNotNull(parseHslCode("120, 50%, 30%"))
        assertNull(parseHslCode("not-a-color"))
        assertNull(parseHslCode("120, 50%"))
    }

    @Test
    fun `appEntryProvider resolves all new and legacy appearance routes`() {
        val provider = appEntryProvider(imMode = false, reduceMotion = false)
        val routes = listOf(
            Screen.SettingAppearance,
            Screen.SettingAppearanceMessage,
            Screen.SettingAppearanceTypography,
            Screen.SettingAppearanceInteraction,
            Screen.SettingPreferencesUI,
            Screen.SettingTheme,
            Screen.SettingPreferences,
            Screen.SettingGlobalSearch,
        )
        routes.forEach { route ->
            val entry = provider(route)
            assertNotNull("Expected NavEntry for $route", entry)
        }
    }

    @Test
    fun `DisplaySetting CJK and Latin reserved font paths round trip and default empty`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyDecoded = json.decodeFromString<DisplaySetting>("{}")
        assertEquals("", legacyDecoded.chatCjkFontPath)
        assertEquals("", legacyDecoded.chatLatinFontPath)

        val original = DisplaySetting(
            chatCjkFontPath = "fonts/cjk_noto.ttf",
            chatLatinFontPath = "fonts/latin_inter.ttf",
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<DisplaySetting>(encoded)
        assertEquals("fonts/cjk_noto.ttf", decoded.chatCjkFontPath)
        assertEquals("fonts/latin_inter.ttf", decoded.chatLatinFontPath)
    }

    @Test
    fun `resolveAssistantDetailSummaries summarizes real assistant fields accurately`() {
        val modelId = Uuid.random()
        val workspaceId = Uuid.random()
        val settings = Settings(
            providers = listOf(
                ProviderSetting.OpenAI(
                    enabled = true,
                    name = "OpenAI",
                    models = listOf(Model(id = modelId, modelId = "gpt-5", displayName = "GPT-5")),
                ),
            ),
        )
        val workspace = WorkspaceEntity(
            id = workspaceId.toString(),
            name = "Sandbox",
            root = "/tmp/sandbox",
            createdAt = 1L,
            updatedAt = 2L,
        )
        val assistant = Assistant(
            chatModelId = modelId,
            systemPrompt = "Hello world",
            regexes = listOf(AssistantRegex(name = "r1", findRegex = "a", replaceString = "b")),
            customHeaders = listOf(CustomHeader(name = "X-Test", value = "1")),
            customBodies = listOf(CustomBody(key = "top_k", value = kotlinx.serialization.json.JsonPrimitive(5))),
            mcpServers = setOf(Uuid.random(), Uuid.random()),
            localTools = listOf(LocalToolOption.TimeInfo),
            workspaceId = workspaceId,
            enableWebSearch = true,
            imageToolSettings = ImageToolSettings(maxImagesPerCall = 3, timeoutSeconds = 90),
            enabledKnowledgeBaseIds = setOf("kb-1"),
            modeInjectionIds = setOf(Uuid.random()),
            promptPresetIds = setOf(Uuid.random()),
            lorebookIds = setOf(Uuid.random()),
            enabledSkills = setOf("code-review"),
            quickMessageIds = setOf(Uuid.random()),
            enableMemory = true,
            useGlobalMemory = true,
            memoryMode = MemoryMode.ENTRIES,
        )

        val summary = resolveAssistantDetailSummaries(assistant, settings, listOf(workspace))
        assertEquals("GPT-5", summary.customModelName)
        assertEquals(11, summary.promptLength)
        assertEquals(1, summary.regexCount)
        assertEquals(2, summary.requestOverrideCount)
        assertEquals(2, summary.boundMcpCount)
        assertEquals(3, summary.localToolCount)
        assertEquals("Sandbox", summary.workspaceName)
        assertEquals(3, summary.imageMaxPerCall)
        assertEquals(90, summary.imageTimeoutSeconds)
        assertEquals(1, summary.knowledgeBaseCount)
        assertEquals(5, summary.extensionBindingCount)
        assertTrue(summary.memoryEnabled)
        assertTrue(summary.memoryUseGlobal)
        assertEquals(MemoryMode.ENTRIES, summary.memoryMode)

        val emptySummary = resolveAssistantDetailSummaries(Assistant(), Settings(providers = emptyList()), emptyList())
        assertNull(emptySummary.customModelName)
        assertNull(emptySummary.workspaceName)
        assertEquals(0, emptySummary.promptLength)
        assertEquals(0, emptySummary.requestOverrideCount)
        assertEquals(0, emptySummary.boundMcpCount)
        assertEquals(1, emptySummary.localToolCount) // TimeInfo default
        assertEquals(0, emptySummary.knowledgeBaseCount)
        assertEquals(0, emptySummary.extensionBindingCount)
    }

    @Test
    fun `resolveTrailingValueMaxWidthPx keeps headline budget on narrow phones and clamps tablets`() {
        // 360dp phone with 1dp=3px => 1080px available; without action <= 124dp (372px), with action <= 108dp (324px)
        val phoneNoAction = resolveTrailingValueMaxWidthPx(1080, hasAction = false, minPx = 192, maxPx = 372)
        val phoneWithAction = resolveTrailingValueMaxWidthPx(1080, hasAction = true, minPx = 168, maxPx = 324)
        assertEquals(372, phoneNoAction)
        assertEquals(324, phoneWithAction)

        // Tighter container (~600px) scales proportionally while staying inside [minPx, maxPx]
        assertEquals(228, resolveTrailingValueMaxWidthPx(600, hasAction = false, minPx = 192, maxPx = 372))
        assertEquals(192, resolveTrailingValueMaxWidthPx(600, hasAction = true, minPx = 168, maxPx = 324))

        // Tiny container respects availableWidthPx upper bound; non-positive falls back to maxPx
        assertEquals(120, resolveTrailingValueMaxWidthPx(120, hasAction = false, minPx = 192, maxPx = 372))
        assertEquals(372, resolveTrailingValueMaxWidthPx(0, hasAction = false, minPx = 192, maxPx = 372))
    }

    @Test
    fun `compactModelChipLabel strips namespace prefix safely`() {
        assertEquals("GPT-5", compactModelChipLabel("GPT-5"))
        assertEquals("DeepSeek-V3.2", compactModelChipLabel("deepseek-ai/DeepSeek-V3.2"))
        assertEquals("qwen3", compactModelChipLabel("accounts/fireworks/models/qwen3"))
        assertEquals("org/", compactModelChipLabel("org/"))
        assertEquals("", compactModelChipLabel("   "))
    }
}
