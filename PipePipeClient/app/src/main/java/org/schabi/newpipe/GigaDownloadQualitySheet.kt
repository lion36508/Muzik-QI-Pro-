package org.schabi.newpipe

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.preference.PreferenceManager
import org.schabi.newpipe.security.SecurityControlManager
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.streams.io.StoredDirectoryHelper
import org.schabi.newpipe.util.AudioStreamSelector
import org.schabi.newpipe.util.SecondaryStreamHelper
import org.schabi.newpipe.util.VideoStreamSelector
import us.shandian.giga.get.DownloadMetadata
import us.shandian.giga.get.FinishedMission
import us.shandian.giga.get.HlsDownloadStreamHelper
import us.shandian.giga.get.MissionRecoveryInfo
import us.shandian.giga.get.SabrDownloadStreamHelper
import us.shandian.giga.postprocessing.Postprocessing
import us.shandian.giga.service.DownloadManager
import us.shandian.giga.service.DownloadManagerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.HashMap
import java.util.Locale

/**
 * Compose quality picker backed by PipePipe's real stream selectors and Giga mission pipeline.
 * The old dialog's selection and HLS/SABR/mux metadata are reproduced here without showing
 * its upstream Android layout.
 */
@Composable
fun GigaDownloadQualitySheet(
    info: StreamInfo,
    onDismiss: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var binder by remember { mutableStateOf<DownloadManagerService.DownloadManagerBinder?>(null) }
    var managerReady by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var notice by remember(info.url) { mutableStateOf<DownloadNotice?>(null) }

    val connection = remember(context) {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binder = service as? DownloadManagerService.DownloadManagerBinder
                managerReady = false
                message = null
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                binder = null
                managerReady = false
                message = "The download manager disconnected. Reopen this panel to reconnect."
            }
        }
    }

    DisposableEffect(context, connection) {
        val intent = Intent(context, DownloadManagerService::class.java)
        runCatching { context.startService(intent) }
        val bound = runCatching {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        onDispose {
            if (bound) runCatching { context.unbindService(connection) }
        }
    }

    LaunchedEffect(binder) {
        val currentBinder = binder ?: run {
            managerReady = false
            return@LaunchedEffect
        }
        managerReady = currentBinder.isReady
        while (!managerReady) {
            val failure = currentBinder.initializationError
            if (!failure.isNullOrBlank()) {
                message = "Download engine could not start: $failure"
                break
            }
            delay(120)
            managerReady = currentBinder.isReady
        }
    }

    val audioStreams = remember(info, context) {
        val candidates = AudioStreamSelector.filterDownloadableAudioStreams(
            info.audioStreams.orEmpty()
        ).toMutableList()
        HlsDownloadStreamHelper.addAudioFallbackIfNeeded(candidates, info)
        candidates
    }
    val videoStreams = remember(info, context) {
        val candidates = VideoStreamSelector.getSortedStreamVideosList(
            context, info.videoStreams, info.videoOnlyStreams, false, false
        ).toMutableList()
        HlsDownloadStreamHelper.addManifestFallbackIfNeeded(candidates, info)
        candidates
    }
    val availableVideoHeights = remember(videoStreams) {
        videoStreams.mapNotNull { stream ->
            if (stream.format != null) resolutionHeight(stream.resolution.orEmpty()) else null
        }.distinct().sortedDescending()
    }

    fun beginDownload(quality: String) {
        if (loading) return
        // Kill switch / blocked host / 24h-offline gate. Local playback is unaffected.
        val blockReason = SecurityControlManager.checkDownloadAllowed(context, info.url)
        if (blockReason != null) {
            message = blockReason
            return
        }
        val manager = binder?.downloadManager
        if (!managerReady || manager == null) {
            message = binder?.initializationError?.let { "Download engine could not start: $it" }
                ?: "Preparing the download engine. Please try again in a moment."
            return
        }
        val isAudio = quality == "Music Best Audio"
        val kind = if (isAudio) 'a' else 'v'
        val preferredStorage = if (isAudio) binder?.mainStorageAudio else binder?.mainStorageVideo
        val fallbackStorage = if (isAudio) binder?.mainStorageVideo else binder?.mainStorageAudio
        if (preferredStorage == null && fallbackStorage == null) {
            message = "Muzik's managed download folder is unavailable. Restart the app and retry."
            return
        }

        loading = true
        message = null
        notice = null
        scope.launch {
            try {
                // Check the source identity before createUniqueFile(): a destination-name-only
                // check previously allowed a new copy every time the button was pressed.
                val duplicate = withContext(Dispatchers.IO) {
                    manager.findExistingMission(info.url, kind)
                }
                if (duplicate != null) {
                    val completed = duplicate is FinishedMission
                    notice = DownloadNotice(
                        title = if (completed) "Already downloaded" else "Already in Downloads",
                        message = if (completed) {
                            "This media is already saved on your device. No second file was created."
                        } else {
                            "A download for this media is already queued, downloading, or paused. No second file was created."
                        },
                        actionLabel = "Open Downloads"
                    )
                    return@launch
                }

                val destination = preferredStorage ?: withContext(Dispatchers.IO) {
                    val fallback = checkNotNull(fallbackStorage)
                    val uri = fallback.uri
                    val tag = if (isAudio) DownloadManager.TAG_AUDIO else DownloadManager.TAG_VIDEO
                    val prefKey = context.getString(
                        if (isAudio) R.string.download_path_audio_key else R.string.download_path_video_key
                    )
                    PreferenceManager.getDefaultSharedPreferences(context).edit()
                        .putString(prefKey, uri.toString())
                        .apply()
                    StoredDirectoryHelper(context, uri, tag)
                }
                withContext(Dispatchers.IO) {
                    startGigaMission(context, info, quality, destination, audioStreams, videoStreams)
                }
                // Consent-gated 24h telemetry; async, silent on failure.
                SecurityControlManager.logDownload(context, info.url, null)
                notice = DownloadNotice(
                    title = "Added to Downloads",
                    message = "The transfer has been added to your download queue. You can follow its progress and play it when it finishes.",
                    actionLabel = "View Downloads"
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                message = failure.localizedMessage ?: "The selected stream could not be queued."
            } finally {
                loading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Download quality", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    info.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    "Choose one download format",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val audioAvailable = audioStreams.isNotEmpty()
                OutlinedButton(
                    onClick = { beginDownload("Music Best Audio") },
                    enabled = !loading && audioAvailable && managerReady,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.LibraryMusic, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Music · Best Audio", fontWeight = FontWeight.SemiBold)
                            Text("Audio only · best available bitrate",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Default.Download, contentDescription = null)
                    }
                }
                if (availableVideoHeights.isEmpty()) {
                    Text(
                        "This provider did not expose a downloadable video quality for the current stream.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Text(
                        "Available video qualities",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    availableVideoHeights.forEach { target ->
                        OutlinedButton(
                            onClick = { beginDownload("$target" + "p") },
                            enabled = !loading && managerReady,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Default.VideoLibrary, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("$target" + "p · Video", fontWeight = FontWeight.SemiBold)
                                    Text("Best compatible video and audio streams",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.Download, contentDescription = null)
                            }
                        }
                    }
                }
                if (loading) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text("Preparing download…")
                    }
                }
                if (message != null) {
                    Text(
                        message.orEmpty(),
                        color = if (message!!.startsWith("Download added")) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (managerReady) {
                    Text(
                        "Muzik stores audio and video in its app-managed Music and Movies folders. Giga handles transfer, muxing, retry and pause/resume.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            message ?: "Preparing the download engine…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss, enabled = !loading) { Text("Close") }
        }
    )

    val currentNotice = notice
    if (currentNotice != null) {
        AlertDialog(
            onDismissRequest = { notice = null; onDismiss() },
            title = { Text(currentNotice.title, fontWeight = FontWeight.Bold) },
            text = { Text(currentNotice.message) },
            confirmButton = {
                Button(onClick = {
                    notice = null
                    onDismiss()
                    onOpenDownloads()
                }) {
                    Text(currentNotice.actionLabel)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    notice = null
                    onDismiss()
                }) {
                    Text("Done")
                }
            }
        )
    }
}

private data class DownloadNotice(
    val title: String,
    val message: String,
    val actionLabel: String
)

private fun startGigaMission(
    context: Context,
    info: StreamInfo,
    quality: String,
    mainStorage: StoredDirectoryHelper,
    audioStreams: List<AudioStream>,
    videoStreams: List<VideoStream>
) {
    val preferences = PreferenceManager.getDefaultSharedPreferences(context)
    if (preferences.getBoolean("muzik_download_wifi_only", false)) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivity.activeNetwork
        val capabilities = activeNetwork?.let(connectivity::getNetworkCapabilities)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            throw IOException("Wi-Fi-only downloads are enabled. Connect to Wi-Fi before starting this transfer.")
        }
    }
    val transferThreads = preferences.getInt("muzik_download_threads", 3).coerceIn(1, 3)
    val isAudio = quality == "Music Best Audio"
    val selected: Stream
    var secondary: Stream? = null
    val kind: Char
    var postProcessing: String? = null
    var postProcessingArgs: Array<String>? = null

    if (isAudio) {
        selected = audioStreams.maxByOrNull { it.averageBitrate }
            ?: throw IOException("No downloadable audio stream is available.")
        kind = 'a'
        val format = selected.format ?: throw IOException("The audio format is unavailable.")
        when {
            info.serviceId == ServiceList.NicoNico.serviceId ->
                postProcessing = Postprocessing.NICONICO_MUXER
            format == MediaFormat.M4A && info.serviceId != ServiceList.BiliBili.serviceId ->
                postProcessing = Postprocessing.ALGORITHM_M4A_NO_DASH
            format == MediaFormat.WEBMA_OPUS ->
                postProcessing = Postprocessing.ALGORITHM_OGG_FROM_WEBM_DEMUXER
        }
    } else {
        val targetHeight = quality.substringBefore(' ').removeSuffix("p").toInt()
        val withHeight = videoStreams.mapNotNull { stream ->
            val height = resolutionHeight(stream.resolution.orEmpty())
            if (height != null && stream.format != null) stream to height else null
        }
        val selectedVideo = withHeight
            .filter { it.second <= targetHeight }
            .maxWithOrNull(
                compareBy<Pair<VideoStream, Int>> { it.second }
                    .thenBy { if (it.first.format == MediaFormat.MPEG_4) 1 else 0 }
            )?.first
            ?: throw IOException("No compatible video stream at or below " + targetHeight + "p is available.")
        selected = selectedVideo
        kind = 'v'
        if (selectedVideo.isVideoOnly) {
            secondary = SecondaryStreamHelper.getAudioStreamFor(context, audioStreams, selectedVideo)
                ?: throw IOException("This video quality has no compatible audio stream.")
        }
        if (secondary != null) {
            postProcessing = when {
                info.serviceId == ServiceList.BiliBili.serviceId -> Postprocessing.BILIBILI_MUXER
                info.serviceId == ServiceList.NicoNico.serviceId -> Postprocessing.NICONICO_MUXER
                selectedVideo.format == MediaFormat.MPEG_4 -> Postprocessing.ALGORITHM_MP4_FROM_DASH_MUXER
                else -> Postprocessing.ALGORITHM_WEBM_MUXER
            }
        }
    }

    if (selected.content.isNullOrBlank()) {
        throw IOException("The selected stream has no downloadable URL.")
    }
    if (secondary != null && secondary.content.isNullOrBlank()) {
        throw IOException("The companion audio stream has no downloadable URL.")
    }
    if (!mainStorage.mkdirs()) throw IOException("The selected download folder is not writable.")

    val format = selected.format ?: throw IOException("The selected stream format is unavailable.")
    val extension = format.suffix.ifBlank { if (kind == 'a') "m4a" else "mp4" }
    val safeName = info.name.orEmpty()
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim()
        .take(96)
        .ifBlank { if (kind == 'a') "Muzik audio" else "Muzik video" }
    val mime = if (kind == 'a') {
        format.mimeType.ifBlank { "audio/mp4" }
    } else {
        format.mimeType.ifBlank {
            if (format == MediaFormat.MPEG_4) "video/mp4" else "video/webm"
        }
    }
    val storage = mainStorage.createUniqueFile("$safeName.$extension", mime)
        ?: throw IOException("Could not create the destination file.")
    if (!storage.canWrite()) throw IOException("The destination folder is read-only.")

    val urls = if (secondary == null) {
        arrayOf(selected.content)
    } else {
        arrayOf(selected.content, secondary.content)
    }
    val recoveryInfo = if (secondary == null) {
        arrayOf(MissionRecoveryInfo(selected))
    } else {
        arrayOf(MissionRecoveryInfo(selected), MissionRecoveryInfo(secondary))
    }
    val deliveryMethods = HlsDownloadStreamHelper.buildResourceDeliveryMethods(selected, secondary)
    val manifestUrls = HlsDownloadStreamHelper.buildResourceManifestUrls(selected, secondary)
    val resourceIsUrls = HlsDownloadStreamHelper.buildResourceIsUrls(selected, secondary)
    val requestHeaders: Array<HashMap<String, String>> =
        HlsDownloadStreamHelper.buildResourceRequestHeaders(selected, secondary)

    if (HlsDownloadStreamHelper.containsHlsResource(deliveryMethods, manifestUrls, urls)
        || SabrDownloadStreamHelper.containsSabrStream(selected, secondary)
    ) {
        postProcessing = null
        postProcessingArgs = null
    }

    DownloadManagerService.startMission(
        context,
        urls,
        storage,
        kind,
        transferThreads,
        info.url,
        postProcessing,
        postProcessingArgs,
        0L,
        recoveryInfo,
        deliveryMethods,
        manifestUrls,
        resourceIsUrls,
        requestHeaders,
        DownloadMetadata.from(info)
    )

    // Bilibili's muxer consumes the same temporary companion files created by the
    // upstream downloader before post-processing; retain that engine contract.
    if (info.serviceId == ServiceList.BiliBili.serviceId && kind == 'v' && secondary != null) {
        mainStorage.createFile("$safeName.tmp.mp4", "video/mp4")
        mainStorage.createFile("$safeName.tmp", MediaFormat.M4A.toString())
    }
}

private fun resolutionHeight(resolution: String): Int? =
    Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE)
        .find(resolution)
        ?.groupValues?.getOrNull(1)
        ?.toIntOrNull()

