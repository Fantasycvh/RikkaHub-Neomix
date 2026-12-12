package app.androidrik.rikkahub.data.sync.lan

import android.app.Application
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary
import app.androidrik.rikkahub.data.db.entity.SharedMemoryMember
import app.androidrik.rikkahub.data.model.Assistant
import io.pebbletemplates.pebble.PebbleEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files

/** Exercise the real LAN journal with a local manifest and an isolated file tree. No network is needed. */
class SharedMemorySyncTest {
    @Test fun rollbackKeepsAccessButDeleteAndReimportDoNot() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        assumeTrue(base.javaClass == Application::class.java && base.packageName.contains(".backupverification."))
        val root = Files.createTempDirectory(base.cacheDir.toPath(), "sharing-lan-").toFile()
        val app = object : Application() {
            init { attachBaseContext(base) }
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
        val scope = AppScope()
        val db = Room.inMemoryDatabaseBuilder(base, AppDatabase::class.java).build()
        startKoin { modules(module { single { PebbleEngine.Builder().build() } }) }
        try {
            val dao = db.sharedMemoryDao()
            val settings = SettingsStore(app, scope, File(root, "settings.preferences_pb"), dao::forgetAssistants)
            settings.awaitLoaded()
            val reader = Assistant(name = "reader", enableMemory = true)
            val second = Assistant(name = "second")
            settings.update { it.copy(assistants = it.assistants + reader + second) }
            val library = SharedMemoryLibrary(name = "local")
            dao.insert(library)
            val member = SharedMemoryMember(library.id, reader.id.toString())
            dao.addMembers(listOf(member))

            val families = LanFamilyStore(app, settings, db)
            val staging = LanObjectStore(File(root, "staging"))
            val directory = File(root, "capture").apply { mkdirs() }
            val snapshot = families.capture(directory, 10)
            val local = LanSyncInventory(
                LanManifest(LAN_PROTOCOL, LanManifestDevice("a".repeat(64), "local", AppDatabase.SCHEMA_VERSION,
                    LAN_FORMAT_VERSION), assistants = snapshot.entries.filter { it.key.startsWith("assistant:") }),
                snapshot.files, directory,
            )
            val removeReader = LanTombstone("assistant:${reader.id}", 20)
            val removeBoth = LanMergePlan(emptyList(), emptyList(),
                listOf(removeReader, LanTombstone("assistant:${second.id}", 20)), emptyList(), emptyList(), emptyList())
            // A concurrent edit to assistant #2 fails after assistant #1 was already removed.
            settings.update { current ->
                current.copy(assistants = current.assistants.map { if (it.id == second.id) it.copy(name = "edited") else it })
            }
            val failure = runCatching { families.apply(local, removeBoth, staging) }.exceptionOrNull()
            assertEquals("Assistant changed during sync", failure?.message)
            assertTrue(settings.settingsFlow.value.assistants.any { it.id == reader.id })
            assertEquals(listOf(member), dao.members())

            val delete = removeBoth.copy(deleteLocal = listOf(removeReader))
            families.apply(local, delete, staging)
            assertFalse(settings.settingsFlow.value.assistants.any { it.id == reader.id })
            assertTrue(dao.members().isEmpty())

            // Model an orphan in a restored database that did not include the reader's settings.
            dao.addMembers(listOf(member))
            val old = snapshot.entries.single { it.key == removeReader.key }
            families.apply(local, delete.copy(deleteLocal = emptyList(), pull = listOf(old.copy(updateTime = 30))), staging)
            assertTrue(settings.settingsFlow.value.assistants.any { it.id == reader.id })
            assertTrue(dao.members().isEmpty())
            assertEquals(listOf(library), dao.libraries())
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            stopKoin()
            db.close()
            root.deleteRecursively()
        }
    }
}
