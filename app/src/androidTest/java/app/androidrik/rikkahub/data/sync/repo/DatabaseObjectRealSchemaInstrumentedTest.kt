package app.androidrik.rikkahub.data.sync.repo

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.sync.BackupArchiveEngine
import app.androidrik.rikkahub.data.sync.DatabaseFingerprint
import app.androidrik.rikkahub.data.sync.WorkspaceRestore
import kotlin.uuid.Uuid
import kotlinx.coroutines.cancel
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.ConversationEntity
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.db.fts.createMessageFtsTables
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.RoomMemoryTransactionRunner
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import app.androidrik.rikkahub.data.sync.BackupArchiveWriter
import app.androidrik.rikkahub.data.sync.BackupItem
import app.androidrik.rikkahub.data.sync.BackupScope
import app.androidrik.rikkahub.data.sync.PendingRestoreStore
import app.androidrik.rikkahub.data.sync.RestoreMode
import app.androidrik.rikkahub.data.sync.restoreBackupArchive
import app.androidrik.rikkahub.data.sync.validateBackupDatabase
import app.androidrik.rikkahub.utils.JsonInstant
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.SQLiteCustomExtension
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * 用**真实 Room schema**（含 FTS 虚表与 requery SQLite）验证 P2 捕获/合并：
 * 1. 捕获只导出普通表 + 按会话对象，FTS 全家族被排除；
 * 2. 合并产物能通过平台 SQLite 的 `integrity_check` / `foreign_key_check`（恢复暂存校验同款）；
 * 3. 合并后的库能被 Room 正常打开（schema 未破坏）。
 */
