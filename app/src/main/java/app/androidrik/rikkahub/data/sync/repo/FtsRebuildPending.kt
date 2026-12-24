package app.androidrik.rikkahub.data.sync.repo

import app.androidrik.rikkahub.data.files.FileFolders
import java.io.File
import java.io.FileOutputStream

/**
 * P2 逻辑对象快照恢复后的搜索索引重建标记。
 *
 * FTS（`message_fts*`）是可重建派生数据且体积占比最大，不进入 DB 对象快照；恢复换库后
 * 必须按恢复后的消息重新分词。标记在**恢复已 stage、进程重启前**写入，启动期 Room 打开后
 * 由 [app.androidrik.rikkahub.RikkaHubApp] 触发全量重建，成功后删除。
 *
 * 文件存在即待重建（空文件也算），所以写入无需原子换名——只可能「多重建一次」，不会漏。
 */
internal object FtsRebuildPending {
    private const val MARKER = "fts_rebuild_pending"

    fun markerFile(filesDir: File): File = File(File(filesDir, FileFolders.BACKUP_INDEX), MARKER)

    // 索引损坏与快照恢复分开标记。旧库重建完成时不能清掉待换入的新库的标记。
    private fun recoveryMarker(filesDir: File) = File(markerFile(filesDir).parentFile, "fts_recovery_pending")

    fun isPending(filesDir: File): Boolean = markerFile(filesDir).isFile || recoveryMarker(filesDir).isFile

    fun mark(filesDir: File) = writeMarker(markerFile(filesDir))

    fun markRecovery(filesDir: File) = writeMarker(recoveryMarker(filesDir))

    fun clearRecovery(filesDir: File) {
        recoveryMarker(filesDir).delete()
    }

    private fun writeMarker(marker: File) {
        val dir = marker.parentFile ?: return
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create backup index directory" }
        FileOutputStream(marker).use { out ->
            out.write(System.currentTimeMillis().toString().toByteArray())
            out.fd.sync()
        }
    }

    fun clear(filesDir: File) {
        markerFile(filesDir).delete()
    }
}
