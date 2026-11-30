package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * DB 84→85 手写迁移（MineChat 二轮批次 4）的设备级验证：
 * 文档表加 `source` 列 + 向量列 JSON→BLOB 回填（含损坏行置 0 字节的诚实降级）。
 * 真机验证项（设计稿 §八.4：旧向量库升级后检索正常、体积对账）以此为准。
 */
@RunWith(AndroidJUnit4::class)
class Migration_84_85_Test {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testNames = mutableListOf<String>()

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @After
    fun tearDown() {
        testNames.forEach { name ->
            check(name.startsWith("rag-84-85-test-"))
            context.deleteDatabase(name)
        }
    }

    private fun newName(): String = "rag-84-85-test-${UUID.randomUUID()}".also { testNames.add(it) }

    private fun seedVersion84(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO knowledge_bases (id, name, embedding_model_id, top_k, similarity_threshold, dimensions, created_at) " +
                "VALUES ('kb', '测试库', '', 5, 0.5, NULL, 1)"
        )
        db.execSQL(
            "INSERT INTO knowledge_base_documents (id, kb_id, file_name, content, indexed, chunk_count, error, created_at) " +
                "VALUES ('doc1', 'kb', 'spec.pdf', 'content', 1, 2, NULL, 1)"
        )
        db.execSQL(
            "INSERT INTO knowledge_base_embeddings (kb_id, document_id, chunk_index, chunk_text, vector) " +
                "VALUES ('kb', 'doc1', 0, 'chunk0', '${Json.encodeToString(listOf(0.25f, -1.5f, 2f))}')"
        )
        db.execSQL(
            "INSERT INTO knowledge_base_embeddings (kb_id, document_id, chunk_index, chunk_text, vector) " +
                "VALUES ('kb', 'doc1', 1, 'chunk1', 'not-json')"
        )
    }

    @Test
    fun migrateEmpty84To85_rebuildsDeclaredVectorType() {
        val name = newName()
        helper.createDatabase(name, 84).close()
        helper.runMigrationsAndValidate(name, 85, true, Migration_84_85).use { db ->
            db.query("SELECT COUNT(*) FROM knowledge_base_embeddings").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }
    }

    @Test
    fun migrate84To85_addsSourceAndConvertsVectorsToLittleEndianBlob() {
        val name = newName()
        helper.createDatabase(name, 84).apply {
            seedVersion84(this)
            execSQL("INSERT INTO knowledge_base_embeddings (id,kb_id,document_id,chunk_index,chunk_text,vector) VALUES (100,'kb','doc1',2,'deleted','[]')")
            execSQL("DELETE FROM knowledge_base_embeddings WHERE id=100")
            close()
        }
        helper.runMigrationsAndValidate(name, 85, true, Migration_84_85).use { db ->
            // source 列已加、旧行为 NULL
            db.query("SELECT source FROM knowledge_base_documents WHERE id = 'doc1'").use {
                assertTrue(it.moveToFirst())
                assertEquals(null, it.getString(0))
            }
            // 合法 JSON 行：转 LE BLOB 且值逐位保留
            db.query("SELECT vector FROM knowledge_base_embeddings WHERE chunk_index = 0").use {
                assertTrue(it.moveToFirst())
                val bytes = it.getBlob(0)
                assertEquals(12, bytes.size)
                val floats = FloatArray(3)
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
                assertEquals(listOf(0.25f, -1.5f, 2f).toFloatArray().toList(), floats.toList())
            }
            // 损坏行：诚实降级为 0 字节（cosine 恒 0，检索自然淘汰）
            db.query("SELECT vector FROM knowledge_base_embeddings WHERE chunk_index = 1").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getBlob(0).size)
            }
            db.query("SELECT id,kb_id,document_id,chunk_text FROM knowledge_base_embeddings ORDER BY id").use {
                assertTrue(it.moveToFirst())
                assertEquals(1L, it.getLong(0))
                assertEquals("kb", it.getString(1))
                assertEquals("doc1", it.getString(2))
                assertEquals("chunk0", it.getString(3))
                assertTrue(it.moveToNext())
                assertEquals(2L, it.getLong(0))
            }
            db.execSQL("INSERT INTO knowledge_base_embeddings (kb_id,document_id,chunk_index,chunk_text,vector) VALUES ('kb','doc1',2,'new',X'0000803F')")
            db.query("SELECT id FROM knowledge_base_embeddings WHERE chunk_text='new'").use {
                assertTrue(it.moveToFirst())
                assertEquals(101L, it.getLong(0))
            }
        }
    }
}
