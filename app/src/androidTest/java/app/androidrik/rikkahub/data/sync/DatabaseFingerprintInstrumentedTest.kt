package app.androidrik.rikkahub.data.sync

import io.requery.android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

/** D596 ⑤：`VACUUM INTO` 摘要稳定到数据库内容真正改变；与 merge 基准快照口径一致。 */
@RunWith(AndroidJUnit4::class)
class DatabaseFingerprintInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var directory: File
    private lateinit var workDir: File
    private lateinit var dbFile: File

    @Before
    fun setUp() {
        directory = Files.createTempDirectory(context.cacheDir.toPath(), "db-fingerprint-test-").toFile()
        workDir = File(directory, "work").apply { mkdirs() }
        dbFile = File(directory, "live.db")
    }

    @After
    fun tearDown() {
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        directory.deleteRecursively()
    }

    @Test
    fun worldBookCleanupDoesNotExpireUnchangedMerge() {
        val base = File(directory, "base.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE conversation_world_book_state(state_json TEXT)")
            db.execSQL("INSERT INTO conversation_world_book_state VALUES('live')")
            db.execSQL("VACUUM main INTO ?", arrayOf(base.absolutePath))
        }
        val digest = DatabaseFingerprint.prepareMergeBase(base)
        assertEquals(DatabaseFingerprint.digest(dbFile, workDir), digest)
        assertNotEquals(sha256Of(base), digest)
    }

    @Test
    fun fingerprintFailureKeepsCorruptFile() {
        val original = ByteArray(4096) { 42 }
        dbFile.writeBytes(original)
        assertTrue(runCatching { DatabaseFingerprint.digest(dbFile, workDir) }.isFailure)
        assertTrue(dbFile.readBytes().contentEquals(original))
    }

    @Test
    fun digestIsStableUntilContentChangesAndMatchesMergeBase() {
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        db.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
        db.rawQuery("PRAGMA wal_autocheckpoint=0", null).use { it.moveToFirst() }
        db.execSQL("CREATE TABLE t(x TEXT)")
        db.execSQL("INSERT INTO t VALUES('a')")
        // 已提交但可能还只在 WAL 里：摘要必须看得到
        val first = DatabaseFingerprint.digest(dbFile, workDir)
        val second = DatabaseFingerprint.digest(dbFile, workDir)
        assertEquals(64, first.length)
        assertEquals("same content must have same digest", first, second)

        // merge 导入的基准就是同一连接上的 VACUUM INTO 产物
        val base = File(directory, "merge-base.db")
        db.execSQL("VACUUM INTO '${base.absolutePath.replace("'", "''")}'")
        val baseDigest = sha256Of(base)
        assertEquals("boot-time fingerprint must match merge base", baseDigest, first)

        db.execSQL("INSERT INTO t VALUES('b')")
        val changed = DatabaseFingerprint.digest(dbFile, workDir)
        assertNotEquals("write must change digest", first, changed)
        db.close()

        // 重启/关库后内容没变：摘要仍稳定
        val reopened = DatabaseFingerprint.digest(dbFile, workDir)
        assertEquals(changed, reopened)
        assertTrue(File(dbFile.path).isFile)
    }
}
