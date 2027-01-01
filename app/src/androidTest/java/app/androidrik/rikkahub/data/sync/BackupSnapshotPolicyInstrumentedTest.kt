package app.androidrik.rikkahub.data.sync

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.sync.repo.isDbObjectTableExcluded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

/** commit-refactor-audit-2027-01-01 §3 第二批 A：仅使用临时 SQLite 文件，不打开应用库。 */
@RunWith(AndroidJUnit4::class)
class BackupSnapshotPolicyInstrumentedTest {
    private fun withSnapshot(test: (File) -> Unit) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = Files.createTempDirectory(cache.toPath(), "snapshot-policy-").toFile()
        try {
            val file = File(dir, "snapshot.db")
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("CREATE TABLE workspaces(id TEXT PRIMARY KEY, sandbox_config TEXT, sandbox_id TEXT)")
                db.execSQL("CREATE TABLE `$WORLD_BOOK_TIMING_STATE_TABLE`(id TEXT PRIMARY KEY)")
                db.execSQL("INSERT INTO `$WORLD_BOOK_TIMING_STATE_TABLE` VALUES('local')")
                val config = """{"service":"E2B","apiUrl":"a","domain":"d","template":"t","workspaceDir":"w",
                    "publicAccess":true,"encryptedApiKey":"secret"}"""
                db.execSQL("INSERT INTO workspaces VALUES('main', ?, 'session')", arrayOf(config))
            }
            test(file)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun scrubBothSnapshotsButOnlyDropLocalTimingTableFromZip() {
        for (format in BackupSnapshotFormat.entries) withSnapshot { file ->
            prepareBackupDatabaseSnapshot(file, format)
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT id, sandbox_config, sandbox_id FROM workspaces", null).use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals("main", row.getString(0))
                    assertFalse(row.isNull(1))
                    val config = org.json.JSONObject(row.getString(1))
                    assertEquals("w", config.getString("workspaceDir"))
                    assertFalse(config.optBoolean("publicAccess"))
                    assertTrue(config.isNull("encryptedApiKey"))
                    assertTrue(row.isNull(2))
                }
                val query = "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?"
                db.rawQuery(query, arrayOf(WORLD_BOOK_TIMING_STATE_TABLE)).use { row ->
                    assertEquals(format == BackupSnapshotFormat.INCREMENTAL, row.moveToFirst())
                }
                assertTrue(isDbObjectTableExcluded(WORLD_BOOK_TIMING_STATE_TABLE))
            }
        }
    }

    @Test fun invalidForeignKeysPreventPublication() = withSnapshot { file ->
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("PRAGMA foreign_keys=OFF")
            db.execSQL("CREATE TABLE child(owner TEXT REFERENCES workspaces(id))")
            db.execSQL("INSERT INTO child VALUES('missing')")
        }
        for (format in BackupSnapshotFormat.entries) {
            assertThrows(IllegalStateException::class.java) { prepareBackupDatabaseSnapshot(file, format) }
        }
    }
}
