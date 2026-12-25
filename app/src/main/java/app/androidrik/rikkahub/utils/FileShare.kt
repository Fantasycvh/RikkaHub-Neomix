package app.androidrik.rikkahub.utils

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import app.androidrik.common.android.appTempFolder
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.export.sanitizeShareDisplayName
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "FileShare"
private const val SHARE_STAGE_SUBDIR = "share"

/** 超过该阈值的文件不再复制到临时目录，直接回退 4 参 `FileProvider.getUriForFile`。 */
internal const val SHARE_STAGE_MAX_BYTES: Long = 50L * 1024 * 1024

/**
 * 分享本地文件的公共实现（`Export.kt` 与「导出管理」页共用）。
 *
 * 原本这两个函数是 `Export.kt` 的 `private`；导出留存区要有"再分享"能力，
 * 故提为公共工具，避免两处各写一份。
 */

/**
 * 取某文件的 FileProvider URI（authority 由包名推导，与 Manifest 声明一致）。
 *
 * 传入 [displayName] 时走 4 参重载，让 `OpenableColumns.DISPLAY_NAME` 与展示名一致。
 */
fun Context.fileProviderUri(file: File, displayName: String? = null): Uri {
    val authority = "$packageName.fileprovider"
    return if (!displayName.isNullOrBlank()) {
        val safeName = sanitizeShareDisplayName(
            displayName = displayName,
            fallbackExtension = file.extension,
        )
        FileProvider.getUriForFile(this, authority, file, safeName)
    } else {
        FileProvider.getUriForFile(this, authority, file)
    }
}

/**
 * 把待分享文件按清洗后的真实展示名暂存到 `<shareRootDir>/<batchId>/<safeName>`。
 *
 * 这样即使接收方只读取 `uri.lastPathSegment`（不查询 `OpenableColumns.DISPLAY_NAME`），
 * 也能得到真实文件名。源文件不存在、超限或复制失败时返回 `null`，由调用方回退 4 参 URI。
 */
internal fun stageFileForShare(
    source: File,
    displayName: String,
    shareRootDir: File,
    batchId: String = Uuid.random().toString(),
    maxStageBytes: Long = SHARE_STAGE_MAX_BYTES,
): File? {
    if (!source.isFile) return null
    val sourceLength = source.length()
    if (sourceLength > maxStageBytes) return null

    val safeName = sanitizeShareDisplayName(
        displayName = displayName,
        fallbackExtension = source.extension,
    )
    val batchDir = File(shareRootDir, batchId)
    if (!batchDir.exists() && !batchDir.mkdirs()) return null

    val batchCanonical = runCatching { batchDir.canonicalFile }.getOrNull() ?: return null
    val target = allocateUniqueShareTarget(batchDir, safeName)
    val targetCanonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
    if (targetCanonical.parentFile != batchCanonical) return null

    return try {
        source.inputStream().use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        target
    } catch (_: Exception) {
        if (target.exists()) target.delete()
        null
    }
}

/** 为单个待分享文件生成带真实展示名的 URI（优先暂存副本，超限或失败回退 4 参 FileProvider）。 */
suspend fun Context.prepareShareUri(file: File, displayName: String): Uri =
    prepareShareUris(listOf(file to displayName)).single()

/** 为一批待分享文件生成带真实展示名的 URI 列表（共用同一批次目录，同名自动编号）。 */
suspend fun Context.prepareShareUris(items: List<Pair<File, String>>): List<Uri> =
    withContext(Dispatchers.IO) {
        val shareRoot = File(appTempFolder, SHARE_STAGE_SUBDIR)
        val batchId = Uuid.random().toString()
        items.map { (file, displayName) ->
            val staged = try {
                stageFileForShare(
                    source = file,
                    displayName = displayName,
                    shareRootDir = shareRoot,
                    batchId = batchId,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "prepareShareUris: stage failed for $displayName, falling back to 4-arg URI", failure)
                null
            }
            if (staged != null) {
                fileProviderUri(staged)
            } else {
                fileProviderUri(file, displayName)
            }
        }
    }

/** 单个文件走系统分享面板。 */
fun Context.shareFile(uri: Uri, mimeType: String, title: String? = null) {
    val label = title?.takeIf { it.isNotBlank() }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        if (label != null) {
            putExtra(Intent.EXTRA_TITLE, label)
        }
        clipData = ClipData.newRawUri(label, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(
        Intent.createChooser(intent, getString(R.string.chat_page_export_share_via))
    )
}

/** 多文件一起分享（长对话分页导出的多张 PNG 用它）。 */
fun Context.shareFiles(uris: List<Uri>, mimeType: String, title: String? = null) {
    val label = title?.takeIf { it.isNotBlank() }
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = mimeType
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        if (label != null) {
            putExtra(Intent.EXTRA_TITLE, label)
        }
        if (uris.isNotEmpty()) {
            val clip = ClipData.newRawUri(label, uris.first())
            for (index in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[index]))
            }
            clipData = clip
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(
        Intent.createChooser(intent, getString(R.string.chat_page_export_share_via))
    )
}

private fun allocateUniqueShareTarget(dir: File, safeName: String): File {
    val initial = File(dir, safeName)
    if (!initial.exists()) return initial

    val dotIndex = safeName.lastIndexOf('.')
    val hasExtension = dotIndex > 0 && dotIndex < safeName.length - 1
    val stem = if (hasExtension) safeName.substring(0, dotIndex) else safeName
    val suffix = if (hasExtension) safeName.substring(dotIndex) else ""
    var counter = 2
    while (true) {
        val candidate = File(dir, "$stem ($counter)$suffix")
        if (!candidate.exists()) return candidate
        counter += 1
    }
}
