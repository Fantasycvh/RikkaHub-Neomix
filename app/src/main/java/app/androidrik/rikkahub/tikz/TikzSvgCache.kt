package app.androidrik.rikkahub.tikz

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * TikZ 渲染结果缓存（SVG 内容寻址）。
 *
 * **T1（包 5）起为只读历史缓存**：原生 TeX 引擎已物理移除，本对象只负责读取用户设备上
 * 既有的 SVG 产物，让历史会话中的 TikZ 图仍能秒开：
 * - 聊天历史回滚重渲染：命中即出图，未命中降级为源码卡片
 * - darkMode 切换：同一 SVG（黑笔画矢量，暗色由渲染层衬白底处理，无需双版本）
 * - 导出（HTML/图片）直接复用缓存文件
 *
 * 缓存目录 tikz_cache 无上限增长防护：单图 SVG 通常 1-10KB，
 * 千图级 ~10MB；清理入口挂在设置 → 存储管理（分类 `StorageCategoryId.TIKZ_CACHE`）。
 * 默认归档保护：命中缓存的 SVG 会硬链接到独立的 `tikz_archive` 目录（不占额外磁盘），
 * 清理 `tikz_cache` 后由归档兜底回放，正文与原生渲染方式均不变。
 */
object TikzSvgCache {
    private const val DIR = "tikz_cache"
    /** 独立归档目录：不属于存储管理里的 `TIKZ_CACHE` 清理范围，清理缓存后预览仍可回放。 */
    internal const val ARCHIVE_DIR = "tikz_archive"

    // 渲染链路版本号：T1 之前由 native 引擎输出决定。引擎移除后不再有新的写入方，
    // 因此 CACHE_VERSION **冻结**在 v9——递增会清空用户仅存的历史 SVG，反而破坏兼容性。
    // v5 → v6：preamble 加 amsmath/amssymb——此前用 amsmath 宏（\dfrac 等）的图编译失败
    // 回退源码故无缓存产物；加载 amsmath 会微调数学排版间距，按铁律整体重置。
    //
    // v6 → v7：扩展支持范围（新增 6 组学科宏包、dvips/svg/x11 颜色表、常驻 TikZ 库与 mathtools/
    // bm/cancel、统一完整文档归一化、Noto Sans SC Bold 真粗体与动态字号/斜体 \selectfont 钩子），
    // 输出与字体均发生变化，按「改渲染链路必递增」整体重置缓存。
    // v8 preserves explicit node styles and escaped percent signs in the user preamble.
    // v9 keeps label spacing intact and repairs escaped separators in numeric coordinates.
    private const val CACHE_VERSION = "v9"

    private fun key(code: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("$CACHE_VERSION:".toByteArray(Charsets.UTF_8) + code.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun get(context: Context, code: String): String? = get(context.filesDir, code)

    internal fun svgFileName(code: String): String = "${key(code)}.svg"

    /**
     * 读取 SVG：优先读 `tikz_cache`，未命中时回查归档目录 `tikz_archive`。
     * 命中 `tikz_cache` 时顺手把该文件硬链接（不支持硬链接则复制）进归档目录，实现默认零感保护：
     * 不改正文、不改渲染方式，也不影响存储页「清理 TikZ 图表缓存」清空 `tikz_cache`。
     */
    // 版本已包含在文件名哈希中。即使恢复时丢失目录标记，也不能删除无法再生成的历史图。
    internal fun get(filesDir: File, code: String): String? {
        val name = svgFileName(code)
        val cacheFile = File(File(filesDir, DIR), name)
        if (cacheFile.isFile) {
            val text = runCatching { cacheFile.readText().takeIf(String::isNotBlank) }.getOrNull()
            if (text != null) {
                runCatching { pinCacheFile(filesDir, cacheFile) }
                return text
            }
        }
        val archiveFile = File(File(filesDir, ARCHIVE_DIR), name)
        return runCatching {
            if (archiveFile.isFile) archiveFile.readText().takeIf(String::isNotBlank) else null
        }.getOrNull()
    }

    /** 把尚未归档的缓存 SVG 全部硬链接进归档目录（幂等），返回归档目录当前有效 SVG 数。IO 线程调用。 */
    internal fun pinAllExisting(filesDir: File): Int {
        val cacheDir = File(filesDir, DIR)
        runCatching {
            cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".svg") }?.forEach { file ->
                runCatching { pinCacheFile(filesDir, file) }
            }
        }
        return archiveFileCount(filesDir)
    }

    internal fun archiveFileCount(filesDir: File): Int = runCatching {
        File(filesDir, ARCHIVE_DIR).listFiles { f -> f.isFile && f.name.endsWith(".svg") }?.size ?: 0
    }.getOrDefault(0)

    private fun pinCacheFile(filesDir: File, cacheFile: File) {
        if (!cacheFile.isFile || cacheFile.length() <= 0L) return
        val archiveDir = File(filesDir, ARCHIVE_DIR)
        val target = File(archiveDir, cacheFile.name)
        if (target.isFile && target.length() == cacheFile.length()) return
        if (!archiveDir.exists() && !archiveDir.mkdirs()) return
        // 同一 filesDir 文件系统内优先硬链接：两个目录共享同一 inode，不产生额外磁盘占用；
        // 文件系统不支持硬链接或跨设备时回退普通复制。失败只放弃本次保护，不抛给渲染主链路。
        runCatching {
            if (target.exists()) target.delete()
            java.nio.file.Files.createLink(target.toPath(), cacheFile.toPath())
        }.getOrElse {
            runCatching { cacheFile.copyTo(target, overwrite = true) }
        }
    }
}
