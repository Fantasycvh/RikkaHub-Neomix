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
 */
object TikzSvgCache {
    private const val DIR = "tikz_cache"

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

    // 版本已包含在文件名哈希中。即使恢复时丢失目录标记，也不能删除无法再生成的历史图。
    internal fun get(filesDir: File, code: String): String? = runCatching {
        val file = File(File(filesDir, DIR), "${key(code)}.svg")
        if (file.isFile) file.readText() else null
    }.getOrNull()
}