@RunWith(AndroidJUnit4::class)
class DatabaseObjectRealSchemaInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "db-object-real-${UUID.randomUUID()}").apply { check(mkdirs()) }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun requeryFactory() = RequerySQLiteOpenHelperFactory(
        listOf(
            RequerySQLiteOpenHelperFactory.ConfigurationOptions { options ->
                options.customExtensions.add(
                    SQLiteCustomExtension(context.applicationInfo.nativeLibraryDir + "/libsimple", null),
                )
                options
            },
        ),
    )

    private fun openRoom(name: String): AppDatabase {
        val database = Room.databaseBuilder(context, AppDatabase::class.java, File(root, name).path)
            .openHelperFactory(requeryFactory())
            .build()
        createMessageFtsTables(database.openHelper.writableDatabase)
        return database
    }

    @Test
    fun sharedLibraryFullArchiveRestoresOnlyApprovedVersions() = runBlocking {
        // Redirect both staging and the database. Never use the running application's restore marker.
        val isolated = object : ContextWrapper(context) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String) = File(root, name)
        }
        fun memories(db: AppDatabase) = MemoryRepository(
            db.memoryDao(), RoomMemoryTransactionRunner(db), db.memoryHistoryDao(), db.memoryTrashDao(),
        )
        val owner = Assistant(name = "owner", enableMemory = true)
        val reader = Assistant(name = "reader", enableMemory = true)
        val settings = Settings(assistants = listOf(owner, reader), assistantId = reader.id)
        val items = listOf(BackupItem.DATABASE)
        val source = openRoom(AppDatabase.NAME)
        val file = try {
            val repo = memories(source)
            val shared = SharedMemoryRepository(source, repo, flowOf(settings.assistants))
            val ownerId = owner.id.toString()
            repo.addMemory(ownerId, "approved")
            val pending = repo.addMemory(ownerId, "old")
            shared.create("portable")
            val old = shared.observeCatalog().first()
            val library = old.libraries.single().withMember(reader.id.toString(), true).withEntries(old.entries.values, true)
            assertTrue(shared.applyChanges(old, old.replace(library)))
            repo.updateContentInStore(ownerId, pending.id, "pending", expectedRevision = pending.revision)
            repo.addMemory(ownerId, "private")
            BackupArchiveWriter(isolated, JsonInstant) { destination ->
                source.openHelper.writableDatabase.execSQL("VACUUM main INTO ?", arrayOf(destination.absolutePath))
            }.prepare(items, BackupScope()) { settings }
        } finally {
            source.close()
        }
        var restoredSettings = Settings()
        restoreBackupArchive(
            isolated, JsonInstant, file, items, RestoreMode.OVERWRITE, scopeOverride = null,
            updateSettings = { _, transform -> restoredSettings = transform(restoredSettings) }, requirePayload = true,
        )
        val destination = File(root, "roundtrip.db")
        assertTrue(PendingRestoreStore.applyIfPending(isolated.filesDir, destination, ::validateBackupDatabase))
        val restored = openRoom(destination.name)
        try {
            val repo = memories(restored)
            val shared = SharedMemoryRepository(restored, repo, flowOf(restoredSettings.assistants))
            val now = shared.observeCatalog().first()
            val library = now.libraries.single()
            assertEquals("portable", library.name)
            assertEquals(2, library.grants.size)
            assertEquals(1, now.validIds(library).size)
            assertEquals(3, repo.getMemoriesOfAssistant(owner.id.toString()).size)
            val recipient = restoredSettings.assistants.single { it.id == reader.id }
            assertEquals("approved", shared.openSession(recipient, false, false, emptySet())?.entries?.single()?.content)
        } finally {
            restored.close()
        }
    }

    private fun profile(name: String) = object : ContextWrapper(context) {
        override fun getFilesDir() = root.resolve("$name/files").apply { mkdirs() }
        override fun getCacheDir() = root.resolve("$name/cache").apply { mkdirs() }
        override fun getDatabasePath(db: String) = root.resolve("$name.db")
    }

    private val workspaceId = Uuid.random()
    private val assistant = Assistant(name = "owner", workspaceId = workspaceId)
    private val items = listOf(BackupItem.DATABASE, BackupItem.WORKSPACE_FILES)

    private suspend fun workspaceArchive(): File {
        val profile = profile("source")
        val directory = profile.filesDir.resolve("workspaces/project/files").apply { mkdirs() }
        directory.resolve("new.txt").writeText("restored")
        directory.resolve("existing.txt").writeText("incoming")
        val source = openRoom("source.db")
        try {
            source.workspaceDao().upsert(WorkspaceEntity(
                id = workspaceId.toString(), root = "project", name = "Project", createdAt = 1, updatedAt = 2,
                shellStatus = "READY", toolApprovals = """{"workspace_shell":false}""",
                storageMounts = """[{"path":"/sdcard"}]""",
            ))
            source.workspaceDao().upsert(WorkspaceEntity(
                id = "ssh", root = "remote", name = "SSH", createdAt = 1, updatedAt = 2,
                type = "SSH", sshConfig = """{"host":"example.invalid","username":"test","remoteDir":"/srv"}""",
            ))
            return BackupArchiveWriter(profile, JsonInstant) { destination ->
                source.openHelper.writableDatabase.execSQL("VACUUM main INTO ?", arrayOf(destination.absolutePath))
            }.prepare(items, BackupScope()) { Settings(assistants = listOf(assistant), assistantId = assistant.id) }
        } finally {
            source.close()
        }
    }

    @Test
    fun workspaceOverwriteAndFilesOnly() = runBlocking<Unit> {
        val archive = workspaceArchive()
        val target = profile("target")
        var settings = Settings()
        val restored = restoreBackupArchive(target, JsonInstant, archive, items, RestoreMode.OVERWRITE, null,
            updateSettings = { _, transform -> settings = transform(settings) })
        assertEquals(2, restored.workspaceFilesRestored)
        assertEquals(workspaceId, settings.assistants.single { it.id == assistant.id }.workspaceId)
        assertTrue(PendingRestoreStore.applyIfPending(target.filesDir, root.resolve("target.db"), ::validateBackupDatabase))
        val db = openRoom("target.db")
        try {
            assertEquals("project", db.workspaceDao().getById(workspaceId.toString())?.root)
            assertEquals("example.invalid", db.workspaceDao().getById("ssh")?.sshSettings()?.host)
            assertEquals("restored", target.filesDir.resolve("workspaces/project/files/new.txt").readText())
        } finally {
            db.close()
        }

        val filesOnly = profile("filesOnly")
        restoreBackupArchive(filesOnly, JsonInstant, archive, listOf(BackupItem.WORKSPACE_FILES),
            RestoreMode.OVERWRITE, null, updateSettings = { _, _ -> })
        assertFalse(PendingRestoreStore.hasPending(filesOnly.filesDir))
        assertTrue(WorkspaceRestore.canRegister(filesOnly.filesDir.resolve("workspaces/project")))
        val empty = openRoom("filesOnly.db")
        try {
            val record = WorkspaceEntity("claimed", "Restored", "project", createdAt = 1, updatedAt = 1)
            assertTrue(empty.workspaceDao().registerRestored(record))
            assertFalse(empty.workspaceDao().registerRestored(record.copy(id = "other")))
            assertEquals(record, empty.workspaceDao().getByRoot("project"))
        } finally {
            empty.close()
        }
    }

    @Test
    fun mergeRestoresMissingWorkspaceEvenWithoutConversationsAndPreservesLocalFiles() = runBlocking<Unit> {
        val archive = workspaceArchive()
        val target = profile("merge")
        val directory = target.filesDir.resolve("workspaces/project/files").apply { mkdirs() }
        directory.resolve("existing.txt").writeText("local")
        val local = openRoom("merge.db")
        try {
            local.workspaceDao().upsert(WorkspaceEntity("local", "Project", "other", createdAt = 1, updatedAt = 2))
            val store = SettingsStore(target, AppScope().apply { cancel() }, root.resolve("isolated.preferences_pb"))
            val engine = BackupArchiveEngine(store, JsonInstant, target, local)
            val result = restoreBackupArchive(target, JsonInstant, archive, items, RestoreMode.MERGE, null,
                mergeStagedDatabase = { engine.mergeStagedDatabaseIntoCurrent(it) }, updateSettings = { _, _ -> })
            assertEquals(1, result.workspaceFilesRestored)
        } finally {
            local.close()
        }
        assertTrue(PendingRestoreStore.applyIfPending(target.filesDir, root.resolve("merge.db"), ::validateBackupDatabase) {
            DatabaseFingerprint.digest(it, target.cacheDir)
        })
        val restored = openRoom("merge.db")
        try {
            assertEquals("local", directory.resolve("existing.txt").readText())
            assertEquals("restored", directory.resolve("new.txt").readText())
            val row = requireNotNull(restored.workspaceDao().getById(workspaceId.toString()))
            assertEquals("project", row.root)
            assertEquals("Project (2)", row.name)
            assertEquals("DISABLED", row.shellStatus)
            assertEquals("{}", row.toolApprovals)
            assertEquals("[]", row.storageMounts)
            assertEquals("Project", restored.workspaceDao().getById("local")?.name)
            assertNull(restored.workspaceDao().getById("ssh"))
        } finally {
            restored.close()
        }
    }

    @Test
    fun conflictingWorkspaceIdentityAbortsBeforePublishingFiles() = runBlocking<Unit> {
        val archive = workspaceArchive()
        val target = profile("conflict")
        val local = openRoom("conflict.db")
        try {
            local.workspaceDao().upsert(WorkspaceEntity("local", "Local", "project", createdAt = 1, updatedAt = 2))
            val store = SettingsStore(target, AppScope().apply { cancel() }, root.resolve("isolated.preferences_pb"))
            val engine = BackupArchiveEngine(store, JsonInstant, target, local)
            val error = runCatching {
                restoreBackupArchive(target, JsonInstant, archive, items, RestoreMode.MERGE, null,
                    mergeStagedDatabase = { engine.mergeStagedDatabaseIntoCurrent(it) },
                    updateSettings = { _, _ -> fail("unexpected settings write") })
            }.exceptionOrNull()
            assertTrue(error.toString(), error?.message.orEmpty().contains("Workspace identity conflict"))
            assertFalse(PendingRestoreStore.hasPending(target.filesDir))
            assertFalse(target.filesDir.resolve("workspaces/project/files/new.txt").exists())
        } finally {
            local.close()
        }
    }

    @Test
    fun realSchemaCaptureAndMergePassRestoreChecks() {
        val conversationId = UUID.randomUUID().toString()
        val nodeId = UUID.randomUUID().toString()
        val source = openRoom("source.db")
        try {
            runBlocking {
                source.workspaceDao().upsert(WorkspaceEntity("incremental", "Project", "project", createdAt = 1, updatedAt = 2))
                source.conversationDao().insert(
                    ConversationEntity(
                        id = conversationId,
                        assistantId = UUID.randomUUID().toString(),
                        title = "P2 real schema",
                        nodes = "[]",
                        createAt = 1L,
                        updateAt = 2L,
                        chatSuggestions = "[]",
                        isPinned = false,
                    ),
                )
                source.messageNodeDao().insert(
                    MessageNodeEntity(
                        id = nodeId,
                        conversationId = conversationId,
                        nodeIndex = 0,
                        messages = "[{\"role\":\"user\",\"parts\":[{\"type\":\"text\",\"text\":\"hello\"}]}]",
                        selectIndex = 0,
                    ),
                )
            }
            // memory_consolidation 挂会话 CASCADE 外键：必须进快照，否则合并会留下孤儿行让 FK 校验失败。
            val db = source.openHelper.writableDatabase
            db.execSQL("INSERT INTO MemoryEntity(id, assistant_id, content, public_id) VALUES (3, 'private', 'entry backup', '00000003')")
            db.execSQL("INSERT INTO shared_memory_library(id, name, revision) VALUES ('library','sample',2)")
            db.execSQL("INSERT INTO shared_memory_member(library_id, assistant_id, membership_id) VALUES ('library','recipient','member')")
            db.execSQL("INSERT INTO shared_memory_grant(library_id, memory_id, source_store_id, source_public_id, approved_revision, grant_id) VALUES ('library',3,'private','00000003',1,'grant')")
            db.execSQL("INSERT INTO assistant_memory_file(store_id, path, content, revision, updated_at) VALUES ('private', '/profile.md', 'file backup', 'revision', 1)")
            db.execSQL(
                "INSERT INTO memory_file_progress(conversation_id, store_id, consolidated_at, trigger_turn_fired) VALUES (?, 'private', 43, 0)",
                arrayOf(conversationId),
            )
            db.execSQL(
                "INSERT INTO memory_consolidation(conversation_id, consolidated_at) VALUES(?, ?)",
                arrayOf<Any?>(conversationId, 42L),
            )
            // FTS 里也放一行：捕获必须整族排除（可重建 + 体积最大）。
            db.execSQL(
                "INSERT INTO message_fts(text, node_id, message_id, conversation_id) VALUES(?, ?, ?, ?)",
                arrayOf("hello", nodeId, UUID.randomUUID().toString(), conversationId),
            )
            db.execSQL("INSERT INTO message_fts_rowid(fts_rowid, conversation_id) VALUES(last_insert_rowid(), ?)", arrayOf(conversationId))
            db.execSQL("VACUUM main INTO ?", arrayOf(File(root, "snapshot.db").absolutePath))
        } finally {
            source.close()
        }

        val staging = File(root, "staging").apply { check(mkdirs()) }
        val objects = DatabaseObjectCapture.capture(File(root, "snapshot.db"), staging)
        assertTrue(objects.any { it.objectKey == "conversation:$conversationId" })
        assertFalse(objects.any { it.objectKey.startsWith("table:message_fts") })
        assertFalse(objects.any { it.objectKey.startsWith("table:sqlite_") })
        assertFalse(objects.any { it.objectKey == "table:room_master_table" })
        assertTrue(objects.any { it.objectKey == "table:assistant_memory_file" })
        for (table in listOf("shared_memory_library", "shared_memory_member", "shared_memory_grant")) {
            assertTrue(objects.any { it.objectKey == "table:$table" })
        }
        val consolidationObject = objects.firstOrNull { it.objectKey == "table:memory_consolidation" }
        assertNotNull("memory_consolidation must be captured (FK to ConversationEntity)", consolidationObject)
        assertEquals(1, readDbObjectPayload(consolidationObject!!.file).tables.getValue("memory_consolidation").rows.size)
        val conversationPayload = readDbObjectPayload(objects.first { it.objectKey == "conversation:$conversationId" }.file)
        // Room 默认表名是实体类名（ConversationEntity），对象内保留实际表名、比较大小写不敏感。
        assertEquals(
            listOf("conversationentity", "message_node", "compression_checkpoint"),
            conversationPayload.tables.keys.map { it.lowercase() },
        )
        assertEquals(1, conversationPayload.tables.getValue("message_node").rows.size)

        // 当前库副本：故意留一条「快照里不存在」的旧会话 + 它的记忆整理进度，模拟快照后被删除的会话。
        val staleConversation = UUID.randomUUID().toString()
        val base = openRoom("base.db")
        try {
            val db = base.openHelper.writableDatabase
            db.execSQL(
                "INSERT INTO conversationentity(id, assistant_id, title, nodes, create_at, update_at, suggestions, is_pinned) " +
                    "VALUES(?,?,?,?,?,?,?,?)",
                arrayOf<Any?>(staleConversation, UUID.randomUUID().toString(), "stale", "[]", 3L, 4L, "[]", 0),
            )
            db.execSQL(
                "INSERT INTO memory_consolidation(conversation_id, consolidated_at) VALUES(?, ?)",
                arrayOf<Any?>(staleConversation, 7L),
            )
            db.execSQL("VACUUM main INTO ?", arrayOf(File(root, "base-copy.db").absolutePath))
        } finally {
            base.close()
        }
        val merged = DatabaseObjectMerge.merge(File(root, "base-copy.db"), objects.map { it.objectKey to it.file }, AppDatabase.SCHEMA_VERSION)

        SQLiteDatabase.openDatabase(merged.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            database.rawQuery("SELECT root FROM workspaces WHERE id = 'incremental'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("project", cursor.getString(0))
            }
            database.rawQuery("SELECT content FROM MemoryEntity WHERE assistant_id = 'private'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("entry backup", cursor.getString(0))
            }
            database.rawQuery("SELECT content FROM assistant_memory_file WHERE store_id = 'private' AND path = '/profile.md'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("file backup", cursor.getString(0))
            }
            database.rawQuery("SELECT conversation_id, consolidated_at FROM memory_file_progress WHERE store_id = 'private'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(conversationId, cursor.getString(0))
                assertEquals(43L, cursor.getLong(1))
            }
            database.rawQuery("PRAGMA user_version", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(AppDatabase.SCHEMA_VERSION, cursor.getInt(0))
            }
            database.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("ok", cursor.getString(0))
            }
            database.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                assertFalse("foreign key violations in merged database", cursor.moveToNext())
            }
            database.rawQuery("SELECT COUNT(*) FROM message_node", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            database.rawQuery("SELECT COUNT(*) FROM conversationentity", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            // 旧会话的孤儿进度必须被整表替换清掉，且快照里的进度行被恢复。
            database.rawQuery("SELECT conversation_id, consolidated_at FROM memory_consolidation", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(conversationId, cursor.getString(0))
                assertEquals(42L, cursor.getLong(1))
                assertFalse(cursor.moveToNext())
            }
        }

        // Room 打开合并产物：schema 校验通过（说明没有漏表/错列）。
        val reopened = Room.databaseBuilder(context, AppDatabase::class.java, merged.path)
            .openHelperFactory(requeryFactory())
            .build()
        try {
            runBlocking {
                val restored = reopened.sharedMemoryDao().paths("recipient").single()
                assertEquals("member:grant:1", restored.token())
                assertEquals("00000003", restored.publicId)
            }
            reopened.openHelper.writableDatabase.query("SELECT COUNT(*) FROM message_node").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            reopened.openHelper.writableDatabase.query("SELECT COUNT(*) FROM memory_consolidation").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        } finally {
            reopened.close()
        }
    }
}
