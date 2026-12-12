package app.androidrik.rikkahub.data.repository

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.ai.SharedMemoryChanged
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import kotlin.uuid.Uuid

/** Real SQLite permissions, migrations and cascades for design-selective-memory-sharing. */
class SharedMemoryInstrumentedTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory(),
    )
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = Assistant(name = "source", enableMemory = true)
    private val reader = Assistant(name = "reader", enableMemory = true)
    private val other = Assistant(name = "other", enableMemory = true)
    private val ownerId = source.id.toString()
    private val readerId = reader.id.toString()
    private val people = MutableStateFlow(listOf(source, reader, other))
    private val db by lazy { Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build() }
    private val repo by lazy { MemoryRepository(db.memoryDao(), RoomMemoryTransactionRunner(db), db.memoryHistoryDao(), db.memoryTrashDao()) }
    private val shares by lazy { SharedMemoryRepository(db, repo, people) }

    @After fun close() = db.close()

    @Test fun upgradeDoesNotShareAnyExistingRows() {
        val name = "share-upgrade-${Uuid.random()}.db"
        try {
            helper.createDatabase(name, 89).use { old ->
                old.execSQL("INSERT INTO MemoryEntity(assistant_id,content,public_id) VALUES('a','private','aa'),('__global__','global','bb')")
            }
            helper.runMigrationsAndValidate(name, 90, true).use { upgraded ->
                for (table in listOf("shared_memory_library", "shared_memory_member", "shared_memory_grant", "MemoryEntity")) {
                    upgraded.query("SELECT COUNT(*) FROM $table").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(if (table == "MemoryEntity") 2 else 0, it.getInt(0))
                    }
                }
            }
        } finally { context.deleteDatabase(name) }
    }

    private suspend fun catalog() = shares.observeCatalog().first()

    private suspend fun update(edit: (LibrarySelection, SharedMemoryCatalog) -> LibrarySelection) {
        val old = catalog()
        val updated = old.copy(libraries = old.libraries.map { edit(it, old) })
        assertTrue(shares.applyChanges(old, updated))
    }

    private suspend fun session(forAssistant: Assistant = reader) = shares.openSession(
        forAssistant, disabled = false, scheduled = false,
        ownPublicIds = repo.getMemoriesOfAssistant(forAssistant.id.toString()).mapTo(hashSetOf()) { it.id },
    )

    @Test fun selectiveUnionIsReadOnlyAndNoImplicitSharing() = runBlocking {
        val a = repo.createMemoryInStore(ownerId, "profile Kotlin", kind = MemoryKind.PROFILE, isAnchor = true, aliases = listOf("Compose"))
        repo.readMemoryInStore(ownerId, a.id)
        val b = repo.addMemory(ownerId, "keep secret")
        repo.addMemory(ownerId, "task", kind = MemoryKind.TASK)
        repo.addMemory(MemoryRepository.GLOBAL_MEMORY_ID, "global")
        val own = repo.addMemory(readerId, "reader entry")
        shares.create("one")
        val second = shares.create("two")
        assertNull(session())
        update { library, state ->
            assertEquals(3, state.entries.size)
            val allowed = state.entries.values.filter { it.publicId in setOf(own.id, a.id) }
            library.withMember(readerId, true).withEntries(allowed, true)
        }
        assertNull(session(other))
        assertNull(session(source))
        assertNull(session(reader.copy(enableMemory = false)))
        assertNull(session(reader.copy(useGlobalMemory = true)))
        assertNull(session(reader.copy(memoryMode = MemoryMode.FILES)))
        assertNull(shares.openSession(reader, true, false, emptySet()))
        assertNull(shares.openSession(reader, false, true, emptySet()))
        val live = requireNotNull(session())
        assertEquals(listOf(a.id), live.entries.map { it.id })
        val received = requireNotNull(live.read(a.id))
        assertTrue(received.sharedReadOnly)
        assertFalse(received.isAnchor)
        assertEquals(0, received.chatReadCount)
        assertEquals(1, repo.getMemoryInStore(ownerId, a.id)!!.chatReadCount)
        assertNull(live.read(b.id))
        assertTrue(live.search(listOf(own), "secret", 20).isEmpty())
        assertEquals(a.id, live.search(listOf(own), "Compose", 20).single().id)
        assertFalse(repo.deleteMemoryInStore(readerId, a.id, a.revision))
        assertTrue(runCatching { repo.updateContentInStore(readerId, a.id, "bad", expectedRevision = a.revision) }.isFailure)
        assertEquals("profile Kotlin", repo.getMemoryInStore(ownerId, a.id)?.content)
        update { library, _ -> if (library.id == second.id) library.withMember(readerId, false) else library }
        live.verify()
        assertNotNull(session())
        val before = catalog()
        assertTrue(shares.applyChanges(before, before.copy(libraries = before.libraries.filter { it.id == second.id })))
        assertTrue(runCatching { live.verify() }.exceptionOrNull() is SharedMemoryChanged)
        assertNull(session())
        assertNotNull(repo.getMemoryInStore(ownerId, a.id))
        assertEquals(1, db.sharedMemoryDao().libraries().size)
        assertEquals(2, db.sharedMemoryDao().grants().size)
    }

    @Test fun ambiguousRestoredPublicIdsAreHiddenEvenWhenTheOtherStoreIsGlobal() = runBlocking {
        val a = repo.addMemory(ownerId, "private", aliases = listOf("first", "second"))
        shares.create("one")
        update { lib, state ->
            assertEquals(listOf("first", "second"), state.entries.getValue(a.sortKey).aliases)
            lib.withMember(readerId, true).withEntries(state.entries.values, true)
        }
        val session = requireNotNull(session())
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO MemoryEntity(assistant_id, content, public_id) VALUES ('__global__', 'global', ?)",
            arrayOf(a.id),
        )
        assertTrue(catalog().entries.isEmpty())
        assertTrue(runCatching { session.verify() }.exceptionOrNull() is SharedMemoryChanged)
        assertNull(session(reader))
    }

    @Test fun versionConfirmationIsPerLibraryAndCannotRaceThePreview() = runBlocking {
        val a = repo.addMemory(ownerId, "old")
        val first = shares.create("one")
        shares.create("two")
        update { lib, state ->
            lib.withMember(if (lib.id == first.id) readerId else other.id.toString(), true)
                .withEntries(state.entries.values, true)
        }
        val live = requireNotNull(session())
        val before = catalog()
        val requested = before.replace(before.libraries.first().withMember(ownerId, true))
        repo.updateContentInStore(ownerId, a.id, "new", expectedRevision = a.revision, actor = "CONSOLIDATOR")
        assertFalse(shares.applyChanges(before, requested))
        assertNull(session())
        assertNull(session(other))
        assertTrue(runCatching { live.read(a.id) }.exceptionOrNull() is SharedMemoryChanged)
        update { lib, state -> if (lib.id == first.id) lib.withEntries(state.entries.values, true) else lib }
        assertEquals("new", session()!!.read(a.id)!!.content)
        assertNull(session(other))
        val fresh = catalog()
        update { lib, _ -> lib.withMember(readerId, false) }
        assertFalse(shares.applyChanges(fresh, fresh.copy(libraries = emptyList())))
        assertEquals(2, catalog().libraries.size)
    }

    @Test fun sourceDeletionRestoreAndRecipientRemovalDoNotResurrectGrants() = runBlocking {
        val a = repo.addMemory(ownerId, "original")
        shares.create("only")
        update { lib, state -> lib.withMember(readerId, true).withEntries(state.entries.values, true) }
        val before = catalog()
        val session = requireNotNull(session())
        people.value = listOf(reader, other)
        assertTrue(runCatching { session.verify() }.exceptionOrNull() is SharedMemoryChanged)
        people.value = listOf(source, reader, other)
        assertTrue(repo.deleteMemoryInStore(ownerId, a.id, a.revision))
        assertTrue(db.sharedMemoryDao().grants().isEmpty())
        assertFalse(shares.applyChanges(before, before))
        val trash = repo.listTrash(ownerId).single().tombstone
        repo.restoreTrash(ownerId, trash.memoryId, trash.revision)
        assertNull(session(reader))
        update { lib, state -> lib.withEntries(state.entries.values, true) }
        assertNotNull(session(reader))
        shares.forgetAssistant(readerId)
        assertNull(session(reader))
        assertEquals(1, catalog().libraries.single().grants.size)
        shares.forgetAssistant(ownerId)
        assertTrue(db.sharedMemoryDao().grants().isEmpty())
    }
}
