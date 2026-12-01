package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.utils.JsonInstant
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class Migration_86_87_Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val name = "group-index-migration-${Uuid.random()}"
    @get:Rule val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java,
        emptyList(), RequerySQLiteOpenHelperFactory())

    @After fun cleanup() { instrumentation.targetContext.deleteDatabase(name) }

    @Test fun backfillOnlyValidGroupsWithoutChangingMessages() {
        check(instrumentation.targetContext.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        val owner = Uuid.random()
        val config = JsonInstant.encodeToString(UpstreamConversationConfig(groupChat = GroupChatConfig(
            listOf(GroupChatMember(owner, "旧甲"), GroupChatMember(Uuid.random(), "旧乙")),
        )))
        val snapshots = listOf(config, "{\"enabled\":true}", "{\"groupChat\":{\"members\":[]}}", "bad-json")
        val messages = "[{\"id\":\"candidate-old\",\"parts\":[{\"type\":\"text\",\"text\":\"file:///test.png\"}]},{\"id\":\"candidate-new\"}]"
        helper.createDatabase(name, 86).apply {
            snapshots.forEachIndexed { index, value ->
                execSQL("INSERT INTO conversationentity (id,assistant_id,title,nodes,create_at,update_at,upstream_config,folder_id,sort_order) VALUES (?,?,?,'[]',1,2,?,'old-folder',42)",
                    arrayOf("conversation-$index", owner.toString(), "标题-$index", value))
            }
            execSQL("INSERT INTO message_node (id,conversation_id,node_index,messages,select_index,selected_message_id) VALUES ('node','conversation-0',0,?,1,'candidate-new')", arrayOf(messages))
            close()
        }
        helper.runMigrationsAndValidate(name, 87, true, Migration_86_87).use { db ->
            db.query("SELECT id,assistant_id,title,nodes,upstream_config,folder_id,conversation_kind,sort_order FROM conversationentity ORDER BY id").use { rows ->
                snapshots.forEachIndexed { index, value ->
                    assertTrue(rows.moveToNext())
                    assertEquals("conversation-$index", rows.getString(0))
                    assertEquals(owner.toString(), rows.getString(1))
                    assertEquals("标题-$index", rows.getString(2))
                    assertEquals("[]", rows.getString(3))
                    assertEquals(value, rows.getString(4))
                    assertEquals(if (index == 0) "" else "old-folder", rows.getString(5))
                    assertEquals(if (index == 0) "group" else "direct", rows.getString(6))
                    assertEquals(42L, rows.getLong(7))
                }
                assertFalse(rows.moveToNext())
            }
            db.query("SELECT messages,select_index,selected_message_id FROM message_node WHERE id='node'").use {
                assertTrue(it.moveToFirst()); assertEquals(messages, it.getString(0))
                assertEquals(1, it.getInt(1)); assertEquals("candidate-new", it.getString(2))
            }
        }
    }
}
