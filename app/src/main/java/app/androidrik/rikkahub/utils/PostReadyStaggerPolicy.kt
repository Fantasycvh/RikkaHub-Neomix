package app.androidrik.rikkahub.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val POST_READY_PRELOAD_DELAY_MS = 1_500L
internal const val POST_READY_MAINTENANCE_DELAY_MS = 3_000L

/**
 * Staggers non-first-frame `postReadyInit` work into two tiers after `StartupState.Ready`:
 * preload work (warmups/metadata) runs first, followed by disk housekeeping and legacy migrations.
 * Errors from individual tasks are reported via [onError] so one failure never blocks subsequent work.
 */
internal fun schedulePostReadyStaggered(
    scope: CoroutineScope,
    preloadDelayMs: Long = POST_READY_PRELOAD_DELAY_MS,
    maintenanceDelayMs: Long = POST_READY_MAINTENANCE_DELAY_MS,
    preloadTasks: List<Pair<String, () -> Unit>>,
    maintenanceTasks: List<Pair<String, () -> Unit>>,
    onError: (String, Throwable) -> Unit = { _, _ -> },
): Job = scope.launch {
    val firstDelay = preloadDelayMs.coerceAtLeast(0L)
    val secondDelay = (maintenanceDelayMs - firstDelay).coerceAtLeast(0L)
    if (firstDelay > 0L) delay(firstDelay)
    for ((name, action) in preloadTasks) {
        runCatching { action() }.onFailure { onError(name, it) }
    }
    if (secondDelay > 0L) delay(secondDelay)
    for ((name, action) in maintenanceTasks) {
        runCatching { action() }.onFailure { onError(name, it) }
    }
}
