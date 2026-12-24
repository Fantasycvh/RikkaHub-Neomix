package app.androidrik.rikkahub.data.sync

import android.content.Context
import android.util.Log
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.data.files.SkillPaths
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.migration.SettingsJsonMigrator
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.sync.s3.S3Client
import app.androidrik.rikkahub.data.sync.s3.S3Config
import app.androidrik.rikkahub.utils.fileSizeToString
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TAG = "S3Sync"

class S3Sync(
    private val settingsStore: SettingsStore,
    private val json: Json,
    private val context: Context,
    private val httpClient: HttpClient,
    private val appDatabase: AppDatabase,
) {
    /** 打包/恢复逻辑委托给共享引擎（原与 WebDavSync 各有一份近乎逐字复制的实现） */
    private val archiveEngine = BackupArchiveEngine(settingsStore, json, context, appDatabase)

    private fun getS3Client(config: S3Config): S3Client {
        return S3Client(config, httpClient)
    }

    suspend fun testS3(config: S3Config) = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        // Test by listing objects with max 1 result
        client.listObjects(maxKeys = 1).getOrThrow()
        Log.i(TAG, "testS3: Connection successful")
    }

    suspend fun backupToS3(config: S3Config, onProgress: (BackupProgress) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            val file = prepareBackupFile(config, onProgress)
            val client = getS3Client(config)
            val key = "${config.backupPrefix()}${file.name}"

            client.uploadObject(
                key = key,
                file = file,
                contentType = "application/zip",
                // S3 上传前会先算 SHA-256 完整读一遍——这段必须上报为 PREPARING，
                // 否则 2.8GB 下进度会长时间停在 0% 像是卡死（见设计稿 §9.1 坑 1）。
                onHashProgress = { hashed, total ->
                    onProgress(BackupProgress(BackupPhase.PREPARING, hashed, total))
                },
                onUploadProgress = { sent, total ->
                    onProgress(BackupProgress(BackupPhase.UPLOADING, sent, total ?: file.length()))
                },
            ).getOrThrow()

            Log.i(TAG, "backupToS3: Uploaded ${file.name} (${file.length().fileSizeToString()})")

            // Clean up temp file
            file.delete()
        }

    suspend fun listBackupFiles(config: S3Config): List<S3BackupItem> = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        val prefix = config.backupPrefix()
        // 翻页取全量：只取首页 1000 条时，>1000 对象的桶里旧备份会静默不可见。
        val objects = client.listAllObjects(
            prefix = prefix,
            maxKeys = 1000
        ).getOrThrow()

        objects
            .filter { it.key.startsWith("${prefix}backup_") && it.key.endsWith(".zip") }
            .map { obj ->
                S3BackupItem(
                    key = obj.key,
                    displayName = obj.key.substringAfterLast("/"),
                    size = obj.size,
                    lastModified = obj.lastModified ?: Instant.EPOCH
                )
            }
            .sortedByDescending { it.lastModified }
    }

    suspend fun restoreFromS3(
        config: S3Config,
        item: S3BackupItem,
        mode: RestoreMode = RestoreMode.OVERWRITE,
        scopeOverride: BackupScope? = null,
        onProgress: (BackupProgress) -> Unit = {},
    ) =
        withContext(Dispatchers.IO) {
            val client = getS3Client(config)
            val backupFile = File(context.cacheDir, item.displayName)

            try {
                // Download backup file directly to file to avoid OOM
                Log.i(TAG, "restoreFromS3: Downloading ${item.displayName}")
                client.downloadObjectToFile(item.key, backupFile) { downloaded, total ->
                    onProgress(BackupProgress(BackupPhase.DOWNLOADING, downloaded, total ?: item.size))
                }.getOrThrow()

                Log.i(TAG, "restoreFromS3: Downloaded ${backupFile.length().fileSizeToString()}")

                // Restore from backup file
                restoreFromBackupFile(backupFile, config, mode, scopeOverride, onProgress)
            } finally {
                // Clean up temp file
                if (backupFile.exists()) {
                    backupFile.delete()
                    Log.i(TAG, "restoreFromS3: Cleaned up temporary backup file")
                }
            }
        }

    suspend fun deleteS3BackupFile(config: S3Config, item: S3BackupItem) = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        client.deleteObject(item.key).getOrThrow()
        Log.i(TAG, "deleteS3BackupFile: Deleted ${item.key}")
    }

    suspend fun prepareBackupFile(config: S3Config, onProgress: (BackupProgress) -> Unit = {}): File =
        settingsStore.settingsFlow.value.let { settings ->
            archiveEngine.prepareBackupFile(settings.backupItems, settings.backupScope, onProgress)
        }

    private suspend fun restoreFromBackupFile(
        backupFile: File,
        config: S3Config,
        mode: RestoreMode,
        scopeOverride: BackupScope?,
        onProgress: (BackupProgress) -> Unit,
    ): RestoreOutcome =
        archiveEngine.restoreFromBackupFile(
            backupFile,
            settingsStore.settingsFlow.value.backupItems,
            mode,
            scopeOverride = scopeOverride,
            onProgress = onProgress,
        )

                }

data class S3BackupItem(
    val key: String,
    val displayName: String,
    val size: Long,
    val lastModified: Instant,
)
