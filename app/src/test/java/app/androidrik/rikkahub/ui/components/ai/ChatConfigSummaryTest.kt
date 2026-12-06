package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.ai.core.ReasoningLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatConfigSummaryTest {

    private fun resolve(
        enableWebSearch: Boolean = false,
        builtInSearchEnabled: Boolean = false,
        reasoningSupported: Boolean = true,
        reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
        reasoningPresetName: String? = null,
        reasoningLevelLabel: String? = reasoningLevel.name,
        memoryDisabled: Boolean = false,
        hasMemory: Boolean = true,
        enabledMcpCount: Int = 0,
        maxVisible: Int = 2,
    ): ChatConfigSummary = resolveChatConfigSummaryTokens(
        enableWebSearch = enableWebSearch,
        builtInSearchEnabled = builtInSearchEnabled,
        reasoningSupported = reasoningSupported,
        reasoningLevel = reasoningLevel,
        reasoningPresetName = reasoningPresetName,
        reasoningLevelLabel = reasoningLevelLabel,
        memoryDisabled = memoryDisabled,
        hasMemory = hasMemory,
        enabledMcpCount = enabledMcpCount,
        searchLabel = "搜索",
        incognitoMemoryLabel = "隐身记忆",
        mcpLabel = { "MCP×$it" },
        maxVisible = maxVisible,
    )

    @Test
    fun `empty summary when all options are default`() {
        val summary = resolve()
        assertTrue(summary.isEmpty)
        assertEquals(emptyList<String>(), summary.visibleTokens)
        assertEquals(0, summary.overflowCount)
        assertEquals("", summary.format())
    }

    @Test
    fun `priority keeps search and reasoning ahead of incognito and mcp with overflow count`() {
        val summary = resolve(
            enableWebSearch = true,
            reasoningLevel = ReasoningLevel.HIGH,
            reasoningLevelLabel = "深度",
            memoryDisabled = true,
            enabledMcpCount = 3,
        )
        assertFalse(summary.isEmpty)
        assertEquals(listOf("搜索", "深度"), summary.visibleTokens)
        assertEquals(2, summary.overflowCount)
        assertEquals("搜索 · 深度 +2", summary.format())
    }

    @Test
    fun `reasoning preset overrides level label even when level is auto`() {
        val summary = resolve(
            reasoningLevel = ReasoningLevel.AUTO,
            reasoningPresetName = "深度思考 Pro",
            reasoningLevelLabel = "自动",
            enabledMcpCount = 1,
        )
        assertEquals(listOf("深度思考 Pro", "MCP×1"), summary.visibleTokens)
        assertEquals(0, summary.overflowCount)
        assertEquals("深度思考 Pro · MCP×1", summary.format())
    }

    @Test
    fun `builtInSearch counts as search and unsupported reasoning or disabled memory are omitted`() {
        val summary = resolve(
            enableWebSearch = false,
            builtInSearchEnabled = true,
            reasoningSupported = false,
            reasoningLevel = ReasoningLevel.MAX,
            reasoningPresetName = "Ignored",
            hasMemory = false,
            memoryDisabled = true,
            enabledMcpCount = 2,
        )
        assertEquals(listOf("搜索", "MCP×2"), summary.visibleTokens)
        assertEquals(0, summary.overflowCount)
    }

    @Test
    fun `one overflow item appends plus 1`() {
        val summary = resolve(
            reasoningLevel = ReasoningLevel.MEDIUM,
            reasoningLevelLabel = "适中",
            memoryDisabled = true,
            enabledMcpCount = 1,
        )
        assertEquals(listOf("适中", "隐身记忆"), summary.visibleTokens)
        assertEquals(1, summary.overflowCount)
        assertEquals("适中 · 隐身记忆 +1", summary.format())
    }
}
