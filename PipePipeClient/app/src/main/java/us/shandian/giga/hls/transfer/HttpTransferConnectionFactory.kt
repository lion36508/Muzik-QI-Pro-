package us.shandian.giga.hls.transfer

import org.schabi.newpipe.DownloaderImpl
import us.shandian.giga.util.Utility
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

class HttpTransferConnectionFactory(
    private val config: HttpTransferConfig,
    private val requestHeaders: Map<String, String>? = null,
) {
    @Throws(IOException::class)
    fun open(
        rawUrl: String,
        method: String,
        rangeStart: Long?,
        rangeEnd: Long?,
    ): HttpURLConnection {
        // Validate the range before any network round trip (Qiume 9.3);
        // an invalid Range header only draws a 416.
        if (rangeStart != null && rangeStart < 0) {
            throw IOException("Invalid range start: $rangeStart")
        }
        if (rangeEnd != null && (rangeStart == null || rangeEnd < rangeStart)) {
            throw IOException("Invalid range: start=$rangeStart end=$rangeEnd")
        }

        val requestUrl = stripCookieFragment(rawUrl)
        val cookie = extractCookie(rawUrl)
        val url = URL(requestUrl)
        // A non-http(s) URL must fail as IOException, not as a
        // ClassCastException the retry policy never catches (Qiume 9.4).
        if (url.protocol != "http" && url.protocol != "https") {
            throw IOException("Unsupported transfer protocol: ${url.protocol}")
        }
        val connection = url.openConnection() as? HttpURLConnection
            ?: throw IOException("Not an HTTP connection: $requestUrl")

        connection.instanceFollowRedirects = true
        connection.requestMethod = method
        // Clamp again at the factory (Qiume 9.2): timeout 0 means "never",
        // so one layer's mistake must not become an infinite hang.
        connection.connectTimeout = config.connectTimeoutMillis.coerceIn(1_000, 120_000)
        connection.readTimeout = config.readTimeoutMillis.coerceIn(1_000, 120_000)
        // A segment must never come stale from cache (Qiume 9.5).
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", DownloaderImpl.USER_AGENT)
        connection.setRequestProperty("Accept", "*/*")
        // Always identity (Qiume 9.1): Range offsets assume uncompressed
        // bytes, and HttpURLConnection does not auto-decompress a manually
        // requested gzip body, so a compressed segment corrupts output.
        connection.setRequestProperty("Accept-Encoding", "identity")
        Utility.setRequestPropertyIfDownloadingBilibili(requestUrl, connection)
        if (cookie != null) {
            connection.setRequestProperty("Cookie", cookie)
        }
        Utility.setStreamRequestHeaders(connection, requestHeaders)
        if (rangeStart != null) {
            connection.setRequestProperty("Range", formatRange(rangeStart, rangeEnd))
        }

        return connection
    }

    fun acceptsRanges(connection: HttpURLConnection): Boolean {
        return connection.getHeaderField("Accept-Ranges").equals("bytes", ignoreCase = true) ||
            connection.getHeaderField("Content-Range") != null
    }

    private fun formatRange(rangeStart: Long, rangeEnd: Long?): String {
        return buildString {
            append("bytes=")
            append(rangeStart)
            append('-')
            if (rangeEnd != null && rangeEnd >= 0) {
                append(rangeEnd)
            }
        }
    }

    private fun stripCookieFragment(rawUrl: String): String {
        return rawUrl.substringBefore("#cookie=")
    }

    private fun extractCookie(rawUrl: String): String? {
        val marker = "#cookie="
        val start = rawUrl.indexOf(marker)
        if (start < 0) {
            return null
        }
        val encoded = rawUrl.substring(start + marker.length).substringBefore('&')
        return URLDecoder.decode(encoded, Charsets.UTF_8.name())
    }
}

inline fun <T> HttpURLConnection.useTransferConnection(
    block: (HttpURLConnection) -> T,
): T {
    try {
        return block(this)
    } finally {
        disconnect()
    }
}
