package org.schabi.newpipe

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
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
import us.shandian.giga.get.HlsDownloadStreamHelper
import us.shandian.giga.get.MissionRecoveryInfo
import us.shandian.giga.get.SabrDownloadStreamHelper
import us.shandian.giga.postprocessing.Postprocessing
import us.shandian.giga.service.DownloadManager
import us.shandian.giga.service.DownloadManagerService
import kotlinx.coroutines.Dispatchers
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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var binder by remember { mutableStateOf<DownloadManagerService.DownloadManagerBinder?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingQuality by remember { mutableStateOf<String?>(null) }

    val connection = remember(context) {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binder = service as? DownloadManagerService.DownloadManagerBinder
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                binder = null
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

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val quality = pendingQuality
        pendingQuality = null
        if (uri == null || quality == null) {
            message = "No download folder was selected."
        } else {
            scope.launch {
                loading = true
                try {
                    val directory = withContext(Dispatchers.IO) {
                        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(uri, flags)
                        }
                        val isAudio = quality == "Music Best Audio"
                        val tag = if (isAudio) DownloadManager.TAG_AUDIO else DownloadManager.TAG_VIDEO
                        val audioPrefKey = context.getString(R.string.download_path_audio_key)
                        val videoPrefKey = context.getString(R.string.download_path_video_key)
                        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
                        val selectedPrefKey = if (isAudio) audioPrefKey else videoPrefKey
                        val otherPrefKey = if (isAudio) videoPrefKey else audioPrefKey
                        val editor = preferences.edit().putString(selectedPrefKey, uri.toString())
                        // Use the first chosen folder for both media types by default.
                        // Keep an existing, separately configured folder untouched.
                        if (preferences.getString(otherPrefKey, null).isNullOrBlank()) {
                            editor.putString(otherPrefKey, uri.toString())
                        }
                        editor.apply()
                        StoredDirectoryHelper(context, uri, tag)
                    }
                    startGigaMission(context, info, quality, directory, audioStreams, videoStreams)
                    message = "Download added to Giga. Track progress in Library → Downloads."
                } catch (failure: Throwable) {
                    message = failure.localizedMessage ?: "Could not create the download in that folder."
                } finally {
                    loading = false
                }
            }
        }
    }

    fun beginDownload(quality: String) {
        if (binder == null) {
            message = "Download manager is connecting. Retry in a moment."
            return
        }
        val isAudio = quality == "Music Best Audio"
        val preferredStorage = if (isAudio) binder?.mainStorageAudio else binder?.mainStorageVideo
        val fallbackStorage = if (isAudio) binder?.mainStorageVideo else binder?.mainStorageAudio
        if (preferredStorage == null && fallbackStorage == null) {
            pendingQuality = quality
            folderPicker.launch(null)
            return
        }
        scope.launch {
            loading = true
            message = null
            try {
                val existing = preferredStorage ?: withContext(Dispatchers.IO) {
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
                startGigaMission(context, info, quality, existing, audioStreams, videoStreams)
                message = "Download added to Giga. Reusing your saved download folder."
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
                val audioAvailable = audioStreams.isNotEmpty()
                Button(
                    onClick = { beginDownload("Music Best Audio") },
                    enabled = !loading && audioAvailable && binder != null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Music · Best Audio") }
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
                            enabled = !loading && binder != null,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("$target" + "p · Best compatible format")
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
                if (binder != null) {
                    Text(
                        "The selected folder is saved separately for audio and video. Giga handles transfer, muxing, retry and pause/resume.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Text("Connecting to Giga download manager…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss, enabled = !loading) { Text("Close") }
        }
    )
}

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

    if (selected.content.isBlank()) {
        throw IOException("The selected stream has no downloadable URL.")
    }
    if (!mainStorage.mkdirs()) throw IOException("The selected download folder is not writable.")

    val format = selected.format ?: throw IOException("The selected stream format is unavailable.")
    val extension = format.suffix.ifBlank { if (kind == 'a') "m4a" else "mp4" }
    val safeName = info.name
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

