package app.androidrik.rikkahub.data.sync

import android.database.sqlite.SQLiteDatabase
import app.androidrik.workspace.WorkspaceIsolationStore
import java.io.File
import java.nio.file.Files

/** A root is discoverable only if a restore actually published files for it. Never scan task copies. */
internal object WorkspaceRestore {
    private const val MARKER = ".restored-files"

    fun markIncoming(base: File) {
        if (!base.exists()) return
        requireNotNull(base.listFiles()).forEach { directory ->
            require(WorkspaceBackupHelper.isValidRoot(directory.name) && !WorkspaceIsolationStore.isTaskRoot(directory.name))
            directory.resolve(MARKER).writeText("")
        }
    }

    fun canRegister(directory: File): Boolean {
        val files = directory.resolve("files")
        return WorkspaceBackupHelper.isValidRoot(directory.name) && !WorkspaceIsolationStore.isTaskRoot(directory.name) &&
            !Files.isSymbolicLink(directory.toPath()) && !Files.isSymbolicLink(files.toPath()) &&
            directory.resolve(MARKER).isFile && !directory.resolve("linux/bin/sh").isFile &&
            !files.list().isNullOrEmpty()
    }

    private data class Record(val id: String, val name: String)

    private fun SQLiteDatabase.readLocal(root: String, hasType: Boolean): Record? {
        val type = if (hasType) "type" else "'LOCAL'"
        return rawQuery("SELECT id, name, $type FROM workspaces WHERE root = ?", arrayOf(root)).use { rows ->
            if (!rows.moveToFirst()) return@use null
            val record = Record(rows.getString(0), rows.getString(1).trim().ifEmpty { "Workspace" })
            require(rows.getString(2) == "LOCAL" && record.id.isNotBlank() &&
                !record.id.startsWith("isolation:") && !rows.moveToNext()
            ) { "Invalid local workspace: $root" }
            record
        }
    }

    private fun SQLiteDatabase.alreadyRegistered(root: String, id: String?): Boolean =
        rawQuery("SELECT id, root, type FROM workspaces WHERE id = ? OR root = ?", arrayOf(id.orEmpty(), root)).use { rows ->
            if (!rows.moveToFirst()) return@use false
            check(rows.getString(0) == id && rows.getString(1) == root &&
                rows.getString(2) == "LOCAL" && !rows.moveToNext()
            ) { "Workspace identity conflict: $root" }
            true
        }

    // Only the staged copy is modified. Keep the original ID for assistant bindings, but never
    // copy mounts, approval overrides, SSH credentials or an installed-shell state into a merge.
    fun mergeLocalRecords(source: File, target: File, roots: Set<String>) {
        if (roots.isEmpty()) return
        val records = SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY).use { from ->
            val columns = from.rawQuery("PRAGMA table_info(workspaces)", null).use { rows ->
                buildSet { while (rows.moveToNext()) add(rows.getString(1)) }
            }
            roots.sorted().associateWith { root ->
                if (columns.isEmpty()) null else from.readLocal(root, "type" in columns)
            }
        }
        SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val names = db.rawQuery("SELECT name FROM workspaces", null).use { rows ->
                mutableSetOf<String>().apply { while (rows.moveToNext()) add(rows.getString(0).trim()) }
            }
            db.beginTransaction()
            try {
                for ((root, record) in records) {
                    // A legacy root without metadata may be claimed manually, never attached by name alone.
                    if (db.alreadyRegistered(root, record?.id) || record == null) continue
                    var unique = record.name
                    var suffix = 2
                    while (!names.add(unique)) unique = "${record.name} (${suffix++})"
                    val now = System.currentTimeMillis()
                    db.execSQL(
                        "INSERT INTO workspaces (id, name, root, shell_status, created_at, updated_at) " +
                            "VALUES (?, ?, ?, 'DISABLED', ?, ?)",
                        arrayOf<Any>(record.id, unique, root, now, now),
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }
}
