package app.androidrik.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.db.AppDatabase
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class Migration_85_86_Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val name = "rag-budget-migration-${UUID.randomUUID()}"
    @get:Rule val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java,
        emptyList(), RequerySQLiteOpenHelperFactory())

    @After fun cleanup() { instrumentation.targetContext.deleteDatabase(name) }

    @Test fun oldKnowledgeBaseKeepsDefaultsAndIndexedContent() {
        helper.createDatabase(name, 85).apply {
            execSQL("INSERT INTO knowledge_bases (id,name,embedding_model_id,top_k,similarity_threshold,created_at) VALUES ('kb','old','',5,0.5,1)")
            execSQL("INSERT INTO knowledge_base_documents (id,kb_id,file_name,content,indexed,chunk_count,created_at) VALUES ('doc','kb','notes','content',1,1,1)")
            execSQL("INSERT INTO knowledge_base_embeddings (kb_id,document_id,chunk_index,chunk_text,vector) VALUES ('kb','doc',0,'chunk',X'0000803F')")
            close()
        }
        helper.runMigrationsAndValidate(name, 86, true).use { db ->
            db.query("SELECT chunk_size,chunk_overlap,import_max_chars,embedding_batch_size FROM knowledge_bases WHERE id='kb'").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf(512,128,500000,20), (0..3).map(it::getInt))
            }
            db.query("SELECT indexed,chunk_count,content FROM knowledge_base_documents WHERE id='doc'").use {
                assertTrue(it.moveToFirst()); assertEquals(1,it.getInt(0)); assertEquals(1,it.getInt(1)); assertEquals("content",it.getString(2))
            }
            db.query("SELECT vector FROM knowledge_base_embeddings WHERE document_id='doc'").use {
                assertTrue(it.moveToFirst()); assertArrayEquals(byteArrayOf(0,0,-128,63),it.getBlob(0))
            }
        }
    }

    @Test fun version84MigratesThroughVectorConversionAndBudgetDefaults() {
        helper.createDatabase(name, 84).apply {
            execSQL("INSERT INTO knowledge_bases (id,name,embedding_model_id,top_k,similarity_threshold,created_at) VALUES ('kb','old','',5,0.5,1)")
            execSQL("INSERT INTO knowledge_base_documents (id,kb_id,file_name,content,indexed,chunk_count,created_at) VALUES ('doc','kb','notes','content',1,1,1)")
            execSQL("INSERT INTO knowledge_base_embeddings (id,kb_id,document_id,chunk_index,chunk_text,vector) VALUES (42,'kb','doc',0,'chunk','[1.0]')")
            close()
        }
        helper.runMigrationsAndValidate(name, 86, true, Migration_84_85).use { db ->
            db.query("SELECT chunk_size,chunk_overlap,import_max_chars,embedding_batch_size FROM knowledge_bases WHERE id='kb'").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf(512,128,500000,20), (0..3).map(it::getInt))
            }
            db.query("SELECT source,content,indexed FROM knowledge_base_documents WHERE id='doc'").use {
                assertTrue(it.moveToFirst())
                assertTrue(it.isNull(0))
                assertEquals("content", it.getString(1))
                assertEquals(1, it.getInt(2))
            }
            db.query("SELECT id,vector,typeof(vector) FROM knowledge_base_embeddings WHERE document_id='doc'").use {
                assertTrue(it.moveToFirst())
                assertEquals(42L, it.getLong(0))
                assertArrayEquals(byteArrayOf(0,0,-128,63), it.getBlob(1))
                assertEquals("blob", it.getString(2))
            }
        }
    }
}
