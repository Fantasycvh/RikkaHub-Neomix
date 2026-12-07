package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Regression coverage for the independent, local-only worldbook timing state table. */
@RunWith(AndroidJUnit4::class)
class Migration_88_89_Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation, AppDatabase::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrationPreservesConversationsAndMessagesAndAddsEmptyCascadeTable() {
        val name = "worldbook-timing-migration-${UUID.randomUUID()}.db"
        try {
            helper.createDatabase(name, 88).use { db ->
                db.execSQL("INSERT INTO conversationentity (id,assistant_id,title,nodes,create_at,update_at) VALUES ('chat','assistant','Original','[]',1,2)")
                db.execSQL("INSERT INTO message_node (id,conversation_id,node_index,messages,select_index) VALUES ('node','chat',0,'[]',0)")
            }
            helper.runMigrationsAndValidate(name, 89, true).use { db ->
                db.query("SELECT title,nodes,create_at,update_at FROM conversationentity WHERE id='chat'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("Original", it.getString(0))
                    assertEquals("[]", it.getString(1))
                    assertEquals(1L, it.getLong(2))
                    assertEquals(2L, it.getLong(3))
                }
                db.query("SELECT messages,select_index FROM message_node WHERE id='node'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("[]", it.getString(0))
                    assertEquals(0, it.getInt(1))
                }
                db.query("SELECT * FROM conversation_world_book_state").use { assertFalse(it.moveToFirst()) }
                db.execSQL("PRAGMA foreign_keys = ON")
                db.execSQL("INSERT INTO conversation_world_book_state VALUES ('chat','{}',123)")
                db.execSQL("DELETE FROM conversationentity WHERE id='chat'")
                db.query("SELECT * FROM conversation_world_book_state").use { assertFalse(it.moveToFirst()) }
                db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            }
        } finally {
            instrumentation.targetContext.deleteDatabase(name)
        }
    }
}
