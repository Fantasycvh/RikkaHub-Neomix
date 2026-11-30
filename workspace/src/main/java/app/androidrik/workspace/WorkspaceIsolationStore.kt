package app.androidrik.workspace

import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class IsolatedWorkspaceTask(
    val id: String,
    val parentWorkspaceId: String,
    val parentRoot: String,
    val name: String,
    val createdAt: Long,
    val state: String = ACTIVE,
    val mounts: List<IsolatedWorkspaceMount> = emptyList(),
    val initialBytes: Long = 0,
) {
    companion object {
        const val ACTIVE = "active"
        const val MERGED = "merged"
        const val RECOVERY_REQUIRED = "recovery_required"
        const val INITIALIZING = "initializing"
    }
}

@Serializable
data class IsolatedWorkspaceMount(val directory: String, val target: String, val writable: Boolean, val inputSource: String? = null)

@Serializable
data class WorkspaceFileVersion(val kind: String, val sha256: String = "", val executable: Boolean = false)

@Serializable
data class WorkspaceTaskChange(val path: String, val before: WorkspaceFileVersion?, val after: WorkspaceFileVersion?)

data class WorkspaceTaskMergeResult(val applied: Int, val conflicts: List<String>)

/**
 * Independent copies of files, Rootfs and user-space mounts. No hard links or shared Git metadata.
 * This isolates normal filesystem writes, not hostile processes escaping PRoot via host paths.
 */
