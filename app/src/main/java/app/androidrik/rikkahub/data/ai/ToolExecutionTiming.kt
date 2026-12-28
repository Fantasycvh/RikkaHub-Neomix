package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.ui.ShellTiming
import app.androidrik.ai.ui.ToolTiming
import app.androidrik.workspace.WorkspaceCommandTrace
import app.androidrik.workspace.WorkspaceCommandTrace.Stage
import kotlinx.coroutines.withContext

/** All marks use one monotonic timebase. Approval, provider time and user think time precede the batch. */
internal class ToolExecutionTiming(
    private val batchStart: Long,
    private val preparationStart: Long,
    private val ready: Long,
    private val now: () -> Long = System::nanoTime,
) {
    val start = now()
    private var returned: Long? = null
    private var trace: WorkspaceCommandTrace? = null

    suspend fun <T> invoke(localTrace: Boolean, block: suspend () -> T): T = try {
        if (localTrace) {
            val command = WorkspaceCommandTrace()
            trace = command
            withContext(command.contextElement()) { block() }
        } else {
            block()
        }
    } finally {
        returned = now()
    }

    fun finish(): ToolTiming {
        val end = now()
        val shell = trace?.takeIf { it.nanos(Stage.SPAWN) > 0 }?.let {
            ShellTiming(
                snapshotMs = it.nanos(Stage.SNAPSHOT).ms(),
                patchMs = it.nanos(Stage.PATCH).ms(),
                bindMs = it.nanos(Stage.BIND).ms(),
                spawnMs = it.nanos(Stage.SPAWN).ms(),
                processMs = it.nanos(Stage.PROCESS).ms(),
                drainMs = it.nanos(Stage.DRAIN).ms(),
            )
        }
        return ToolTiming(
            preparationMs = (ready - preparationStart).ms(),
            queueMs = (preparationStart - batchStart + start - ready).ms(),
            executionMs = (end - start).ms(),
            resultMs = (end - (returned ?: end)).ms(),
            shell = shell,
        )
    }

    private fun Long.ms() = coerceAtLeast(0) / 1_000_000
}
