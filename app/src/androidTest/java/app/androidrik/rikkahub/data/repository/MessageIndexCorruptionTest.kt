package app.androidrik.rikkahub.data.repository

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.fts.MessageFtsManager
import app.androidrik.rikkahub.data.db.fts.createMessageFtsTables
import app.androidrik.rikkahub.data.db.keepFilesOnCorruptionFactory
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.sync.repo.FtsRebuildPending
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.SQLiteCustomExtension
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

/** 上游 `a09e4dc54`（#2479）：FTS 索引损坏不能删掉整个数据库，只重建索引。 */
@RunWith(AndroidJUnit4::class)
class MessageIndexCorruptionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var directory: File
    private lateinit var databaseFile: File
    private lateinit var database: AppDatabase
    private lateinit var repository: ConversationRepository

    @Before
    fun setUp() {
        directory = Files.createTempDirectory(context.cacheDir.toPath(), "fts-corruption-test-").toFile()
        databaseFile = File(directory, "db")
        val factory = RequerySQLiteOpenHelperFactory(
            listOf(
                RequerySQLiteOpenHelperFactory.ConfigurationOptions { options ->
                    options.customExtensions.add(
                        SQLiteCustomExtension(
                            context.applicationInfo.nativeLibraryDir + "/libsimple",
                            null,
                        )
                    )
                    options
                }
            )
        )
        database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.path)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    createMessageFtsTables(db)
                }
            })
            .openHelperFactory(keepFilesOnCorruptionFactory(factory))
            .build()
        val scope = AppScope()
        val files = FilesManager(
            object : android.content.ContextWrapper(context) {
                override fun getFilesDir(): File = directory
            },
            FilesRepository(database.managedFileDao()),
            scope,
            SettingsStore(context, scope, File(directory, "test.preferences_pb")),
        )
        repository = ConversationRepository(
            database.conversationDao(),
            database.messageNodeDao(),
            database.favoriteDao(),
            database,
            files,
            MessageFtsManager(database),
            database.compressionCheckpointDao(),
            messageFileRefDAO = database.messageFileRefDao(),
            appScope = scope,
        )
    }

    @After
    fun tearDown() {
        database.close()
        directory.deleteRecursively()
    }

    @Test
    fun interruptedRebuildIsClearedOnlyAfterSuccessfulRetry() = runBlocking {
        val files = directory
        val conversation = Conversation.ofId(
            Uuid.random(), messages = listOf(MessageNode.of(UIMessage.user("retry"))),
        )
        repository.insertConversation(conversation)
        FtsRebuildPending.markRecovery(files)
        try {
            assertTrue(runCatching { repository.rebuildAllIndexes { _, _ -> error("interrupted") } }.isFailure)
            assertTrue(FtsRebuildPending.isPending(files))
            repository.rebuildAllIndexes()
            assertTrue(!FtsRebuildPending.isPending(files))
        } finally {
            FtsRebuildPending.clearRecovery(files)
        }
    }

    @Test
    fun healthyIndexIsNeverReset() = runBlocking {
        val conversation = Conversation.ofId(
            Uuid.random(), messages = listOf(MessageNode.of(UIMessage.user("healthy"))),
        )
        repository.insertConversation(conversation)
        assertTrue(!MessageFtsManager(database).resetIfOnlyIndexCorrupt())
        assertEquals(1, repository.searchMessages("healthy").size)
    }

    @Test
    fun rejectedConversationDeletionKeepsSearchResults() = runBlocking {
        val conversation = Conversation.ofId(
            Uuid.random(), messages = listOf(MessageNode.of(UIMessage.user("rollback"))),
        )
        repository.insertConversation(conversation)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_delete BEFORE DELETE ON ConversationEntity " +
                "BEGIN SELECT RAISE(ABORT, 'delete refused'); END"
        )
        assertTrue(runCatching { repository.deleteConversation(conversation) }.isFailure)
        assertNotNull(repository.getConversationById(conversation.id))
        assertEquals(1, repository.searchMessages("rollback").size)
    }

    @Test
    fun deletionAfterIndexCorruptionDoesNotLeaveOrphans() = runBlocking {
        val doomed = Conversation.ofId(
            Uuid.random(), messages = listOf(MessageNode.of(UIMessage.user("doomed"))),
        )
        val survivor = Conversation.ofId(
            Uuid.random(), messages = listOf(MessageNode.of(UIMessage.user("survivor"))),
        )
        repository.insertConversation(doomed)
        repository.insertConversation(survivor)
        val db = database.openHelper.writableDatabase
        db.execSQL("DELETE FROM message_fts_data WHERE id > 10")
        repository.deleteConversation(doomed)
        withTimeout(10_000) {
            while (repository.searchMessages("survivor").size != 1) delay(50)
        }
        assertTrue(repository.getConversationById(doomed.id) == null)
        db.query("SELECT conversation_id FROM message_fts").use {
            assertEquals(1, it.count)
            assertTrue(it.moveToFirst())
            assertEquals(survivor.id.toString(), it.getString(0))
        }
    }

    @Test
    fun corruptIndexKeepsDatabaseAndRebuildsIndex() = runBlocking {
        val conversation = Conversation.ofId(
            Uuid.random(),
            messages = listOf(MessageNode.of(UIMessage.user("hello corruption"))),
        )
        repository.insertConversation(conversation)
        assertEquals(1, repository.searchMessages("hello").size)

        // 删掉 FTS5 的索引段（10 是结构记录，之后是段数据），查询时 FTS5 会报 SQLITE_CORRUPT_VTAB
        database.openHelper.writableDatabase.execSQL("DELETE FROM message_fts_data WHERE id > 10")

        assertEquals(emptyList<Any>(), repository.searchMessages("hello"))
        assertTrue("database file must not be deleted", databaseFile.exists())
        assertNotNull(repository.getConversationById(conversation.id))

        // 不手动重建：损坏后自动安排的后台重建应当把索引补回来
        withTimeout(10_000) {
            while (repository.searchMessages("hello").size != 1) delay(50)
        }

        // 索引恢复后，保存会话也能正常更新索引
        repository.updateConversation(
            conversation.copy(messageNodes = listOf(MessageNode.of(UIMessage.user("goodbye corruption"))))
        )
        assertEquals(1, repository.searchMessages("goodbye").size)
    }
}
