package us.shandian.giga.hls.transfer

/**
 * Transfer settings with every value clamped to a safe range (Qiume 7.4).
 *
 * This is a plain class, not a data class: primary-constructor `val`s cannot
 * be reassigned in `init`, so clamping needs plain parameters plus body
 * properties. Named-argument construction and property reads are unchanged;
 * only generated `copy()`/`equals()` are gone (no caller used them).
 *
 * Clamps exist because timeout 0 means "never" in HttpURLConnection, a
 * zero/negative buffer crashes allocation, and negative retries silently
 * disable the retry policy.
 */
class HttpTransferConfig(
    maxRetries: Int = 3,
    parallelism: Int = 1,
    bufferSize: Int = 256 * 1024,
    rangeChunkSize: Long = 2L * 1024L * 1024L,
    connectTimeoutMillis: Int = 15_000,
    readTimeoutMillis: Int = 30_000,
    firstByteSniffSize: Int = 512,
    maxSegmentBytes: Long = 64L * 1024L * 1024L,
    segmentDeadlineMillis: Long = 120_000L,
    baseRetryDelayMillis: Long = 1_000L,
    maxRetryDelayMillis: Long = 15_000L,
) {
    val maxRetries: Int = maxRetries.coerceIn(0, 10)
    val parallelism: Int = parallelism.coerceIn(1, 6)
    val bufferSize: Int = bufferSize.coerceIn(8 * 1024, 4 * 1024 * 1024)
    val rangeChunkSize: Long = rangeChunkSize.coerceIn(64L * 1024L, 64L * 1024L * 1024L)
    val connectTimeoutMillis: Int = connectTimeoutMillis.coerceIn(1_000, 120_000)
    val readTimeoutMillis: Int = readTimeoutMillis.coerceIn(1_000, 120_000)
    val firstByteSniffSize: Int = firstByteSniffSize.coerceIn(1, 64 * 1024)

    /** Hard cap for one segment held in memory (Qiume 7.1). Larger segments
     * need temp-file streaming, which is separate work. */
    val maxSegmentBytes: Long = maxSegmentBytes.coerceIn(1024L * 1024L, 256L * 1024L * 1024L)

    /** Base per-segment deadline (Qiume 7.3); never below 120 s, and the
     * engine scales it up with segment size. */
    val segmentDeadlineMillis: Long = segmentDeadlineMillis.coerceIn(120_000L, 3_600_000L)

    /** First retry delay; doubles per attempt (Qiume 7.4 / 8.1). */
    val baseRetryDelayMillis: Long = baseRetryDelayMillis.coerceIn(100L, 15_000L)

    /** Retry delay cap, at least the base delay and at most 15 s (Qiume 8.1). */
    val maxRetryDelayMillis: Long =
        maxRetryDelayMillis.coerceIn(this.baseRetryDelayMillis, 15_000L)
}
