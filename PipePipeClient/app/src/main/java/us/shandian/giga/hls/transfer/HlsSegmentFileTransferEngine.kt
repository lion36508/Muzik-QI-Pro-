package us.shandian.giga.hls.transfer

import android.util.Log
import us.shandian.giga.hls.manifest.HlsManifestResolver
import us.shandian.giga.hls.manifest.HlsMasterPlaylist
import us.shandian.giga.hls.manifest.HlsMediaPlaylist
import us.shandian.giga.hls.manifest.HlsPlaylist
import us.shandian.giga.hls.manifest.HlsPlaylistSelector
import us.shandian.giga.hls.manifest.HlsSegment
import us.shandian.giga.hls.manifest.HlsByteRange
import us.shandian.giga.hls.manifest.HlsEncryptionKey
import us.shandian.giga.hls.manifest.UnsupportedHlsPlaylistException
import us.shandian.giga.hls.state.HlsResourceCheckpoint
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsSegmentFileTransferEngine(
    private val config: HttpTransferConfig = HttpTransferConfig(),
    private val controller: TransferController = AlwaysRunningTransferController,
    requestHeaders: Map<String, String>? = null,
) {
    private val connectionFactory = HttpTransferConnectionFactory(config, requestHeaders)
    private val manifestResolver = HlsManifestResolver(config, requestHeaders)
    private val retryPolicy = TransferRetryPolicy(
        maxRetries = config.maxRetries,
        baseRetryDelayMillis = config.baseRetryDelayMillis,
        maxRetryDelayMillis = config.maxRetryDelayMillis,
        controller = controller,
    )

    @Throws(IOException::class)
    fun transfer(
        resourceIndex: Int,
        manifestUrl: String,
        targetFile: File,
        checkpoint: HlsResourceCheckpoint?,
        listener: TransferProgressListener? = null,
        onCheckpoint: (HlsResourceCheckpoint) -> Unit = {},
        onRestart: () -> Unit = {},
    ): TransferResult {
        val resolved = resolveMediaPlaylist(manifestUrl)
        val playlist = resolved.playlist
        validatePlaylist(playlist)
        val keyCache = mutableMapOf<String, ByteArray>()

        val fingerprint = fingerprint(playlist)
        val target = targetFile.absoluteFile
        val parent = target.parentFile ?: throw IOException("HLS target has no parent: $target")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Cannot create HLS target parent: $parent")
        }

        // Resume also requires the file to actually hold the checkpointed
        // bytes (Qiume 7.5); otherwise setLength() would zero-fill the gap
        // and resume would continue on corrupt data. Falling through to
        // canResume=false restarts from zero and calls onRestart below.
        val canResume = checkpoint != null &&
            checkpoint.playlistFingerprint == fingerprint &&
            checkpoint.tempFilePath == target.absolutePath &&
            checkpoint.bytesWritten >= 0 &&
            target.exists() &&
            target.length() >= checkpoint.bytesWritten

        val startedAt = System.currentTimeMillis()
        var outputPosition = if (canResume) checkpoint!!.bytesWritten else 0L
        var startSegmentIndex = if (canResume) {
            checkpoint!!.nextSegmentIndex.coerceIn(0, playlist.segments.size)
        } else {
            0
        }
        Log.d(
            TAG,
            "resourceIndex=$resourceIndex segments=${playlist.segments.size} " +
                "init=${playlist.initSegment != null} byteranges=${playlist.segments.count { it.byteRange != null }} " +
                "resume=$canResume startSegment=$startSegmentIndex parallelism=${config.parallelism}"
        )
        if (!canResume && checkpoint != null) {
            onRestart()
            onCheckpoint(
                checkpointFor(
                    resourceIndex = resourceIndex,
                    manifestUrl = manifestUrl,
                    playlist = playlist,
                    rawMediaPlaylistUrl = resolved.rawMediaPlaylistUrl,
                    target = target,
                    nextSegmentIndex = 0,
                    bytesWritten = 0,
                    fingerprint = fingerprint,
                )
            )
        }
        var lastStatusCode = 0
        var lastFinalUrl = resolved.rawMediaPlaylistUrl

        RandomAccessFile(target, "rw").use { output ->
            output.setLength(outputPosition)

            if (!canResume && playlist.initSegment != null) {
                val result = retryPolicy.withRetries {
                    if (playlist.initSegment.encryptionKey == null) {
                        downloadPart(
                            url = withManifestCookie(playlist.initSegment.url, resolved.rawMediaPlaylistUrl),
                            byteRange = playlist.initSegment.byteRange,
                            defaultByteRangeStart = 0L,
                            output = output,
                            outputPosition = outputPosition,
                            listener = listener,
                        )
                    } else {
                        val memory = downloadPartToMemory(
                            url = withManifestCookie(playlist.initSegment.url, resolved.rawMediaPlaylistUrl),
                            byteRange = playlist.initSegment.byteRange,
                            defaultByteRangeStart = 0L,
                        )
                        val decrypted = decryptHlsBytes(
                            encrypted = memory.bytes,
                            encryptionKey = playlist.initSegment.encryptionKey,
                            sequenceNumber = playlist.mediaSequence,
                            rawMediaPlaylistUrl = resolved.rawMediaPlaylistUrl,
                            keyCache = keyCache,
                        )
                        appendBytesToOutput(
                            bytes = decrypted,
                            output = output,
                            outputPosition = outputPosition,
                            expectedOutputBytes = outputPosition + decrypted.size,
                            listener = listener,
                            resourceUrl = memory.finalUrl,
                        )
                        TransferResult(decrypted.size.toLong(), decrypted.size.toLong(), memory.statusCode, memory.finalUrl)
                    }
                }
                outputPosition += result.bytesWritten
                lastStatusCode = result.statusCode
                lastFinalUrl = result.finalUrl
                onCheckpoint(
                    checkpointFor(
                        resourceIndex = resourceIndex,
                        manifestUrl = manifestUrl,
                        playlist = playlist,
                        rawMediaPlaylistUrl = resolved.rawMediaPlaylistUrl,
                        target = target,
                        nextSegmentIndex = 0,
                        bytesWritten = outputPosition,
                        fingerprint = fingerprint,
                    )
                )
            }

            val result = downloadSegmentsInParallel(
                resourceIndex = resourceIndex,
                manifestUrl = manifestUrl,
                rawMediaPlaylistUrl = resolved.rawMediaPlaylistUrl,
                playlist = playlist,
                keyCache = keyCache,
                target = target,
                output = output,
                startSegmentIndex = startSegmentIndex,
                outputPosition = outputPosition,
                fingerprint = fingerprint,
                listener = listener,
                onCheckpoint = onCheckpoint,
            )
            outputPosition = result.bytesWritten
            lastStatusCode = result.statusCode
            lastFinalUrl = result.finalUrl
            output.fd.sync()
        }

        Log.d(
            TAG,
            "resourceIndex=$resourceIndex bytes=$outputPosition segments=${playlist.segments.size} " +
                "status=$lastStatusCode elapsedMs=${System.currentTimeMillis() - startedAt}"
        )
        return TransferResult(
            bytesWritten = outputPosition,
            expectedBytes = -1,
            statusCode = lastStatusCode,
            finalUrl = lastFinalUrl,
        )
    }

    @Throws(IOException::class)
    private fun downloadSegmentsInParallel(
        resourceIndex: Int,
        manifestUrl: String,
        rawMediaPlaylistUrl: String,
        playlist: HlsMediaPlaylist,
        keyCache: MutableMap<String, ByteArray>,
        target: File,
        output: RandomAccessFile,
        startSegmentIndex: Int,
        outputPosition: Long,
        fingerprint: String,
        listener: TransferProgressListener?,
        onCheckpoint: (HlsResourceCheckpoint) -> Unit,
    ): TransferResult {
        val remainingSegments = playlist.segments.size - startSegmentIndex
        if (remainingSegments <= 0) {
            return TransferResult(outputPosition, -1, 0, rawMediaPlaylistUrl)
        }

        val byteRangeStarts = byteRangeStarts(playlist.segments)
        val expectedSegmentBytes = LongArray(playlist.segments.size) { -1L }
        playlist.segments.forEachIndexed { index, segment ->
            expectedSegmentBytes[index] = segment.byteRange?.length ?: -1L
        }
        val parallelism = config.parallelism.coerceIn(1, remainingSegments)
        // Daemon threads (Qiume 7.6): segment workers must never keep the
        // process alive after the transfer returns.
        val threadCounter = AtomicInteger(0)
        val executor = Executors.newFixedThreadPool(
            parallelism,
            ThreadFactory { runnable ->
                Thread(runnable, "hls-segment-${threadCounter.incrementAndGet()}").apply {
                    isDaemon = true
                }
            },
        )
        val completion = ExecutorCompletionService<DownloadedSegment>(executor)
        val downloadedSegments = mutableMapOf<Int, DownloadedSegment>()
        var nextToSubmit = startSegmentIndex
        var nextToAppend = startSegmentIndex
        var submitted = 0
        var completed = 0
        var currentOutputPosition = outputPosition
        var lastStatusCode = 0
        var lastFinalUrl = rawMediaPlaylistUrl

        fun submitNextSegment() {
            val segmentIndex = nextToSubmit++
            val segment = playlist.segments[segmentIndex]
            completion.submit(Callable {
                downloadSegmentToMemory(
                    segmentIndex = segmentIndex,
                    segment = segment,
                    rawMediaPlaylistUrl = rawMediaPlaylistUrl,
                    mediaSequence = playlist.mediaSequence,
                    keyCache = keyCache,
                    defaultByteRangeStart = byteRangeStarts[segmentIndex],
                )
            })
            submitted++
        }

        fun estimatedOutputBytes(): Long {
            var knownBytes = 0L
            var knownCount = 0
            var unknownCount = 0
            for (index in startSegmentIndex until playlist.segments.size) {
                val expectedBytes = expectedSegmentBytes[index]
                if (expectedBytes > 0) {
                    knownBytes += expectedBytes
                    knownCount++
                } else {
                    unknownCount++
                }
            }
            if (knownCount == 0) {
                return -1
            }
            return outputPosition + knownBytes + (knownBytes / knownCount) * unknownCount
        }

        // Bounded memory window (Qiume 7.1): never submit more than
        // 2x parallelism segments ahead of the next one to append, so one
        // stuck early segment cannot pull the whole file into RAM while
        // later segments complete and pile up in downloadedSegments.
        fun canSubmitNextSegment(): Boolean {
            return nextToSubmit < playlist.segments.size &&
                nextToSubmit - nextToAppend < parallelism * 2 &&
                submitted - completed < parallelism
        }

        try {
            while (canSubmitNextSegment()) {
                submitNextSegment()
            }

            while (completed < remainingSegments) {
                ensureRunning()
                val future = try {
                    completion.poll(250, TimeUnit.MILLISECONDS)
                } catch (error: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw TransferInterruptedException()
                } ?: continue

                val downloaded = try {
                    future.get()
                } catch (error: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw TransferInterruptedException()
                } catch (error: ExecutionException) {
                    throw unwrapExecutionException(error)
                }

                completed++
                expectedSegmentBytes[downloaded.segmentIndex] = downloaded.expectedBytes
                downloadedSegments[downloaded.segmentIndex] = downloaded

                while (true) {
                    val next = downloadedSegments.remove(nextToAppend) ?: break
                    val expectedOutputBytes = estimatedOutputBytes()
                    currentOutputPosition += appendDownloadedSegment(
                        downloaded = next,
                        output = output,
                        outputPosition = currentOutputPosition,
                        expectedOutputBytes = expectedOutputBytes,
                        listener = listener,
                    )
                    lastStatusCode = next.statusCode
                    lastFinalUrl = next.finalUrl
                    nextToAppend++
                    onCheckpoint(
                        checkpointFor(
                            resourceIndex = resourceIndex,
                            manifestUrl = manifestUrl,
                            playlist = playlist,
                            rawMediaPlaylistUrl = rawMediaPlaylistUrl,
                            target = target,
                            nextSegmentIndex = nextToAppend,
                            bytesWritten = currentOutputPosition,
                            fingerprint = fingerprint,
                        )
                    )
                }

                while (canSubmitNextSegment()) {
                    submitNextSegment()
                }
            }
        } finally {
            // Stop workers and wait briefly (Qiume 7.6) so no segment
            // thread keeps touching memory/key cache after pause or error.
            executor.shutdownNow()
            try {
                executor.awaitTermination(5, TimeUnit.SECONDS)
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        return TransferResult(
            bytesWritten = currentOutputPosition,
            expectedBytes = -1,
            statusCode = lastStatusCode,
            finalUrl = lastFinalUrl,
        )
    }

    @Throws(IOException::class)
    private fun downloadSegmentToMemory(
        segmentIndex: Int,
        segment: HlsSegment,
        rawMediaPlaylistUrl: String,
        mediaSequence: Long,
        keyCache: MutableMap<String, ByteArray>,
        defaultByteRangeStart: Long,
    ): DownloadedSegment {
        ensureRunning()
        val result = retryPolicy.withRetries {
            downloadPartToMemory(
                url = withManifestCookie(segment.url, rawMediaPlaylistUrl),
                byteRange = segment.byteRange,
                defaultByteRangeStart = defaultByteRangeStart,
            )
        }
        val bytes = decryptHlsBytes(
            encrypted = result.bytes,
            encryptionKey = segment.encryptionKey,
            sequenceNumber = mediaSequence + segmentIndex,
            rawMediaPlaylistUrl = rawMediaPlaylistUrl,
            keyCache = keyCache,
        )
        return DownloadedSegment(
            segmentIndex = segmentIndex,
            bytes = bytes,
            expectedBytes = result.expectedBytes.takeIf { it > 0 } ?: bytes.size.toLong(),
            statusCode = result.statusCode,
            finalUrl = result.finalUrl,
        )
    }

    @Throws(IOException::class)
    private fun resolveMediaPlaylist(manifestUrl: String): ResolvedMediaPlaylist {
        return when (val playlist = resolvePlaylistWithRetries(manifestUrl)) {
            is HlsMediaPlaylist -> ResolvedMediaPlaylist(playlist, manifestUrl)
            is HlsMasterPlaylist -> {
                val variant = HlsPlaylistSelector.selectVariant(playlist)
                    ?: throw UnsupportedHlsPlaylistException("HLS master playlist has no variants")
                val variantUrl = withManifestCookie(variant.url, manifestUrl)
                when (val selected: HlsPlaylist = resolvePlaylistWithRetries(variantUrl)) {
                    is HlsMediaPlaylist -> ResolvedMediaPlaylist(selected, variantUrl)
                    is HlsMasterPlaylist -> throw UnsupportedHlsPlaylistException(
                        "Nested HLS master playlists are not supported yet"
                    )
                }
            }
        }
    }

    @Throws(IOException::class)
    private fun resolvePlaylistWithRetries(url: String): HlsPlaylist {
        return retryPolicy.withRetries { manifestResolver.resolve(url) }
    }

    @Throws(IOException::class)
    private fun validatePlaylist(playlist: HlsMediaPlaylist) {
        val initSegment = playlist.initSegment
        val initEncryptionKey = initSegment?.encryptionKey
        if (!playlist.isEndList) {
            throw UnsupportedHlsPlaylistException("Live HLS playlists are not supported yet")
        }
        if (playlist.hasUnsupportedEncryption) {
            throw UnsupportedHlsPlaylistException("Only AES-128 HLS encryption is supported")
        }
        if (initEncryptionKey?.url == null && initEncryptionKey != null) {
            throw UnsupportedHlsPlaylistException("HLS init encryption key URI is missing")
        }
        if (initEncryptionKey != null && initEncryptionKey.iv == null) {
            throw UnsupportedHlsPlaylistException("Encrypted HLS init segments require an explicit IV")
        }
        if (initEncryptionKey != null && initSegment.byteRange != null) {
            throw UnsupportedHlsPlaylistException("Encrypted HLS init byte ranges are not supported yet")
        }
        if (playlist.segments.any { it.encryptionKey?.url == null && it.encryptionKey != null }) {
            throw UnsupportedHlsPlaylistException("HLS encryption key URI is missing")
        }
        if (playlist.segments.any { it.encryptionKey != null && it.byteRange != null }) {
            throw UnsupportedHlsPlaylistException("Encrypted HLS byte ranges are not supported yet")
        }
    }

    @Throws(IOException::class)
    private fun downloadPart(
        url: String,
        byteRange: HlsByteRange?,
        defaultByteRangeStart: Long,
        output: RandomAccessFile,
        outputPosition: Long,
        listener: TransferProgressListener?,
    ): TransferResult {
        val rangeStart = byteRange?.offset ?: if (byteRange == null) null else defaultByteRangeStart
        val rangeEnd = byteRange?.let { rangeStart!! + it.length - 1 }
        checkSegmentSize(byteRange?.length ?: -1)

        connectionFactory.open(url, "GET", rangeStart, rangeEnd)
            .useTransferConnection { connection ->
                val statusCode = connection.responseCode
                if (statusCode < 200 || statusCode > 299) {
                    throw TransferHttpException(statusCode, parseRetryAfterMillis(connection))
                }
                if (byteRange != null && statusCode != HttpURLConnection.HTTP_PARTIAL) {
                    throw TransferHttpException(statusCode, parseRetryAfterMillis(connection))
                }

                val expectedBytes = expectedBytes(byteRange, connection.contentLengthLong)
                checkSegmentSize(connection.contentLengthLong)
                val bytesWritten = connection.inputStream.use { input ->
                    copyPart(
                        input = input,
                        output = output,
                        outputPosition = outputPosition,
                        expectedOutputBytes = expectedBytes.takeIf { it > 0 }?.let { outputPosition + it } ?: -1,
                        expectedBytes = expectedBytes,
                        listener = listener,
                        resourceUrl = url,
                    )
                }
                checkSegmentComplete(expectedBytes, bytesWritten)

                return TransferResult(
                    bytesWritten = bytesWritten,
                    expectedBytes = expectedBytes,
                    statusCode = statusCode,
                    finalUrl = connection.url.toString(),
                )
            }
    }

    @Throws(IOException::class)
    private fun downloadPartToMemory(
        url: String,
        byteRange: HlsByteRange?,
        defaultByteRangeStart: Long,
    ): MemoryTransferResult {
        val rangeStart = byteRange?.offset ?: if (byteRange == null) null else defaultByteRangeStart
        val rangeEnd = byteRange?.let { rangeStart!! + it.length - 1 }
        checkSegmentSize(byteRange?.length ?: -1)
        connectionFactory.open(url, "GET", rangeStart, rangeEnd)
            .useTransferConnection { connection ->
                val statusCode = connection.responseCode
                if (statusCode < 200 || statusCode > 299) {
                    throw TransferHttpException(statusCode, parseRetryAfterMillis(connection))
                }
                if (byteRange != null && statusCode != HttpURLConnection.HTTP_PARTIAL) {
                    throw TransferHttpException(statusCode, parseRetryAfterMillis(connection))
                }

                val expectedBytes = expectedBytes(byteRange, connection.contentLengthLong)
                checkSegmentSize(connection.contentLengthLong)
                val bytes = connection.inputStream.use { input ->
                    copyPartToMemory(
                        input,
                        initialMemoryBufferCapacity(connection.contentLengthLong),
                        expectedBytes,
                    )
                }
                checkSegmentComplete(expectedBytes, bytes.size.toLong())

                return MemoryTransferResult(
                    bytes = bytes,
                    expectedBytes = expectedBytes,
                    statusCode = statusCode,
                    finalUrl = connection.url.toString(),
                )
            }
    }

    @Throws(IOException::class)
    private fun copyPart(
        input: InputStream,
        output: RandomAccessFile,
        outputPosition: Long,
        expectedOutputBytes: Long,
        expectedBytes: Long,
        listener: TransferProgressListener?,
        resourceUrl: String,
    ): Long {
        val buffer = ByteArray(config.bufferSize)
        val startedAtNanos = System.nanoTime()
        var total = 0L

        while (true) {
            ensureRunning()
            val read = input.read(buffer)
            if (read == -1) {
                return total
            }

            total += read
            checkSegmentProgress(expectedBytes, total, startedAtNanos)
            output.seek(outputPosition + total - read)
            output.write(buffer, 0, read)
            listener?.onProgress(
                    TransferProgress(
                        bytesWritten = outputPosition + total,
                        expectedBytes = expectedOutputBytes,
                        resourceUrl = resourceUrl,
                    )
                )
        }
    }

    @Throws(IOException::class)
    private fun copyPartToMemory(
        input: InputStream,
        initialCapacity: Int = config.bufferSize,
        expectedBytes: Long = -1,
    ): ByteArray {
        val buffer = ByteArray(config.bufferSize)
        val output = ByteArrayOutputStream(initialCapacity)
        val startedAtNanos = System.nanoTime()
        var total = 0L

        while (true) {
            ensureRunning()
            val read = input.read(buffer)
            if (read == -1) {
                return output.toByteArray()
            }

            total += read
            checkSegmentProgress(expectedBytes, total, startedAtNanos)
            output.write(buffer, 0, read)
        }
    }

    /** Reject a segment whose declared size exceeds the in-memory cap
     * before downloading it (Qiume 7.1). Oversize will not heal on retry. */
    @Throws(IOException::class)
    private fun checkSegmentSize(declaredBytes: Long) {
        if (declaredBytes > config.maxSegmentBytes) {
            throw TransferNonRetryableException(
                "HLS segment too large: $declaredBytes bytes exceeds " +
                    "maxSegmentBytes=${config.maxSegmentBytes}"
            )
        }
    }

    /**
     * Per-read guards (Qiume 7.1/7.2/7.3): copy total must stay within the
     * segment cap and the expected length, and the segment deadline
     * (base 120 s, scaled by size at a floor throughput so a big segment
     * on a slow network is not cut wrongly) must not pass. A trickling
     * segment makes little progress, so its allowance stays near the base.
     */
    @Throws(IOException::class)
    private fun checkSegmentProgress(expectedBytes: Long, totalBytes: Long, startedAtNanos: Long) {
        if (totalBytes > config.maxSegmentBytes) {
            throw TransferNonRetryableException(
                "HLS segment too large: received $totalBytes bytes exceeds " +
                    "maxSegmentBytes=${config.maxSegmentBytes}"
            )
        }
        if (expectedBytes > 0 && totalBytes > expectedBytes) {
            throw IOException(
                "HLS segment longer than expected: expected $expectedBytes bytes, " +
                    "already received $totalBytes"
            )
        }
        val scaledBytes = maxOf(expectedBytes, totalBytes)
        val allowedMillis = minOf(
            config.segmentDeadlineMillis +
                scaledBytes * 1_000L / SEGMENT_DEADLINE_FLOOR_BYTES_PER_SECOND,
            MAX_SEGMENT_DEADLINE_MILLIS,
        )
        val elapsedMillis = (System.nanoTime() - startedAtNanos) / 1_000_000L
        if (elapsedMillis > allowedMillis) {
            throw SocketTimeoutException(
                "HLS segment deadline exceeded: ${elapsedMillis}ms > ${allowedMillis}ms " +
                    "after $totalBytes bytes"
            )
        }
    }

    /** A cleanly closed truncated stream must retry, never append a
     * partial segment and advance the checkpoint (Qiume 7.2). Byte-range
     * segments always have a known expected length, so they are always
     * enforced here. */
    @Throws(IOException::class)
    private fun checkSegmentComplete(expectedBytes: Long, receivedBytes: Long) {
        if (expectedBytes > 0 && receivedBytes != expectedBytes) {
            throw IOException(
                "Truncated HLS segment: expected $expectedBytes bytes, " +
                    "received $receivedBytes"
            )
        }
    }

    /** Parse `Retry-After` in seconds or HTTP-date form (Qiume 8.2).
     * Returns null when absent or unparseable. */
    private fun parseRetryAfterMillis(connection: HttpURLConnection): Long? {
        val header = connection.getHeaderField("Retry-After")?.trim()
        if (header.isNullOrEmpty()) {
            return null
        }
        header.toLongOrNull()?.let { seconds ->
            return if (seconds >= 0) seconds * 1_000L else null
        }
        for (pattern in HTTP_DATE_PATTERNS) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US)
                format.timeZone = TimeZone.getTimeZone("GMT")
                format.isLenient = false
                val date = format.parse(header) ?: continue
                return maxOf(0L, date.time - System.currentTimeMillis())
            } catch (error: ParseException) {
                // Try the next HTTP-date form.
            }
        }
        return null
    }

    private fun initialMemoryBufferCapacity(contentLength: Long): Int {
        return if (contentLength in 1..MAX_INITIAL_MEMORY_BUFFER_BYTES) {
            contentLength.toInt().coerceAtLeast(config.bufferSize)
        } else {
            config.bufferSize
        }
    }

    @Throws(IOException::class)
    private fun appendDownloadedSegment(
        downloaded: DownloadedSegment,
        output: RandomAccessFile,
        outputPosition: Long,
        expectedOutputBytes: Long,
        listener: TransferProgressListener?,
    ): Long {
        ensureRunning()
        appendBytesToOutput(downloaded.bytes, output, outputPosition, expectedOutputBytes, listener, downloaded.finalUrl)
        return downloaded.bytes.size.toLong()
    }

    @Throws(IOException::class)
    private fun appendBytesToOutput(
        bytes: ByteArray,
        output: RandomAccessFile,
        outputPosition: Long,
        expectedOutputBytes: Long,
        listener: TransferProgressListener?,
        resourceUrl: String,
    ) {
        output.seek(outputPosition)
        output.write(bytes)
        listener?.onProgress(
            TransferProgress(
                bytesWritten = outputPosition + bytes.size,
                expectedBytes = expectedOutputBytes,
                resourceUrl = resourceUrl,
            )
        )
    }

    private fun expectedBytes(byteRange: HlsByteRange?, contentLength: Long): Long {
        return byteRange?.length ?: contentLength.takeIf { it > 0 } ?: -1
    }

    @Throws(IOException::class)
    private fun decryptHlsBytes(
        encrypted: ByteArray,
        encryptionKey: HlsEncryptionKey?,
        sequenceNumber: Long,
        rawMediaPlaylistUrl: String,
        keyCache: MutableMap<String, ByteArray>,
    ): ByteArray {
        if (encryptionKey == null) {
            return encrypted
        }
        if (!encryptionKey.method.equals("AES-128", ignoreCase = true)) {
            throw UnsupportedHlsPlaylistException("Unsupported HLS encryption: ${encryptionKey.method}")
        }
        val keyUrl = encryptionKey.url
            ?: throw UnsupportedHlsPlaylistException("HLS encryption key URI is missing")
        val key = synchronized(keyCache) {
            keyCache[keyUrl] ?: downloadEncryptionKey(withManifestCookie(keyUrl, rawMediaPlaylistUrl))
                .also { keyCache[keyUrl] = it }
        }
        val iv = encryptionKey.iv?.let { parseIv(it) } ?: ivFromSequence(sequenceNumber)

        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(encrypted)
        } catch (error: Exception) {
            // Same bytes + same key will fail the same way (Qiume 8.4).
            throw TransferNonRetryableException("HLS AES-128 decrypt failed", error)
        }
    }

    @Throws(IOException::class)
    private fun downloadEncryptionKey(rawKeyUrl: String): ByteArray {
        return retryPolicy.withRetries {
            connectionFactory.open(rawKeyUrl, "GET", null, null).useTransferConnection { connection ->
                val statusCode = connection.responseCode
                if (statusCode < 200 || statusCode > 299) {
                    throw TransferHttpException(statusCode, parseRetryAfterMillis(connection))
                }
                val key = connection.inputStream.use { input -> copyPartToMemory(input, AES_128_KEY_BYTES) }
                if (key.size != AES_128_KEY_BYTES) {
                    throw TransferNonRetryableException("Invalid HLS AES-128 key size: ${key.size}")
                }
                key
            }
        }
    }

    @Throws(IOException::class)
    private fun parseIv(value: String): ByteArray {
        val hex = value.removePrefix("0x").removePrefix("0X")
        if (hex.length > AES_128_IV_BYTES * 2) {
            throw TransferNonRetryableException("HLS IV is too large")
        }
        val padded = hex.padStart(AES_128_IV_BYTES * 2, '0')
        return try {
            ByteArray(AES_128_IV_BYTES) { index ->
                padded.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        } catch (error: NumberFormatException) {
            throw TransferNonRetryableException("Invalid HLS IV", error)
        }
    }

    private fun ivFromSequence(sequenceNumber: Long): ByteArray {
        val iv = ByteArray(AES_128_IV_BYTES)
        var value = sequenceNumber
        for (index in AES_128_IV_BYTES - 1 downTo AES_128_IV_BYTES - LONG_BYTES) {
            iv[index] = (value and 0xff).toByte()
            value = value ushr 8
        }
        return iv
    }

    private data class MemoryTransferResult(
        val bytes: ByteArray,
        val expectedBytes: Long,
        val statusCode: Int,
        val finalUrl: String,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) {
                return true
            }
            if (other !is MemoryTransferResult) {
                return false
            }
            return bytes.contentEquals(other.bytes) &&
                expectedBytes == other.expectedBytes &&
                statusCode == other.statusCode &&
                finalUrl == other.finalUrl
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + expectedBytes.hashCode()
            result = 31 * result + statusCode
            result = 31 * result + finalUrl.hashCode()
            return result
        }
    }

    private fun unwrapExecutionException(error: ExecutionException): IOException {
        return when (val cause = error.cause) {
            is IOException -> cause
            is InterruptedException -> {
                Thread.currentThread().interrupt()
                TransferInterruptedException()
            }
            else -> IOException(cause)
        }
    }

    private fun checkpointFor(
        resourceIndex: Int,
        manifestUrl: String,
        playlist: HlsMediaPlaylist,
        rawMediaPlaylistUrl: String,
        target: File,
        nextSegmentIndex: Int,
        bytesWritten: Long,
        fingerprint: String,
    ): HlsResourceCheckpoint {
        return HlsResourceCheckpoint(
            resourceIndex = resourceIndex,
            manifestUrl = manifestUrl,
            mediaPlaylistUrl = rawMediaPlaylistUrl,
            tempFilePath = target.absolutePath,
            nextSegmentIndex = nextSegmentIndex,
            segmentByteOffset = 0,
            bytesWritten = bytesWritten,
            mediaSequence = playlist.mediaSequence,
            playlistFingerprint = fingerprint,
        )
    }

    private fun byteRangeStarts(segments: List<HlsSegment>): LongArray {
        val starts = LongArray(segments.size)
        val nextOffsets = mutableMapOf<String, Long>()
        for ((index, segment) in segments.withIndex()) {
            val byteRange = segment.byteRange
            if (byteRange != null) {
                val start = byteRange.offset ?: nextOffsets[segment.url] ?: 0L
                starts[index] = start
                nextOffsets[segment.url] = start + byteRange.length
            }
        }
        return starts
    }

    private fun fingerprint(playlist: HlsMediaPlaylist): String {
        return buildString {
            append(playlist.mediaSequence)
            append('|').append(playlist.segments.size)
            append('|').append(playlist.initSegment != null)
            append('@').append(stableUrlIdentity(playlist.initSegment?.url))
            append('@').append(playlist.initSegment?.byteRange)
            appendKey(playlist.initSegment?.encryptionKey)
            for (segment in playlist.segments) {
                append('|').append(stableUrlIdentity(segment.url))
                append('@').append(segment.byteRange)
                append('@').append(segment.durationSeconds)
                appendKey(segment.encryptionKey)
            }
        }
    }

    private fun StringBuilder.appendKey(encryptionKey: HlsEncryptionKey?) {
        append('@').append(encryptionKey?.method)
        append('@').append(stableUrlIdentity(encryptionKey?.url))
        append('@').append(encryptionKey?.iv)
    }

    private fun stableUrlIdentity(url: String?): String {
        if (url.isNullOrBlank()) {
            return ""
        }

        val withoutCookie = url.substringBefore("#cookie=")
        return try {
            val uri = URI(withoutCookie)
            buildString {
                append(uri.rawPath ?: "")
                stableQuery(uri.rawQuery)?.let { append('?').append(it) }
            }
        } catch (error: Exception) {
            withoutCookie.substringBefore('#').substringBefore('?')
        }
    }

    private fun stableQuery(rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) {
            return null
        }

        return rawQuery.split('&')
            .mapNotNull { part ->
                val key = part.substringBefore('=').lowercase()
                part.takeIf { key in STABLE_URL_QUERY_KEYS }
            }
            .takeIf { it.isNotEmpty() }
            ?.joinToString("&")
    }

    private fun withManifestCookie(url: String, manifestUrl: String): String {
        if (url.contains("#cookie=") || url.contains('#')) {
            return url
        }
        val cookieIndex = manifestUrl.indexOf("#cookie=")
        return if (cookieIndex < 0) url else url + manifestUrl.substring(cookieIndex)
    }

    @Throws(TransferInterruptedException::class)
    private fun ensureRunning() {
        if (!controller.isRunning() || Thread.currentThread().isInterrupted) {
            throw TransferInterruptedException()
        }
    }

    private data class ResolvedMediaPlaylist(
        val playlist: HlsMediaPlaylist,
        val rawMediaPlaylistUrl: String,
    )

    private data class DownloadedSegment(
        val segmentIndex: Int,
        val bytes: ByteArray,
        val expectedBytes: Long,
        val statusCode: Int,
        val finalUrl: String,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) {
                return true
            }
            if (other !is DownloadedSegment) {
                return false
            }
            return segmentIndex == other.segmentIndex &&
                bytes.contentEquals(other.bytes) &&
                expectedBytes == other.expectedBytes &&
                statusCode == other.statusCode &&
                finalUrl == other.finalUrl
        }

        override fun hashCode(): Int {
            var result = segmentIndex
            result = 31 * result + bytes.contentHashCode()
            result = 31 * result + expectedBytes.hashCode()
            result = 31 * result + statusCode
            result = 31 * result + finalUrl.hashCode()
            return result
        }
    }

    private companion object {
        const val TAG = "HlsSegmentTransfer"
        const val MAX_INITIAL_MEMORY_BUFFER_BYTES = 16L * 1024L * 1024L

        // Segment deadline scaling (Qiume 7.3): base deadline plus one
        // second per 256 KiB of segment size, capped at 30 minutes.
        const val SEGMENT_DEADLINE_FLOOR_BYTES_PER_SECOND = 256L * 1024L
        const val MAX_SEGMENT_DEADLINE_MILLIS = 30L * 60L * 1_000L

        // HTTP-date forms for Retry-After (Qiume 8.2): RFC 1123 first.
        val HTTP_DATE_PATTERNS = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy",
        )
        const val AES_128_KEY_BYTES = 16
        const val AES_128_IV_BYTES = 16
        const val LONG_BYTES = 8
        val STABLE_URL_QUERY_KEYS = setOf("clen", "dur", "gir", "itag", "lmt", "mime", "sq")

        val AlwaysRunningTransferController = object : TransferController {
            override fun isRunning(): Boolean = true
        }
    }
}
