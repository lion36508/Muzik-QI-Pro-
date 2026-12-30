package org.schabi.newpipe

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.app.PictureInPictureParams
import android.graphics.Bitmap
import android.os.Build
import android.util.Rational
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.ExoPlayer as MediaStoreExoPlayer
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.PlaybackParameters
import com.google.android.exoplayer2.Player as ExoPlayerState
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.MediaItem as MediaStoreMediaItem
import com.google.android.exoplayer2.audio.AudioAttributes as MediaStoreAudioAttributes
import com.google.android.exoplayer2.ui.PlayerView as MediaStorePlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun DeviceMediaSectionPage(
    modifier: Modifier,
    section: String,
    onBack: () -> Unit,
    onPlay: (DeviceMediaItem) -> Unit,
    onPlayQueue: (List<DeviceMediaItem>, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isVideo = section == "device-video"
    val title = if (isVideo) "Videos on this device" else "Music on this device"
    var hasPermission by remember { mutableStateOf(DeviceMediaStore.hasReadPermissions(context)) }
    var rows by remember(section) { mutableStateOf<List<DeviceMediaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember(section) { mutableStateOf("") }
    var folderFilter by remember(section) { mutableStateOf<String?>(null) }
    val folders = remember(rows) { rows.groupingBy { it.folder }.eachCount().entries.sortedByDescending { it.value } }
    val visibleRows = remember(rows, query, folderFilter) {
        rows.filter { (folderFilter == null || it.folder == folderFilter) &&
            (query.isBlank() || it.title.contains(query, true) || it.folder.contains(query, true)) }
    }

    fun scanNow() {
        if (!DeviceMediaStore.hasReadPermissions(context)) {
            hasPermission = false
            return
        }
        scope.launch {
            loading = true
            error = null
            try {
                rows = withContext(Dispatchers.IO) {
                    DeviceMediaStore.scan(context, isVideo)
                }
                hasPermission = true
            } catch (failure: SecurityException) {
                hasPermission = false
                error = "Android did not grant media access. Allow the requested permission and scan again."
            } catch (failure: Throwable) {
                error = failure.localizedMessage ?: "The device media library could not be read."
            } finally {
                loading = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermission = DeviceMediaStore.hasReadPermissions(context)
        if (hasPermission) {
            scanNow()
        } else if (results.values.any { it }) {
            error = "Both audio and video permissions are needed to scan the complete device library."
        } else {
            error = "Media access was not granted. You can retry or open Android app settings."
        }
    }

    LaunchedEffect(section) {
        hasPermission = DeviceMediaStore.hasReadPermissions(context)
        if (hasPermission) scanNow()
    }

    BackHandler(enabled = true, onBack = onBack)
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${rows.size} indexed files · phone and removable storage",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { scanNow() }, enabled = hasPermission && !loading) {
                Icon(Icons.Default.Refresh, contentDescription = "Rescan device media")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (hasPermission && rows.isNotEmpty()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search ${if (isVideo) "videos" else "music"} / folders") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = folderFilter == null, onClick = { folderFilter = null },
                    label = { Text("All (${rows.size})") })
                folders.forEach { (folder, count) ->
                    FilterChip(selected = folderFilter == folder,
                        onClick = { folderFilter = if (folderFilter == folder) null else folder },
                        label = { Text("$folder ($count)", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
        }

        if (!hasPermission) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Icon(
                            if (isVideo) Icons.Default.VideoLibrary else Icons.Default.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.padding(13.dp).size(38.dp)
                        )
                    }
                    Text(
                        "Allow access to your phone ${if (isVideo) "videos" else "music"}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Muzik uses Android's media library permission to list and play files stored on this device. Your files stay on your device and are not uploaded. Removable SD-card media is included when Android exposes it.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { permissionLauncher.launch(DeviceMediaStore.requestPermissions()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Allow media access")
                    }
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Android app settings")
                    }
                }
            }
        } else if (error != null && rows.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { scanNow() }) { Text("Retry scan") }
            }
        } else if (rows.isEmpty() && !loading) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.secondary)
                Text("No indexed files found", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Files appear here after Android indexes them. Copy or download media to a Music or Movies folder, then tap Rescan.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (visibleRows.isEmpty() && !loading) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.secondary)
                Text("No matches", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Nothing here matches your search or folder filter.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { query = ""; folderFilter = null }) {
                    Text("Clear search & filters")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(visibleRows, key = { it.uri.toString() }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onPlayQueue(visibleRows, visibleRows.indexOf(item)); onPlay(item) },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = (if (item.isVideo) Modifier.size(width = 96.dp, height = 54.dp)
                                            else Modifier.size(58.dp))
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.linearGradient(listOf(Color(0xFFD1FAE5), Color(0xFFDCEBFF)))),
                                contentAlignment = Alignment.Center
                            ) {
                                DeviceThumbnail(item)
                                Icon(
                                    if (item.isVideo) Icons.Default.VideoLibrary else Icons.Default.MusicNote,
                                    contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(20.dp)
                                )
                                if (item.isVideo && item.durationMs > 0L) {
                                    Text(
                                        formatDeviceTime(item.durationMs),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .background(Color(0xB0000000), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(item.folder + " · " + item.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(
                                        if (!item.isVideo && item.durationMs > 0L) formatDeviceTime(item.durationMs) else null,
                                        formatDeviceBytes(item.sizeBytes)
                                    ).filterNotNull().joinToString(" · "),
                                    color = MaterialTheme.colorScheme.secondary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LocalDeviceMediaPlayerPage(
    modifier: Modifier,
    uri: String,
    title: String,
    subtitle: String,
    isVideo: Boolean,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    playlist: List<DeviceMediaItem> = emptyList(),
    playlistIndex: Int = -1,
    onSelectPlaylistItem: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    // Resume where left off (same toggle as online playback; on unless the
    // user chose "always start from beginning").
    val resumePrefs = remember(context) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    }
    val resumeKey = remember(uri) { "qplay_local_resume_" + uri.hashCode() }
    // Own DJ DSP (39-band biquad) inside this player's audio pipeline.
    val djProcessor = remember(uri) {
        org.schabi.newpipe.dj.DjEqualizerProcessor().also {
            org.schabi.newpipe.dj.DjDspController.register(it)
        }
    }
    val exoPlayer = remember(uri) {
        MediaStoreExoPlayer.Builder(context)
            // Handle audio focus like the online player: if online playback
            // (or another app) takes focus, this local player pauses instead
            // of two songs playing over each other.
            .setAudioAttributes(
                MediaStoreAudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setRenderersFactory(
                org.schabi.newpipe.dj.DjRenderersFactory(context, djProcessor)
            )
            .build().apply {
            setMediaItem(MediaStoreMediaItem.fromUri(Uri.parse(uri)))
            prepare()
            playbackParameters = PlaybackParameters(
                resumePrefs.getFloat("qplay_local_speed", 1f)
            )
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(
                    C.TRACK_TYPE_TEXT,
                    !resumePrefs.getBoolean("qplay_subtitles_on", true)
                ).build()
            val resumeEnabled = !resumePrefs.getBoolean(
                context.getString(R.string.always_start_from_beginning_key), false
            )
            val savedPosition = if (resumeEnabled) resumePrefs.getLong(resumeKey, 0L) else 0L
            if (savedPosition > 5_000L) seekTo(savedPosition)
            playWhenReady = true
        }
    }
    var currentPosition by remember(uri) { mutableStateOf(0L) }
    var totalDuration by remember(uri) { mutableStateOf(0L) }
    var isPlaying by remember(uri) { mutableStateOf(false) }
    var scrubbing by remember(uri) { mutableStateOf<Float?>(null) }
    var controlsVisible by remember(uri, isFullscreen) { mutableStateOf(true) }
    var speed by remember(uri) { mutableStateOf(resumePrefs.getFloat("qplay_local_speed", 1f)) }
    var subtitlesOn by remember(uri) { mutableStateOf(resumePrefs.getBoolean("qplay_subtitles_on", true)) }
    var screenLocked by remember(uri) { mutableStateOf(false) }
    var gestureLabel by remember(uri) { mutableStateOf<String?>(null) }
    var resizeMode by remember(uri) {
        mutableStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
    }
    var playbackError by remember(uri) { mutableStateOf<String?>(null) }
    var isBuffering by remember(uri) { mutableStateOf(false) }
    fun cycleSpeed() {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        speed = speeds[(speeds.indexOf(speed) + 1).mod(speeds.size)]
        exoPlayer.playbackParameters = PlaybackParameters(speed)
        resumePrefs.edit().putFloat("qplay_local_speed", speed).apply()
    }
    val resizeLabel = when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        else -> "Fit"
    }
    fun cycleResize() {
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT ->
                AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    var showDj by remember(uri) { mutableStateOf(false) }
    var audioSessionId by remember(uri) { mutableStateOf(0) }
    fun enterPip() {
        if (!isVideo || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val activity = context as? Activity ?: return
        runCatching {
            activity.enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            )
        }
    }
    fun playNext() { if (playlistIndex in 0 until playlist.lastIndex) onSelectPlaylistItem(playlistIndex + 1) }
    fun playPrevious() { if (playlistIndex > 0) onSelectPlaylistItem(playlistIndex - 1) }

    fun toggleSubtitles() {
        subtitlesOn = !subtitlesOn
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn).build()
        resumePrefs.edit().putBoolean("qplay_subtitles_on", subtitlesOn).apply()
    }
    val progress = if (totalDuration > 0L) {
        (scrubbing ?: (currentPosition.toFloat() / totalDuration.toFloat())).coerceIn(0f, 1f)
    } else 0f

    DisposableEffect(exoPlayer) {
        onDispose {
            val position = exoPlayer.currentPosition
            val duration = exoPlayer.duration
            if (position > 5_000L && (duration <= 0L || position < duration - 10_000L)) {
                resumePrefs.edit().putLong(resumeKey, position).apply()
            } else {
                resumePrefs.edit().remove(resumeKey).apply()
            }
            (context as? Activity)?.window?.let { w ->
                w.attributes = w.attributes.apply { screenBrightness = -1f }
            }
            org.schabi.newpipe.dj.DjDspController.unregister(djProcessor)
            // Explicit stop + queue clear before release: nothing of this
            // local track may keep playing or repeat after ownership moves
            // to online playback.
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.release()
        }
    }
    LaunchedEffect(exoPlayer) {
        var historyRecorded = false
        while (isActive) {
            currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
            totalDuration = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            isPlaying = exoPlayer.isPlaying
            isBuffering = exoPlayer.playbackState == ExoPlayerState.STATE_BUFFERING
            audioSessionId = exoPlayer.audioSessionId
            if (exoPlayer.playbackState == ExoPlayerState.STATE_ENDED &&
                playlistIndex in 0 until playlist.lastIndex
            ) { playNext(); break }
            playbackError = exoPlayer.playerError?.let {
                "This file could not be played on this device."
            }
            if (isPlaying && currentPosition > 5_000L &&
                (totalDuration <= 0L || currentPosition < totalDuration - 10_000L)
            ) {
                resumePrefs.edit().putLong(resumeKey, currentPosition).apply()
            }
            if (isPlaying && !historyRecorded) {
                val historyEnabled = androidx.preference.PreferenceManager
                    .getDefaultSharedPreferences(context)
                    .getBoolean(context.getString(R.string.enable_watch_history_key), true)
                if (historyEnabled) {
                    DeviceMediaHistoryStore.record(
                        context,
                        DeviceMediaItem(
                            uri = Uri.parse(uri),
                            title = title,
                            subtitle = subtitle,
                            durationMs = totalDuration,
                            sizeBytes = 0L,
                            dateAddedSeconds = System.currentTimeMillis() / 1000L,
                            isVideo = isVideo
                        )
                    )
                    historyRecorded = true
                }
            }
            delay(400)
        }
    }

    LaunchedEffect(gestureLabel) {
        if (gestureLabel != null) {
            delay(1_200)
            gestureLabel = null
        }
    }

    LaunchedEffect(isVideo, isPlaying, controlsVisible) {
        if (isVideo && isPlaying && controlsVisible) {
            delay(2_800)
            controlsVisible = false
        }
    }

    // Background audio: audio files always continue; video continues only if
    // the user turned Background audio ON (default OFF = pause on exit).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer, isVideo) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val backgroundOn = !resumePrefs.getBoolean("muzik_pause_video_on_exit", true)
                if (isVideo && !backgroundOn) exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = true) {
        if (isFullscreen) onFullscreenChange(false) else onBack()
    }

    Column(
        modifier = modifier.fillMaxSize().padding(
            horizontal = if (isFullscreen) 0.dp else 14.dp,
            vertical = if (isFullscreen) 0.dp else 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (isFullscreen) 0.dp else 12.dp)
    ) {
        if (!isFullscreen) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Library")
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (playlist.isNotEmpty() && playlistIndex in playlist.indices) {
                        Text(
                            "${playlistIndex + 1} of ${playlist.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = { onFullscreenChange(true); controlsVisible = true }, enabled = isVideo) {
                    Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen")
                }
            }
        }

        if (isVideo) {
            Box(
                modifier = Modifier.fillMaxWidth().then(
                    if (isFullscreen) Modifier.weight(1f) else Modifier.aspectRatio(16f / 9f)
                ).clip(RoundedCornerShape(if (isFullscreen) 0.dp else 22.dp)).background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(uri, isFullscreen, screenLocked) {
                            if (!isFullscreen || screenLocked) return@pointerInput
                            val audio = context.getSystemService(Context.AUDIO_SERVICE)
                                as? AudioManager
                            detectVerticalDragGestures { change, dragAmount ->
                                change.consume()
                                val fraction = -dragAmount / size.height.coerceAtLeast(1)
                                if (change.position.x < size.width / 2f) {
                                    val activity = context as? Activity
                                    val window = activity?.window
                                    if (window != null) {
                                        val current = window.attributes.screenBrightness
                                            .takeIf { it >= 0f } ?: 0.5f
                                        val next = (current + fraction).coerceIn(0.05f, 1f)
                                        window.attributes = window.attributes.apply {
                                            screenBrightness = next
                                        }
                                        gestureLabel = "Brightness ${(next * 100).toInt()}%"
                                    }
                                } else if (audio != null) {
                                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val next = (current + (fraction * max).toInt())
                                        .coerceIn(0, max)
                                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                    gestureLabel = if (max > 0)
                                        "Volume ${next * 100 / max}%" else null
                                }
                            }
                        }
                        .pointerInput(uri, screenLocked) {
                        detectTapGestures(
                            onTap = { if (!screenLocked) controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (screenLocked) return@detectTapGestures
                                val target = if (offset.x < size.width / 2f) {
                                    (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                } else {
                                    (exoPlayer.currentPosition + 10_000L).coerceAtMost(
                                        exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                    )
                                }
                                exoPlayer.seekTo(target)
                                controlsVisible = true
                            }
                        )
                    },
                    factory = { viewContext ->
                        MediaStorePlayerView(viewContext).apply {
                            useController = false
                            player = exoPlayer
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    },
                    update = { it.player = exoPlayer; it.resizeMode = resizeMode }
                )

                QPlayChromeVisibility(visible = controlsVisible && !isFullscreen) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        QPlayTransportRow(
                            isPlaying = isPlaying,
                            onRewind = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                            onPlayPause = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                            onFastForward = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) }
                        )
                    }
                }

                gestureLabel?.let { label ->
                    Text(label, color = Color.White, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.qplayGlassPill()
                            .padding(horizontal = 14.dp, vertical = 7.dp))
                }
                if (isBuffering && playbackError == null) {
                    QPlayBufferingSpinner()
                }
                if (playbackError != null) {
                    Text(
                        playbackError!!,
                        color = Color.White,
                        modifier = Modifier.background(Color(0xB0000000), RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    )
                }
                if (screenLocked && isFullscreen) {
                    Text("Unlock", color = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd)
                            .background(Color(0x99000000), RoundedCornerShape(10.dp))
                            .semantics(mergeDescendants = true) { contentDescription = "Unlock screen controls" }
                            .clickable { screenLocked = false; controlsVisible = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp))
                }
                if (controlsVisible && isFullscreen && !screenLocked) {
                    Column(
                        modifier = Modifier.fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.76f), Color.Transparent, Color.Black.copy(alpha = 0.82f))
                                )
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onFullscreenChange(false) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Exit fullscreen", tint = Color.White)
                            }
                            Text(
                                title,
                                modifier = Modifier.weight(1f),
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Hide",
                                color = Color.White,
                                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "Hide controls" }
                                    .clickable { controlsVisible = false }
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            QPlayScrubBar(
                                progress = progress,
                                buffered = if (totalDuration > 0L)
                                    (exoPlayer.bufferedPosition.toFloat() / totalDuration).coerceIn(0f, 1f) else 0f,
                                durationMs = totalDuration,
                                enabled = totalDuration > 0L,
                                onScrub = { scrubbing = it },
                                onScrubFinished = { exoPlayer.seekTo((it * totalDuration).toLong()); scrubbing = null }
                            )
                            QPlayTimeRow((progress * totalDuration).toLong(), totalDuration)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QPlayGlassChip(speed.qplaySpeedLabel(), contentDescription = "Playback speed ${speed.qplaySpeedLabel()}, tap to change") { cycleSpeed() }
                                    QPlayGlassChip(resizeLabel, contentDescription = "Resize mode $resizeLabel, tap to change") { cycleResize() }
                                    QPlayGlassChip(if (subtitlesOn) "CC" else "cc", active = subtitlesOn, contentDescription = if (subtitlesOn) "Subtitles on, tap to turn off" else "Subtitles off, tap to turn on") { toggleSubtitles() }
                                }
                                QPlayTransportRow(
                                    isPlaying = isPlaying,
                                    onRewind = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                                    onPlayPause = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                                    onFastForward = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) }
                                )
                                QPlayGlassChip("Lock", contentDescription = "Lock screen controls") {
                                    screenLocked = true; controlsVisible = false
                                }
                            }
                        }
                    }
                }
            }
        } else if (!isFullscreen) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFD1FAE5), Color(0xFFDCEBFF), Color(0xFFFFEDD5)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color(0xFF0F172A), modifier = Modifier.size(100.dp))
            }
        }

        if (!isVideo || !isFullscreen) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            scrubbing?.let { fraction ->
                Text(
                    "Seek to " + formatDeviceTime((fraction * totalDuration).toLong()),
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary
                )
            }
            Box(Modifier.qplayGlassCard().padding(horizontal = 14.dp, vertical = 4.dp)) {
                Column {
                    QPlayScrubBar(
                        progress = progress,
                        buffered = if (totalDuration > 0L)
                            (exoPlayer.bufferedPosition.toFloat() / totalDuration).coerceIn(0f, 1f) else 0f,
                        durationMs = totalDuration,
                        enabled = totalDuration > 0L,
                        onScrub = { scrubbing = it },
                        onScrubFinished = { exoPlayer.seekTo((it * totalDuration).toLong()); scrubbing = null }
                    )
                    QPlayTimeRow(currentPosition, totalDuration)
                }
            }
            // Transport row: only the five playback controls, centred and
            // always fully visible (the old single row of ten 56dp buttons
            // overflowed a phone-width screen and clipped DJ/PiP/speed/CC).
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                    modifier = Modifier.size(52.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Back 10 seconds" }
                ) { Text("−10") }
                IconButton(
                    onClick = { playPrevious() },
                    enabled = playlistIndex > 0,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous")
                }
                androidx.compose.material3.FilledIconButton(
                    onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                    modifier = Modifier.size(64.dp)
                ) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (isPlaying) "Pause" else "Play", modifier = Modifier.size(32.dp))
                }
                IconButton(
                    onClick = { playNext() },
                    enabled = playlistIndex in 0 until playlist.lastIndex,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next")
                }
                IconButton(
                    onClick = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) },
                    modifier = Modifier.size(52.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Forward 10 seconds" }
                ) { Text("+10") }
            }
            // Secondary row: DJ first, then PiP/speed/resize/CC. Scrollable
            // so every control stays reachable on narrow screens.
            Row(
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showDj = true },
                    modifier = Modifier.height(48.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Open DJ equalizer" }
                ) { Text("DJ") }
                if (isVideo) {
                    OutlinedButton(
                        onClick = { enterPip() },
                        modifier = Modifier.height(48.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "Picture in picture" }
                    ) { Text("PiP") }
                }
                OutlinedButton(
                    onClick = { cycleSpeed() },
                    modifier = Modifier.height(48.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Playback speed ${speed.qplaySpeedLabel()}, tap to change" }
                ) { Text(speed.qplaySpeedLabel()) }
                if (isVideo) {
                    OutlinedButton(
                        onClick = { cycleResize() },
                        modifier = Modifier.height(48.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "Resize mode $resizeLabel, tap to change" }
                    ) { Text(resizeLabel) }
                    FilterChip(
                        selected = subtitlesOn,
                        onClick = { toggleSubtitles() },
                        label = { Text(if (subtitlesOn) "CC" else "cc") },
                        modifier = Modifier.height(48.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = if (subtitlesOn)
                                    "Subtitles on, tap to turn off"
                                else "Subtitles off, tap to turn on"
                            }
                    )
                }
            }
            if (playbackError != null) {
                Text(playbackError!!, color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (showDj) {
        AudioFxPanel(
            audioSessionId = audioSessionId,
            onDismiss = { showDj = false },
            showDjPresets = true,
            onJogSeek = { deltaMs ->
                exoPlayer.seekTo((exoPlayer.currentPosition + deltaMs).coerceAtLeast(0L))
            }
        )
    }
}

private fun formatDeviceTime(milliseconds: Long): String {
    if (milliseconds <= 0L) return "0:00"
    val totalSeconds = milliseconds / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

private fun formatDeviceBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return "%.1f %s".format(Locale.ROOT, value, units[index.coerceAtLeast(0)])
}

/** Real MediaStore thumbnail (video frame / album art), loaded off-main, cached by Compose. */
@Composable
private fun DeviceThumbnail(item: DeviceMediaItem) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(item.uri, Size(256, 256), null)
                } else null
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
