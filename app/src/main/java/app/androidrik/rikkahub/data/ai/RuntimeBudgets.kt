package app.androidrik.rikkahub.data.ai

import kotlinx.serialization.Serializable

data class ToolContextPolicy(
    val baseChars: Int, val midChars: Int, val minChars: Int,
    val midRatio: Float, val highRatio: Float,
    val offloadRatio: Float, val hardRatio: Float,
    val previewChars: Int, val keepRecent: Int,
)

@Serializable
enum class ToolContextPreset(val policy: ToolContextPolicy) {
    ECONOMICAL(ToolContextPolicy(16384, 8192, 4096, .55f, .70f, .75f, .85f, 1024, 4)),
    BALANCED(ToolContextPolicy(32768, 16384, 8192, .65f, .80f, .85f, .90f, 2048, 4)),
    DETAILED(ToolContextPolicy(65536, 32768, 16384, .70f, .85f, .90f, .95f, 4096, 6)),
}

@Serializable
data class ToolContextBudgetSettings(
    val preset: ToolContextPreset = ToolContextPreset.BALANCED,
    val replyReserveTokens: Int = 4000,
) {
    val policy: ToolContextPolicy get() = preset.policy
    val effectiveReplyReserve: Int get() = replyReserveTokens.coerceIn(512, 64000)
}

@Serializable
data class MemoryConsolidationBudget(
    val autoMaxSteps: Int = 16,
    val manualMaxSteps: Int = 32,
    val transcriptTokens: Int = 6000,
    val libraryTokens: Int = 4000,
    val manualInputPercent: Int = 60,
    val manualMaxWindowTokens: Int = 512000,
    val autoMinIntervalHours: Int = 6,
    val filePageSize: Int = 12,
    val fileMaxProposals: Int = 12,
) {
    val effectiveAutoSteps: Int get() = autoMaxSteps.coerceIn(1, 128)
    val effectiveManualSteps: Int get() = manualMaxSteps.coerceIn(1, 256)
    val effectiveTranscriptTokens: Int get() = transcriptTokens.coerceIn(512, 128000)
    val effectiveLibraryTokens: Int get() = libraryTokens.coerceIn(512, 128000)
    val effectiveManualInputPercent: Int get() = manualInputPercent.coerceIn(10, 90)
    val effectiveManualMaxWindow: Int get() = manualMaxWindowTokens.coerceIn(4000, 2000000)
    val autoMinIntervalMillis: Long get() = autoMinIntervalHours.coerceIn(0, 168) * 3600000L
    val effectiveFilePageSize: Int get() = filePageSize.coerceIn(1, 100)
    val effectiveFileMaxProposals: Int get() = fileMaxProposals.coerceIn(1, 100)
}
