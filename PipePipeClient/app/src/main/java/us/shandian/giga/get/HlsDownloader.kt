package us.shandian.giga.get

import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import us.shandian.giga.hls.state.HlsDownloadCheckpoint
import us.shandian.giga.hls.state.HlsResourceCheckpoint
import us.shandian.giga.hls.transfer.HlsSegmentFileTransferEngine
import us.shandian.giga.hls.transfer.HttpTransferConfig
import us.shandian.giga.hls.transfer.HttpTransferConnectionFactory
import us.shandian.giga.hls.transfer.TransferController
import us.shandian.giga.hls.transfer.TransferHttpException
import us.shandian.giga.hls.transfer.TransferInterruptedException
import us.shandian.giga.hls.transfer.TransferProgress
import us.shandian.giga.hls.transfer.TransferProgressListener
import us.shandian.giga.hls.transfer.useTransferConnection
import java.io.File
import java.io.IOException
import java.io.InputStream

internal class HlsDownloader(
    private val mission: DownloadMission,
) : Runnable {
    private val controller = object : TransferController {
        override fun isRunning(): Boolean = mission.running
    }
    private val transferConfig = HttpTransferConfig(
        // Clamp: a corrupt/oversized preference must not retry segments forever.
        maxRetries = mission.maxRetry.coerceIn(0, MAX_RETRIES),
        parallelism = mission.threadCount.coerceIn(1, MAX_PARALLELISM),
    )

    private fun requestHeadersOf(index: Int): Map<String, String>? =
        mission.resourceRequestHeaders?.getOrNull(index)

    override fun run() {
        try {
            if (mission.urls.isNullOrEmpty() || mission.storage == null) {
                throw IOException("HLS mission has no urls/storage")
            }
            ensureRunning()
            if (mission.hlsCheckpoint == null) {
                mission.hlsCheckpoint = HlsDownloadCheckpoint()
            }
            mission.unknownLength = true
            mission.done = restoredProgress()
            mission.length = mission.done.coerceAtLeast(mission.nearLength)
            mission.writeThisToFile()

            val workDir = workDirectory(mission)
            if (!workDir.exists() && !workDir.mkdirs()) {
                throw IOException("Cannot create HLS work directory: $workDir")
            }

            remuxedOutputFromCheckpoint(workDir)?.let { output ->
                val finalBytes = copyOutputToStorage(output)
                completeMission(finalBytes)
                return
            }

            val inputs = mission.urls.indices.map { index -> File(workDir, "input-$index.media") }
            for (index in mission.urls.indices) {
                ensureRunning()
                mission.current = index
                if (isHlsResource(index)) {
                    transferHlsResource(index, inputs[index])
                } else {
                    transferDirectCompanionResource(index, inputs[index])
                }
            }

            ensureRunning()
            val output = File(workDir, "output.${outputExtension()}")
            remuxWithFfmpeg(inputs, output)
            markRemuxOutput(output)
            val finalBytes = copyOutputToStorage(output)
            completeMission(finalBytes)
        } catch (error: TransferInterruptedException) {
            // Pause/stop requested. The mission state has already been persisted by checkpoints.
        } catch (error: TransferHttpException) {
            if (shouldRecover(error.statusCode)) {
                mission.doRecover(error.statusCode)
            } else {
                mission.notifyError(error)
            }
        } catch (error: Exception) {
            if (mission.running) {
                mission.notifyError(error)
            }
        }
    }

    @Throws(IOException::class)
    private fun transferHlsResource(index: Int, targetFile: File) {
        val previous = mission.hlsCheckpoint?.resources?.firstOrNull { it.resourceIndex == index }
        var lastProgress = previous
            ?.takeIf { it.tempFilePath == targetFile.absolutePath && targetFile.exists() }
            ?.bytesWritten
            ?: 0L

        HlsSegmentFileTransferEngine(transferConfig, controller, requestHeadersOf(index)).transfer(
            resourceIndex = index,
            manifestUrl = hlsManifestUrl(index),
            targetFile = targetFile,
            checkpoint = previous,
            listener = object : TransferProgressListener {
                override fun onProgress(progress: TransferProgress) {
                    val delta = progress.bytesWritten - lastProgress
                    if (delta > 0) {
                        if (progress.expectedBytes > 0) {
                            updateEstimatedLength(index, progress.expectedBytes, delta)
                        }
                        lastProgress = progress.bytesWritten
                        mission.notifyProgress(delta)
                    }
                }
            },
            onCheckpoint = { checkpoint -> updateResourceCheckpoint(checkpoint) },
            onRestart = {
                if (lastProgress > 0) {
                    mission.notifyProgress(-lastProgress)
                    lastProgress = 0
                }
            },
        )
    }

    @Throws(IOException::class)
    private fun transferDirectCompanionResource(index: Int, targetFile: File) {
        val previous = mission.hlsCheckpoint?.resources?.firstOrNull { it.resourceIndex == index }
        val previousFile = previous?.tempFilePath?.let { File(it) }
        if (previous != null && previousFile?.exists() == true && previous.bytesWritten > 0) {
            if (previousFile.absolutePath == targetFile.absolutePath &&
                previousFile.length() == previous.bytesWritten &&
                previous.nextSegmentIndex == 1
            ) {
                return
            }
        }

        val parent = targetFile.parentFile ?: throw IOException("HLS companion target has no parent")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Cannot create HLS companion parent: $parent")
        }

        // Resume from a periodic checkpoint (nextSegmentIndex == 0) when the partial
        // file still holds at least the checkpointed bytes; anything else restarts
        // from zero and gives back the restored progress.
        var written = 0L
        if (previous != null && previous.nextSegmentIndex == 0 && previous.bytesWritten > 0 &&
            previousFile?.absolutePath == targetFile.absolutePath &&
            targetFile.exists() && targetFile.length() >= previous.bytesWritten
        ) {
            written = previous.bytesWritten
            java.io.RandomAccessFile(targetFile, "rw").use { it.setLength(written) }
        } else {
            if (previous != null && previous.bytesWritten > 0) {
                mission.notifyProgress(-previous.bytesWritten)
            }
            if (targetFile.exists() && !targetFile.delete()) {
                throw IOException("Cannot reset HLS companion target: $targetFile")
            }
        }

        fun checkpoint(complete: Boolean) {
            updateResourceCheckpoint(
                HlsResourceCheckpoint(
                    resourceIndex = index,
                    manifestUrl = mission.urls[index],
                    mediaPlaylistUrl = null,
                    tempFilePath = targetFile.absolutePath,
                    nextSegmentIndex = if (complete) 1 else 0,
                    segmentByteOffset = 0,
                    bytesWritten = written,
                    mediaSequence = -1,
                    playlistFingerprint = "direct-companion",
                )
            )
        }

        val maxRetries = transferConfig.maxRetries
        var attempt = 0
        var rangeRestarts = 0
        while (true) {
            ensureRunning()
            // The file is the ground truth for resume: never claim bytes it lacks.
            if (targetFile.exists() && targetFile.length() < written) {
                mission.notifyProgress(targetFile.length() - written)
                written = targetFile.length()
            }
            var retryAfterMs = 0L
            try {
                HttpTransferConnectionFactory(transferConfig, requestHeadersOf(index))
                    .open(
                        mission.urls[index], "GET",
                        if (written > 0) written else null, null,
                    ).useTransferConnection { connection ->
                        val statusCode = connection.responseCode
                        retryAfterMs = DownloadMission.parseRetryAfterMs(connection)
                        if (statusCode == 206 &&
                            DownloadMission.parseContentRangeStart(connection) != written
                        ) {
                            throw IOException(
                                "HLS companion Content-Range does not start at $written"
                            )
                        }
                        if (statusCode < 200 || statusCode > 299) {
                            throw TransferHttpException(statusCode, retryAfterMs.takeIf { it > 0 })
                        }
                        if (statusCode == 200 && written > 0) {
                            // Server ignored the resume range: body starts at byte 0.
                            mission.notifyProgress(-written)
                            written = 0
                        }
                        val contentLength = connection.contentLengthLong
                        if (contentLength > 0) {
                            updateEstimatedLength(index, written + contentLength, 0)
                        }
                        var copiedThisAttempt = 0L
                        var lastCheckpointAt = written
                        java.io.FileOutputStream(targetFile, written > 0).use { output ->
                            connection.inputStream.use { input ->
                                copyDirectCompanion(input, output) { delta ->
                                    written += delta
                                    copiedThisAttempt += delta
                                    mission.notifyProgress(delta)
                                    if (written - lastCheckpointAt >=
                                        COMPANION_CHECKPOINT_BYTES
                                    ) {
                                        lastCheckpointAt = written
                                        checkpoint(complete = false)
                                    }
                                }
                            }
                        }
                        if (contentLength > 0 && copiedThisAttempt != contentLength) {
                            throw IOException(
                                "HLS companion truncated: $copiedThisAttempt/$contentLength"
                            )
                        }
                    }
                break
            } catch (error: TransferInterruptedException) {
                checkpoint(complete = false)
                throw error
            } catch (error: IOException) {
                // Persist mid-transfer progress before any backoff/restart, so a
                // pause or process death resumes instead of restarting the companion.
                checkpoint(complete = false)
                val statusCode = (error as? TransferHttpException)?.statusCode
                if (statusCode == 416 && written > 0 && rangeRestarts < MAX_RANGE_RESTARTS) {
                    // Resume offset beyond what server will serve: restart from 0,
                    // but bounded — a server that 416s every resume must not loop
                    // download/416/restart forever.
                    rangeRestarts++
                    mission.notifyProgress(-written)
                    written = 0
                    targetFile.delete()
                    checkpoint(complete = false)
                    continue
                }
                if (attempt >= maxRetries ||
                    (statusCode != null && shouldRecover(statusCode))
                ) {
                    throw error
                }
                attempt++
                sleepCompanionBackoff(attempt, maxOf(retryAfterMs, (error as? TransferHttpException)?.retryAfterMillis ?: 0L))
            }
        }
        checkpoint(complete = true)
    }

    /** 1s/2s/4s... capped 30s, +/-25% jitter, never below Retry-After; pause-aware. */
    @Throws(IOException::class)
    private fun sleepCompanionBackoff(attempt: Int, retryAfterMs: Long) {
        val base = minOf(30_000L, 1_000L shl (attempt - 1).coerceAtMost(5))
        val jitter = (base * 0.25 *
            (java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 2 - 1)).toLong()
        var remaining = maxOf(base + jitter, retryAfterMs)
        while (remaining > 0) {
            ensureRunning()
            val chunk = minOf(remaining, 250L)
            try {
                Thread.sleep(chunk)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw TransferInterruptedException()
            }
            remaining -= chunk
        }
        ensureRunning()
    }

    private fun updateEstimatedLength(resourceIndex: Int, resourceExpectedBytes: Long, nextDelta: Long) {
        val otherResourcesBytes = mission.hlsCheckpoint?.resources
            ?.filter { it.resourceIndex != resourceIndex }
            ?.sumOf { it.bytesWritten }
            ?: 0L
        val estimatedLength = (otherResourcesBytes + resourceExpectedBytes)
            .coerceAtLeast(mission.done + nextDelta)
            .coerceAtLeast(mission.nearLength)
        if (estimatedLength > mission.length || mission.unknownLength) {
            mission.length = estimatedLength
            mission.unknownLength = false
        }
    }

    @Throws(IOException::class)
    private fun copyDirectCompanion(
        input: InputStream,
        output: java.io.OutputStream,
        onProgress: (Long) -> Unit,
    ) {
        val buffer = ByteArray(transferConfig.bufferSize)
        while (true) {
            ensureRunning()
            val read = input.read(buffer)
            if (read == -1) {
                return
            }
            output.write(buffer, 0, read)
            onProgress(read.toLong())
        }
    }

    @Throws(IOException::class)
    private fun remuxWithFfmpeg(inputs: List<File>, output: File) {
        mission.psState = 1
        mission.writeThisToFile()

        val command = buildString {
            append("-y ")
            inputs.forEach { input ->
                append("-i ").append(quote(input.absolutePath)).append(' ')
            }
            if (mission.kind == 'a' && inputs.size == 1) {
                append("-map 0:a? -vn ")
            } else if (inputs.size > 1) {
                inputs.indices.forEach { index ->
                    append("-map ").append(index).append(":v? ")
                    append("-map ").append(index).append(":a? ")
                }
            }
            append("-c copy -movflags +faststart ").append(quote(output.absolutePath))
        }

        Log.d(TAG, "remuxWithFfmpeg inputs=${inputs.size}")
        val session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode)) {
            mission.psState = 0
            throw IOException("HLS ffmpeg remux failed: ${session.returnCode}")
        }
    }

    @Throws(IOException::class)
    private fun copyOutputToStorage(output: File): Long {
        var copied = 0L
        output.inputStream().use { input ->
            mission.storage.getStream().use { storage ->
                storage.setLength(0)
                storage.seek(0)

                val buffer = ByteArray(transferConfig.bufferSize)
                while (true) {
                    ensureRunning()
                    val read = input.read(buffer)
                    if (read == -1) {
                        break
                    }
                    storage.write(buffer, 0, read)
                    copied += read.toLong()
                }
            }
        }
        return copied
    }

    private fun remuxedOutputFromCheckpoint(workDir: File): File? {
        val checkpoint = mission.hlsCheckpoint ?: return null
        if (!checkpoint.remuxStarted) {
            return null
        }
        val output = checkpoint.remuxOutputPath?.let { File(it) }?.absoluteFile ?: return null
        if (!output.absolutePath.startsWith(workDir.absolutePath) || !output.exists() || output.length() <= 0) {
            return null
        }
        return output
    }

    private fun markRemuxOutput(output: File) {
        val current = mission.hlsCheckpoint ?: HlsDownloadCheckpoint()
        mission.hlsCheckpoint = current.copy(remuxStarted = true, remuxOutputPath = output.absolutePath)
        mission.writeThisToFile()
    }

    private fun completeMission(finalBytes: Long) {
        if (finalBytes > 0) {
            mission.done = finalBytes
            mission.length = finalBytes
        }
        mission.current = mission.urls.size
        mission.psState = 2
        mission.hlsCheckpoint = null
        cleanup(mission)
        mission.unknownLength = false
        mission.notifyFinished()
    }

    private fun hlsManifestUrl(index: Int): String {
        val isUrl = mission.resourceIsUrls?.getOrNull(index) ?: true
        val manifestUrl = mission.resourceManifestUrls?.getOrNull(index)
        val url = mission.urls[index]
        if (!isUrl) {
            throw IOException("Inline HLS manifests are not supported by HlsDownloader yet")
        }
        return when {
            !manifestUrl.isNullOrBlank() && HlsDownloadStreamHelper.looksLikeHls(manifestUrl) -> manifestUrl
            else -> url
        }
    }

    private fun isHlsResource(index: Int): Boolean {
        return mission.resourceDeliveryMethods?.getOrNull(index) == "HLS" ||
            HlsDownloadStreamHelper.looksLikeHls(mission.resourceManifestUrls?.getOrNull(index)) ||
            HlsDownloadStreamHelper.looksLikeHls(mission.urls.getOrNull(index))
    }

    private fun updateResourceCheckpoint(resourceCheckpoint: HlsResourceCheckpoint) {
        val current = mission.hlsCheckpoint ?: HlsDownloadCheckpoint()
        val resources = current.resources
            .filterNot { it.resourceIndex == resourceCheckpoint.resourceIndex }
            .toMutableList()
        resources += resourceCheckpoint
        mission.hlsCheckpoint = current.copy(resources = resources.sortedBy { it.resourceIndex })
        mission.writeThisToFile()
    }

    private fun restoredProgress(): Long {
        return mission.hlsCheckpoint?.resources
            ?.filter { File(it.tempFilePath).exists() }
            ?.sumOf { it.bytesWritten }
            ?: 0L
    }

    @Throws(TransferInterruptedException::class)
    private fun ensureRunning() {
        if (!mission.running || Thread.currentThread().isInterrupted) {
            throw TransferInterruptedException()
        }
    }

    private fun quote(value: String): String {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"'
    }

    private fun outputExtension(): String {
        val name = mission.storage?.name ?: return "mp4"
        val extension = name.substringAfterLast('.', missingDelimiterValue = "")
        return extension.takeIf { it.isNotBlank() && it.all { char -> char.isLetterOrDigit() } } ?: "mp4"
    }

    private fun shouldRecover(statusCode: Int): Boolean {
        return statusCode == DownloadMission.ERROR_HTTP_AUTH ||
            statusCode == DownloadMission.ERROR_HTTP_FORBIDDEN ||
            statusCode == HTTP_NOT_FOUND ||
            statusCode == HTTP_GONE
    }

    companion object {
        private const val TAG = "HlsDownloader"
        private const val MAX_PARALLELISM = 6
        private const val MAX_RETRIES = 15
        private const val MAX_RANGE_RESTARTS = 2
        private const val COMPANION_CHECKPOINT_BYTES = 4L * 1024 * 1024
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_GONE = 410

        @JvmStatic
        fun cleanup(mission: DownloadMission) {
            try {
                workDirectory(mission).deleteRecursively()
            } catch (ignored: Exception) {
                // Nothing to do.
            }
        }

        private fun workDirectory(mission: DownloadMission): File {
            val base = mission.context.getExternalFilesDir(null) ?: mission.context.filesDir
            val root = File(base, "hls-downloader").absoluteFile
            // Resume compat: an existing checkpoint already points into its
            // work dir; keep using exactly that dir.
            val checkpointPath = mission.hlsCheckpoint?.remuxOutputPath
                ?: mission.hlsCheckpoint?.resources?.firstOrNull()?.tempFilePath
            if (checkpointPath != null) {
                val parent = File(checkpointPath).absoluteFile.parentFile
                if (parent != null && parent.parentFile == root) return parent
            }
            // Timestamp alone collides for missions created in the same ms;
            // name hash alone collides across same-named downloads. Combine
            // timestamp + hash of urls/name/kind for a stable unique dir.
            val identity = (mission.urls?.joinToString("|").orEmpty() + "|" +
                (mission.storage?.name ?: "") + "|" + mission.kind).hashCode()
                .toUInt().toString(16)
            val missionId = if (mission.timestamp > 0) {
                "${mission.timestamp}-$identity"
            } else {
                identity
            }
            return File(root, missionId)
        }
    }
}
