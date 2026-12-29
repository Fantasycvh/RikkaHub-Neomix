package app.androidrik.rikkahub.ui.components.richtext

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.luminance
import app.androidrik.rikkahub.ui.components.webview.WEB_VIEW_ASSET_URL
import app.androidrik.rikkahub.utils.escapeHtml
import app.androidrik.rikkahub.utils.toCssHex

private val PREVIEW_MERMAID_REGEX = Regex("""<pre\b[^>]*>\s*<code\b[^>]*\blanguage-mermaid\b""", RegexOption.IGNORE_CASE)
private val PREVIEW_MHCHEM_REGEX = Regex("""\\(?:ce|pu)\{""")

/**
 * Build offline HTML page for single-message Markdown preview using sanitized HTML output and
 * local bundled assets (KaTeX, mhchem, Mermaid) served via [WEB_VIEW_ASSET_URL].
 */
fun buildMarkdownPreviewHtml(context: Context, markdown: String, colorScheme: ColorScheme): String {
    val htmlTemplate = context.assets.open("html/mark.html").bufferedReader().use { it.readText() }
    return renderMarkdownPreviewDocument(
        template = htmlTemplate,
        markdown = markdown,
        colorScheme = colorScheme,
        assetBaseUrl = WEB_VIEW_ASSET_URL,
    )
}

internal fun renderMarkdownPreviewDocument(
    template: String,
    markdown: String,
    colorScheme: ColorScheme,
    assetBaseUrl: String = WEB_VIEW_ASSET_URL,
): String {
    val renderedContentHtml = generateMarkdownHtml(markdown)
    val safeAssetBase = assetBaseUrl.trimEnd('/').escapeHtml()
    val hasMath = "<span class=\"math\"" in renderedContentHtml
    val hasMhchem = hasMath && PREVIEW_MHCHEM_REGEX.containsMatchIn(renderedContentHtml)
    val hasMermaid = PREVIEW_MERMAID_REGEX.containsMatchIn(renderedContentHtml)

    val katexStyleTag = if (hasMath) {
        """<link rel="stylesheet" href="$safeAssetBase/cards/katex.min.css">"""
    } else {
        ""
    }
    val localScripts = buildString {
        if (hasMath) {
            appendLine("""<script src="$safeAssetBase/cards/katex.min.js"></script>""")
            if (hasMhchem) {
                appendLine("""<script src="$safeAssetBase/cards/mhchem.min.js"></script>""")
            }
        }
        if (hasMermaid) {
            appendLine("""<script src="$safeAssetBase/html/mermaid.min.js"></script>""")
        }
    }.trimEnd()
    val mermaidTheme = if (colorScheme.background.luminance() < 0.5f) "dark" else "default"

    return template
        .replace("{{CALLOUT_CSS}}", CALLOUT_CSS)
        .replace("{{KATEX_STYLESHEET_TAG}}", katexStyleTag)
        .replace("{{LOCAL_SCRIPTS}}", localScripts)
        .replace("{{MERMAID_THEME}}", mermaidTheme)
        .replace("{{BACKGROUND_COLOR}}", colorScheme.background.toCssHex())
        .replace("{{ON_BACKGROUND_COLOR}}", colorScheme.onBackground.toCssHex())
        .replace("{{SURFACE_COLOR}}", colorScheme.surface.toCssHex())
        .replace("{{ON_SURFACE_COLOR}}", colorScheme.onSurface.toCssHex())
        .replace("{{SURFACE_VARIANT_COLOR}}", colorScheme.surfaceVariant.toCssHex())
        .replace("{{ON_SURFACE_VARIANT_COLOR}}", colorScheme.onSurfaceVariant.toCssHex())
        .replace("{{PRIMARY_COLOR}}", colorScheme.primary.toCssHex())
        .replace("{{OUTLINE_COLOR}}", colorScheme.outline.toCssHex())
        .replace("{{OUTLINE_VARIANT_COLOR}}", colorScheme.outlineVariant.toCssHex())
        // Insert user content last so literal template examples are never expanded.
        .replace("{{CONTENT_HTML}}", renderedContentHtml)
}
