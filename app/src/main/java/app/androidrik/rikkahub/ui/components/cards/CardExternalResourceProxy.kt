package app.androidrik.rikkahub.ui.components.cards

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val MAX_EXTERNAL_ASSET_BYTES = 8L * 1024L * 1024L

/**
 * Public-DNS HTTPS proxy for opt-in external static resources (images, fonts, CSS only).
 * Never executes redirects, never uses system proxies, and never allows remote JavaScript or HTML.
 */
internal object CardExternalResourceProxy {
    private val hostLabel = Regex("""[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?""")
    private val numericLabel = Regex("""(?:[0-9]+|0x[0-9a-f]*)""")
    private val allowedExactMimes = setOf(
        "text/css",
        "application/font-woff",
        "application/font-woff2",
        "application/vnd.ms-fontobject",
        "application/x-font-ttf",
        "application/x-font-opentype",
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .dns { hostname ->
                val resolved = Dns.SYSTEM.lookup(hostname)
                if (resolved.isEmpty() || resolved.any(::isBlockedIpAddress)) {
                    throw UnknownHostException("Blocked non-public card resource address")
                }
                resolved
            }
            .build()
    }

    fun isAllowedExternalResourceUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (host.equals(CARD_HOST, ignoreCase = true)) return false
        if (host.startsWith("[")) {
            val literal = host.removeSurrounding("[", "]")
            if ('%' in literal) return false
            return runCatching { !isBlockedIpAddress(InetAddress.getByName(literal)) }.getOrDefault(false)
        }
        val labels = host.split('.')
        if (labels.size == 4 && labels.all { (it.toIntOrNull() ?: -1) in 0..255 && it.all(Char::isDigit) }) {
            if (labels.any { it.length > 1 && it.startsWith('0') }) return false
            val ipv4 = InetAddress.getByAddress(labels.map { it.toInt().toByte() }.toByteArray())
            return !isBlockedIpAddress(ipv4)
        }
        return labels.size >= 2 &&
            labels.all(hostLabel::matches) &&
            !numericLabel.matches(labels.last()) &&
            host != "localhost" &&
            !host.endsWith(".localhost") &&
            !host.endsWith(".local") &&
            !host.endsWith(".internal")
    }

    fun isBlockedIpAddress(address: InetAddress): Boolean = !isPublicIpAddress(address)

    fun isPublicIpAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }
        val bytes = address.address
        if (bytes.size == 4 || address is Inet4Address) {
            val v4 = if (bytes.size == 4) bytes else return false
            return isPublicIpv4Bytes(v4)
        }
        if (bytes.size == 16) {
            // IPv4-mapped IPv6 (::ffff:0:0/96)
            val isV4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
                bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
            if (isV4Mapped) {
                return isPublicIpv4Bytes(bytes.copyOfRange(12, 16))
            }
            val b0 = bytes[0].toInt() and 0xff
            val b1 = bytes[1].toInt() and 0xff
            val b2 = bytes[2].toInt() and 0xff
            val b3 = bytes[3].toInt() and 0xff
            // Global unicast 2000::/3 only; block ULA (fc00::/7), link-local (fe80::/10), multicast (ff00::/8),
            // 6to4 (2002::/16), Teredo (2001::/32), and documentation (2001:db8::/32).
            val isDocumentation = b0 == 0x20 && b1 == 0x01 && b2 == 0x0d && b3 == 0xb8
            val isTeredo = b0 == 0x20 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00
            val is6to4 = b0 == 0x20 && b1 == 0x02
            return b0 in 0x20..0x3f && !isDocumentation && !isTeredo && !is6to4
        }
        return false
    }

    private fun isPublicIpv4Bytes(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xff
        val b1 = b[1].toInt() and 0xff
        val b2 = b[2].toInt() and 0xff
        return when {
            b0 == 0 -> false // 0.0.0.0/8
            b0 == 10 -> false // 10.0.0.0/8
            b0 == 100 && b1 in 64..127 -> false // 100.64.0.0/10 CGNAT
            b0 == 127 -> false // 127.0.0.0/8
            b0 == 169 && b1 == 254 -> false // 169.254.0.0/16
            b0 == 172 && b1 in 16..31 -> false // 172.16.0.0/12
            b0 == 192 && b1 == 0 && b2 == 0 -> false // 192.0.0.0/24
            b0 == 192 && b1 == 0 && b2 == 2 -> false // TEST-NET-1
            b0 == 192 && b1 == 168 -> false // 192.168.0.0/16
            b0 == 198 && b1 in 18..19 -> false // benchmarking
            b0 == 198 && b1 == 51 && b2 == 100 -> false // TEST-NET-2
            b0 == 203 && b1 == 0 && b2 == 113 -> false // TEST-NET-3
            b0 >= 224 -> false // multicast & reserved 224.0.0.0/4+
            else -> true
        }
    }

    fun isAllowedStaticContentType(mimeType: String?): Boolean {
        val normalized = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return false
        if ("javascript" in normalized || "ecmascript" in normalized) return false
        if (normalized == "text/html" || normalized == "application/xhtml+xml") return false
        val primary = normalized.substringBefore('/')
        return primary == "image" || primary == "font" || normalized in allowedExactMimes
    }

    fun fetch(request: WebResourceRequest): WebResourceResponse {
        val url = request.url.toString()
        if (request.isForMainFrame || !request.method.equals("GET", ignoreCase = true) ||
            !isAllowedExternalResourceUrl(url)
        ) {
            return CardLocalAssets.blockedResponse()
        }
        return runCatching {
            val response = client.newCall(Request.Builder().url(url).build()).execute()
            val body = response.body
            val mediaType = body.contentType()
            val mime = mediaType?.let { "${it.type}/${it.subtype}" }
            val contentLength = body.contentLength()
            if (!response.isSuccessful ||
                !isAllowedStaticContentType(mime) ||
                (contentLength > MAX_EXTERNAL_ASSET_BYTES)
            ) {
                response.close()
                return CardLocalAssets.blockedResponse()
            }
            val stream = BoundedClosingInputStream(
                upstream = body.byteStream(),
                maxBytes = MAX_EXTERNAL_ASSET_BYTES,
                closeParent = { response.close() },
            )
            WebResourceResponse(
                mime ?: "application/octet-stream",
                mediaType?.charset()?.name(),
                200,
                "OK",
                mapOf(
                    "Access-Control-Allow-Origin" to CARD_ORIGIN.removeSuffix("/"),
                    "X-Content-Type-Options" to "nosniff",
                ),
                stream,
            )
        }.getOrElse {
            CardLocalAssets.blockedResponse()
        }
    }

    private class BoundedClosingInputStream(
        private val upstream: InputStream,
        private val maxBytes: Long,
        private val closeParent: () -> Unit,
    ) : FilterInputStream(upstream) {
        private var readBytes = 0L

        override fun read(): Int {
            val b = super.read()
            if (b != -1 && ++readBytes > maxBytes) {
                throw IOException("External card asset exceeded size limit")
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) {
                readBytes += count
                if (readBytes > maxBytes) {
                    throw IOException("External card asset exceeded size limit")
                }
            }
            return count
        }

        override fun close() {
            runCatching { super.close() }
            runCatching { closeParent() }
        }
    }
}
