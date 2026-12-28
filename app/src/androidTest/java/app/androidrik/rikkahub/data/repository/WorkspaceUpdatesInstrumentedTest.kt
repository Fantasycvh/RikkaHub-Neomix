package app.androidrik.rikkahub.data.repository

import android.database.sqlite.SQLiteDatabase
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.SandboxService
import app.androidrik.rikkahub.data.model.SandboxWorkspaceDraft
import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import app.androidrik.rikkahub.data.sync.stripSandboxSessionsFromSnapshot
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.SecretCipher
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceCommandResult
import app.androidrik.workspace.WorkspaceShellContext
import app.androidrik.workspace.WorkspaceShellRunner
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.ssh.SshConnectionPool
import java.io.File
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceUpdatesInstrumentedTest {
    @Test
    fun fastShellIsLocalAndOnlyAffectsForegroundToolCommands() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tmp = File(context.cacheDir, "fast-shell-" + System.nanoTime()).apply { mkdirs() }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val pool = SshConnectionPool()
        val scope = AppScope().also { it.cancel() }
        val runner = object : WorkspaceShellRunner {
            override fun execute(context: WorkspaceShellContext) =
                WorkspaceCommandResult(0, context.fastShell?.goProxy ?: "login", "")
        }
        try {
            val manager = WorkspaceManager(File(tmp, "workspaces"), shellRunner = runner)
            val dao = db.workspaceDao()
            val repo = WorkspaceRepository(
                dao, manager, RootfsInstaller(manager),
                SettingsStore(context, scope, File(tmp, "settings.preferences_pb")), pool,
            )
            val first = WorkspaceEntity(
                "first", "one", "one", createdAt = 1, updatedAt = 1,
                packageMirrors = """{"goProxy":"https://goproxy.cn"}""",
            )
            dao.upsert(first)
            dao.upsert(first.copy(id = "second", root = "two"))
            for (type in listOf("SSH", "SANDBOX")) {
                dao.upsert(first.copy(id = type, root = type, type = type))
                assertEquals(0, dao.setFastShell(type, true, 2))
            }
            suspend fun invoke(id: String, tool: Boolean = true) =
                repo.executeCommand(id, "true", fromShellTool = tool).stdout
            assertEquals("login", invoke(first.id))
            repo.setFastShell(first.id, true)
            assertTrue(dao.getById(first.id)!!.fastShell)
            assertEquals("https://goproxy.cn", invoke(first.id))
            assertEquals("login", invoke(first.id, tool = false))
            assertEquals("login", invoke("second"))
            repo.setFastShell(first.id, false)
            assertEquals("login", invoke(first.id))
        } finally {
            db.close()
            pool.close()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun malformedAndUnknownSandboxRowsAreClearedWithoutLosingOtherRows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val snapshot = File.createTempFile("sandbox-scrub", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(snapshot, null).use { db ->
                db.execSQL("CREATE TABLE workspaces(id TEXT PRIMARY KEY, sandbox_config TEXT, sandbox_id TEXT)")
                val config = """{"service":"E2B","apiUrl":"a","domain":"d","template":"t","workspaceDir":"w","encryptedApiKey":"private-token","publicAccess":true}"""
                listOf(config, config.replace("E2B", "FUTURE"), "{broken").forEachIndexed { index, row ->
                    db.execSQL("INSERT INTO workspaces VALUES (?, ?, ?)", arrayOf(index.toString(), row, "active-id"))
                }
            }
            stripSandboxSessionsFromSnapshot(snapshot)
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT sandbox_config,sandbox_id FROM workspaces ORDER BY id", null).use {
                    assertEquals(3, it.count)
                    assertTrue(it.moveToFirst())
                    val clean = JsonInstant.decodeFromString<SandboxWorkspaceSettings>(it.getString(0))
                    assertNull(clean.encryptedApiKey)
                    assertFalse(clean.publicAccess)
                    assertTrue(it.isNull(1))
                    while (it.moveToNext()) assertTrue(it.isNull(0) && it.isNull(1))
                }
            }
            val bytes = snapshot.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(bytes.contains("private-token"))
            assertFalse(bytes.contains("active-id"))
        } finally {
            SQLiteDatabase.deleteDatabase(snapshot)
        }
    }

    @Test
    fun sandboxCredentialsAndInstancesStayOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tmp = File(context.cacheDir, "sandbox-test-${System.nanoTime()}").apply { mkdirs() }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val manager = WorkspaceManager(File(tmp, "workspaces"))
        val pool = SshConnectionPool()
        val scope = AppScope().also { it.cancel() }
        try {
            val dao = db.workspaceDao()
            val repo = WorkspaceRepository(
                dao, manager, RootfsInstaller(manager),
                SettingsStore(context, scope, File(tmp, "settings.preferences_pb")), pool,
            )
            val draft = SandboxWorkspaceDraft(
                "demo", SandboxService.CUSTOM, "https://api.example.invalid", "example.invalid", "base",
                "/home/user", 5, autoPause = true, publicAccess = true, apiKey = "test-cloud-credential",
            )
            val saved = repo.saveSandbox(null, draft)
            assertNull(saved.sandboxId)
            assertFalse(saved.sandboxConfig!!.contains(draft.apiKey))
            val ciphertext = requireNotNull(saved.sandboxSettings()?.encryptedApiKey)
            assertEquals(draft.apiKey, SecretCipher.decrypt(ciphertext))
            val edit = draft.copy(apiKey = "", idleMinutes = 10)
            withContext(Dispatchers.IO) { assertEquals(1, dao.setSandboxId(saved.id, "active-instance")) }
            val blocked = runCatching { repo.saveSandbox(saved.id, edit.copy(publicAccess = false)) }
            assertTrue(blocked.exceptionOrNull() is SandboxLockedException)
            val updated = repo.saveSandbox(saved.id, edit)
            assertEquals(ciphertext, updated.sandboxSettings()?.encryptedApiKey)
            assertEquals("active-instance", updated.sandboxId)
            val snapshot = File(tmp, "snapshot.db")
            db.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(snapshot.path))
            stripSandboxSessionsFromSnapshot(snapshot)
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { copy ->
                copy.rawQuery("SELECT sandbox_config, sandbox_id FROM workspaces", null).use {
                    assertTrue(it.moveToFirst())
                    val settings = JsonInstant.decodeFromString<SandboxWorkspaceSettings>(it.getString(0))
                    assertEquals(10, settings.idleMinutes)
                    assertNull(settings.encryptedApiKey)
                    assertFalse(settings.publicAccess)
                    assertTrue(it.isNull(1))
                }
            }
            val bytes = snapshot.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(bytes.contains(ciphertext))
            assertFalse(bytes.contains("active-instance"))
            assertEquals(updated, dao.getById(saved.id))
            withContext(Dispatchers.IO) { dao.setSandboxId(saved.id, null) }
            val moved = repo.saveSandbox(saved.id, edit.copy(apiUrl = "https://other.invalid"))
            assertNull(moved.sandboxSettings()?.encryptedApiKey)
        } finally {
            db.close()
            pool.close()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun concurrentEditsAndLateCompletionAfterDeletion() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.workspaceDao()
            val original = WorkspaceEntity("local", "before", "root", createdAt = 1, updatedAt = 1)
            val id = original.id
            dao.upsert(original)
            coroutineScope {
                repeat(24) { n ->
                    launch(Dispatchers.IO) { assertTrue(dao.setToolApproval(id, "tool$n", n % 2 == 0)) }
                }
                launch(Dispatchers.IO) { assertEquals(1, dao.updateName(id, "after", 2)) }
                launch(Dispatchers.IO) { assertEquals(1, dao.updateMaxReadFileBytes(id, 123, 3)) }
                launch(Dispatchers.IO) { assertEquals(1, dao.updateStorageMounts(id, "[{}]", 4)) }
                launch(Dispatchers.IO) { assertEquals(1, dao.updateShellBlockRules(id, "[{}]", 5)) }
            }
            assertEquals(1, dao.updatePackageMirrors(id, """{"test":true}""", 6))
            val row = requireNotNull(dao.getById(id))
            assertEquals("after", row.name)
            assertEquals(123L, row.maxReadFileBytes)
            assertEquals("[{}]", row.storageMounts)
            assertEquals("[{}]", row.shellBlockRules)
            assertEquals((0 until 24).associate { "tool$it" to (it % 2 == 0) }, row.toolApprovalOverrides())
            assertEquals(0, dao.updateSsh(id, "ssh", "{}", 7))
            dao.deleteById(id)
            assertEquals(0, dao.updatePackageMirrors(id, "{}", 8))
            assertEquals(0, dao.updateName(id, "late", 8))
            assertFalse(dao.setToolApproval(id, "late", true))
            assertNull(dao.getById(id))
            dao.upsert(original.copy(id = "remote", type = "SSH", toolApprovals = row.toolApprovals))
            assertEquals(1, dao.updateSsh("remote", "new", "{}", 9))
            assertEquals(row.toolApprovals, dao.getById("remote")?.toolApprovals)
            dao.deleteById("remote")
            assertEquals(0, dao.updateSsh("remote", "late", "{}", 10))
            assertTrue(dao.getAll().isEmpty())
        } finally {
            db.close()
        }
    }
}
