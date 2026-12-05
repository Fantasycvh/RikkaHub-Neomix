package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.preferencesOf
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.asr.ASRProviderSetting
import app.androidrik.mediagen.provider.MediaGenerationProviderSetting
import app.androidrik.rikkahub.data.ai.mcp.McpServerConfig
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.search.SearchServiceOptions
import app.androidrik.tts.provider.TTSProviderSetting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class PolymorphicListLenientDecodeTest {

    @Test
    fun `unknown provider type drops only that entry and preserves valid providers`() = runTest {
        val raw = """[
            {"type":"future_provider_v99","id":"11111111-1111-4111-8111-111111111111","apiKey":"secret-x"},
            {"type":"openai","name":"MyOpenAI","apiKey":"sk-valid","models":[]},
            {"type":"google","name":"MyGoogle","apiKey":"gm-valid","models":[]},
            {"type":"openai","models":"broken-field-type"}
        ]"""

        val result = decodePolymorphicListLeniently(raw, ProviderSetting.serializer(), "providers")
        assertEquals(2, result.items.size)
        assertEquals(2, result.droppedCount)
        assertEquals(listOf("MyOpenAI", "MyGoogle"), result.items.map { it.name })
        assertTrue("11111111-1111-4111-8111-111111111111" in result.droppedIds)

        val settings = flowOf(preferencesOf(SettingsStore.PROVIDERS to raw)).decodeSettings().first()
        assertTrue(settings.providers.any { it.name == "MyOpenAI" })
        assertTrue(settings.providers.any { it.name == "MyGoogle" })
    }

    @Test
    fun `unknown mcp, tts, asr, and mediagen types drop only invalid entries and heal selections`() = runTest {
        val droppedTtsId = Uuid.parse("11111111-1111-4111-8111-111111111111")
        val keptTtsId = Uuid.parse("22222222-2222-4222-8222-222222222222")
        val droppedAsrId = Uuid.parse("33333333-3333-4333-8333-333333333333")
        val keptAsrId = Uuid.parse("44444444-4444-4444-8444-444444444444")

        val mcpRaw = """[
            {"type":"stdio_future","commonOptions":{"name":"FutureMCP"}},
            {"type":"streamable_http","url":"https://example.com/mcp","commonOptions":{"name":"GoodMCP"}}
        ]"""
        val ttsRaw = """[
            {"type":"future_tts","id":"$droppedTtsId"},
            {"type":"openai","id":"$keptTtsId","name":"GoodTTS"}
        ]"""
        val asrRaw = """[
            {"type":"future_asr","id":"$droppedAsrId"},
            {"type":"mimo","id":"$keptAsrId","name":"GoodASR"}
        ]"""
        val mediaGenRaw = """[
            {"type":"future_media","name":"BadMedia"},
            {"type":"google","name":"GoodMedia"}
        ]"""

        val settings = flowOf(
            preferencesOf(
                SettingsStore.MCP_SERVERS to mcpRaw,
                SettingsStore.TTS_PROVIDERS to ttsRaw,
                SettingsStore.SELECTED_TTS_PROVIDER to droppedTtsId.toString(),
                SettingsStore.ASR_PROVIDERS to asrRaw,
                SettingsStore.SELECTED_ASR_PROVIDER to droppedAsrId.toString(),
                SettingsStore.MEDIA_GENERATION_PROVIDERS to mediaGenRaw,
            )
        ).decodeSettings().first()

        assertEquals(listOf("GoodMCP"), settings.mcpServers.map { it.commonOptions.name })
        assertEquals(1, settings.ttsProviders.count { it.id == keptTtsId })
        assertEquals(DEFAULT_SYSTEM_TTS_ID, settings.selectedTTSProviderId)
        assertEquals(listOf(keptAsrId), settings.asrProviders.map { it.id })
        // 选中项被丢弃且仍有存活 ASR 时，decodeSettings 下游自动回落到首个存活项
        assertEquals(keptAsrId, settings.selectedASRProviderId)
        assertTrue(settings.mediaGenerationProviders.any { it.name == "GoodMedia" })

        // 当全部 ASR 均未知被丢弃时，selectedASRProviderId 置空
        val noValidAsr = flowOf(
            preferencesOf(
                SettingsStore.ASR_PROVIDERS to """[{"type":"future_asr","id":"$droppedAsrId"}]""",
                SettingsStore.SELECTED_ASR_PROVIDER to droppedAsrId.toString(),
            )
        ).decodeSettings().first()
        assertTrue(noValidAsr.asrProviders.isEmpty())
        assertNull(noValidAsr.selectedASRProviderId)

        // Selecting a kept provider keeps its selection intact
        val keptSelection = flowOf(
            preferencesOf(
                SettingsStore.TTS_PROVIDERS to ttsRaw,
                SettingsStore.SELECTED_TTS_PROVIDER to keptTtsId.toString(),
                SettingsStore.ASR_PROVIDERS to asrRaw,
                SettingsStore.SELECTED_ASR_PROVIDER to keptAsrId.toString(),
            )
        ).decodeSettings().first()
        assertEquals(keptTtsId, keptSelection.selectedTTSProviderId)
        assertEquals(keptAsrId, keptSelection.selectedASRProviderId)
    }

    @Test
    fun `loadSearchServices drops both retired and unknown types while shifting selected index`() {
        val raw = """[
            {"type":"rikkahub"},
            {"type":"future_search_engine"},
            {"type":"tavily"},
            {"type":"exa"}
        ]"""

        val loaded = loadSearchServices(raw, storedSelected = 3)
        assertEquals(2, loaded.services.size)
        assertTrue(loaded.services[0] is SearchServiceOptions.TavilyOptions)
        assertTrue(loaded.services[1] is SearchServiceOptions.ExaOptions)
        // Two items before index 3 were dropped -> 3 - 2 = 1 (still Exa)
        assertEquals(1, loaded.selected)
    }

    @Test
    fun `corrupted top-level json returns empty safely instead of crashing startup`() {
        val notAnArray = decodePolymorphicListLeniently("""{"type":"openai"}""", ProviderSetting.serializer(), "providers")
        assertFalse(notAnArray.isValidArray)
        assertTrue(notAnArray.items.isEmpty())

        val truncated = decodePolymorphicListLeniently("""[{"type":"openai""", McpServerConfig.serializer(), "mcpServers")
        assertFalse(truncated.isValidArray)
        assertTrue(truncated.items.isEmpty())

        val allUnknownSearch = loadSearchServices("""[{"type":"unknown_a"},{"type":"unknown_b"}]""", storedSelected = 1)
        assertEquals(listOf(SearchServiceOptions.DEFAULT), allUnknownSearch.services)
        assertEquals(0, allUnknownSearch.selected)
    }
}
