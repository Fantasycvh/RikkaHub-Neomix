package app.androidrik.rikkahub.utils

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory

import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

private const val TAG = "ContextUtil"

/**
 * Read clipboard data as text, or null when the platform refuses the read.
 *
 * Android can refuse a clipboard read (app op denied, background focus, work profile, some OEM
 * builds) — a refusal must degrade to "no text" here instead of throwing into the caller.
 */
fun Context.readClipboardTextOrNull(): String? = runCatching {
    val clipboardManager =
        getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val clip = clipboardManager.primaryClip ?: return@runCatching ""
    val item = clip.getItemAt(0) ?: return@runCatching ""
    item.text?.toString() ?: ""
}.onFailure {
    Log.w(TAG, "readClipboardText: clipboard read refused by platform", it)
}.getOrNull()

/**
 * Read clipboard data as text; a refused read is indistinguishable from an empty clipboard.
 */
fun Context.readClipboardText(): String = readClipboardTextOrNull() ?: ""

/**
 * 发起添加群流程
 *
 * @param key 由官网生成的key
 * @return 返回true表示呼起手Q成功，返回false表示呼起失败
 */
fun Context.joinQQGroup(key: String?): Boolean {
    val intent = Intent(Intent.ACTION_VIEW)
    intent.setData(("mqqopensdkapi://bizAgent/qm/qr?url=http%3A%2F%2Fqm.qq.com%2Fcgi-bin%2Fqm%2Fqr%3Ffrom%3Dapp%26p%3Dandroid%26jump_from%3Dwebapi%26k%3D$key").toUri())
    // 此Flag可根据具体产品需要自定义，如设置，则在加群界面按返回，返回手Q主界面，不设置，按返回会返回到呼起产品界面    //intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
        return true
    } catch (e: java.lang.Exception) {
        // 未安装手Q或安装的版本不支持
        return false
    }
}

/**
 * Write text into clipboard
 */
fun Context.writeClipboardText(text: String) {
    val clipboardManager =
        getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    runCatching {
        clipboardManager.setPrimaryClip(android.content.ClipData.newPlainText("text", text))
        Log.i(TAG, "writeClipboardText: $text")
    }.onFailure {
        Log.e(TAG, "writeClipboardText: $text", it)
        Toast.makeText(this, "Failed to write text into clipboard", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Whether the app has been granted the "Usage access" special permission
 * (android.permission.PACKAGE_USAGE_STATS), required to query screen usage time.
 */
fun Context.hasUsageStatsPermission(): Boolean {
    val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
    } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
    }
    return mode == AppOpsManager.MODE_ALLOWED
}

/**
 * Open the system "Usage access" settings page so the user can grant the
 * PACKAGE_USAGE_STATS permission manually.
 */
fun Context.openUsageAccessSettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.onFailure {
        Log.e(TAG, "openUsageAccessSettings failed", it)
    }
}

/** Open the system accessibility settings so the user can enable Phone Use. */
fun Context.openAccessibilitySettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Log.e(TAG, "openAccessibilitySettings failed", it)
    }
}

/**
 * Open a url
 */
fun Context.openUrl(url: String) {
    Log.i(TAG, "openUrl: $url")
    runCatching {
        val intent = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
        intent.launchUrl(this, url.toUri())
    }.onFailure {
        it.printStackTrace()
        Toast.makeText(this, "Failed to open URL: $url", Toast.LENGTH_SHORT).show()
    }
}

/**
 * 用系统应用打开文件，文件要在 FileProvider 能访问的目录里（如 cacheDir）。
 */
fun Context.openFile(file: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(intent, null))
}

fun Context.getActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) {
            return context
        }
        context = context.baseContext
    }
    return null
}

fun Context.getComponentActivity(): ComponentActivity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is ComponentActivity) {
            return context
        }
        context = context.baseContext
    }
    return null
}

fun ContentResolver.openTruncatingOutputStream(uri: Uri): OutputStream? =
    runCatching { openOutputStream(uri, "wt") }.getOrNull()
        ?: openOutputStream(uri)

fun Context.exportImage(
    activity: Activity,
    bitmap: Bitmap,
    fileName: String = "RikkaHub_${System.currentTimeMillis()}.png"
) {
    tryExportImage(activity, bitmap, fileName)
}

internal fun Context.tryExportImage(activity: Activity, bitmap: Bitmap, fileName: String): Boolean =
    saveGalleryMedia(activity = activity, fileName = fileName, mimeType = "image/png") { stream ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG compression failed" }
    }

private fun Context.saveGalleryMedia(
    activity: Activity,
    fileName: String,
    mimeType: String,
    writeContent: (OutputStream) -> Unit,
): Boolean {
    // 检查存储权限（Android 9及以下需要）
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            activity.runOnUiThread {
                ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
            }
            return false
        }
    }

    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10及以上使用MediaStore API
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
            val uri = checkNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues))
            try {
                checkNotNull(contentResolver.openOutputStream(uri)).use(writeContent)
            } catch (e: Exception) {
                runCatching { contentResolver.delete(uri, null, null) }
                throw e
            }
        } else {
            // Android 9及以下直接写入文件
            val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            imagesDir.mkdirs()
            val image = File(imagesDir, fileName)
            FileOutputStream(image).use(writeContent)

            // 通知图库更新
            val mediaScanIntent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
            mediaScanIntent.data = Uri.fromFile(image)
            sendBroadcast(mediaScanIntent)
        }
        Log.i(TAG, "Image saved successfully: $fileName")
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to save image", e)
        false
    }
}

fun Context.exportImageFile(
    activity: Activity,
    file: File,
    fileName: String? = null,
) {
    tryExportImageFile(activity, file, fileName)
}

internal fun resolveImageMimeAndExtension(
    fileName: String,
    probedMime: String? = null,
): Pair<String, String> {
    val mimeFromProbe = probedMime?.trim()?.lowercase()?.takeIf { it.startsWith("image/") }
    if (mimeFromProbe != null) {
        val ext = when (mimeFromProbe) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/png" -> "png"
            "image/bmp", "image/x-ms-bmp" -> "bmp"
            else -> fileName.substringAfterLast('.', "").lowercase().takeIf { it.isNotBlank() } ?: "png"
        }
        val normalizedMime = if (mimeFromProbe == "image/jpg") "image/jpeg" else mimeFromProbe
        return normalizedMime to ext
    }
    return when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg" to "jpg"
        "webp" -> "image/webp" to "webp"
        "gif" -> "image/gif" to "gif"
        "bmp" -> "image/bmp" to "bmp"
        else -> "image/png" to "png"
    }
}

internal fun Context.tryExportImageFile(
    activity: Activity,
    file: File,
    fileName: String? = null,
): Boolean {
    if (!file.isFile) return false
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
    val (mimeType, ext) = resolveImageMimeAndExtension(file.name, bounds.outMimeType)
    val resolvedFileName = fileName?.takeIf { it.isNotBlank() } ?: "RikkaHub_${System.currentTimeMillis()}.$ext"
    return saveGalleryMedia(
        activity = activity,
        fileName = resolvedFileName,
        mimeType = mimeType,
    ) { stream ->
        file.inputStream().use { input ->
            input.copyTo(stream)
            stream.flush()
        }
    }
}