class WorkspaceIsolationStore(
    private val baseDir: File,
    private val maxTaskBytes: Long = 1024L * 1024 * 1024,
    private val maxTotalBytes: Long = 3L * 1024 * 1024 * 1024,
    private val maxTasks: Int = 4,
    private val maxEntries: Int = 100_000,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val activity = Any()
    private val running = mutableMapOf<String, Int>()
    private val exclusive = mutableSetOf<String>()
    private val creating = mutableMapOf<String, Long>()
    private val inputLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    internal var beforePublishForTest: (String) -> Unit = {}

    /** A process owns this lease until it actually exits, including terminal/background processes. */
    fun acquireExecution(root: String): AutoCloseable {
        synchronized(activity) {
            check(root !in exclusive) { "Workspace is being copied or merged; retry when it finishes" }
            if (isTaskRoot(root)) check(task(root)?.state == IsolatedWorkspaceTask.ACTIVE) {
                "Isolated task is missing, already merged, or requires recovery"
            }
            running[root] = (running[root] ?: 0) + 1
        }
        return once {
            synchronized(activity) {
                val count = (running[root] ?: 1) - 1
                if (count == 0) running.remove(root) else running[root] = count
            }
        }
    }

    private fun quiet(roots: List<String>): AutoCloseable {
        synchronized(activity) {
            check(roots.none { it in exclusive || (running[it] ?: 0) != 0 }) {
                "Workspace is busy. Stop its shell/background jobs and close its terminals before copying, merging or discarding."
            }
            exclusive.addAll(roots)
        }
        return once { synchronized(activity) { exclusive.removeAll(roots.toSet()) } }
    }

    fun <T> withIdleWorkspace(root: String, block: () -> T): T = quiet(listOf(root)).use { block() }

    fun list(parentRoot: String): List<IsolatedWorkspaceTask> =
        baseDir.listFiles().orEmpty().filter { isTaskRoot(it.name) && !Files.isSymbolicLink(it.toPath()) }
            .mapNotNull { task(it.name) }.filter { it.parentRoot == parentRoot }.sortedByDescending { it.createdAt }

    fun task(id: String): IsolatedWorkspaceTask? {
        if (!isTaskRoot(id)) return null
        val metadata = File(directory(id), METADATA)
        if (!metadata.isFile) return null
        return json.decodeFromString<IsolatedWorkspaceTask>(metadata.readText()).also {
            require(it.id == id && !isTaskRoot(it.parentRoot) && ROOT.matches(it.parentRoot)) { "Invalid isolated task metadata" }
        }
    }

    fun mounts(id: String): List<WorkspaceBindMount> = requireTask(id).mounts.map { mount ->
        require(mount.directory.matches(Regex("mounts/[0-9]+"))) { "Invalid isolated mount" }
        WorkspaceBindMount(File(directory(id), mount.directory), mount.target, writable = mount.writable)
    }

    fun create(
        parentWorkspaceId: String,
        parentRoot: String,
        name: String,
        mounts: List<WorkspaceBindMount>,
    ): IsolatedWorkspaceTask {
        require(ROOT.matches(parentRoot) && !isTaskRoot(parentRoot)) { "Nested isolated tasks are not supported" }
        require(name.isNotBlank() && name.length <= 120) { "Task name must contain 1-120 characters" }
        val source = directory(parentRoot)
        val id = "isolated-${UUID.randomUUID()}"
        val target = directory(id)
        quiet(listOf(parentRoot)).use {
            prepareRootfsBindTargets(File(source, "linux"),
                listOf(WorkspaceManager.ROOTFS_WORKSPACE_DIR) + mounts.map { it.target } + WorkspaceManager.KERNEL_FS_MOUNTS)
            val initial = scan(File(source, "files"))
            val required = 2 * treeBytes(File(source, "files"), filesOnly = true) + treeBytes(File(source, "linux")) + mounts.sumOf { treeBytes(it.source) }
            require(required <= maxTaskBytes) { "Isolated task exceeds the storage limit ($maxTaskBytes bytes)" }
            synchronized(activity) {
                val existing = baseDir.listFiles().orEmpty().filter { isTaskRoot(it.name) }
                check(existing.size + creating.keys.count { !directory(it).exists() } < maxTasks) { "Too many isolated tasks; discard a completed task first" }
                // Initial-copy reservations only. Do not scan running tasks under the admission monitor.
                val used = existing.filter { it.name !in creating }.sumOf { task(it.name)?.initialBytes ?: 0 } + creating.values.sum()
                check(used <= maxTotalBytes - required) { "Isolated task storage is full; discard a completed task first" }
                creating[id] = required
            }
            try {
                check(target.mkdir()) { "Could not create isolated task" }
                writeJson(File(target, METADATA), IsolatedWorkspaceTask(id, parentWorkspaceId, parentRoot,
                    name.trim(), System.currentTimeMillis(), state = IsolatedWorkspaceTask.INITIALIZING, initialBytes = required))
                var copied = 0L
                fun account(bytes: Int) {
                    interrupted()
                    copied += bytes
                    require(copied <= required && copied <= maxTaskBytes) { "Workspace changed during copy; retry" }
                }
                copyTree(File(source, "files"), File(target, BASELINE), filesOnly = true, account = ::account)
                copyTree(File(target, BASELINE), File(target, "files"), filesOnly = true, account = ::account)
                copyTree(File(source, "linux"), File(target, "linux"), filesOnly = false, account = ::account)
                val copiedMounts = mounts.mapIndexed { index, mount ->
                    val relative = "mounts/$index"
                    copyTree(mount.source, File(target, relative), filesOnly = false, account = ::account)
                    IsolatedWorkspaceMount(relative, mount.target, mount.writable,
                        mount.source.absolutePath.takeIf { mount.target in setOf("/upload", "/tool_outputs") })
                }
                File(target, "tmp").mkdirs()
                check(scan(File(source, "files")) == initial && scan(File(target, BASELINE)) == initial) {
                    "Workspace changed during copy; retry"
                }
                val task = IsolatedWorkspaceTask(id, parentWorkspaceId, parentRoot, name.trim(), System.currentTimeMillis(), mounts = copiedMounts, initialBytes = required)
                writeJson(File(target, BASELINE_INDEX), initial)
                writeJson(File(target, METADATA), task)
                return task
            } catch (error: Throwable) {
                runCatching { deleteTree(target) }.onFailure(error::addSuppressed)
                throw error
            } finally {
                synchronized(activity) { creating.remove(id) }
            }
        }
    }

    /** New immutable uploads/tool spill files stay readable; never overwrite a task's private copy. */
    fun refreshInputs(id: String) = synchronized(inputLocks.getOrPut(id) { Any() }) {
        val task = requireTask(id)
        for (mount in task.mounts.filter { it.inputSource != null }) {
            val source = File(checkNotNull(mount.inputSource))
            val target = File(directory(id), mount.directory)
            if (!source.isDirectory) continue
            var entries = 0
            var copied = 0L
            Files.walk(source.toPath()).use { paths -> paths.forEach { path ->
                interrupted()
                require(++entries <= maxEntries) { "Too many task input files" }
                if (Files.isSymbolicLink(path)) return@forEach
                val relative = source.toPath().relativize(path).toString().replace('\\', '/')
                if (relative.isBlank() || reserved(relative)) return@forEach
                val destination = try { safe(target, relative) } catch (_: IllegalArgumentException) { return@forEach }
                if (Files.exists(destination.toPath(), NOFOLLOW_LINKS)) return@forEach
                if (Files.isDirectory(path, NOFOLLOW_LINKS)) { destination.mkdirs(); return@forEach }
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return@forEach
                destination.parentFile!!.mkdirs()
                val temporary = File.createTempFile(".input-", ".tmp", destination.parentFile)
                try {
                    Files.newInputStream(path).use { input -> temporary.outputStream().use { output ->
                        val bytes = ByteArray(64 * 1024)
                        while (true) {
                            interrupted()
                            val count = input.read(bytes)
                            if (count < 0) break
                            copied = Math.addExact(copied, count.toLong())
                            require(copied <= maxTaskBytes) { "New task inputs exceed the copy limit" }
                            output.write(bytes, 0, count)
                        }
                    } }
                    try { Files.createLink(destination.toPath(), temporary.toPath()) }
                    catch (_: java.nio.file.FileAlreadyExistsException) { /* private edits win */ }
                } finally { temporary.delete() }
            } }
        }
    }

    fun diff(id: String): List<WorkspaceTaskChange> {
        requireTask(id)
        check(File(directory(id), BASELINE_INDEX).isFile) { "Task initialization was interrupted; discard it and create a new task" }
        val before = baseline(id)
        val after = scan(File(directory(id), "files"))
        return (before.keys + after.keys).sorted().mapNotNull { path ->
            if (before[path] == after[path]) null else WorkspaceTaskChange(path, before[path], after[path])
        }
    }

    fun text(id: String, path: String, before: Boolean): String? {
        requireTask(id)
        val file = safe(File(directory(id), if (before) BASELINE else "files"), path)
        if (!file.isFile || file.length() > 64 * 1024) return null
        val text = file.readText()
        return text.takeUnless { '\u0000' in it || '\uFFFD' in it }
    }

    /** Heavy task-file copying happens before the caller takes the parent's write lock. */
    inner class MergePlan internal constructor(
        val task: IsolatedWorkspaceTask,
        val changes: List<WorkspaceTaskChange>,
        internal val staged: File,
        private val lease: AutoCloseable,
    ) : AutoCloseable {
        override fun close() {
            try { deleteTree(staged) } finally { lease.close() }
        }
    }

    fun prepareMerge(id: String): MergePlan {
        val task = requireTask(id)
        check(task.state == IsolatedWorkspaceTask.ACTIVE) { "Task cannot be merged in state ${task.state}" }
        val lease = quiet(listOf(id))
        val staged = File(directory(id), ".merge-${UUID.randomUUID()}")
        try {
            val changes = diff(id)
            for (change in changes.filter { it.after?.kind == FILE }) {
                val source = safe(File(directory(id), "files"), change.path)
                val destination = safe(staged, change.path)
                destination.parentFile!!.mkdirs()
                Files.copy(source.toPath(), destination.toPath(), COPY_ATTRIBUTES)
                check(version(destination) == change.after) { "Task changed while preparing merge: ${change.path}" }
            }
            return MergePlan(task, changes, staged, lease)
        } catch (error: Throwable) {
            runCatching { deleteTree(staged) }.onFailure(error::addSuppressed)
            lease.close()
            throw error
        }
    }

    /** Caller holds the parent's file coordinator. Conflicts never apply a partial patch. */
    fun commitMerge(plan: MergePlan): WorkspaceTaskMergeResult = quiet(listOf(plan.task.parentRoot)).use {
        val target = File(directory(plan.task.parentRoot), "files")
        val conflicts = plan.changes.filter { change ->
            val current = version(safe(target, change.path))
            current != change.before && current != change.after
        }.mapTo(mutableSetOf()) { it.path }
        // An unexpected child must not be silently removed with a directory.
        val removed = plan.changes.filter { it.before?.kind == DIRECTORY && it.after?.kind != DIRECTORY }
        for (change in removed) {
            val folder = safe(target, change.path)
            if (folder.isDirectory) Files.walk(folder.toPath()).use { entries ->
                entries.filter { it != folder.toPath() }.forEach { child ->
                    val path = target.toPath().relativize(child).toString().replace('\\', '/')
                    if (plan.changes.none { it.path == path && it.after == null }) conflicts += path
                }
            }
        }
        if (conflicts.isNotEmpty()) return@use WorkspaceTaskMergeResult(0, conflicts.sorted())
        val effective = plan.changes.filter { version(safe(target, it.path)) != it.after }
        // A durable journal remains after process death. Recovery never blindly overwrites newer files.
        writeJson(File(directory(plan.task.id), JOURNAL), effective)
        writeJson(File(directory(plan.task.id), METADATA), plan.task.copy(state = IsolatedWorkspaceTask.RECOVERY_REQUIRED))
        try {
            apply(target, effective, plan.staged)
            writeJson(File(directory(plan.task.id), METADATA), plan.task.copy(state = IsolatedWorkspaceTask.MERGED))
            File(directory(plan.task.id), JOURNAL).delete()
        } catch (error: Throwable) {
            val wasInterrupted = Thread.interrupted()
            try {
                apply(target, effective.map { WorkspaceTaskChange(it.path, it.after, it.before) }, File(directory(plan.task.id), BASELINE))
                writeJson(File(directory(plan.task.id), METADATA), plan.task)
                File(directory(plan.task.id), JOURNAL).delete()
            } catch (rollback: Throwable) { error.addSuppressed(rollback) }
            finally { if (wasInterrupted) Thread.currentThread().interrupt() }
            throw error
        }
        WorkspaceTaskMergeResult(effective.size, emptyList())
    }

    fun recover(id: String): WorkspaceTaskMergeResult {
        val task = requireTask(id)
        check(task.state == IsolatedWorkspaceTask.RECOVERY_REQUIRED) { "Task does not require recovery" }
        return quiet(listOf(id, task.parentRoot)).use {
            val changes = json.decodeFromString<List<WorkspaceTaskChange>>(File(directory(id), JOURNAL).readText())
            val target = File(directory(task.parentRoot), "files")
            val conflicts = changes.filter {
                val current = version(safe(target, it.path))
                current != null && current != it.before && current != it.after
            }.mapTo(mutableSetOf()) { it.path }
            val reverse = changes.map { WorkspaceTaskChange(it.path, it.after, it.before) }
            for (change in reverse.filter { it.before?.kind == DIRECTORY && it.after?.kind != DIRECTORY }) {
                val folder = safe(target, change.path)
                if (folder.isDirectory) Files.walk(folder.toPath()).use { paths -> paths.filter { it != folder.toPath() }.forEach { child ->
                    val path = target.toPath().relativize(child).toString().replace('\\', '/')
                    if (reverse.none { it.path == path && it.after == null }) conflicts += path
                } }
            }
            if (conflicts.isNotEmpty()) return@use WorkspaceTaskMergeResult(0, conflicts.sorted())
            apply(target, reverse, File(directory(id), BASELINE))
            writeJson(File(directory(id), METADATA), task.copy(state = IsolatedWorkspaceTask.ACTIVE))
            File(directory(id), JOURNAL).delete()
            WorkspaceTaskMergeResult(changes.size, emptyList())
        }
    }

    fun discard(id: String) {
        synchronized(activity) { check(id !in creating) { "Task is still being created; wait for it to finish" } }
        requireTask(id).also { check(it.state != IsolatedWorkspaceTask.RECOVERY_REQUIRED) { "Recover the interrupted merge before discarding its baseline" } }
        quiet(listOf(id)).use { deleteTree(directory(id)); inputLocks.remove(id) }
    }

    private fun apply(target: File, changes: List<WorkspaceTaskChange>, content: File) {
        // Remove obsolete files and empty directories, deepest first. Never recursively delete user data.
        changes.filter { it.after == null || it.before?.kind != it.after.kind }
            .sortedByDescending { it.path.count { ch -> ch == '/' } }.forEach {
                val file = safe(target, it.path)
                if (Files.exists(file.toPath(), NOFOLLOW_LINKS)) Files.delete(file.toPath())
            }
        changes.filter { it.after?.kind == DIRECTORY }.sortedBy { it.path.count { ch -> ch == '/' } }.forEach {
            safe(target, it.path).mkdirs()
        }
        for (change in changes.filter { it.after?.kind == FILE }) {
            interrupted()
            val file = safe(target, change.path)
            file.parentFile!!.mkdirs()
            val temporary = File.createTempFile(".isolation-", ".tmp", file.parentFile)
            try {
                Files.copy(safe(content, change.path).toPath(), temporary.toPath(), REPLACE_EXISTING, COPY_ATTRIBUTES)
                beforePublishForTest(change.path)
                Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { temporary.delete() }
        }
    }

    private fun baseline(id: String): Map<String, WorkspaceFileVersion> =
        json.decodeFromString(File(directory(id), BASELINE_INDEX).readText())

    private fun scan(root: File): Map<String, WorkspaceFileVersion> {
        val result = sortedMapOf<String, WorkspaceFileVersion>()
        if (!root.exists()) return result
        Files.walk(root.toPath()).use { paths ->
            paths.filter { it != root.toPath() }.forEach { path ->
                val relative = root.toPath().relativize(path).toString().replace('\\', '/')
                if (reserved(relative)) return@forEach
                require(result.size < maxEntries) { "Too many files for an isolated task" }
                result[relative] = checkNotNull(version(path.toFile()))
            }
        }
        return result
    }

    private fun version(file: File): WorkspaceFileVersion? {
        interrupted()
        require(!Files.isSymbolicLink(file.toPath())) { "Symlinks are not supported in task working files: ${file.name}" }
        if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) return null
        if (file.isDirectory) return WorkspaceFileVersion(DIRECTORY)
        require(file.isFile) { "Unsupported task file: ${file.name}" }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val bytes = ByteArray(64 * 1024)
            while (true) {
                interrupted()
                val count = input.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        return WorkspaceFileVersion(FILE, digest.digest().joinToString("") { "%02x".format(it) }, file.canExecute())
    }

    private fun treeBytes(root: File, filesOnly: Boolean = false): Long {
        if (!Files.exists(root.toPath(), NOFOLLOW_LINKS)) return 0
        var bytes = 0L
        var entries = 0
        Files.walk(root.toPath()).use { paths -> paths.forEach {
            interrupted()
            if (filesOnly && reserved(root.toPath().relativize(it).toString().replace('\\', '/'))) return@forEach
            check(++entries <= maxEntries) { "Too many files for an isolated task" }
            if (Files.isRegularFile(it, NOFOLLOW_LINKS)) bytes = Math.addExact(bytes, Files.size(it))
        } }
        return bytes
    }

    private fun copyTree(source: File, target: File, filesOnly: Boolean, account: (Int) -> Unit) {
        target.mkdirs()
        if (!source.exists()) return
        Files.walk(source.toPath()).use { paths -> paths.forEach { path ->
            interrupted()
            val relative = source.toPath().relativize(path).toString().replace('\\', '/')
            if (filesOnly && reserved(relative)) return@forEach
            val destination = File(target, relative)
            when {
                Files.isSymbolicLink(path) -> {
                    require(!filesOnly) { "Symlinks are not supported in task working files: $relative" }
                    destination.parentFile!!.mkdirs()
                    Files.createSymbolicLink(destination.toPath(), Files.readSymbolicLink(path))
                }
                Files.isDirectory(path, NOFOLLOW_LINKS) -> destination.mkdirs()
                Files.isRegularFile(path, NOFOLLOW_LINKS) -> {
                    destination.parentFile!!.mkdirs()
                    Files.newInputStream(path).use { input -> destination.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            account(count)
                            output.write(buffer, 0, count)
                        }
                    } }
                    destination.setExecutable(path.toFile().canExecute(), false)
                    try { Files.setPosixFilePermissions(destination.toPath(), Files.getPosixFilePermissions(path, NOFOLLOW_LINKS)) }
                    catch (_: UnsupportedOperationException) { /* Windows test host */ }
                }
                else -> error("Unsupported file in isolated environment: $relative")
            }
        } }
    }

    private fun safe(root: File, relative: String): File {
        require(relative.isNotBlank() && !relative.startsWith('/') && '\\' !in relative &&
            relative.split('/').none { it == ".." || it == "." || it.isEmpty() } && !reserved(relative)) { "Invalid task file path" }
        var file = root
        for (segment in relative.split('/')) {
            file = File(file, segment)
            require(!Files.isSymbolicLink(file.toPath())) { "Symlink in task path: $relative" }
        }
        return file
    }

    private fun directory(root: String): File {
        require(ROOT.matches(root) && root != "." && root != "..") { "Invalid workspace root" }
        val directory = File(baseDir, root)
        require(!Files.isSymbolicLink(directory.toPath()) && directory.canonicalFile.parentFile == baseDir.canonicalFile) { "Workspace root escapes storage" }
        return directory
    }

    private fun requireTask(id: String) = task(id) ?: error("Isolated task not found: $id")
    private fun reserved(path: String) = path.split('/').any { it == ".git" || it == ".tasks" }
    private fun interrupted() { if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Workspace operation interrupted") }
    private fun once(block: () -> Unit): AutoCloseable {
        val closed = AtomicBoolean()
        return AutoCloseable { if (closed.compareAndSet(false, true)) block() }
    }
    private inline fun <reified T> writeJson(file: File, value: T) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(json.encodeToString(value))
        Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }
    private fun deleteTree(root: File) {
        val path = root.toPath()
        if (!Files.exists(path, NOFOLLOW_LINKS)) return
        if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
            // PRoot may leave mode-000 bind placeholders after a terminal is killed. A guest
            // can also chmod its own directories. Make this private directory traversable
            // before opening it, without following symlinks into the parent or other mounts.
            makeOwnedDirectoryAccessible(root)
            val children = Files.newDirectoryStream(path).use { it.toList() }
            // Keep the descriptor available for a retry if deleting a child fails.
            children.sortedBy { if (it.fileName.toString() == METADATA) 1 else 0 }
                .forEach { deleteTree(it.toFile()) }
        }
        Files.delete(path)
    }

    companion object {
        private const val METADATA = ".isolation.json"
        private const val BASELINE = ".baseline"
        private const val BASELINE_INDEX = ".baseline.json"
        private const val JOURNAL = ".merge-journal.json"
        private const val FILE = "file"
        private const val DIRECTORY = "directory"
        private val ROOT = Regex("[A-Za-z0-9._-]+")
        fun isTaskRoot(root: String): Boolean = root.matches(Regex("isolated-[0-9a-f-]{36}"))
    }
}
