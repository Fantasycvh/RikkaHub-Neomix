package app.androidrik.rikkahub.data.repository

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
