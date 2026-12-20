package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.utils.JsonInstant
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class Migration_90_91_Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val name = "preview-migration-${Uuid.random()}"

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @After
    fun cleanup() {
        instrumentation.targetContext.deleteDatabase(name)
    }

    @Test
    fun fillsPreviewRespectingActiveBranchAndSkippingCorruptNodes() {
        helper.createDatabase(name, 90).apply {
            fun conversation(id: String, activeLeafId: String? = null) = execSQL(
                "INSERT INTO ConversationEntity (id, assistant_id, title, nodes, create_at, update_at, active_leaf_node_id) " +
                    "VALUES (?, 'assistant', 'Test', '[]', 1000, 1000, ?)",
                arrayOf<Any?>(id, activeLeafId),
            )

            fun node(
                id: String,
                conversationId: String,
                index: Int,
                messages: String,
                selectIndex: Int = 0,
                parentId: String? = null,
            ) = execSQL(
                "INSERT INTO message_node (id, conversation_id, node_index, messages, select_index, parent_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(id, conversationId, index, messages, selectIndex, parentId),
            )

            conversation("normal")
            node("normal-0", "normal", 0, JsonInstant.encodeToString(listOf(UIMessage.user("你好"))))
            node(
                "normal-1",
                "normal",
                1,
                JsonInstant.encodeToString(listOf(UIMessage.assistant("旧回复"), UIMessage.assistant("**新**回复"))),
                selectIndex = 1,
                parentId = "normal-0",
            )

            // active_leaf_node_id points to branch A while inactive sibling branch B has higher node_index
            conversation("branched", activeLeafId = "br-a")
            node("br-root", "branched", 0, JsonInstant.encodeToString(listOf(UIMessage.user("根"))))
            node("br-a", "branched", 1, JsonInstant.encodeToString(listOf(UIMessage.assistant("分支 A"))), parentId = "br-root")
            node("br-b", "branched", 2, JsonInstant.encodeToString(listOf(UIMessage.assistant("分支 B"))), parentId = "br-root")

            // Corrupt newest node falls back to older valid node without failing migration
            conversation("broken")
            node("broken-0", "broken", 0, JsonInstant.encodeToString(listOf(UIMessage.user("还能读到的消息"))))
            node("broken-1", "broken", 1, "[{not json", parentId = "broken-0")

            conversation("empty")

            // Eight non-text nodes exhaust the budget. A newer, inactive sibling must stay private.
            conversation("deep", activeLeafId = "d-8")
            node("d-0", "deep", 0, JsonInstant.encodeToString(listOf(UIMessage.user("root"))))
            for (i in 1..8) node("d-$i", "deep", i, "[]", parentId = "d-${i - 1}")
            node("d-sibling", "deep", 9, JsonInstant.encodeToString(listOf(UIMessage.user("inactive"))), parentId = "d-0")

            conversation("legacy", activeLeafId = "l-1")
            node("l-0", "legacy", 0, JsonInstant.encodeToString(listOf(UIMessage.user("previous"))))
            node("l-1", "legacy", 1, "[]")
            node("l-2", "legacy", 2, JsonInstant.encodeToString(listOf(UIMessage.user("later"))), parentId = "l-0")

            val large = JsonInstant.encodeToString(listOf(UIMessage.assistant("x".repeat(3_000_000))))
            for (id in listOf("oversized", "linear")) {
                conversation(id, activeLeafId = if (id == "linear") null else "$id-1")
                node("$id-0", id, 0, JsonInstant.encodeToString(listOf(UIMessage.user("safe"))))
                node("$id-1", id, 1, large, parentId = "$id-0")
            }
            close()
        }

        helper.runMigrationsAndValidate(name, 91, true, Migration_90_91).use { db ->
            val previews = db.query("SELECT id, preview FROM ConversationEntity").use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) {
                        put(cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1))
                    }
                }
            }
            assertEquals("新回复", previews["normal"])
            assertEquals("分支 A", previews["branched"])
            assertEquals("还能读到的消息", previews["broken"])
            assertNull(previews["empty"])
            assertNull(previews.getValue("deep"))
            assertEquals("previous", previews["legacy"])
            assertEquals("safe", previews["oversized"])
            assertEquals("safe", previews["linear"])
        }
    }
}
