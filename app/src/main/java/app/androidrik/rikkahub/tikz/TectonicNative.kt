package app.androidrik.rikkahub.tikz

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Native Tectonic 编译引擎（方案 B，docs/tikz-rendering-tectonic-postmortem.md 8.4）。
 *
 * 纯 Kotlin TikzRenderer 的完整性回退：子集渲染失败时用真 TeX 引擎编译，
 * 支持 positioning/pgfplots 等全部 TikZ 语法与中文。引擎为交叉编译的
 * `libtex_poc.so`（仅 arm64-v8a）；扩展 bundle（1598 文件，pgf 3.1.12 +
 * pgfplots 1.18.3）与中文字体（Droid Sans Fallback）内置 assets。
 *
 * 矢量路径：编译 PDF（tectonic 必内嵌字体）→ MupdfSvgBridge（libmupdf_java.so）
 * 转 SVG（FZ_SVG_TEXT_AS_TEXT，文字保留为 <text>，不依赖随包字体资产）。
 * SVG 失败时降级 PDF → PdfRenderer 位图（见 TikzJax 回退链）。
 */
object TectonicNative {
    private const val TAG = "TectonicNative"

    @Volatile
    private var loaded = false

    /** 最近一次隔离进程（:texcompile）返回的错误文本。
     * 隔离进程内 native 的 lastError 只存在于该进程，跨进程回传后在此缓存，
     * 供主进程 [lastErrorText] 统一读取。 */
    @Volatile
    private var lastIsolatedError: String? = null

    @Volatile
    private var lastLocalError: String? = null

    /** Path lookup only: presence does not guarantee that dlopen or compilation succeeds. */
    val isPackaged: Boolean by lazy {
        (TectonicNative::class.java.classLoader as? dalvik.system.BaseDexClassLoader)
            ?.findLibrary("tex_poc") != null
    }

    private fun load() {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                System.loadLibrary("tex_poc")
                loaded = true
            }
        }
    }

    // bundle + 字体 ~18MB 常驻内存；后续版本可改磁盘流式读取
    @Volatile private var bundleCache: ByteArray? = null
    @Volatile private var fontCache: ByteArray? = null

    private fun bundle(context: Context): ByteArray {
        bundleCache?.let { return it }
        synchronized(this) {
            if (bundleCache == null) {
                bundleCache = context.assets.open("tex/tectonic-bundle-v3.tikzbundle").use { it.readBytes() }
            }
        }
        return bundleCache!!
    }

    private fun font(context: Context): ByteArray {
        fontCache?.let { return it }
        synchronized(this) {
            if (fontCache == null) {
                fontCache = context.assets.open("tex/droidsans.ttf").use { it.readBytes() }
            }
        }
        return fontCache!!
    }

    /**
     * 编译 TikZ/LaTeX 源码；[format] = "pdf" 或 "xdv"。
     * 失败返回 null（错误详情 [lastErrorText]）。阻塞调用，须在 IO 线程执行。
     *
     * 自动经 [TikzDocumentNormalizer.wrapDocument] 归一化为统一文档外壳（含常用库、按需学科包、
     * 完整文档合并与多字重中文字体钩子）。
     *
     * 主进程走隔离进程（TexCompileService）编译；隔离进程侧调 [compilePrepared]，
     * 避免跨进程二次包装。
     */
    fun compile(context: Context, texSource: String, format: String = "pdf"): ByteArray? =
        compilePrepared(context, wrapDocument(texSource, format), format)

    /** 隔离进程入口：直接编译已由 [wrapDocument] 预处理完成的 TeX 源码。 */
    internal fun compilePrepared(context: Context, preparedTex: String, format: String = "pdf"): ByteArray? {
        lastLocalError = null
        return try {
            load()
            val cacheDir = File(context.cacheDir, "texfmt").apply { mkdirs() }.absolutePath
            val data = compile(bundle(context), font(context), preparedTex.toByteArray(Charsets.UTF_8), cacheDir, format)
            // Native diagnostics include lines from the conversation. Keep them in the IPC response only.
            if (data != null) Log.i(TAG, "native compile ok ($format): ${data.size} bytes")
            else Log.w(TAG, "native compile failed ($format)")
            data
        } catch (t: Throwable) {
            lastLocalError = "${t.javaClass.simpleName}: ${t.message}"
            Log.w(TAG, "native compile error ($format): ${t.javaClass.simpleName}")
            null
        }
    }

    /** 主进程入口：跨隔离进程（tectonic 专属）编译。须在 IO 线程（内部阻塞等待）。 */
    fun compileIsolated(context: Context, texSource: String, format: String = "pdf"): ByteArray? =
        compilePreparedIsolatedResult(context, wrapDocument(texSource, format), format).data

    /** 将诊断与本次编译绑定，避免并发的导出或其它图表覆盖全局错误槽。 */
    internal fun compilePreparedIsolatedResult(context: Context, tex: String, format: String = "pdf"): IsoServiceClient.IsoResult {
        val result = IsoServiceClient.call(context, TexCompileService::class.java) { replyTo ->
            android.os.Message.obtain(null, IsoProto.MSG_RUN).apply {
                arg1 = if (format == "xdv") 1 else 0
                this.replyTo = replyTo
                data = android.os.Bundle().apply { putString(TexProto.KEY_TEX, tex) }
            }
        }
        lastIsolatedError = result.error
        if (result.data != null) {
            Log.i(TAG, "isolated compile ok ($format): ${result.data.size} bytes")
        } else {
            Log.w(TAG, "isolated compile failed ($format)")
        }
        return result
    }

    /** 包装 TikZ 片段或完整 `\documentclass` 文档为统一模板（委托 [TikzDocumentNormalizer]）。 */
    internal fun wrapDocument(code: String, format: String = "pdf"): String =
        TikzDocumentNormalizer.wrapDocument(code, format)

    fun lastErrorText(): String? = try {
        // 隔离进程回传缓存（compileIsolated/xdvToSvgIsolated 主路径）优先，
        // 无则回退主进程 native 槽（直接 compile 用）。
        // 注意 native 槽失败时返回 "unknown error" 而非 null，故不能先取它。
        lastIsolatedError ?: lastLocalError ?: if (loaded) lastError() else null
    } catch (t: Throwable) {
        t.message
    }

    private external fun compile(bundle: ByteArray, font: ByteArray, tex: ByteArray, cacheDir: String, format: String): ByteArray?
    private external fun lastError(): String?

    /** 归一化 PGF Math 弧度写法（委托 [TikzDocumentNormalizer]）。 */
    internal fun normalizePgfMath(tex: String): String =
        TikzDocumentNormalizer.normalizePgfMath(tex)

    /** 归一化 `[...]` 选项内的 `#hex` 颜色（委托 [TikzDocumentNormalizer]）。 */
    internal fun normalizeHexColors(tex: String): Pair<String, List<String>> =
        TikzDocumentNormalizer.normalizeHexColors(tex)
}
