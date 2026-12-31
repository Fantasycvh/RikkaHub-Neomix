package app.androidrik.rikkahub.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.datastore.RECOVERY_LARGE_FIELD_MIN_CHARS
import app.androidrik.rikkahub.data.datastore.RecoverySettings
import app.androidrik.rikkahub.data.datastore.migration.LEGACY_MODE_INJECTIONS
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
    fun localZipLimitsApplyToBothExportAndRecovery() = withProfile { profile ->
        val small = checkNotNull(BackupZipLimits.fromMiB("1", "4"))
        val upload = profile.filesDir.resolve("upload").apply { mkdirs() }.resolve("large.bin")
        upload.writeBytes(ByteArray(1024 * 1024 + 1))
        val writer = BackupArchiveWriter(profile, JsonInstant)
        suspend fun export() = writer.prepare(listOf(BackupItem.FILES), BackupScope()) { Settings() }
        assertEquals(BackupZipLimits.DEFAULT, BackupZipLimitsStore.read(profile))
        val archive = export()
        ZipFile(archive).use { zip -> assertNotNull(zip.getEntry("upload/large.bin")) }
        BackupZipLimitsStore.save(profile, small)
        assertEquals(small, BackupZipLimitsStore.read(profile))
        assertTrue(runCatching { export() }.exceptionOrNull() is IllegalStateException)
        val failure = runCatching { RecoveryBackupImporter(profile).importArchive(archive) }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("large.bin"))
        assertEquals(small, BackupZipLimitsStore.read(profile))
        assertFalse(PendingRestoreStore.hasPending(profile.filesDir))
        BackupZipLimitsStore.save(profile, BackupZipLimits.DEFAULT)
        assertTrue(export().isFile)
    }

    @Test
    fun restoreReceiptSurvivesClosingDataStoreAndReplayingBootTwice() = withProfile { profile ->
        val files = profile.filesDir
        val settings = RecoverySettings(profile)
        val live = profile.getDatabasePath(AppDatabase.NAME)
        val existing = files.resolve("upload/a").apply { parentFile!!.mkdirs(); writeText("before") }
        for (editCommitted in listOf(false, true)) {
            val tx = ArchiveRestoreTransaction.begin(files)
            val staged = tx.directory.resolve("db")
            SQLiteDatabase.openOrCreateDatabase(staged, null).use { db ->
                db.execSQL("CREATE TABLE MemoryEntity(id INTEGER PRIMARY KEY)")
                db.version = AppDatabase.SCHEMA_VERSION
            }
            PendingRestoreStore.stage(tx.directory, staged, null, null)
            tx.incoming.resolve("upload/a").apply { parentFile!!.mkdirs(); writeText("after") }
            // Simulate losing the process on either side of the atomic DataStore edit. Do not run abort().
            val error = runCatching {
                tx.commit { id ->
                    if (editCommitted) settings.writeRestored(Settings(themeId = "fixture-theme-id"), id)
                    throw java.io.IOException("interrupt")
                }
            }.exceptionOrNull()
            assertEquals("interrupt", error?.message)
            assertFalse(PendingRestoreStore.hasPending(files))
            repeat(2) { ArchiveRestoreTransaction.recover(files, RecoverySettings(profile)::lastRestoreCommit) }
            assertEquals(if (editCommitted) "after" else "before", existing.readText())
            assertEquals(editCommitted, PendingRestoreStore.applyIfPending(files, live, ::validateBackupDatabase))
            assertEquals(editCommitted, live.isFile)
        }
    }

    @Test
    fun failedSettingsNeverPublishesDatabaseOrFiles() = withProfile { profile ->
        val live = profile.getDatabasePath(AppDatabase.NAME)
        fun seed(file: File, label: String) {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("CREATE TABLE MemoryEntity(id INTEGER PRIMARY KEY, value TEXT)")
                db.execSQL("INSERT INTO MemoryEntity VALUES(1, ?)", arrayOf(label))
                db.version = AppDatabase.SCHEMA_VERSION
            }
        }
        seed(live, "live")
        val db = profile.cacheDir.resolve("stage.db")
        seed(db, "stage")
        val path = "${FileFolders.UPLOAD}/attachment.txt"
        val target = profile.filesDir.resolve(path).apply { parentFile!!.mkdirs(); writeText("original") }
        val archive = profile.cacheDir.resolve("legacy.zip")
        for ((settings, version) in listOf(
            "{broken" to AppDatabase.SCHEMA_VERSION,
            "{}" to (AppDatabase.SCHEMA_VERSION + 1),
            "{}" to AppDatabase.SCHEMA_VERSION,
        )) {
            SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = version }
            java.util.zip.ZipOutputStream(archive.outputStream()).use { out ->
                for ((name, data) in listOf("settings.json" to settings.toByteArray(),
                    "rikka_hub.db" to db.readBytes(), path to "replacement".toByteArray())) {
                    out.putNextEntry(java.util.zip.ZipEntry(name))
                    out.write(data)
                    out.closeEntry()
                }
            }
            var reachedEdit = false
            val failure = runCatching {
                restoreBackupArchive(profile, JsonInstant, archive, BackupItem.entries, RestoreMode.OVERWRITE, null,
                    updateSettings = { _, transform ->
                        transform(Settings())
                        reachedEdit = true
                        assertFalse(PendingRestoreStore.hasPending(profile.filesDir))
                        throw java.io.IOException("simulated settings failure")
                    })
            }.exceptionOrNull()
            assertNotNull(failure)
            assertEquals(failure.toString(), settings == "{}" && version == AppDatabase.SCHEMA_VERSION, reachedEdit)
            assertEquals("original", target.readText())
            assertFalse(PendingRestoreStore.hasPending(profile.filesDir))
            assertFalse(PendingRestoreStore.applyIfPending(profile.filesDir, live) {})
            SQLiteDatabase.openDatabase(live.path, null, SQLiteDatabase.OPEN_READONLY).use { sqlite ->
                sqlite.rawQuery("SELECT value FROM MemoryEntity", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("live", it.getString(0))
                }
            }
        }
    }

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
                mode = RestoreMode.OVERWRITE, scopeOverride = scope, draftStore = store, updateSettings = { _, _ -> },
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
    fun recoveryChecksLegacySizeBeforeFoldingAndCanResetTheOriginalKey() = withProfile { profile ->
        val file = recoverySettingsFile(profile)
        val job = Job()
        try {
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }.edit {
                it[SettingsStore.VERSION] = 7
                it[SettingsStore.THEME_ID] = "unrelated"
                // Valid JSON that would shrink to one tiny preset if folded before the size check.
                it[LEGACY_MODE_INJECTIONS] = "[]".padEnd(RECOVERY_LARGE_FIELD_MIN_CHARS)
            }
        } finally {
            job.cancelAndJoin()
        }
        val recovery = RecoverySettings(profile)
        val original = file.readBytes()
        assertEquals(
            listOf(SettingsStore.PROMPT_PRESETS.name to RECOVERY_LARGE_FIELD_MIN_CHARS),
            recovery.largeFields(),
        )
        val failure = runCatching { recovery.readForBackup() }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertArrayEquals(original, file.readBytes())
        recovery.resetField(SettingsStore.PROMPT_PRESETS.name)
        assertTrue(recovery.largeFields().isEmpty())
        assertEquals("unrelated", recovery.readForBackup().themeId)
    }

    @Test
    fun fullArchiveUsesPersistedSettingsAndReplaysCopiedWal() = withProfile { profile ->
        val settingsFile = recoverySettingsFile(profile)
        val job = Job()
        try {
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { settingsFile }.edit {
                it[SettingsStore.VERSION] = 6
                it[SettingsStore.THEME_ID] = "fixture-theme-id"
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
            assertEquals("fixture-theme-id", JsonInstant.decodeFromString<Settings>(settingsBytes.decodeToString()).themeId)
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
        assertEquals(sha256Hex(originalSettings), sha256Hex(settingsFile.readBytes()))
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
                override fun getNoBackupFilesDir() = File(directory, "no_backup").apply { mkdirs() }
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
