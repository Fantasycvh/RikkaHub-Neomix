package app.androidrik.rikkahub.ui.components.cards

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.net.URI

internal const val CARD_ORIGIN = "https://cards.rikkahub.invalid/"
internal const val CARD_HOST = "cards.rikkahub.invalid"
internal const val CARD_ASSET_PATH_PREFIX = "/assets/"
internal const val CARD_ASSET_BASE_URL = "https://cards.rikkahub.invalid/assets/"

/**
 * Read-only local visualization libraries bundled in `assets/cards/` for Scheme C offline cards.
 */
internal object CardLocalAssets {
    val ALLOWED_ASSET_PATHS: Set<String> = setOf(
        "chart.umd.min.js",
        "katex.min.js",
        "katex.min.css",
        "katex-auto-render.min.js",
        "mhchem.min.js",
        "rikka-plot.min.js",
        "rikka-geo.min.js",
        "smiles-drawer.min.js",
        "rikka-chem.min.js",
        "rikka-diag.min.js",
        "rikka-edu.min.js",
        "fonts/KaTeX_AMS-Regular.woff2",
        "fonts/KaTeX_Caligraphic-Bold.woff2",
        "fonts/KaTeX_Caligraphic-Regular.woff2",
        "fonts/KaTeX_Fraktur-Bold.woff2",
        "fonts/KaTeX_Fraktur-Regular.woff2",
        "fonts/KaTeX_Main-Bold.woff2",
        "fonts/KaTeX_Main-BoldItalic.woff2",
        "fonts/KaTeX_Main-Italic.woff2",
        "fonts/KaTeX_Main-Regular.woff2",
        "fonts/KaTeX_Math-BoldItalic.woff2",
        "fonts/KaTeX_Math-Italic.woff2",
        "fonts/KaTeX_SansSerif-Bold.woff2",
        "fonts/KaTeX_SansSerif-Italic.woff2",
        "fonts/KaTeX_SansSerif-Regular.woff2",
        "fonts/KaTeX_Script-Regular.woff2",
        "fonts/KaTeX_Size1-Regular.woff2",
        "fonts/KaTeX_Size2-Regular.woff2",
        "fonts/KaTeX_Size3-Regular.woff2",
        "fonts/KaTeX_Size4-Regular.woff2",
        "fonts/KaTeX_Typewriter-Regular.woff2",
    )

    private val responseHeaders = mapOf(
        "Access-Control-Allow-Origin" to CARD_ORIGIN.removeSuffix("/"),
        "Cache-Control" to "public, max-age=31536000, immutable",
        "X-Content-Type-Options" to "nosniff",
    )

    /** Pure URI validator suitable for JVM unit tests without Android [Uri] stubs. */
    fun resolveAllowedAssetPath(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || '\\' in trimmed || '\u0000' in trimmed) return null
        val lower = trimmed.lowercase()
        if ("%2e" in lower || "%2f" in lower || "%5c" in lower) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.port != -1) return null
        val host = uri.host ?: return null
        if (!host.equals(CARD_HOST, ignoreCase = true)) return null
        val path = uri.rawPath ?: return null
        if (!path.startsWith(CARD_ASSET_PATH_PREFIX)) return null
        val assetPath = path.removePrefix(CARD_ASSET_PATH_PREFIX)
        if (assetPath.isEmpty() || ".." in assetPath || assetPath.startsWith('/')) return null
        return assetPath.takeIf { it in ALLOWED_ASSET_PATHS }
    }

    fun resolveAllowedAssetPath(uri: Uri): String? = resolveAllowedAssetPath(uri.toString())

    fun isLocalCardHost(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        return uri.host?.equals(CARD_HOST, ignoreCase = true) == true
    }

    fun intercept(context: Context, request: WebResourceRequest): WebResourceResponse? {
        val rawUrl = request.url.toString()
        if (!isLocalCardHost(rawUrl)) return null
        if (request.isForMainFrame || !request.method.equals("GET", ignoreCase = true)) {
            return blockedResponse()
        }
        val assetPath = resolveAllowedAssetPath(rawUrl) ?: return blockedResponse()
        val mime = mimeTypeOf(assetPath)
        val encoding = if (mime.startsWith("text/")) "UTF-8" else null
        return runCatching {
            val stream = context.assets.open("cards/$assetPath")
            WebResourceResponse(mime, encoding, 200, "OK", responseHeaders, stream)
        }.getOrElse {
            blockedResponse()
        }
    }

    internal fun blockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Blocked",
        mapOf("X-Content-Type-Options" to "nosniff"),
        ByteArrayInputStream(byteArrayOf()),
    )

    internal fun mimeTypeOf(assetPath: String): String = when {
        assetPath.endsWith(".js", ignoreCase = true) -> "text/javascript"
        assetPath.endsWith(".css", ignoreCase = true) -> "text/css"
        assetPath.endsWith(".woff2", ignoreCase = true) -> "font/woff2"
        else -> "application/octet-stream"
    }
}
