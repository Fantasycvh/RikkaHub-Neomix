package app.androidrik.rikkahub.ui.components.message

import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.utils.urlDecode
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 过滤历史消息和中转响应中的占位引文，不改变原注解或正文。 */
internal fun displayableCitations(annotations: List<UIMessageAnnotation>): List<UIMessageAnnotation.UrlCitation> =
    annotations.mapNotNull { item ->
        val citation = item as? UIMessageAnnotation.UrlCitation ?: return@mapNotNull null
        val url = citation.url.trim()
        if (url.toHttpUrlOrNull() == null) return@mapNotNull null
        // 标题允许明文（如 C++、100%）和百分号编码；不能当作表单字段把 + 转为空格。
        val title = try {
            citation.title.replace("+", "%2B").urlDecode()
        } catch (_: IllegalArgumentException) {
            citation.title
        }
        citation.copy(url = url, title = title.ifBlank { url })
    }
