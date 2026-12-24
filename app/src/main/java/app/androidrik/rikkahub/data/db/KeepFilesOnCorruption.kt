package app.androidrik.rikkahub.data.db

import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper

private const val TAG = "KeepFilesOnCorruption"

/**
 * 默认的 [SupportSQLiteOpenHelper.Callback.onCorruption] 遇到任何 SQLITE_CORRUPT（包括只是 FTS 索引
 * 与内容对不上的 SQLITE_CORRUPT_VTAB）都会把库文件连同 -wal、-shm 一起删掉，下次打开就是一个空库，
 * 用户的全部对话随之消失（上游 #2479 机制；本次吸收上游 `a09e4dc54`）。
 *
 * 这里改成只记日志、保留文件：异常照常抛给调用方，打不开库时进程崩溃后会进入安全模式，用户还能导出数据。
 * 消息索引表本身是派生数据，索引损坏由 [app.androidrik.rikkahub.data.repository.ConversationRepository]
 * 用 `MessageFtsManager.resetIfOnlyIndexCorrupt()` 单独重建，不会走到删库。
 */
fun keepFilesOnCorruptionFactory(
    delegate: SupportSQLiteOpenHelper.Factory,
): SupportSQLiteOpenHelper.Factory = KeepFilesOnCorruptionFactory(delegate)

private class KeepFilesOnCorruptionFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory,
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        delegate.create(
            SupportSQLiteOpenHelper.Configuration(
                context = configuration.context,
                name = configuration.name,
                callback = KeepFilesOnCorruptionCallback(configuration.callback),
                useNoBackupDirectory = configuration.useNoBackupDirectory,
                allowDataLossOnRecovery = configuration.allowDataLossOnRecovery,
            )
        )
}

internal class KeepFilesOnCorruptionCallback(
    private val delegate: SupportSQLiteOpenHelper.Callback,
) : SupportSQLiteOpenHelper.Callback(delegate.version) {
    override fun onConfigure(db: SupportSQLiteDatabase) = delegate.onConfigure(db)

    override fun onCreate(db: SupportSQLiteDatabase) = delegate.onCreate(db)

    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        delegate.onUpgrade(db, oldVersion, newVersion)

    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        delegate.onDowngrade(db, oldVersion, newVersion)

    override fun onOpen(db: SupportSQLiteDatabase) = delegate.onOpen(db)

    override fun onCorruption(db: SupportSQLiteDatabase) {
        Log.e(TAG, "onCorruption: database reported corrupt, keeping files: ${db.path}")
    }
}
