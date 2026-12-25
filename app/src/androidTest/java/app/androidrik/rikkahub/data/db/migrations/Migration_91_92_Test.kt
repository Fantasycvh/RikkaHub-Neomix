package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class Migration_91_92_Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val name = "session-control-migration-${Uuid.random()}"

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
    fun addsSessionOverridesAndPermissionModeDefaultsWithoutLosingRows() {
        helper.createDatabase(name, 91).apply {
            execSQL(
                "INSERT INTO ConversationEntity (id, assistant_id, title, nodes, create_at, update_at) " +
                    "VALUES ('legacy', 'assistant', 'Legacy Chat', '[]', 1000, 2000)",
            )
            close()
        }

        helper.runMigrationsAndValidate(name, 92, true).use { db ->
            db.query("SELECT id, title, session_overrides, permission_mode FROM ConversationEntity WHERE id = 'legacy'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("Legacy Chat", cursor.getString(1))
                assertNull(if (cursor.isNull(2)) null else cursor.getString(2))
                assertEquals("guarded", cursor.getString(3))
            }
        }
    }
}
