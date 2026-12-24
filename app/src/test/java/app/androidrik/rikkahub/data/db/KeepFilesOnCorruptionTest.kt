package app.androidrik.rikkahub.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * 上游 `a09e4dc54`（#2479）：onCorruption 不能再走默认删库逻辑，只能记日志保留文件；
 * 其它生命周期回调必须原样转发给 Room 的 delegate。
 */
class KeepFilesOnCorruptionTest {

    private class RecordingDelegate : SupportSQLiteOpenHelper.Callback(7) {
        var corruptionReported = false
        var configured = false
        var created = false
        var opened = false

        override fun onConfigure(db: SupportSQLiteDatabase) {
            configured = true
        }

        override fun onCreate(db: SupportSQLiteDatabase) {
            created = true
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

        override fun onOpen(db: SupportSQLiteDatabase) {
            opened = true
        }

        override fun onCorruption(db: SupportSQLiteDatabase) {
            corruptionReported = true
        }
    }

    private fun fakeDatabase(): SupportSQLiteDatabase = Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getPath" -> "fake.db"
            "toString" -> "FakeSupportSQLiteDatabase"
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                else -> null
            }
        }
    } as SupportSQLiteDatabase

    @Test
    fun `onCorruption keeps files and does not invoke default deletion callback`() {
        val delegate = RecordingDelegate()
        val callback = KeepFilesOnCorruptionCallback(delegate)

        callback.onCorruption(fakeDatabase())

        assertFalse("delegate onCorruption would delete .db/-wal/-shm", delegate.corruptionReported)
    }

    @Test
    fun `lifecycle callbacks are forwarded to delegate and version matches`() {
        val delegate = RecordingDelegate()
        val callback = KeepFilesOnCorruptionCallback(delegate)
        val db = fakeDatabase()

        assertEquals(7, callback.version)
        callback.onConfigure(db)
        callback.onCreate(db)
        callback.onOpen(db)

        assertEquals(true, delegate.configured)
        assertEquals(true, delegate.created)
        assertEquals(true, delegate.opened)
    }
}
