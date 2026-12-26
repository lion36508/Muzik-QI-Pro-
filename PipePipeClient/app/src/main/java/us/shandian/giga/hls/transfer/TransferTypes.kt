package us.shandian.giga.hls.transfer

import java.io.IOException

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
