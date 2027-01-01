package app.androidrik.rikkahub.data.repository

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

class MemoryRelationInstrumentedTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java, emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db by lazy { Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build() }
    private val repo by lazy {
        MemoryRepository(db.memoryDao(), RoomMemoryTransactionRunner(db), db.memoryHistoryDao(), db.memoryTrashDao())
    }

    @After
    fun close() = db.close()

    @Test
    fun upgradeDoesNotInventRelations() {
        val name = "relation-upgrade-${Uuid.random()}.db"
        try {
            helper.createDatabase(name, 94).use { old ->
                old.execSQL("INSERT INTO MemoryEntity(assistant_id,content,public_id) VALUES('a','work','aa')")
            }
            helper.runMigrationsAndValidate(name, 95, true).use { upgraded ->
                upgraded.query("SELECT COUNT(*) FROM memory_relation").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(0, it.getInt(0))
                }
                upgraded.query("SELECT public_id FROM MemoryEntity").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("aa", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun isolateStoresRejectStaleImportsAndRestoreOnlyTheOriginalRow() = runBlocking {
        val dao = db.memoryRelationDao()
        val a = repo.createMemoryInStore("owner", "job")
        val b = repo.createMemoryInStore("owner", "review")
        val other = repo.createMemoryInStore("other", "foreign")
        val edge = MemoryRelation(a.id, b.id, MemoryRelationType.RELATED)
        assertFalse(dao.change("owner", null, edge.copy(toId = a.id)))
        assertFalse(dao.change("owner", null, edge.copy(toId = other.id)))
        assertFalse(dao.change("other", null, edge))
        assertTrue(dao.change("owner", null, edge))
        assertFalse(dao.change("owner", null, edge.copy(fromId = b.id, toId = a.id)))
        assertTrue(dao.list("other").isEmpty())
        val replacement = edge.copy(type = MemoryRelationType.FOLLOW_UP)
        assertTrue(dao.change("owner", edge, replacement))
        assertFalse(dao.change("owner", edge, null))
        assertTrue(repo.deleteMemoryInStore("owner", b.id, b.revision))
        assertTrue(dao.observe("owner").first().isEmpty())
        repo.createMemoryInStore("owner", "review")
        assertTrue(dao.list("owner").isEmpty())
        val trash = db.memoryTrashDao().list("owner").single()
        val restored = repo.restoreTrash("owner", trash.memoryId, trash.revision)
        assertEquals(replacement, dao.observe("owner").first().single().relation())
        val expected = mapOf(a.id to a.revision, b.id to b.revision)
        assertEquals(0, dao.merge("owner", listOf(edge), expected))
        assertEquals(1, dao.merge("owner", listOf(edge), expected + (b.id to restored.revision)))
        assertFalse(dao.change("owner", edge, replacement))
        assertEquals(2, dao.list("owner").size)
        assertTrue(dao.change("owner", replacement, null))
        assertEquals(edge.canonical(), dao.list("owner").single().relation())
    }
}
