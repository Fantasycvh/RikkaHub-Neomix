package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.tikz.MupdfSvgBridge
import app.androidrik.rikkahub.tikz.TectonicNative
import app.androidrik.rikkahub.tikz.TikzDiagramDetector
import app.androidrik.rikkahub.tikz.TikzSvgCache
import app.androidrik.rikkahub.tikz.parseValidTikzSvg
import app.androidrik.rikkahub.ui.components.richtext.LatexEnvironments
import app.androidrik.rikkahub.ui.components.richtext.markdownCodeRegions
import app.androidrik.rikkahub.ui.components.richtext.normalizeDisplayMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 匹配 `$$...$$` 与 `\[...\]` 块级数学定界符 */
internal val EXPORT_DISPLAY_MATH_REGEX = Regex("""\$\$([\s\S]*?)\$\$|\\\[([\s\S]*?)\\\]""")

/**
 * 扫描并替换 markdown 中的 TikZ 图表（先归一化裸环境，再统一识别代码围栏与 `$$`/`\[...\]`）。
 * 返回：替换占位符后的文本 + 待编译源码列表（按出现顺序，已剥离外层数学定界符）。
 */
internal fun extractTikzPlaceholders(content: String, prefix: String = "%%TIKZ_PH_"): Pair<String, List<String>> {
    val normalized = LatexEnvironments.normalize(content)
    val pending = mutableListOf<String>()
    val sb = StringBuilder(normalized.length)
    var cursor = 0

    // 第一遍：按文本顺序扫描代码围栏；围栏外再替换 $$...$$ / \[...\] 图表块
    fun processOutsideFence(segment: String) {
        val replaced = EXPORT_DISPLAY_MATH_REGEX.replace(segment) { match ->
            val inner = (match.groupValues[1].ifEmpty { match.groupValues[2] })
            if (TikzDiagramDetector.isDiagramCode(inner)) {
                val placeholder = "$prefix${pending.size}%%"
                // 与聊天中的空行折叠一致，否则 PNG 预热和首帧使用不同的缓存键。
                pending.add(normalizeDisplayMath(match.value).drop(2).dropLast(2).trim())
                placeholder
            } else {
                match.value
            }
        }
        sb.append(replaced)
    }

    for (region in markdownCodeRegions(normalized)) {
        processOutsideFence(normalized.substring(cursor, region.range.first))
        val body = region.body?.let { normalized.substring(it) }
        if (body != null && TikzDiagramDetector.shouldRenderFence(region.language, body)) {
            val placeholder = "$prefix${pending.size}%%"
            pending.add(TikzDiagramDetector.stripMathWrappers(body))
            sb.append(placeholder)
        } else {
            sb.append(normalized, region.range.first, region.range.last + 1)
        }
        cursor = region.range.last + 1
    }
    processOutsideFence(normalized.substring(cursor))
    return sb.toString() to pending
}

/**
 * native 编译 TikZ → 内嵌 <svg>（缓存优先；与聊天渲染同链路 mupdf）。
 * 导出与 HTML/PNG 共用：PNG 导出前依赖它把图预编译落入缓存（一次性捕获拿不到异步结果）。
 */
internal suspend fun compileTikzToSvg(context: Context, code: String): String? =
    withContext(Dispatchers.IO) {
        val trimmed = code.trim()
        val cached = TikzSvgCache.get(context, trimmed)
        if (parseValidTikzSvg(cached) != null) {
            cached
        } else if (TectonicNative.isPackaged && MupdfSvgBridge.available) {
            // mupdf 链优先：tectonic PDF（内嵌字体）→ 轮廓型 SVG（与聊天同链路）
            TectonicNative.compileIsolated(context, trimmed)
                ?.let { MupdfSvgBridge.pdfToSvg(it) }
                ?.takeIf { parseValidTikzSvg(it) != null }
                ?.also { TikzSvgCache.put(context, trimmed, it) }
        } else {
            null
        }
    }

/** 收集消息文本中的 TikZ 代码块（归一化裸环境 + `$$`/`\[...\]` + 围栏，与 [extractTikzPlaceholders] 同口径） */
internal fun collectTikzCodeBlocks(messages: List<UIMessage>): List<String> =
    messages.flatMap { message ->
        message.parts.filterIsInstance<UIMessagePart.Text>().flatMap { part ->
            extractTikzPlaceholders(part.text).second
        }
    }
