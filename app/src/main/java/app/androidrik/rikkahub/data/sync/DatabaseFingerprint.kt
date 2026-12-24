package app.androidrik.rikkahub.data.sync

import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * 当前数据库的一致性摘取（D596 ⑤，适配本仓）。
 *
 * merge 导入时用 `VACUUM main INTO` 生成基准副本并记下其 SHA-256；下次启动换库前对当时的
 * 当前库再做一次同样形状的 `VACUUM INTO` 快照并比对摘要，不一致说明导入之后本机库又变过，
 * 这份合并结果已经过期（不换库，提示重新导入）。
 *
 * 为什么用 `VACUUM INTO` 而不是裸读主文件：WAL 模式下已提交内容可能只在 `-wal` 里；
 * VACUUM INTO 在单个读事务里导出逻辑一致的完整库，和导入侧基准生成方式一致。
 * 必须走 requery 内置 SQLite（与 Room 的 `RequerySQLiteOpenHelperFactory` 同一引擎），
 * 否则系统 SQLite 在旧 Android 上不支持 `VACUUM INTO`，且不同引擎/版本生成的快照字节
 * 未必与 merge 基准一致。
 */
internal object DatabaseFingerprint {

    /** 启动时比对的是原始 VACUUM 快照。清理世界书运行状态会改写副本，必须在取摘要之后。 */
    fun prepareMergeBase(snapshot: File): String {
        val digest = sha256Of(snapshot)
        restoreEmptyWorldBookTimingState(snapshot)
        return digest
    }

    /** @return 64 位小写 hex；[databaseFile] 不存在时返回空串。 */
    fun digest(databaseFile: File, workingDir: File): String {
        if (!databaseFile.isFile) return ""
        if (!workingDir.isDirectory) workingDir.mkdirs()
        val snapshot = File(workingDir, "fingerprint-${System.nanoTime()}.db")
        snapshot.delete()
        return try {
            SQLiteDatabase.openDatabase(
                databaseFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READWRITE,
                // 此时尚未启动 Room，不能让默认损坏处理器删除现库。
                { throw android.database.sqlite.SQLiteDatabaseCorruptException("Cannot fingerprint corrupt database") },
            ).use { db ->
                val escaped = snapshot.absolutePath.replace("'", "''")
                db.execSQL("VACUUM INTO '$escaped'")
            }
            check(snapshot.isFile && snapshot.length() > 0) { "Database fingerprint snapshot failed" }
            sha256Of(snapshot)
        } finally {
            snapshot.delete()
            DatabaseRestoreFiles.sidecarSuffixes().forEach { suffix -> File(snapshot.path + suffix).delete() }
            File(snapshot.path + "-journal").delete()
        }
    }
}
