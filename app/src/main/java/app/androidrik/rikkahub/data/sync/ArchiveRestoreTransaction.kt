package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.files.FileRefBackfillPending
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Only used under DataOperationLock. The database marker lives in a private directory until
 * settings commit. The same DataStore edit writes the restore ID, so boot can distinguish a
 * crash after that edit from an aborted restore without opening the live database.
 */
internal class ArchiveRestoreTransaction private constructor(
    private val root: File,
    val directory: File,
) {
    val id = directory.name
    val incoming = directory.resolve("incoming")
    private val plan = directory.resolve("plan.json")
    private val committed = directory.resolve("committed")
    private val previous = directory.resolve("previous")
    private val replacement = directory.resolve("replace")
    private var accepted = false

    @Serializable
    private data class Entry(val path: String, val existed: Boolean)

    private fun live(path: String): File {
        val target = root.resolve(path)
        require(target.canonicalFile == target && target.toPath().startsWith(root.toPath())) {
            "Invalid restore path"
        }
        return target
    }

    private fun checkPendingOwner() {
        val marker = PendingRestoreStore.pendingMarker(root) ?: return
        check(replacement.isFile && replacement.readText() == marker) { "Another restore is pending" }
    }

    private fun publishFiles() {
        checkPendingOwner()
        val entries = incoming.walkTopDown().onFail { _, error -> throw error }.filter { it.isFile }.map {
            val path = it.relativeTo(incoming).path
            val target = live(path)
            require(!target.exists() || target.isFile) { "Restore destination is not a file" }
            Entry(path, target.exists())
        }.toList()
        writeAtomically(plan, Json.encodeToString(entries))
        for (entry in entries) {
            val target = live(entry.path)
            if (entry.existed) move(target, previous.resolve(entry.path))
            move(incoming.resolve(entry.path), target)
        }
    }

    /** A failed write rolls back only this attempt. Publication after commit is retryable on boot. */
    suspend fun commit(writeSettings: (suspend (String) -> Unit)?) = withContext(NonCancellable) {
        publishFiles()
        if (writeSettings == null) writeAtomically(committed, id) else writeSettings(id)
        accepted = true
        // Never report a committed settings edit as a failed restore. Preserve the journal for boot.
        runCatching { finish() }.exceptionOrNull()
    }

    private fun finish() {
        val prepared = PendingRestoreStore.pendingDir(directory)
        if (prepared.exists()) {
            val pending = PendingRestoreStore.pendingDir(root)
            if (pending.exists()) {
                checkPendingOwner()
                move(pending, directory.resolve("superseded"))
            }
            FileRefBackfillPending.clear(root)
            move(prepared, pending)
        }
        discard()
    }

    fun abort() {
        if (accepted) return
        if (plan.isFile) {
            val entries = Json.decodeFromString<List<Entry>>(plan.readText())
            for (entry in entries.asReversed()) {
                val old = previous.resolve(entry.path)
                val target = live(entry.path)
                if (old.isFile) {
                    move(old, target)
                } else if (!entry.existed && !incoming.resolve(entry.path).exists()) {
                    Files.deleteIfExists(target.toPath())
                }
            }
        }
        discard()
    }

    private fun discard() {
        // Detach before recursive cleanup so a crash cannot replay a partially deleted journal.
        val done = directory.resolveSibling("done-$id")
        move(directory, done)
        done.deleteRecursively()
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    private fun writeAtomically(file: File, text: String) {
        val tmp = file.resolveSibling(file.name + ".tmp")
        FileOutputStream(tmp).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        move(tmp, file)
    }

    companion object {
        private const val ROOT = "archive_restore"

        fun begin(filesDir: File, replacePending: Boolean = false): ArchiveRestoreTransaction {
            val root = filesDir.canonicalFile
            check(replacePending || !PendingRestoreStore.hasPending(root)) { "A restore is already pending" }
            val parent = root.resolve(ROOT)
            check(parent.isDirectory || parent.mkdir())
            check(requireNotNull(parent.listFiles()).none { !it.name.startsWith("done-") }) {
                "Restart to finish the interrupted restore"
            }
            val dir = parent.resolve(UUID.randomUUID().toString())
            check(dir.mkdir())
            return ArchiveRestoreTransaction(root, dir).apply {
                if (replacePending) {
                    PendingRestoreStore.pendingMarker(root)?.let { writeAtomically(replacement, it) }
                }
            }
        }

        suspend fun recover(filesDir: File, lastSettingsCommit: suspend () -> String?) {
            val root = filesDir.canonicalFile
            val parent = root.resolve(ROOT)
            if (!parent.exists()) return
            for (dir in requireNotNull(parent.listFiles())) {
                if (dir.name.startsWith("done-")) {
                    dir.deleteRecursively()
                    continue
                }
                require(dir.isDirectory && UUID.fromString(dir.name).toString() == dir.name)
                val tx = ArchiveRestoreTransaction(root, dir)
                if (tx.committed.isFile || (tx.plan.isFile && lastSettingsCommit() == tx.id)) {
                    tx.finish()
                } else {
                    tx.abort()
                }
            }
        }
    }
}
