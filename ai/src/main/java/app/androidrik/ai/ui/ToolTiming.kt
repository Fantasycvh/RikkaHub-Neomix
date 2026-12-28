package app.androidrik.ai.ui

import kotlinx.serialization.Serializable

/** Monotonic durations only. The local shell stages are included in execution, not added to it. */
@Serializable
data class ToolTiming(
    val preparationMs: Long,
    val queueMs: Long,
    val executionMs: Long,
    val resultMs: Long,
    val shell: ShellTiming? = null,
    val commitWaitMs: Long = 0,
)

@Serializable
data class ShellTiming(
    val snapshotMs: Long,
    val patchMs: Long,
    val bindMs: Long,
    val spawnMs: Long,
    val processMs: Long,
    val drainMs: Long,
)
