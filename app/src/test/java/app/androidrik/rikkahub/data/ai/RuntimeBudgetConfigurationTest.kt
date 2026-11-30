package app.androidrik.rikkahub.data.ai

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseEntity
import app.androidrik.rikkahub.data.sync.BackupCategory
import app.androidrik.rikkahub.data.sync.BackupContentFilter
import app.androidrik.rikkahub.data.sync.BackupScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class RuntimeBudgetConfigurationTest {
    @Test fun `defaults and changed budgets survive preferences and scoped backup`() = runBlocking {
        val defaults = flowOf(emptyPreferences()).decodeSettings().first()
        assertEquals(ToolContextBudgetSettings(), defaults.toolContextBudget)
        assertEquals(MemoryConsolidationBudget(), defaults.memoryConsolidationBudget)
        val settings = Settings(toolContextBudget = ToolContextBudgetSettings(ToolContextPreset.DETAILED, 12000),
            memoryConsolidationBudget = MemoryConsolidationBudget(autoMaxSteps = 8, transcriptTokens = 16000,
                autoMinIntervalHours = 24, filePageSize = 20))
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, settings)
        val restored = flowOf(preferences).decodeSettings().first()
        assertEquals(settings.toolContextBudget, restored.toolContextBudget)
        assertEquals(settings.memoryConsolidationBudget, restored.memoryConsolidationBudget)
        val json = Json.encodeToString(settings)
        val imported = Json.decodeFromString<Settings>(json)
        assertEquals(settings.memoryConsolidationBudget, imported.memoryConsolidationBudget)
        assertEquals(settings.toolContextBudget, imported.toolContextBudget)
        assertEquals(BackupCategory.TOOLS, BackupContentFilter.categoryOfSettingKey("toolContextBudget"))
        assertEquals(BackupCategory.MEMORY, BackupContentFilter.categoryOfSettingKey("memoryConsolidationBudget"))
        val filtered = BackupContentFilter.filterSettingsJson(Json.parseToJsonElement(json).jsonObject,
            BackupScope(excluded = setOf(BackupCategory.TOOLS, BackupCategory.MEMORY)))
        assertFalse(filtered.containsKey("toolContextBudget"))
        assertFalse(filtered.containsKey("memoryConsolidationBudget"))
    }

    @Test fun `presets keep thresholds ordered and change all output tiers`() {
        for (preset in ToolContextPreset.entries) {
            val p = preset.policy
            assertTrue(p.midRatio < p.highRatio && p.highRatio < p.offloadRatio && p.offloadRatio < p.hardRatio)
            assertEquals(p.baseChars, toolOutputBudgetFor(0, 10000, p))
            assertEquals(p.midChars, toolOutputBudgetFor((p.midRatio * 10000).toInt() + 1, 10000, p))
            assertEquals(p.minChars, toolOutputBudgetFor(9500, 10000, p))
        }
        assertEquals(32768, toolOutputBudgetFor(640, 1000))
        assertEquals(16384, toolOutputBudgetFor(650, 1000))
        assertEquals(8192, toolOutputBudgetFor(800, 1000))
    }

    @Test fun `tool batch preserves reply reserve while sharing the remaining capacity`() {
        val batch = ToolOutputBatchBudget(20000, 12000, 2, reserveTokens = 4000)
        assertEquals(8000, batch.reserve("first").budgetChars)
        assertEquals(8000, batch.reserve("second").budgetChars)
        val exhausted = ToolOutputBatchBudget(4000, 1000, 1, reserveTokens = 4000)
        assertEquals(0, exhausted.reserve("none").budgetChars)
    }

    @Test fun `search exemption uses the selected base tier rather than the old fixed size`() {
        val tool = UIMessagePart.Tool(toolCallId = "search", toolName = "search_web", input = "{}")
        val output = listOf(UIMessagePart.Text("distinct-result-".repeat(5000)))
        val shrunk = ToolOutputCompressor.compressSuccess(null, tool, output, 32768,
            globalCapChars = 32768, workspaceBound = false, hasShellAccess = false, baseCapChars = 65536)
        assertFalse(shrunk.complete)
        val base = ToolOutputCompressor.compressSuccess(null, tool, output, 16384,
            globalCapChars = 16384, workspaceBound = false, hasShellAccess = false, baseCapChars = 16384)
        assertTrue(base.complete)
    }

    @Test fun `manual memory budget follows configured proportion transcript and ceiling`() {
        val config = MemoryConsolidationBudget(transcriptTokens = 10000, manualInputPercent = 50,
            manualMaxWindowTokens = 100000)
        assertEquals(36000, manualLibraryBudget(200000, config))
        assertEquals(11000, manualLibraryBudget(50000, config))
        assertEquals(0L, MemoryConsolidationBudget(autoMinIntervalHours = 0).autoMinIntervalMillis)
        assertEquals(604800000L, MemoryConsolidationBudget(autoMinIntervalHours = Int.MAX_VALUE).autoMinIntervalMillis)
    }

    @Test fun `index-affecting fields are distinct from import and transport settings`() {
        val kb = KnowledgeBaseEntity("kb")
        assertFalse(kb.hasSameEmbeddingConfiguration(kb.copy(chunkSize = 1024)))
        assertFalse(kb.hasSameEmbeddingConfiguration(kb.copy(chunkOverlap = 0)))
        assertTrue(kb.hasSameEmbeddingConfiguration(kb.copy(embeddingBatchSize = 1, importMaxChars = 2000000)))
        val normalized = kb.copy(chunkSize = -1, chunkOverlap = Int.MAX_VALUE, embeddingBatchSize = 0).normalizedIndexing()
        assertEquals(64, normalized.chunkSize)
        assertEquals(32, normalized.chunkOverlap)
        assertEquals(1, normalized.embeddingBatchSize)
    }
}
