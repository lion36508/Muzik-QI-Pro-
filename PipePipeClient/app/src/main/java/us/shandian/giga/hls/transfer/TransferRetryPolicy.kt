package us.shandian.giga.hls.transfer

import us.shandian.giga.hls.manifest.UnsupportedHlsPlaylistException
import java.io.IOException
import java.net.MalformedURLException
import java.net.ProtocolException
import java.security.cert.CertificateException
import java.util.concurrent.ThreadLocalRandom
import javax.net.ssl.SSLException

/**
 * Segment/manifest retry policy (Qiume section 8).
 *
 * Backoff doubles from [baseRetryDelayMillis] (1 s, 2 s, 4 s, 8 s by
 * default), capped at [maxRetryDelayMillis] (15 s), plus up to 25% jitter so
 * parallel segments failing together do not retry together. A server
 * `Retry-After` longer than the backoff wins; one over 60 s fails fast
 * instead of parking a segment thread. Sleep is pause-aware when a
 * [controller] is supplied.
 */
internal class TransferRetryPolicy(
    maxRetries: Int,
    baseRetryDelayMillis: Long = 1_000L,
    maxRetryDelayMillis: Long = 15_000L,
    private val controller: TransferController? = null,
) {
    private val maxRetries: Int = maxRetries.coerceIn(0, 10)
    private val baseRetryDelayMillis: Long = baseRetryDelayMillis.coerceIn(100L, 15_000L)
    private val maxRetryDelayMillis: Long =
        maxRetryDelayMillis.coerceIn(this.baseRetryDelayMillis, 15_000L)

    @Throws(IOException::class)
    fun <T> withRetries(operation: () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return operation()
            } catch (error: IOException) {
                // A long rate limit is the server asking us to stop; do not
                // sleep a segment thread for minutes (Qiume 8.2).
                val retryAfterMillis = (error as? TransferHttpException)?.retryAfterMillis
                if (retryAfterMillis != null && retryAfterMillis > MAX_RETRY_AFTER_MILLIS) {
                    throw error
                }
                if (!canRetry(error) || attempt >= maxRetries) {
                    throw error
                }
                attempt++
                sleepBeforeRetry(attempt, retryAfterMillis)
            }
        }
    }

    private fun canRetry(error: IOException): Boolean {
        // Walk the cause chain: a wrapped permanent error (for example an
        // SSL failure under a generic IOException) must not retry either.
        var cause: Throwable? = error
        while (cause != null) {
            when (cause) {
                is TransferInterruptedException,
                is TransferNonRetryableException,
                is UnsupportedHlsPlaylistException,
                is SSLException,
                is CertificateException,
                is MalformedURLException,
                is ProtocolException -> return false
            }
            if (cause.message?.contains("No space left", ignoreCase = true) == true) {
                return false
            }
            cause = cause.cause
        }
        return when (error) {
            // Only statuses that can plausibly heal (Qiume 8.3). 403/404 and
            // 501/505-style answers stay non-retryable.
            is TransferHttpException -> error.statusCode in RETRYABLE_STATUS_CODES
            else -> true
        }
    }

    @Throws(TransferInterruptedException::class)
    private fun sleepBeforeRetry(attempt: Int, retryAfterMillis: Long?) {
        var backoffMillis = baseRetryDelayMillis
        repeat(attempt - 1) {
            backoffMillis = minOf(backoffMillis * 2, maxRetryDelayMillis)
        }
        backoffMillis = minOf(backoffMillis, maxRetryDelayMillis)
        val jitterMillis = if (backoffMillis > 0) {
            ThreadLocalRandom.current().nextLong(backoffMillis / 4 + 1)
        } else {
            0L
        }
        val delayMillis = maxOf(
            minOf(backoffMillis + jitterMillis, maxRetryDelayMillis),
            retryAfterMillis ?: 0L,
        )
        sleepPauseAware(delayMillis)
    }

    @Throws(TransferInterruptedException::class)
    private fun sleepPauseAware(delayMillis: Long) {
        var remainingMillis = delayMillis
        while (remainingMillis > 0) {
            if (controller?.isRunning() == false || Thread.currentThread().isInterrupted) {
                throw TransferInterruptedException()
            }
            val chunkMillis = minOf(remainingMillis, SLEEP_CHUNK_MILLIS)
            try {
                Thread.sleep(chunkMillis)
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw TransferInterruptedException()
            }
            remainingMillis -= chunkMillis
        }
        if (controller?.isRunning() == false) {
            throw TransferInterruptedException()
        }
    }

    private companion object {
        val RETRYABLE_STATUS_CODES = setOf(408, 429, 500, 502, 503, 504)
        const val MAX_RETRY_AFTER_MILLIS = 60_000L
        const val SLEEP_CHUNK_MILLIS = 100L
    }
}
