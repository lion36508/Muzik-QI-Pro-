package us.shandian.giga.hls.transfer

import java.io.IOException
import java.net.HttpURLConnection
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class TransferProgress(
    val bytesWritten: Long,
    val expectedBytes: Long,
    val resourceUrl: String,
)

data class TransferResult(
    val bytesWritten: Long,
    val expectedBytes: Long,
    val statusCode: Int,
    val finalUrl: String,
)

interface TransferProgressListener {
    fun onProgress(progress: TransferProgress)
}

interface TransferController {
    fun isRunning(): Boolean
}

class TransferInterruptedException : IOException("Transfer interrupted")

class TransferHttpException(
    val statusCode: Int,
    /** Parsed `Retry-After` wait in milliseconds, if the server sent one
     * (Qiume 8.2). Null when absent or unparseable. */
    val retryAfterMillis: Long? = null,
) : IOException("HTTP $statusCode")

/**
 * Permanent failure marker (Qiume 8.4): disk full, invalid key size,
 * unsupported playlist/segment shape and similar errors that retrying can
 * never heal. [TransferRetryPolicy] never retries this type.
 */
class TransferNonRetryableException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Shared `Retry-After` parser (delta-seconds or HTTP-date), capped at
 * five minutes; null when absent/invalid/in the past. Used by the HLS
 * manifest resolver and companion download so their
 * [TransferHttpException]s carry the server's wait like segment
 * transfers already do.
 */
fun parseTransferRetryAfterMillis(connection: HttpURLConnection): Long? {
    val value = try {
        connection.getHeaderField("Retry-After")?.trim()
    } catch (_: Exception) {
        null
    } ?: return null
    value.toLongOrNull()?.let { seconds ->
        return if (seconds <= 0) null else minOf(seconds, 300L) * 1000L
    }
    for (pattern in arrayOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy"
    )) {
        try {
            val format = SimpleDateFormat(pattern, Locale.US)
            format.timeZone = TimeZone.getTimeZone("GMT")
            format.isLenient = false
            val delayMs = format.parse(value)?.time?.minus(System.currentTimeMillis())
                ?: continue
            return if (delayMs <= 0) null else minOf(delayMs, 300_000L)
        } catch (_: Exception) {
            // Try the next HTTP-date form.
        }
    }
    return null
}
