package app.androidrik.workspace

import kotlinx.coroutines.asContextElement

/** One invocation only. No paths, arguments or output. Propagates across the IO dispatcher. */
class WorkspaceCommandTrace {
    enum class Stage { SNAPSHOT, PATCH, BIND, SPAWN, PROCESS, DRAIN }

    private val nanos = LongArray(Stage.entries.size)
    fun contextElement() = active.asContextElement(this)

    @Synchronized
    fun nanos(stage: Stage): Long = nanos[stage.ordinal]

    @Synchronized
    private fun record(stage: Stage, duration: Long) {
        nanos[stage.ordinal] += duration
    }

    internal companion object {
        private val active = ThreadLocal<WorkspaceCommandTrace?>()

        fun <T> measure(stage: Stage, block: () -> T): T {
            val trace = active.get() ?: return block()
            val start = System.nanoTime()
            return try {
                block()
            } finally {
                trace.record(stage, System.nanoTime() - start)
            }
        }
    }
}
