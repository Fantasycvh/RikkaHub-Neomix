package app.androidrik.rikkahub.data.model

import kotlinx.serialization.Serializable

/** Conversation image-tool limits. Pending or unknown submissions also reserve a generation slot. */
@Serializable
data class ImageToolSettings(
    val maxImagesPerCall: Int = 4,
    val maxGenerationsPerTurn: Int = 2,
    val maxAttemptsPerTurn: Int = 6,
    val timeoutSeconds: Int = 180,
) {
    val effectiveMaxImages: Int get() = maxImagesPerCall.coerceIn(1, 4)
    val effectiveMaxGenerations: Int get() = maxGenerationsPerTurn.coerceIn(1, 20)
    val effectiveMaxAttempts: Int get() = maxAttemptsPerTurn.coerceIn(1, 60).coerceAtLeast(effectiveMaxGenerations)
    val timeoutMillis: Long get() = timeoutSeconds.coerceIn(15, 600) * 1000L
}
