package app.androidrik.rikkahub.data.sync

import android.database.sqlite.SQLiteDatabase
import java.io.File

internal const val WORLD_BOOK_TIMING_STATE_TABLE = "conversation_world_book_state"
internal const val WORLD_BOOK_TIMING_STATE_SCHEMA_VERSION = 89

private fun SQLiteDatabase.hasWorldBookTimingStateTable(): Boolean =
    rawQuery(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE",
        arrayOf(WORLD_BOOK_TIMING_STATE_TABLE),
    ).use { it.moveToFirst() }

internal fun SQLiteDatabase.stripWorldBookTimingStateFromSnapshot() {
    if (!hasWorldBookTimingStateTable()) return

    // Scrub the dropped table's contents from the pages written to the archive.
    rawQuery("PRAGMA secure_delete = ON", null).use { cursor ->
        check(cursor.moveToFirst() && cursor.getInt(0) == 1) {
            "Could not enable secure deletion for backup snapshot"
        }
    }
    execSQL("DROP TABLE `$WORLD_BOOK_TIMING_STATE_TABLE`")
    // Rebuild the staged file so dropped-table content cannot survive in freelist pages.
    execSQL("VACUUM")
}

internal fun SQLiteDatabase.clearWorldBookTimingState() {
    if (hasWorldBookTimingStateTable()) execSQL("DELETE FROM `$WORLD_BOOK_TIMING_STATE_TABLE`")
}

internal fun SQLiteDatabase.clearWorldBookTimingState(conversationId: String) {
    if (hasWorldBookTimingStateTable()) {
        execSQL("DELETE FROM `$WORLD_BOOK_TIMING_STATE_TABLE` WHERE conversation_id = ?", arrayOf(conversationId))
    }
}

internal fun restoreEmptyWorldBookTimingState(snapshot: File) {
    SQLiteDatabase.openDatabase(snapshot.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
        if (db.hasWorldBookTimingStateTable()) {
            db.execSQL("DELETE FROM `$WORLD_BOOK_TIMING_STATE_TABLE`")
        } else if (db.version >= WORLD_BOOK_TIMING_STATE_SCHEMA_VERSION) {
            // Full backups omit the table while keeping the database's Room version and identity.
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `$WORLD_BOOK_TIMING_STATE_TABLE` (
                    `conversation_id` TEXT NOT NULL,
                    `state_json` TEXT NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`conversation_id`),
                    FOREIGN KEY(`conversation_id`) REFERENCES `ConversationEntity`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
        }
    }
}

/** Validate the captured bytes, never the live database. Any failure aborts publication. */
internal fun validateBackupDatabase(snapshot: File) = validateBackupDatabase(snapshot, maxVersion = null)

internal fun validateBackupDatabase(snapshot: File, maxVersion: Int?) {
    SQLiteDatabase.openDatabase(snapshot.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        if (maxVersion != null) {
            check(db.version in 1..maxVersion) { "Incompatible backup database version: ${db.version}" }
        }
        db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
            check(cursor.moveToFirst() && cursor.getString(0) == "ok" && !cursor.moveToNext()) {
                "Backup database integrity_check failed"
            }
        }
        db.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
            check(!cursor.moveToFirst()) { "Backup database foreign_key_check failed" }
        }
    }
}
