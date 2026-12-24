package app.androidrik.rikkahub.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.recoverySettingsFile
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.draft.CHAT_DRAFTS_FILE_NAME
import app.androidrik.rikkahub.data.draft.ChatDraft
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class RecoveryBackupInstrumentedTest {
    @Test
    fun archiveRoundTripUsesPendingDraftsAndRespectsExcludedGroup() = withProfile { profile ->
        val job = Job()
        try {
            val file = File(profile.filesDir, CHAT_DRAFTS_FILE_NAME)
            val store = ChatDraftStore(file, CoroutineScope(Dispatchers.IO + job), debounceMillis = 60_000)
            val id = Uuid.random()
            store.save(id, ChatDraft(text = "backup"))
            val items = listOf(BackupItem.FILES)
            val archive = BackupArchiveWriter(profile, JsonInstant, store)
                .prepare(items, BackupScope()) { Settings() }
            store.save(id, ChatDraft(text = "current", pendingSkills = listOf("local")))
            suspend fun restore(scope: BackupScope) = restoreBackupArchive(
                context = profile, json = JsonInstant, backupFile = archive, items = items,
                mode = RestoreMode.OVERWRITE, scopeOverride = scope, draftStore = store, updateSettings = {},
            )
            val excluded = BackupScope(excludedFileGroups = setOf(BackupFileGroup.MISC))
            assertEquals(0, restore(excluded).draftsRestored)
            assertEquals("current", store.get(id)?.text)
            assertEquals(1, restore(BackupScope()).draftsRestored)
            assertEquals("backup", store.get(id)?.text)
            assertEquals(listOf("local"), store.get(id)?.pendingSkills)
            assertEquals("backup", DraftBackup.exportTexts(profile.filesDir)[id.toString()])
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun fullArchiveUsesPersistedSettingsAndReplaysCopiedWal() = withProfile { profile ->
        val settingsFile = recoverySettingsFile(profile)
        val job = Job()
        try {
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { settingsFile }.edit {
                it[SettingsStore.VERSION] = 6
                it[SettingsStore.DEVELOPER_MODE] = true
            }
        } finally {
            job.cancelAndJoin()
        }
        val originalSettings = settingsFile.readBytes()
        val main = profile.getDatabasePath(AppDatabase.NAME)
        val source = File(main.parentFile, "fixture.db")
        SQLiteDatabase.openOrCreateDatabase(source, null).use { db ->
            assertTrue(db.enableWriteAheadLogging())
            db.execSQL("CREATE TABLE MemoryEntity(id INTEGER PRIMARY KEY, value TEXT)")
            seedWorldBookTimingState(db)
            db.version = AppDatabase.SCHEMA_VERSION
            db.execSQL("INSERT INTO MemoryEntity VALUES(1, 'committed in WAL')")
            source.copyTo(main)
            assertTrue(File(source.path + "-wal").length() > 0)
            File(source.path + "-wal").copyTo(File(main.path + "-wal"))
        }
        val mainHash = sha256Of(main)
        val walHash = sha256Of(File(main.path + "-wal"))

        val archive = RecoveryBackupExporter(profile).prepare(rescue = false)
        ZipFile(archive.file).use { zip ->
            val settingsBytes = zip.bytes("settings.json")
            assertTrue(JsonInstant.decodeFromString<Settings>(settingsBytes.decodeToString()).developerMode)
            val manifest = JsonInstant.decodeFromString<BackupManifest>(zip.bytes(BackupManifest.ZIP_ENTRY).decodeToString())
            assertEquals(sha256Hex(settingsBytes), manifest.settingsSha256)
            val snapshot = File(profile.cacheDir, "exported.db").apply { writeBytes(zip.bytes("rikka_hub.db")) }
            assertEquals(sha256Of(snapshot), manifest.databaseSha256)
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                assertNoTimingTable(db)
                db.rawQuery("SELECT value FROM MemoryEntity WHERE id = 1", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("committed in WAL", it.getString(0))
                }
            }
            restoreEmptyWorldBookTimingState(snapshot)
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { restored ->
                restored.rawQuery("SELECT * FROM conversation_world_book_state", null).use {
                    assertFalse(it.moveToFirst())
                }
            }
        }
        assertArrayEquals(originalSettings, settingsFile.readBytes())
        assertEquals(mainHash, sha256Of(main))
        assertEquals(walHash, sha256Of(File(main.path + "-wal")))
    }

    @Test
    fun vacuumBackupOmitsTimingTableAndRestoreRecreatesItEmpty() = withProfile { profile ->
        val main = profile.getDatabasePath(AppDatabase.NAME)
        SQLiteDatabase.openOrCreateDatabase(main, null).use { db ->
            db.execSQL("CREATE TABLE MemoryEntity(id INTEGER PRIMARY KEY, value TEXT)")
            db.execSQL("INSERT INTO MemoryEntity VALUES(1, 'keep me')")
            seedWorldBookTimingState(db)
            db.version = 89
            val archive = BackupArchiveWriter(profile, JsonInstant) { snapshot ->
                db.execSQL("VACUUM main INTO ?", arrayOf(snapshot.absolutePath))
            }.prepare(listOf(BackupItem.DATABASE), BackupScope()) { Settings() }

            db.rawQuery("SELECT state_json FROM conversation_world_book_state", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("timing fixture", it.getString(0))
            }
            ZipFile(archive).use { zip ->
                val snapshot = File(profile.cacheDir, "vacuum-export.db").apply {
                    writeBytes(zip.bytes("rikka_hub.db"))
                }
                SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use {
                    assertNoTimingTable(it)
                }
                restoreEmptyWorldBookTimingState(snapshot)
                SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { restored ->
                    assertEquals(89, restored.version)
                    restored.rawQuery("SELECT * FROM conversation_world_book_state", null).use {
                        assertFalse(it.moveToFirst())
                    }
                    restored.rawQuery("SELECT value FROM MemoryEntity WHERE id = 1", null).use {
                        assertTrue(it.moveToFirst())
                        assertEquals("keep me", it.getString(0))
                    }
                }
            }
        }
    }

    private fun seedWorldBookTimingState(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE conversationentity(id TEXT NOT NULL PRIMARY KEY)")
        db.execSQL("INSERT INTO conversationentity VALUES ('conversation')")
        db.execSQL(
            "CREATE TABLE conversation_world_book_state(" +
                "conversation_id TEXT NOT NULL PRIMARY KEY, state_json TEXT NOT NULL, updated_at INTEGER NOT NULL, " +
                "FOREIGN KEY(conversation_id) REFERENCES conversationentity(id) ON DELETE CASCADE)",
        )
        db.execSQL("INSERT INTO conversation_world_book_state VALUES ('conversation', 'timing fixture', 1)")
    }

    private fun assertNoTimingTable(db: SQLiteDatabase) {
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'conversation_world_book_state'",
            null,
        ).use { assertFalse(it.moveToFirst()) }
    }

    @Test
    fun corruptSourceCanStillBeExportedForManualRecovery() = withProfile { profile ->
        val main = profile.getDatabasePath(AppDatabase.NAME).apply { writeText("invalid database") }
        val wal = File(main.path + "-wal").apply { writeText("original wal") }
        val settings = recoverySettingsFile(profile).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(0x80.toByte()))
        }
        val attachment = File(profile.filesDir, "${FileFolders.UPLOAD}/attachment.txt").apply {
            parentFile!!.mkdirs()
            writeText("user attachment")
        }
        val exporter = RecoveryBackupExporter(profile)
        val failure = runCatching { exporter.prepare(rescue = false) }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals(0, profile.cacheDir.listFiles()!!.size)
        assertArrayEquals(byteArrayOf(0x80.toByte()), settings.readBytes())

        val archive = exporter.prepare(rescue = true)
        assertEquals(0, archive.omissions)
        ZipFile(archive.file).use { zip ->
            assertArrayEquals(main.readBytes(), zip.bytes("databases/${main.name}"))
            assertArrayEquals(wal.readBytes(), zip.bytes("databases/${wal.name}"))
            assertArrayEquals(settings.readBytes(), zip.bytes("files/datastore/${settings.name}"))
            assertArrayEquals(attachment.readBytes(), zip.bytes("files/${FileFolders.UPLOAD}/attachment.txt"))
            assertNotNull(zip.getEntry("rescue-report.txt"))
            assertNull(zip.getEntry(BackupManifest.ZIP_ENTRY))
        }
    }

    private fun withProfile(block: suspend (Context) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "recovery-fixture-").toFile()
        try {
            val profile = object : ContextWrapper(context) {
                private val files = File(directory, "files").apply { mkdir() }
                private val cache = File(directory, "cache").apply { mkdir() }
                // DataStore resolves filesDir through applicationContext, not this wrapper directly.
                override fun getApplicationContext(): Context = this
                override fun getDatabasePath(name: String) = File(directory, name)
                override fun getFilesDir() = files
                override fun getCacheDir() = cache
            }
            check(recoverySettingsFile(profile).canonicalPath.startsWith(directory.canonicalPath + File.separator)) {
                "Recovery fixture must not use the installed profile's DataStore"
            }
            block(profile)
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }

    private fun ZipFile.bytes(name: String): ByteArray = getInputStream(getEntry(name)).use { it.readBytes() }
}
