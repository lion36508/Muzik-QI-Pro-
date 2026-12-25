package org.schabi.newpipe

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import androidx.compose.material.icons.filled.Mic
import android.content.Context
import android.content.ContextWrapper
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.widget.Toast
import android.util.Log
import android.os.Bundle
import android.os.Build
import android.content.res.Configuration
import android.util.Rational
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.preference.PreferenceManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredGridItems
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.NewPipeDatabase
import org.schabi.newpipe.about.AboutActivity
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.plugin.PluginRepository
import org.schabi.newpipe.player.Player
import org.schabi.newpipe.player.PlayerService
import org.schabi.newpipe.player.helper.ReadOnlyPlayerServiceObserver
import org.schabi.newpipe.local.history.HistoryRecordManager
import org.schabi.newpipe.sleep.SleepTimerService
import org.schabi.newpipe.plugin.PluginManager
import org.schabi.newpipe.player.playqueue.PlayQueue
import org.schabi.newpipe.player.playqueue.SinglePlayQueue
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.PermissionChecker
import org.schabi.newpipe.util.ThemeHelper
import us.shandian.giga.get.DownloadMission
import us.shandian.giga.get.FinishedMission
import us.shandian.giga.get.Mission
import us.shandian.giga.service.DownloadManagerService

private enum class MuzikTab { HOME, SEARCH, DETAIL, PLAYER, LIBRARY, SETTINGS }

private object MuzikPipState {
    var isInPictureInPicture by mutableStateOf(false)
}

private data class AvailablePluginEntry(
    val repositoryUrl: String,
    val repositoryName: String,
    val entry: PluginRepository.Entry
)

private tailrec fun Context.findMuzikActivity(): MuzikMainActivity? = when (this) {
    is MuzikMainActivity -> this
    is ContextWrapper -> baseContext.findMuzikActivity()
    else -> null
}

private data class LoadedSearch(
    val handler: SearchQueryHandler?,
    val items: List<InfoItem>,
    val nextPage: Page?
)

private class SearchScreenState {
    val query = mutableStateOf("")
    val results = mutableStateOf<List<InfoItem>>(emptyList())
    val handler = mutableStateOf<SearchQueryHandler?>(null)
    val nextPage = mutableStateOf<Page?>(null)
    val resultsServiceId = mutableStateOf(ServiceList.YouTube.serviceId)
    val resultFilter = mutableStateOf("All")
    val loading = mutableStateOf(false)
    val loadingMore = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val searchGeneration = mutableStateOf(0)
    val activeSearchJob = mutableStateOf<Job?>(null)
    val activeSearchMoreJob = mutableStateOf<Job?>(null)
}

private data class DiscoverFeed(
    val title: String,
    val items: List<StreamInfoItem>,
    val url: String,
    val serviceId: Int,
    val nextPage: Page?
)

private class HomeScreenState {
    val feed = mutableStateOf<DiscoverFeed?>(null)
    val loading = mutableStateOf(false)
    val loadingMore = mutableStateOf(false)
    val activeHomeMoreJob = mutableStateOf<Job?>(null)
    val feedError = mutableStateOf<String?>(null)
    val retryGeneration = mutableStateOf(0)
}

private data class ExternalDetailData(
    val url: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val description: String,
    val statText: String,
    val playableStream: StreamInfo?,
    val contentItems: List<StreamInfoItem> = emptyList(),
    val nextPage: Page? = null
)

private data class LibraryEntry(
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val url: String? = null,
    val playlistId: Long? = null,
    val serviceId: Int = ServiceList.YouTube.serviceId,
    val localDeviceMedia: Boolean = false,
    val localIsVideo: Boolean = false
)

private data class DownloadMissionRow(
    val key: String,
    val mission: Mission,
    val title: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val isFinished: Boolean,
    val isRunning: Boolean,
    val isEnqueued: Boolean,
    val errorCode: Int
)

class MuzikMainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_OPEN_URL = "com.muzikqi.pro.OPEN_URL"
        const val EXTRA_SEARCH_QUERY = "com.muzikqi.pro.SEARCH_QUERY"
        const val EXTRA_SERVICE_ID = "com.muzikqi.pro.SERVICE_ID"
        const val EXTRA_AUTO_PLAY = "com.muzikqi.pro.AUTO_PLAY"
        const val EXTRA_LIBRARY_SECTION = "com.muzikqi.pro.LIBRARY_SECTION"
        const val EXTRA_SETTINGS_SECTION = "com.muzikqi.pro.SETTINGS_SECTION"
        const val EXTRA_OPEN_PLAYER = "com.muzikqi.pro.OPEN_PLAYER"
        const val EXTRA_OPEN_SETTINGS = "com.muzikqi.pro.OPEN_SETTINGS"
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        MuzikPipState.isInPictureInPicture = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // One-time migration: align legacy NewPipe screens with the new Muzik shell.
        // The preference remains user-editable after this migration.
        val uiPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        if (!uiPreferences.getBoolean("muzik_ui_migration_v2", false)) {
            uiPreferences.edit()
                .putString(getString(R.string.theme_key), getString(R.string.light_theme_key))
                .putBoolean(getString(R.string.grid_layout_enabled_key), false)
                .putBoolean(getString(R.string.card_mode_enabled_key), false)
                .putBoolean("muzik_ui_migration_v2", true)
                .apply()
        }
        ThemeHelper.setDayNightMode(this)
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val themePreferences = PreferenceManager.getDefaultSharedPreferences(this)
        setContent {
            var themeMode by rememberSaveable {
                mutableStateOf(themePreferences.getString("muzik_theme_mode", "light") ?: "light")
            }
            val darkMode = when (themeMode) {
                "dark" -> true
                "system" -> isSystemInDarkTheme()
                else -> false
            }
            MuzikTheme(darkMode) {
                MuzikApplication(
                    darkMode = darkMode,
                    themeMode = themeMode,
                    onToggleTheme = {
                        val nextMode = if (darkMode) "light" else "dark"
                        themePreferences.edit().putString("muzik_theme_mode", nextMode).apply()
                        themeMode = nextMode
                    },
                    onThemeModeChange = { mode ->
                        themePreferences.edit().putString("muzik_theme_mode", mode).apply()
                        themeMode = mode
                    }
                )
            }
        }

        val preferences = PreferenceManager.getDefaultSharedPreferences(this)
        if (preferences.getInt("isFirstRun", 0) == 0) {
            preferences.edit().putInt("isFirstRun", 1).apply()
            PermissionChecker.checkNotificationPermission(this)
        }
        // Only signed release builds can safely update themselves. The worker also filters
        // release APK assets so debug-signed CI builds are never offered as an update.
        if (BuildConfig.BUILD_TYPE == "release"
            && preferences.getBoolean(getString(R.string.update_app_key), true)
            && NotificationManagerCompat.from(this).areNotificationsEnabled()
        ) {
            NewVersionWorker.enqueueNewVersionCheckingWork(this, false)
        }
    }
}

@Composable
private fun MuzikTheme(darkMode: Boolean, content: @Composable () -> Unit) {
    val lightScheme = lightColorScheme(
        primary = Color(0xFF0F172A), onPrimary = Color.White,
        primaryContainer = Color(0xFFE2F1F8), onPrimaryContainer = Color(0xFF0F172A),
        secondary = Color(0xFF047857), onSecondary = Color.White,
        secondaryContainer = Color(0xFFD1FAE5), onSecondaryContainer = Color(0xFF064E3B),
        tertiary = Color(0xFFB45309), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFEDD5), onTertiaryContainer = Color(0xFF7C2D12),
        background = Color(0xFFF8FAFC), onBackground = Color(0xFF0F172A),
        surface = Color.White, onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFF1F5F9), onSurfaceVariant = Color(0xFF475569),
        outline = Color(0xFFE2E8F0), error = Color(0xFFB91C1C),
        errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D)
    )
    val darkScheme = darkColorScheme(
        primary = Color(0xFFBFDBFE), secondary = Color(0xFF6EE7B7),
        tertiary = Color(0xFFFDBA74), background = Color(0xFF0F172A),
        surface = Color(0xFF172033), onSurface = Color(0xFFF8FAFC),
        onSurfaceVariant = Color(0xFFCBD5E1), outline = Color(0xFF334155)
    )
    MaterialTheme(colorScheme = if (darkMode) darkScheme else lightScheme, content = content)
}

private fun Modifier.waterFlowBackground(darkMode: Boolean): Modifier = drawWithCache {
    val mint = Brush.radialGradient(
        colors = listOf(Color(0x1410B981), Color.Transparent),
        center = Offset(size.width * 0.10f, size.height * 0.08f),
        radius = size.maxDimension * 0.62f
    )
    val sky = Brush.radialGradient(
        colors = listOf(Color(0x1238BDF8), Color.Transparent),
        center = Offset(size.width * 0.92f, size.height * 0.26f),
        radius = size.maxDimension * 0.68f
    )
    val pink = Brush.radialGradient(
        colors = listOf(Color(0x0FF472B6), Color.Transparent),
        center = Offset(size.width * 0.90f, size.height * 0.94f),
        radius = size.maxDimension * 0.62f
    )
    onDrawBehind {
        drawRect(if (darkMode) Color(0xFF0F172A) else Color(0xFFF8FAFC))
        drawRect(mint)
        drawRect(sky)
        drawRect(pink)
    }
}

@Composable
private fun MuzikMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(42.dp)) {
        val stroke = 2.1.dp.toPx()
        val markBrush = Brush.horizontalGradient(
            listOf(Color(0xFF10B981), Color(0xFF38BDF8), Color(0xFFF472B6))
        )
        drawArc(
            brush = markBrush, startAngle = 42f, sweepAngle = 300f, useCenter = false,
            topLeft = Offset(3.dp.toPx(), 3.dp.toPx()),
            size = Size(26.dp.toPx(), 26.dp.toPx()),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        val wave = Path().apply {
            // Sharp Q tail, followed by three slim sound-wave bars.
            moveTo(23.dp.toPx(), 23.dp.toPx())
            lineTo(34.dp.toPx(), 34.dp.toPx())
            moveTo(13.dp.toPx(), 19.dp.toPx())
            lineTo(13.dp.toPx(), 25.dp.toPx())
            moveTo(20.dp.toPx(), 14.dp.toPx())
            lineTo(20.dp.toPx(), 30.dp.toPx())
            moveTo(27.dp.toPx(), 19.dp.toPx())
            lineTo(27.dp.toPx(), 25.dp.toPx())
        }
        drawPath(wave, markBrush, style = Stroke(width = stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun MuzikTopBar(
    snapshot: PlayerSnapshot?,
    downloadSnapshot: MuzikDownloadSnapshot?,
    imageLoader: ImageLoader,
    onOpenPlayer: () -> Unit,
    onOpenDownloads: () -> Unit,
    onTogglePlayback: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    showPlaybackPill: Boolean,
    darkMode: Boolean
) {
    val toolbarContent = if (darkMode) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val toolbarSurface = if (darkMode) Color(0xFF111827).copy(alpha = 0.96f) else Color.White.copy(alpha = 0.94f)
    Row(
        modifier = Modifier.fillMaxWidth().background(toolbarSurface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MuzikMark()
        if (showPlaybackPill) {
            Surface(
                modifier = Modifier.weight(1f).height(48.dp).clickable(
                    onClick = { if (downloadSnapshot != null) onOpenDownloads() else onOpenPlayer() }
                ),
                color = Color(0xFF0D0F17), shape = RoundedCornerShape(28.dp), shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (downloadSnapshot != null) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = "Active download",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(25.dp)
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                downloadSnapshot.title,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                if (downloadSnapshot.isRunning) "Downloading · ${downloadSnapshot.progressPercent}%"
                                else "Queued · ${downloadSnapshot.progressPercent}%",
                                color = Color(0xFF6EE7B7),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(
                            "${downloadSnapshot.progressPercent}%",
                            color = Color(0xFF6EE7B7),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium
                        )
                    } else {
                        if (snapshot?.thumbnailUrl != null) {
                            AsyncImage(
                                model = snapshot.thumbnailUrl, imageLoader = imageLoader,
                                contentDescription = null,
                                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(25.dp).clip(RoundedCornerShape(50.dp)).background(Color(0xFF1F2937)),
                                contentAlignment = Alignment.Center
                            ) { Text("Q", color = Color(0xFF6EE7B7), fontWeight = FontWeight.Bold) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                snapshot?.title?.takeIf { it.isNotBlank() } ?: "MUZIK  ·  READY",
                                color = Color.White, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                snapshot?.uploader?.takeIf { it.isNotBlank() } ?: "Discover · Player · Library",
                                color = Color(0xFFCBD5E1), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (snapshot?.isPlaying == true) {
                            PlayerWaveform()
                        }
                        IconButton(onClick = onTogglePlayback, enabled = snapshot != null) {
                            Icon(
                                if (snapshot?.isPlaying == true) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (snapshot?.isPlaying == true) "Pause playback" else "Resume playback",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
            } else {
            Spacer(Modifier.weight(1f))
        }
        IconButton(onClick = onOpenSearch) {
            Icon(Icons.Default.Search, contentDescription = "Search", tint = toolbarContent)
        }
        IconButton(onClick = onOpenEqualizer) {
            Icon(Icons.Default.Equalizer, contentDescription = "Equalizer", tint = toolbarContent)
        }
        IconButton(onClick = onToggleTheme) {
            Text(if (darkMode) "☀" else "◐", color = toolbarContent, fontWeight = FontWeight.Bold)
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Default.Settings, contentDescription = "Settings", tint = toolbarContent)
        }
    }
}

@Composable
private fun PlayerWaveform() {
    val transition = rememberInfiniteTransition(label = "muzik-island-wave")
    val first by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(430), RepeatMode.Reverse),
        label = "wave-a"
    )
    val second by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(510), RepeatMode.Reverse),
        label = "wave-b"
    )
    val third by transition.animateFloat(
        initialValue = 0.40f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(tween(470), RepeatMode.Reverse),
        label = "wave-c"
    )
    Row(
        modifier = Modifier.height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(Modifier.width(2.dp).height(18.dp * first).clip(RoundedCornerShape(2.dp)).background(Color(0xFF10B981)))
        Box(Modifier.width(2.dp).height(18.dp * second).clip(RoundedCornerShape(2.dp)).background(Color(0xFF38BDF8)))
        Box(Modifier.width(2.dp).height(18.dp * third).clip(RoundedCornerShape(2.dp)).background(Color(0xFFF472B6)))
    }
}

@Composable
private fun MuzikFloatingDock(
    tab: MuzikTab,
    darkMode: Boolean,
    onDiscover: () -> Unit,
    onPlayer: () -> Unit,
    onLibrary: () -> Unit
) {
    val dockContent = if (darkMode) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val dockSurface = if (darkMode) Color(0xFF172033).copy(alpha = 0.97f) else Color.White.copy(alpha = 0.96f)
    val dockBorder = if (darkMode) Color(0xFF334155) else Color(0xFFE2E8F0)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp), color = dockSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, dockBorder),
        shadowElevation = 2.dp
    ) {
        NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
            NavigationBarItem(
                selected = tab == MuzikTab.HOME || tab == MuzikTab.DETAIL,
                onClick = onDiscover, icon = { Icon(Icons.Default.Home, contentDescription = null) },
                label = { Text("Discover", color = dockContent) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = dockContent, selectedTextColor = dockContent,
                    indicatorColor = Color(0xFFD1FAE5)
                )
            )
            NavigationBarItem(
                selected = tab == MuzikTab.PLAYER,
                onClick = onPlayer, icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                label = { Text("Player", color = dockContent) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color(0xFF0F172A), selectedTextColor = Color(0xFF0F172A),
                    indicatorColor = Color(0xFFDCEBFF)
                )
            )
            NavigationBarItem(
                selected = tab == MuzikTab.LIBRARY,
                onClick = onLibrary, icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
                label = { Text("Library", color = dockContent) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color(0xFF0F172A), selectedTextColor = Color(0xFF0F172A),
                    indicatorColor = Color(0xFFFFEDD5)
                )
            )
        }
    }
}

@Composable
private fun MuzikApplication(
    darkMode: Boolean,
    themeMode: String,
    onToggleTheme: () -> Unit,
    onThemeModeChange: (String) -> Unit
) {
    val context = LocalContext.current
    val launcherActivity = remember(context) { context.findMuzikActivity() }
    val incomingUrl = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_OPEN_URL).orEmpty() }
    val incomingQuery = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_SEARCH_QUERY).orEmpty() }
    val incomingAutoPlay = remember { launcherActivity?.intent?.getBooleanExtra(MuzikMainActivity.EXTRA_AUTO_PLAY, false) ?: false }
    val incomingLibrarySection = remember {
        launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_LIBRARY_SECTION).orEmpty()
    }
    val incomingSettingsSection = remember {
        launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_SETTINGS_SECTION).orEmpty()
    }
    val incomingShowPlayer = remember {
        launcherActivity?.intent?.getBooleanExtra(MuzikMainActivity.EXTRA_OPEN_PLAYER, false) ?: false
    }
    val incomingShowSettings = remember {
        launcherActivity?.intent?.getBooleanExtra(MuzikMainActivity.EXTRA_OPEN_SETTINGS, false) ?: false
    }
    var pendingAutoPlay by rememberSaveable {
        mutableStateOf(incomingAutoPlay)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var observedPlayer by remember { mutableStateOf<Player?>(null) }
    val playerObserver = remember(context) {
        ReadOnlyPlayerServiceObserver(context.applicationContext) { player ->
            observedPlayer = player
        }
    }
    val imageLoader = remember(context) {
        val downloader = checkNotNull(DownloaderImpl.getInstance()) {
            "Downloader must be initialized before the Compose launcher."
        }
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { downloader.getClient() }
                    )
                )
            }
            .build()
    }
    val playerSnapshot by MuzikPlaybackHub.state.collectAsState()
    val downloadSnapshot by MuzikDownloadBridge.activeDownloads.collectAsState()
    var detailUrl by rememberSaveable { mutableStateOf(incomingUrl) }
    var detailReturnTab by rememberSaveable { mutableStateOf(MuzikTab.HOME) }
    var tab by rememberSaveable {
        mutableStateOf(
            when {
                incomingUrl.isNotBlank() -> MuzikTab.DETAIL
                incomingQuery.isNotBlank() -> MuzikTab.SEARCH
                incomingLibrarySection.isNotBlank() -> MuzikTab.LIBRARY
                incomingSettingsSection.isNotBlank() -> MuzikTab.SETTINGS
                incomingShowSettings -> MuzikTab.SETTINGS
                incomingShowPlayer -> MuzikTab.PLAYER
                else -> MuzikTab.HOME
            }
        )
    }
    val shellPreferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var serviceId by rememberSaveable {
        mutableStateOf(
            launcherActivity?.intent?.getIntExtra(
                MuzikMainActivity.EXTRA_SERVICE_ID,
                if (shellPreferences.getBoolean("muzik_remember_last_platform", true)) {
                    shellPreferences.getInt("muzik_last_service_id", ServiceList.YouTube.serviceId)
                } else {
                    ServiceList.YouTube.serviceId
                }
            ) ?: ServiceList.YouTube.serviceId
        )
    }
    var pendingQuery by rememberSaveable { mutableStateOf(incomingQuery) }
    var playerFullscreen by rememberSaveable { mutableStateOf(false) }
    var playerReturnTab by rememberSaveable { mutableStateOf(MuzikTab.HOME) }
    var showAudioFx by rememberSaveable { mutableStateOf(false) }
    var audioFxSessionId by rememberSaveable { mutableStateOf(0) }
    var deviceMediaUri by rememberSaveable { mutableStateOf("") }
    var deviceMediaTitle by rememberSaveable { mutableStateOf("") }
    var deviceMediaSubtitle by rememberSaveable { mutableStateOf("") }
    var deviceMediaIsVideo by rememberSaveable { mutableStateOf(false) }
    var librarySection by rememberSaveable {
        mutableStateOf(incomingLibrarySection.takeIf { it.isNotBlank() })
    }
    var settingsSection by rememberSaveable {
        mutableStateOf(incomingSettingsSection.takeIf { it.isNotBlank() })
    }
    val searchState = remember { SearchScreenState() }
    val homeState = remember { HomeScreenState() }

    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(tab, playerFullscreen, launcherActivity) {
        val activity = launcherActivity ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        if (tab == MuzikTab.PLAYER && playerFullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val playMainQueue: (PlayQueue) -> Unit = { queue ->
        playerReturnTab = tab
        NavigationHelper.playOnMainPlayer(launcherActivity ?: context, queue, false)
        playerFullscreen = false
        tab = MuzikTab.PLAYER
    }

    // Keep a passive binding for the lifetime of this shell. The process lifecycle, rather
    // than Activity.onPause(), decides when playback must stop: opening another Activity inside
    // Muzik must not look like leaving the app, while switching to Instagram or Home must.
    val processLifecycle = remember { ProcessLifecycleOwner.get().lifecycle }
    val latestObservedPlayer = rememberUpdatedState(observedPlayer)
    DisposableEffect(playerObserver, processLifecycle) {
        val processObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP
                && PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean("muzik_pause_video_on_exit", true)
            ) {
                pauseVideoPlayback(latestObservedPlayer.value)
            }
        }
        processLifecycle.addObserver(processObserver)
        playerObserver.bind()
        onDispose {
            processLifecycle.removeObserver(processObserver)
            playerObserver.unbind()
        }
    }

    LaunchedEffect(isResumed, observedPlayer) {
        if (!isResumed) {
            // Keep the process-wide snapshot while an Activity pauses or rotates.
            return@LaunchedEffect
        }

        while (isResumed) {
            // Refresh the binder because a running PlayerService can create its Player
            // after this observer has already connected.
            playerObserver.refresh()
            val player = observedPlayer
            if (player == null) {
                // The app shell may have resumed before playback started. Retry binding
                // without creating a service until an existing PlayerService appears.
                playerObserver.bind()
                MuzikPlaybackHub.publish(null)
            } else {
                val metadata = player.currentMetadata
                val snapshot: PlayerSnapshot? =
                    if (metadata != null
                        && metadata.title.isNotBlank()
                        && metadata.title != "Placeholder") {
                        val videoSize = player.currentVideoSize
                        val videoWidth = videoSize?.width ?: 0
                        val videoHeight = videoSize?.height ?: 0
                        val pixelWidthHeightRatio = videoSize?.pixelWidthHeightRatio
                            ?.takeIf { it.isFinite() && it > 0f } ?: 1f
                        val videoAspectRatio = if (videoWidth > 0 && videoHeight > 0) {
                            (videoWidth.toFloat() * pixelWidthHeightRatio) / videoHeight.toFloat()
                        } else {
                            0f
                        }
                        PlayerSnapshot(
                            title = metadata.title,
                            uploader = metadata.uploader,
                            thumbnailUrl = metadata.thumbnailUrl,
                            isPlaying = player.isPlaying,
                            currentProgress = player.currentPosition
                                .coerceAtLeast(0L)
                                .coerceAtMost(Int.MAX_VALUE.toLong())
                                .toInt(),
                            duration = player.duration
                                .coerceAtLeast(0L)
                                .coerceAtMost(Int.MAX_VALUE.toLong())
                                .toInt(),
                            videoWidth = videoWidth,
                            videoHeight = videoHeight,
                            pixelWidthHeightRatio = pixelWidthHeightRatio,
                            videoAspectRatio = videoAspectRatio,
                            isPortraitVideo = videoAspectRatio > 0f && videoAspectRatio < 1f
                        )
                    } else {
                        null
                    }
                MuzikPlaybackHub.publish(snapshot)
            }
            delay(250)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().waterFlowBackground(darkMode),
        containerColor = Color.Transparent,
        topBar = {
            if (!MuzikPipState.isInPictureInPicture
                && !(tab == MuzikTab.PLAYER && playerFullscreen)
            ) {
                MuzikTopBar(
                    snapshot = playerSnapshot,
                    downloadSnapshot = downloadSnapshot,
                    imageLoader = imageLoader,
                    onOpenPlayer = { tab = MuzikTab.PLAYER },
                    onOpenDownloads = {
                        librarySection = "downloads"
                        tab = MuzikTab.LIBRARY
                    },
                    onTogglePlayback = { observedPlayer?.playPause() },
                    onOpenSearch = { tab = MuzikTab.SEARCH },
                    onOpenEqualizer = {
                        val sessionId = observedPlayer?.audioSessionId ?: 0
                        if (sessionId <= 0) {
                            Toast.makeText(context, "Start audio playback to connect the DSP.", Toast.LENGTH_SHORT).show()
                        } else {
                            audioFxSessionId = sessionId
                            showAudioFx = true
                        }
                    },
                    onToggleTheme = onToggleTheme,
                    onOpenSettings = {
                        settingsSection = null
                        tab = MuzikTab.SETTINGS
                    },
                    showPlaybackPill = tab != MuzikTab.PLAYER,
                    darkMode = darkMode
                )
            }
        },
        bottomBar = {
            if (!MuzikPipState.isInPictureInPicture
                && !(tab == MuzikTab.PLAYER && playerFullscreen)
            ) {
                MuzikFloatingDock(
                    tab = tab,
                    darkMode = darkMode,
                    onDiscover = { tab = MuzikTab.HOME },
                    onPlayer = { tab = MuzikTab.PLAYER },
                    onLibrary = { librarySection = null; tab = MuzikTab.LIBRARY }
                )
            }
        }
    ) { padding ->
        when (tab) {
            MuzikTab.HOME -> HomePage(
                modifier = Modifier.padding(padding),
                imageLoader = imageLoader,
                homeState = homeState,
                serviceId = serviceId,
                onServiceChanged = {
                    serviceId = it
                    if (shellPreferences.getBoolean("muzik_remember_last_platform", true)) {
                        shellPreferences.edit().putInt("muzik_last_service_id", it).apply()
                    }
                },
                onSearch = { selectedId, query ->
                    serviceId = selectedId
                    pendingQuery = query
                    tab = MuzikTab.SEARCH
                },
                onOpenDetail = { url ->
                    pendingAutoPlay = false
                    detailUrl = url
                    detailReturnTab = MuzikTab.HOME
                    tab = MuzikTab.DETAIL
                },
                onOpenPlatforms = {
                    settingsSection = "platforms"
                    tab = MuzikTab.SETTINGS
                }
            )
            MuzikTab.SEARCH -> SearchPage(
                modifier = Modifier.padding(padding),
                imageLoader = imageLoader,
                searchState = searchState,
                serviceId = serviceId,
                onServiceChanged = { serviceId = it },
                initialQuery = pendingQuery,
                onQueryConsumed = { pendingQuery = "" },
                onOpenDetail = { url ->
                    pendingAutoPlay = false
                    detailUrl = url
                    detailReturnTab = MuzikTab.SEARCH
                    tab = MuzikTab.DETAIL
                },
                onOpenPlatforms = {
                    settingsSection = "platforms"
                    tab = MuzikTab.SETTINGS
                }
            )
            MuzikTab.DETAIL -> ExternalDetailPage(
                modifier = Modifier.padding(padding),
                url = detailUrl,
                imageLoader = imageLoader,
                autoPlay = pendingAutoPlay,
                onAutoPlayConsumed = { pendingAutoPlay = false },
                onBack = {
                    detailUrl = ""
                    tab = detailReturnTab
                },
                onPlayQueue = playMainQueue
            )
            MuzikTab.LIBRARY -> if (librarySection == null) {
                LibraryPage(
                    Modifier.padding(padding),
                    onOpenSection = { section ->
                        if (section == "now-playing" || section == "queue") {
                            tab = MuzikTab.PLAYER
                        } else {
                            librarySection = section
                        }
                    }
                )
            } else {
                LibrarySectionPage(
                    modifier = Modifier.padding(padding),
                    section = librarySection!!,
                    imageLoader = imageLoader,
                    onBack = { librarySection = null },
                    onOpenUrl = { url ->
                        detailUrl = url
                        detailReturnTab = MuzikTab.LIBRARY
                        tab = MuzikTab.DETAIL
                    },
                    onOpenPlaylist = { id -> librarySection = "playlist:$id" },
                    onOpenDeviceMedia = { item ->
                        observedPlayer?.pause()
                        deviceMediaUri = item.uri.toString()
                        deviceMediaTitle = item.title
                        deviceMediaSubtitle = item.subtitle
                        deviceMediaIsVideo = item.isVideo
                        playerReturnTab = MuzikTab.LIBRARY
                        playerFullscreen = false
                        tab = MuzikTab.PLAYER
                    }
                )
            }
            MuzikTab.SETTINGS -> if (settingsSection == null) {
                SettingsPage(
                    Modifier.padding(padding),
                    onOpenSection = { settingsSection = it }
                )
            } else {
                SettingsSectionPage(
                    modifier = Modifier.padding(padding),
                    section = settingsSection!!,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    onBack = { settingsSection = null }
                )
            }
            MuzikTab.PLAYER -> if (deviceMediaUri.isNotBlank()) {
                LocalDeviceMediaPlayerPage(
                    modifier = Modifier.padding(padding),
                    uri = deviceMediaUri,
                    title = deviceMediaTitle,
                    subtitle = deviceMediaSubtitle,
                    isVideo = deviceMediaIsVideo,
                    isFullscreen = playerFullscreen,
                    onFullscreenChange = { playerFullscreen = it },
                    onBack = {
                        playerFullscreen = false
                        deviceMediaUri = ""
                        tab = playerReturnTab
                    }
                )
            } else {
                NowPlayingPage(
                    modifier = Modifier.padding(padding),
                    player = observedPlayer,
                    snapshot = playerSnapshot,
                    imageLoader = imageLoader,
                    isFullscreen = playerFullscreen,
                    isPictureInPicture = MuzikPipState.isInPictureInPicture,
                    onFullscreenChange = { playerFullscreen = it },
                    onBack = {
                        playerFullscreen = false
                        tab = playerReturnTab
                    }
                )
            }
        }
    }
    if (showAudioFx) {
        AudioFxPanel(
            audioSessionId = audioFxSessionId,
            onDismiss = { showAudioFx = false }
        )
    }
}

private fun pauseVideoPlayback(player: Player?) {
    // Audio-only playback may continue in the background; visual video/popup playback must pause.
    if (player != null
        && player.playerType != PlayerService.PlayerType.AUDIO
        && !player.isAudioOnlyPlayback()
        && player.playWhenReady
    ) {
        player.pause()
    }
}

@Composable
private fun PlayerMiniBar(
    snapshot: PlayerSnapshot,
    imageLoader: ImageLoader,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    val playbackStateLabel = stringResource(
        if (snapshot.isPlaying) R.string.muzik_mini_playing else R.string.muzik_mini_paused
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                    )
                ),
                RoundedCornerShape(28.dp)
            )
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xF7FFFFFF)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AsyncImage(
                    model = snapshot.thumbnailUrl,
                    contentDescription = null,
                    imageLoader = imageLoader,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        snapshot.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            if (snapshot.uploader.isNotBlank()) append(snapshot.uploader)
                            if (snapshot.duration > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(formatTime(snapshot.currentProgress.coerceAtLeast(0) / 1000L))
                                append(" / ")
                                append(formatTime(snapshot.duration.coerceAtLeast(0) / 1000L))
                            } else if (isEmpty()) {
                                append(playbackStateLabel)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggle) {
                    Icon(
                        if (snapshot.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(
                            if (snapshot.isPlaying) R.string.muzik_mini_pause else R.string.muzik_mini_play
                        )
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.muzik_mini_next)
                    )
                }
            }
            if (snapshot.duration > 0) {
                val fraction = (
                    snapshot.currentProgress.toFloat() / snapshot.duration.toFloat()
                ).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExternalDetailPage(
    modifier: Modifier,
    url: String,
    imageLoader: ImageLoader,
    autoPlay: Boolean,
    onAutoPlayConsumed: () -> Unit,
    onBack: () -> Unit,
    onPlayQueue: (PlayQueue) -> Unit
) {
    val context = LocalContext.current
    val detailScope = rememberCoroutineScope()
    var detail by remember(url) { mutableStateOf<ExternalDetailData?>(null) }
    var loading by remember(url) { mutableStateOf(false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var retryGeneration by remember(url) { mutableStateOf(0) }
    var showDownloadSheet by remember(url) { mutableStateOf(false) }

    fun loadMore(detailItem: ExternalDetailData) {
        val page = detailItem.nextPage ?: return
        if (loadingMore) return
        loadingMore = true
        error = null
        detailScope.launch {
            try {
                val more = withContext(Dispatchers.IO) {
                    val service = NewPipe.getServiceByUrl(detailItem.url)
                    when (detailItem.kind) {
                        "Channel" -> ChannelInfo.getMoreItems(service, detailItem.url, page)
                        "Playlist" -> PlaylistInfo.getMoreItems(service, detailItem.url, page)
                        else -> throw IllegalStateException(context.getString(R.string.muzik_detail_no_items))
                    }
                }
                if (detail?.url == detailItem.url) {
                    detail = detailItem.copy(
                        contentItems = detailItem.contentItems + more.items,
                        nextPage = more.nextPage
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                if (detail?.url == detailItem.url) {
                    error = userFacingError(context, t, R.string.muzik_detail_more_error)
                }
            } finally {
                if (currentCoroutineContext().isActive) loadingMore = false
            }
        }
    }

    BackHandler(enabled = true, onBack = onBack)

    LaunchedEffect(url, retryGeneration) {
        if (url.isBlank()) {
            error = context.getString(R.string.muzik_detail_no_link)
            return@LaunchedEffect
        }
        loading = true
        detail = null
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val service = NewPipe.getServiceByUrl(url)
                when (service.getLinkTypeByUrl(url)) {
                    StreamingService.LinkType.STREAM -> {
                        val info = StreamInfo.getInfo(service, url)
                        val description = info.description?.content.orEmpty()
                        val stats = buildList {
                            if (info.duration > 0) add(formatTime(info.duration))
                            if (info.viewCount >= 0) add(context.getString(R.string.muzik_detail_views, info.viewCount))
                        }.joinToString(" · ")
                        ExternalDetailData(
                            url = info.url,
                            kind = "Video",
                            title = info.name,
                            subtitle = info.uploaderName,
                            thumbnailUrl = info.thumbnailUrl,
                            description = description,
                            statText = stats,
                            playableStream = info,
                            contentItems = info.relatedItems.filterIsInstance<StreamInfoItem>()
                        )
                    }
                    StreamingService.LinkType.CHANNEL -> {
                        val info = ChannelInfo.getInfo(service, url)
                        val stats = if (info.subscriberCount >= 0) {
                            context.getString(R.string.muzik_detail_subscribers, info.subscriberCount)
                        } else {
                            ""
                        }
                        ExternalDetailData(
                            url = info.url,
                            kind = "Channel",
                            title = info.name,
                            subtitle = info.parentChannelName.orEmpty(),
                            thumbnailUrl = info.avatarUrl,
                            description = info.description.orEmpty(),
                            statText = stats,
                            playableStream = null,
                            contentItems = info.relatedItems.orEmpty(),
                            nextPage = info.nextPage
                        )
                    }
                    StreamingService.LinkType.PLAYLIST -> {
                        val info = PlaylistInfo.getInfo(service, url)
                        val stats = if (info.streamCount >= 0) context.getString(R.string.muzik_detail_video_count, info.streamCount) else ""
                        ExternalDetailData(
                            url = info.url,
                            kind = "Playlist",
                            title = info.name,
                            subtitle = info.uploaderName.orEmpty(),
                            thumbnailUrl = info.thumbnailUrl,
                            description = "",
                            statText = stats,
                            playableStream = null,
                            contentItems = info.relatedItems.orEmpty(),
                            nextPage = info.nextPage
                        )
                    }
                    else -> throw IllegalArgumentException(context.getString(R.string.muzik_detail_unsupported))
                }
            }
            detail = loaded
            // Consume before launching playback so an exception cannot leak the intent
            // into a later Detail navigation.
            val shouldAutoPlay = autoPlay && loaded.playableStream != null
            onAutoPlayConsumed()
            if (shouldAutoPlay) {
                onPlayQueue(SinglePlayQueue(loaded.playableStream!!))
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = userFacingError(context, t, R.string.muzik_detail_load_error)
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.muzik_back))
                }
                Text(stringResource(R.string.muzik_shared_link), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        if (loading) {
            item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
        if (error != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    Button(
                        onClick = {
                            val currentDetail = detail
                            if (currentDetail?.nextPage != null) {
                                loadMore(currentDetail)
                            } else {
                                retryGeneration += 1
                            }
                        },
                        enabled = !loading && !loadingMore
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
        detail?.let { detailItem ->
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF102337))
                        .clickable(enabled = detailItem.playableStream != null) {
                            detailItem.playableStream?.let { onPlayQueue(SinglePlayQueue(it)) }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = detailItem.thumbnailUrl,
                        imageLoader = imageLoader,
                        contentDescription = detailItem.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (detailItem.playableStream != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x240A2233))
                        )
                        androidx.compose.material3.FilledIconButton(
                            onClick = { onPlayQueue(SinglePlayQueue(detailItem.playableStream)) },
                            modifier = Modifier.size(76.dp)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Play video",
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(
                        when (detailItem.kind) {
                            "Channel" -> R.string.muzik_result_channel
                            "Playlist" -> R.string.muzik_result_playlist
                            else -> R.string.muzik_result_video
                        }
                    ).uppercase(),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
                Text(detailItem.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (detailItem.subtitle.isNotBlank()) {
                    Text(detailItem.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (detailItem.statText.isNotBlank()) {
                    Text(detailItem.statText, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                if (detailItem.playableStream != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onPlayQueue(SinglePlayQueue(detailItem.playableStream))
                            }
                        ) {
                            Text(stringResource(R.string.muzik_play_now))
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = { showDownloadSheet = true }
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Text(" Download")
                        }
                    }
                } else if (detailItem.contentItems.isNotEmpty()) {
                    Text(
                        "Choose a video below to start playback.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            if (detailItem.description.isNotBlank()) {
                item {
                    Text(stringResource(R.string.muzik_description), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(detailItem.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (detailItem.contentItems.isNotEmpty()) {
                item {
                    Text(
                        stringResource(
                            when (detailItem.kind) {
                                "Channel" -> R.string.muzik_detail_videos
                                "Playlist" -> R.string.muzik_detail_playlist_videos
                                else -> R.string.muzik_detail_related_videos
                            }
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(detailItem.contentItems, key = { it.url }) { streamItem ->
                    StreamResultCard(streamItem, imageLoader) {
                        onPlayQueue(SinglePlayQueue(streamItem))
                    }
                }
            }
            if (detailItem.nextPage != null) {
                item {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loadingMore,
                        onClick = { loadMore(detailItem) }
                    ) {
                        if (loadingMore) {
                            CircularProgressIndicator(Modifier.size(18.dp))
                        } else {
                            Text(stringResource(R.string.muzik_search_load_more))
                        }
                    }
                }
            }
        }
    }
    if (showDownloadSheet) {
        detail?.playableStream?.let { stream ->
            GigaDownloadQualitySheet(
                info = stream,
                onDismiss = { showDownloadSheet = false }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomePage(
    modifier: Modifier,
    imageLoader: ImageLoader,
    homeState: HomeScreenState,
    serviceId: Int,
    onServiceChanged: (Int) -> Unit,
    onSearch: (Int, String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenPlatforms: () -> Unit
) {
    val context = LocalContext.current
    var quickQuery by rememberSaveable { mutableStateOf("") }
    val homeScope = rememberCoroutineScope()
    var feed by homeState.feed
    var loading by homeState.loading
    var loadingMore by homeState.loadingMore
    var activeHomeMoreJob by homeState.activeHomeMoreJob
    var feedError by homeState.feedError
    var retryGeneration by homeState.retryGeneration

    DisposableEffect(homeState) {
        onDispose {
            activeHomeMoreJob?.cancel()
            activeHomeMoreJob = null
            loadingMore = false
        }
    }

    fun submitQuickSearch() {
        val term = quickQuery.trim()
        if (term.isNotEmpty()) onSearch(serviceId, term)
    }

    fun loadMoreFeed() {
        val currentFeed = feed ?: return
        val page = currentFeed.nextPage ?: return
        if (loadingMore || activeHomeMoreJob?.isActive == true) return
        loadingMore = true
        feedError = null
        activeHomeMoreJob = homeScope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    val selected = ServiceList.getById(currentFeed.serviceId) ?: ServiceList.YouTube
                    KioskInfo.getMoreItems(selected, currentFeed.url, page)
                }
                if (serviceId == currentFeed.serviceId && feed?.url == currentFeed.url) {
                    feed = currentFeed.copy(items = currentFeed.items + next.items, nextPage = next.nextPage)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                if (serviceId == currentFeed.serviceId && feed?.url == currentFeed.url) {
                    feedError = userFacingError(context, t, R.string.muzik_home_feed_error)
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    loadingMore = false
                    activeHomeMoreJob = null
                }
            }
        }
    }

    LaunchedEffect(serviceId, retryGeneration) {
        if (feed?.serviceId == serviceId && feedError == null) return@LaunchedEffect
        activeHomeMoreJob?.cancel()
        activeHomeMoreJob = null
        loadingMore = false
        loading = true
        feed = null
        feedError = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val selected = ServiceList.getById(serviceId) ?: ServiceList.YouTube
                val extractor = selected.kioskList.defaultKioskExtractor
                    ?: throw IllegalStateException("${selected.serviceInfo.name} does not provide a discovery feed. Use Search for this platform.")
                extractor.fetchPage()
                val info = KioskInfo.getInfo(extractor)
                DiscoverFeed(
                    title = "${selected.serviceInfo.name} picks",
                    items = info.relatedItems,
                    url = extractor.url,
                    serviceId = serviceId,
                    nextPage = info.nextPage
                )
            }
            feed = loaded
            if (loaded.items.isEmpty()) feedError = context.getString(R.string.muzik_home_feed_empty)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            feedError = userFacingError(context, t, R.string.muzik_home_feed_error)
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MuzikMark(Modifier.size(34.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "Discover",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "A calmer way to discover videos",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.17f)
                            )
                        ),
                        RoundedCornerShape(28.dp)
                    ),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xEFFFFFFF)),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                OutlinedTextField(
                    value = quickQuery,
                    onValueChange = { quickQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(3.dp),
                    placeholder = { Text("Search videos, music or channels…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (quickQuery.isNotBlank()) {
                                IconButton(onClick = { quickQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                            IconButton(
                                onClick = { submitQuickSearch() },
                                enabled = quickQuery.isNotBlank()
                            ) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = stringResource(R.string.search),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitQuickSearch() })
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { onSearch(-1, "Music") },
                        label = { Text("Music") }
                    )
                    FilterChip(selected = serviceId == ServiceList.YouTube.serviceId, onClick = { onServiceChanged(ServiceList.YouTube.serviceId) }, label = { Text("YouTube") })
                    FilterChip(selected = serviceId == ServiceList.BiliBili.serviceId, onClick = { onServiceChanged(ServiceList.BiliBili.serviceId) }, label = { Text("Bilibili") })
                }
                AssistChip(
                    onClick = onOpenPlatforms,
                    label = { Text("＋ Add more platforms") }
                )
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Live", "Music", "Movies").forEach { topic ->
                    AssistChip(
                        onClick = {
                            quickQuery = topic
                            onSearch(serviceId, topic)
                        },
                        label = { Text(topic) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Recommended for you",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A3550)
                    )
                    Text(
                        feed?.title ?: "Fresh picks from your selected platform",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        }

        if (feedError != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(feedError!!, color = MaterialTheme.colorScheme.onErrorContainer)
                        Button(
                            onClick = {
                                if (feed?.nextPage != null) loadMoreFeed() else retryGeneration += 1
                            },
                            enabled = !loading && !loadingMore
                        ) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        } else if (loading && feed?.items.isNullOrEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("  Finding fresh videos…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        items(feed?.items.orEmpty(), key = { it.url }) { item ->
            StreamResultCard(
                item = item,
                imageLoader = imageLoader,
                onClick = { onOpenDetail(item.url) }
            )
        }

        if (feed?.nextPage != null) {
            item {
                Button(
                    onClick = { loadMoreFeed() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loadingMore
                ) {
                    if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp))
                    else Text(stringResource(R.string.muzik_search_load_more))
                }
            }
        }
    }
}

private fun serviceIdForDefault(): Int = ServiceList.YouTube.serviceId

@Composable
private fun ServiceCard(
    title: String,
    subtitle: String,
    modifier: Modifier,
    color: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.height(126.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchPage(
    modifier: Modifier,
    imageLoader: ImageLoader,
    searchState: SearchScreenState,
    serviceId: Int,
    onServiceChanged: (Int) -> Unit,
    initialQuery: String,
    onQueryConsumed: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenPlatforms: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var recentSearches by rememberSaveable {
        mutableStateOf(
            if (preferences.getBoolean("muzik_save_search_history", true)) {
                preferences.getStringSet("muzik_recent_searches", emptySet()).orEmpty().toList()
            } else {
                emptyList()
            }
        )
    }
    var query by searchState.query
    var results by searchState.results
    var handler by searchState.handler
    var nextPage by searchState.nextPage
    var resultsServiceId by searchState.resultsServiceId
    var resultFilter by searchState.resultFilter
    var loading by searchState.loading
    var loadingMore by searchState.loadingMore
    var error by searchState.error
    var searchGeneration by searchState.searchGeneration
    var activeSearchJob by searchState.activeSearchJob
    var activeSearchMoreJob by searchState.activeSearchMoreJob

    fun rememberSearch(term: String) {
        if (!preferences.getBoolean("muzik_save_search_history", true)) return
        val updated = (listOf(term) + recentSearches.filterNot { it.equals(term, ignoreCase = true) }).take(8)
        recentSearches = updated
        preferences.edit().putStringSet("muzik_recent_searches", updated.toSet()).apply()
    }

    DisposableEffect(searchState) {
        onDispose {
            activeSearchJob?.cancel()
            activeSearchJob = null
            activeSearchMoreJob?.cancel()
            activeSearchMoreJob = null
            searchGeneration += 1
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(serviceId) {
        if (resultsServiceId != serviceId) {
            searchGeneration += 1
            activeSearchJob?.cancel()
            activeSearchJob = null
            activeSearchMoreJob?.cancel()
            activeSearchMoreJob = null
            results = emptyList()
            handler = null
            nextPage = null
            error = null
            loading = false
            loadingMore = false
            resultsServiceId = serviceId
        }
    }

    fun submitSearch(rawQuery: String = query) {
        val term = rawQuery.trim()
        if (term.isEmpty() || loading) return
        rememberSearch(term)
        activeSearchJob?.cancel()
        activeSearchMoreJob?.cancel()
        activeSearchMoreJob = null
        searchGeneration += 1
        val generation = searchGeneration
        val searchServiceId = serviceId
        loading = true
        loadingMore = false
        error = null
        results = emptyList()
        handler = null
        nextPage = null

        activeSearchJob = scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    if (searchServiceId == -1) {
                        // "Music" is the combined native feed for the two supported built-in
                        // providers shown in the search picker, not every installed plugin.
                        val services = listOf(ServiceList.YouTube, ServiceList.BiliBili)
                        val serviceResults = coroutineScope {
                            services.map { selected ->
                                async {
                                    try {
                                        val searchHandler = selected.searchQHFactory.fromQuery(term)
                                        SearchInfo.getInfo(selected, searchHandler).relatedItems
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (failure: Throwable) {
                                        Log.w("MuzikSearch", "Skipping ${selected.serviceInfo.name} in Music search", failure)
                                        emptyList()
                                    }
                                }
                            }.awaitAll()
                        }
                        LoadedSearch(null, serviceResults.flatten(), null)
                    } else {
                        val selected = ServiceList.getById(searchServiceId) ?: ServiceList.YouTube
                        val searchHandler = selected.searchQHFactory.fromQuery(term)
                        val info = SearchInfo.getInfo(selected, searchHandler)
                        LoadedSearch(searchHandler, info.relatedItems, info.nextPage)
                    }
                }
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    handler = loaded.handler
                    results = loaded.items
                    nextPage = loaded.nextPage
                    resultsServiceId = searchServiceId
                    if (loaded.items.isEmpty()) error = context.getString(R.string.muzik_search_no_results)
                    onQueryConsumed()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.e("MuzikSearch", "Search request failed for service id $searchServiceId (${t.javaClass.simpleName})", t)
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    error = if (t is IndexOutOfBoundsException) {
                        "The selected platform returned an incomplete search response. Please retry or switch to another source."
                    } else {
                        userFacingError(context, t, R.string.muzik_search_error)
                    }
                }
            } finally {
                if (generation == searchGeneration && currentCoroutineContext().isActive) {
                    loading = false
                    activeSearchJob = null
                }
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                query = spoken
                submitSearch(spoken)
            }
        }
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            query = initialQuery
            submitSearch(initialQuery)
        }
    }

    fun loadMore() {
        val currentHandler = handler ?: return
        val currentPage = nextPage ?: return
        val pageServiceId = resultsServiceId
        val generation = searchGeneration
        if (loadingMore || pageServiceId != serviceId || loading) return
        activeSearchMoreJob?.cancel()
        loadingMore = true
        error = null
        activeSearchMoreJob = scope.launch {
            try {
                val pageService = ServiceList.getById(pageServiceId) ?: ServiceList.YouTube
                val more = withContext(Dispatchers.IO) {
                    SearchInfo.getMoreItems(pageService, currentHandler, currentPage)
                }
                if (generation == searchGeneration && pageServiceId == serviceId && currentHandler === handler) {
                    results = results + more.items
                    nextPage = more.nextPage
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.e("MuzikSearch", "Loading search continuation failed (${t.javaClass.simpleName})", t)
                if (generation == searchGeneration && pageServiceId == serviceId && currentHandler === handler) {
                    error = userFacingError(context, t, R.string.muzik_search_more_error)
                }
            } finally {
                if (generation == searchGeneration && currentCoroutineContext().isActive) {
                    loadingMore = false
                    activeSearchMoreJob = null
                }
            }
        }
    }

    val visibleResults = results.filter { item ->
        when (resultFilter) {
            "Videos" -> item.infoType == InfoItem.InfoType.STREAM
            "Channels" -> item.infoType == InfoItem.InfoType.CHANNEL
            "Playlists" -> item.infoType == InfoItem.InfoType.PLAYLIST
            else -> true
        }
    }
    val noResultsMessage = error == context.getString(R.string.muzik_search_no_results)

    Column(
        modifier = modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(R.string.search),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                "Find videos, music and creators",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(
                "Search sources",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = serviceId == -1, onClick = { onServiceChanged(-1) }, label = { Text("Music") })
                FilterChip(selected = serviceId == ServiceList.YouTube.serviceId, onClick = { onServiceChanged(ServiceList.YouTube.serviceId) }, label = { Text("YouTube") })
                FilterChip(selected = serviceId == ServiceList.BiliBili.serviceId, onClick = { onServiceChanged(ServiceList.BiliBili.serviceId) }, label = { Text("Bilibili") })
                AssistChip(onClick = onOpenPlatforms, label = { Text("＋ Platforms") })
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f)
                        )
                    ),
                    RoundedCornerShape(28.dp)
                ),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xF7FFFFFF)),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            placeholder = { Text(stringResource(R.string.muzik_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotBlank()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                    IconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your search")
                            }
                            runCatching { speechLauncher.launch(intent) }
                                .onFailure { error = "Voice search is unavailable on this device." }
                        }
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice search")
                    }
                    Button(
                        onClick = { submitSearch() },
                        enabled = query.isNotBlank() && !loading,
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                    }
                }
            },
            shape = RoundedCornerShape(26.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitSearch() })
        )
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "All" to R.string.muzik_filter_all,
                "Videos" to R.string.muzik_filter_videos,
                "Channels" to R.string.muzik_filter_channels,
                "Playlists" to R.string.muzik_filter_playlists
            ).forEach { (filter, labelResource) ->
                FilterChip(
                    selected = resultFilter == filter,
                    onClick = { resultFilter = filter },
                    label = { Text(stringResource(labelResource)) }
                )
            }
        }

        if (loading) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Searching…", modifier = Modifier.padding(start = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (error != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (noResultsMessage) MaterialTheme.colorScheme.surfaceVariant
                    else MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (noResultsMessage) "No matches found" else "Search couldn't be completed",
                        fontWeight = FontWeight.Bold,
                        color = if (noResultsMessage) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (noResultsMessage) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (!noResultsMessage) {
                        Button(
                            onClick = { submitSearch() },
                            enabled = query.isNotBlank() && !loading && !loadingMore
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Text("Retry", modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }

        if (!loading && visibleResults.isEmpty() && error == null && query.isBlank()) {
            if (recentSearches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Recent searches", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        TextButtonCompat(
                            label = "Clear all",
                            onClick = {
                                recentSearches = emptyList()
                                preferences.edit().remove("muzik_recent_searches").apply()
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        recentSearches.forEach { recent ->
                            AssistChip(
                                onClick = { query = recent; submitSearch(recent) },
                                label = { Text(recent, maxLines = 1) },
                                leadingIcon = { Icon(Icons.Default.History, contentDescription = null) }
                            )
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Explore something new", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Movie trailers", "Music", "Live", "Sports").forEach { suggestion ->
                        AssistChip(
                            onClick = { query = suggestion; submitSearch(suggestion) },
                            label = { Text(suggestion) }
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.muzik_search_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        } else if (!loading && visibleResults.isEmpty() && error == null && query.isNotBlank()) {
            Text(
                if (results.isNotEmpty()) stringResource(R.string.muzik_search_filter_empty)
                else stringResource(R.string.muzik_search_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (visibleResults.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("Results for “$query”", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(visibleResults, key = { it.url }) { item ->
                    SearchResultItemCard(item = item, imageLoader = imageLoader, onClick = {
                        when (item.infoType) {
                            InfoItem.InfoType.STREAM,
                            InfoItem.InfoType.CHANNEL,
                            InfoItem.InfoType.PLAYLIST -> onOpenDetail(item.url)
                            else -> error = "This result type is not available in the Muzik player."
                        }
                    })
                }
                if (nextPage != null && handler != null) {
                    item {
                        Button(
                            onClick = { loadMore() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !loadingMore
                        ) {
                            if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp))
                            else Text(stringResource(R.string.muzik_search_load_more))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextButtonCompat(label: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick) {
        Text(label, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun SearchResultItemCard(
    item: InfoItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    if (item is StreamInfoItem) {
        StreamResultCard(item, imageLoader, onClick)
    } else {
        val kindResource = when (item.infoType) {
            InfoItem.InfoType.CHANNEL -> R.string.muzik_result_channel
            InfoItem.InfoType.PLAYLIST -> R.string.muzik_result_playlist
            InfoItem.InfoType.STAFF -> R.string.muzik_result_creator
            InfoItem.InfoType.COMMENT -> R.string.muzik_result_comment
            InfoItem.InfoType.BULLET_COMMENT -> R.string.muzik_result_live_comment
            InfoItem.InfoType.STREAM -> R.string.muzik_result_video
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f)
                        )
                    ),
                    RoundedCornerShape(20.dp)
                )
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xF8FFFFFF)),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.name,
                    imageLoader = imageLoader,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(kindResource),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamResultCard(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    val thumbnailRatio = if (item.duration <= 0L) 1.32f else 1.62f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.95f),
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f)
                    )
                ),
                RoundedCornerShape(22.dp)
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.name,
                imageLoader = imageLoader,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(thumbnailRatio),
                contentScale = ContentScale.Crop
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.uploaderName.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.duration > 0L) {
                    Text(
                        formatTime(item.duration),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                FavoritePlaylistControls(item)
            }
        }
    }
}

@Composable
private fun FavoritePlaylistControls(item: StreamInfoItem) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isFavorite by remember(item.url) { mutableStateOf(false) }
    var loading by remember(item.url) { mutableStateOf(true) }
    var error by remember(item.url) { mutableStateOf<String?>(null) }
    var showPlaylistPicker by remember(item.url) { mutableStateOf(false) }
    var playlists by remember(item.url) { mutableStateOf<List<MuzikPlaylistSummary>>(emptyList()) }
    var newPlaylistName by remember(item.url) { mutableStateOf("") }
    var saving by remember(item.url) { mutableStateOf(false) }

    LaunchedEffect(item.url) {
        loading = true
        error = null
        try {
            val data = withContext(Dispatchers.IO) {
                MuzikPlaylistRepository.isFavorite(context, item) to
                    MuzikPlaylistRepository.playlists(context)
            }
            isFavorite = data.first
            playlists = data.second.filterNot { it.isFavorites }
        } catch (failure: Throwable) {
            error = failure.localizedMessage ?: "Could not read the local playlist database."
        } finally {
            loading = false
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                if (!loading && !saving) {
                    saving = true
                    scope.launch {
                        try {
                            isFavorite = withContext(Dispatchers.IO) {
                                MuzikPlaylistRepository.toggleFavorite(context, item)
                            }
                        } catch (failure: Throwable) {
                            error = failure.localizedMessage ?: "Could not update Favorites."
                        } finally {
                            saving = false
                        }
                    }
                }
            },
            enabled = !loading && !saving
        ) {
            if (saving) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove from Favorites" else "Add to Favorites",
                    tint = if (isFavorite) Color(0xFFDB2777) else MaterialTheme.colorScheme.onSurface
                )
            }
        }
        OutlinedButton(
            onClick = { showPlaylistPicker = true },
            enabled = !loading && !saving,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.PlaylistAdd, contentDescription = null)
            Text(" Playlist")
        }
    }
    if (error != null) {
        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
    }

    if (showPlaylistPicker) {
        AlertDialog(
            onDismissRequest = { if (!saving) showPlaylistPicker = false },
            title = { Text("Add to playlist", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (playlists.isEmpty()) {
                        Text("You have no custom playlists yet. Create one below.")
                    } else {
                        playlists.forEach { playlist ->
                            TextButton(
                                onClick = {
                                    if (!saving) {
                                        saving = true
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) {
                                                    MuzikPlaylistRepository.appendToPlaylist(context, playlist.id, item)
                                                }
                                                showPlaylistPicker = false
                                                error = null
                                            } catch (failure: Throwable) {
                                                error = failure.localizedMessage ?: "Could not add this item."
                                            } finally {
                                                saving = false
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(playlist.name)
                                    Text("${playlist.itemCount}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("New playlist name") },
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            if (!saving && newPlaylistName.isNotBlank()) {
                                saving = true
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            val id = MuzikPlaylistRepository.createPlaylist(context, newPlaylistName)
                                            MuzikPlaylistRepository.appendToPlaylist(context, id, item)
                                        }
                                        newPlaylistName = ""
                                        showPlaylistPicker = false
                                        error = null
                                    } catch (failure: Throwable) {
                                        error = failure.localizedMessage ?: "Could not create that playlist."
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        },
                        enabled = !saving && newPlaylistName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (saving) "Saving…" else "Create and add")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistPicker = false }, enabled = !saving) {
                    Text("Done")
                }
            }
        )
    }
}

/**
 * Present common transport failures without leaking low-level socket/DNS wording into the UI.
 * Non-network extractor errors retain their original message so content and permission failures
 * remain actionable.
 */
private fun userFacingError(context: Context, error: Throwable, fallbackResource: Int): String {
    var cause: Throwable? = error
    var depth = 0
    var rootMessage: String? = null
    while (cause != null && depth++ < 12) {
        val message = cause.localizedMessage?.takeIf { it.isNotBlank() }
        if (rootMessage == null && message != null) rootMessage = message
        when (cause) {
            is UnknownHostException ->
                return "The server could not be found. Check your internet or DNS connection, then retry."
            is SocketTimeoutException ->
                return "The connection timed out. Check your network and try again."
            is ConnectException ->
                return "Could not connect to the server. Try another network or retry."
            is SSLException ->
                return "A secure connection could not be established. Check your network and device date/time."
        }
        val next = cause.cause
        if (next === cause) break
        cause = next
    }

    val detail = rootMessage.orEmpty()
    when {
        Regex("\\b429\\b").containsMatchIn(detail) ->
            return "The platform is temporarily rate-limiting requests. Wait a moment, then retry."
        Regex("\\b403\\b").containsMatchIn(detail) ->
            return "The platform refused this search request. Try again later or switch platforms."
        Regex("\\b400\\b").containsMatchIn(detail) ->
            return "The platform rejected this search request. Try a shorter search phrase."
    }
    return detail.ifBlank { context.getString(fallbackResource) }
}

private fun formatTime(seconds: Long): String {
    val safeSeconds = seconds.coerceAtLeast(0L)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    val remainder = safeSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remainder)
    else "%d:%02d".format(minutes, remainder)
}

private fun formatDuration(seconds: Long, unavailableLabel: String): String =
    if (seconds <= 0L) unavailableLabel else formatTime(seconds)

@Composable
private fun LibraryPage(
    modifier: Modifier,
    onOpenSection: (String) -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.muzik_library_title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    stringResource(R.string.muzik_library_subtitle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onOpenSection("now-playing") },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.muzik_library_now_playing), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text("Your player, controls and queue", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            LibraryAction(
                stringResource(R.string.muzik_library_subscriptions),
                stringResource(R.string.muzik_library_subscriptions_summary),
                Icons.Default.Subscriptions
            ) { onOpenSection("subscriptions") }
        }
        item {
            LibraryAction(
                stringResource(R.string.muzik_library_history),
                stringResource(R.string.muzik_library_history_summary),
                Icons.Default.History
            ) { onOpenSection("history") }
        }
        item {
            LibraryAction(
                "Music on this device",
                "Scan local songs on phone storage and removable SD cards",
                Icons.Default.LibraryMusic
            ) { onOpenSection("device-audio") }
        }
        item {
            LibraryAction(
                "Videos on this device",
                "Scan and play local videos from phone storage and SD cards",
                Icons.Default.VideoLibrary
            ) { onOpenSection("device-video") }
        }
        item {
            LibraryAction(
                "Favorites",
                "Liked songs and videos saved in the Room playlist database",
                Icons.Default.Favorite
            ) { onOpenSection("favorites") }
        }
        item {
            LibraryAction(
                "Playlists",
                "Create and manage your own local playlists",
                Icons.Default.LibraryMusic
            ) { onOpenSection("bookmarks") }
        }
        item {
            LibraryAction(
                stringResource(R.string.muzik_library_downloads),
                stringResource(R.string.muzik_library_downloads_summary),
                Icons.Default.Download
            ) { onOpenSection("downloads") }
        }
        item {
            LibraryAction(
                stringResource(R.string.muzik_library_feed),
                stringResource(R.string.muzik_library_feed_summary),
                Icons.Default.VideoLibrary
            ) { onOpenSection("feed") }
        }
    }
}


@Composable
private fun PlatformsAndPluginsPage(
    modifier: Modifier,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pluginsEnabled by remember { mutableStateOf(PluginManager.isEnabled(context)) }
    var repositories by remember { mutableStateOf(PluginManager.getRepositories(context)) }
    var catalogues by remember { mutableStateOf<List<Pair<String, PluginRepository>>>(emptyList()) }
    var installed by remember { mutableStateOf(PluginManager.getInstalled(context)) }
    var loading by remember { mutableStateOf(false) }
    var busyPluginId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var refreshGeneration by remember { mutableStateOf(0) }
    var customRepository by rememberSaveable { mutableStateOf("") }
    val communityAdded = PluginManager.AWESOME_REPOSITORY in repositories

    LaunchedEffect(pluginsEnabled, refreshGeneration) {
        if (!pluginsEnabled) {
            catalogues = emptyList()
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                repositories.mapNotNull { url ->
                    runCatching { url to PluginManager.fetchRepository(url) }.getOrNull()
                }
            }
            catalogues = loaded
            if (loaded.isEmpty()) {
                error = "No plugin catalogue could be reached. Check your connection and retry."
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            error = failure.message ?: "Could not load plugin catalogues."
        } finally {
            loading = false
        }
    }

    val installedIds = installed.map { it.pluginId }.toSet()
    val available = catalogues.flatMap { (url, repository) ->
        repository.plugins
            .filter { !it.isNsfw }
            .map { AvailablePluginEntry(url, repository.name, it) }
    }

    BackHandler(enabled = true, onBack = onBack)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(Modifier.weight(1f)) {
                    Text("Platforms & connectors", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text("Install more native video and music providers", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                            )
                        ),
                        RoundedCornerShape(24.dp)
                    ),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF7FFFFFF))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Enable service plugins", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Plugins add real extractors such as SoundCloud, Bandcamp, PeerTube and media.ccc.de. They run inside Muzik with app permissions. Only install plugins from repositories you trust.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                    SettingSwitchRow(
                        "Allow plugins",
                        "Required before downloading and loading extra providers.",
                        pluginsEnabled
                    ) {
                        PluginManager.setEnabled(context, it)
                        pluginsEnabled = it
                        status = if (it) {
                            "Plugins enabled. Providers become available after a full app restart."
                        } else {
                            "Plugins disabled. Already loaded providers remain until Muzik is fully restarted."
                        }
                    }
                }
            }
        }

        if (status != null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Text(
                        status!!,
                        modifier = Modifier.padding(14.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Repositories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "The official PipePipe catalogue is built in. Community plugins are optional and are not reviewed by the PipePipe maintainers.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                if (!communityAdded) {
                    OutlinedButton(
                        onClick = {
                            PluginManager.addRepository(context, PluginManager.AWESOME_REPOSITORY)
                            repositories = PluginManager.getRepositories(context)
                            refreshGeneration += 1
                            status = "Community catalogue added. Its compatible plugins will appear below."
                        },
                        enabled = pluginsEnabled
                    ) {
                        Text("Add community plugin catalogue")
                    }
                } else {
                    AssistChip(
                        onClick = { refreshGeneration += 1 },
                        label = { Text("Community catalogue added · Refresh") }
                    )
                }
                OutlinedTextField(
                    value = customRepository,
                    onValueChange = { customRepository = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://example.org/index.json") },
                    label = { Text("Add trusted repository URL") },
                    singleLine = true
                )
                OutlinedButton(
                    onClick = {
                        val url = customRepository.trim()
                        if (url.startsWith("https://")) {
                            PluginManager.addRepository(context, url)
                            repositories = PluginManager.getRepositories(context)
                            customRepository = ""
                            refreshGeneration += 1
                            status = "Repository added. Review its publisher before installing code."
                        } else {
                            error = "Repository URL must begin with https://"
                        }
                    },
                    enabled = pluginsEnabled && customRepository.trim().startsWith("https://")
                ) {
                    Text("Add repository")
                }
            }
        }

        if (loading) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("  Loading plugin catalogues…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (error != null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(error!!, color = MaterialTheme.colorScheme.onErrorContainer)
                        OutlinedButton(onClick = { refreshGeneration += 1 }, enabled = pluginsEnabled) {
                            Text("Retry catalogues")
                        }
                    }
                }
            }
        }

        if (!pluginsEnabled) {
            item {
                Text(
                    "Turn on Allow plugins to browse and install additional native services. YouTube, Bilibili and NicoNico continue to work without plugins.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (installed.isNotEmpty()) {
            item {
                Text("Installed providers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(installed, key = { it.pluginId }) { plugin ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(plugin.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                "v${plugin.versionName}" + if (plugin.author.isNotBlank()) " · ${plugin.author}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButtonCompat(
                            label = "Remove",
                            onClick = {
                                runCatching { PluginManager.uninstall(context, plugin.pluginId) }
                                    .onSuccess {
                                        installed = PluginManager.getInstalled(context)
                                        status = "Provider removed. Restart Muzik to unload its service."
                                    }
                                    .onFailure { error = it.message ?: "Could not remove plugin." }
                            }
                        )
                    }
                }
            }
        }

        if (pluginsEnabled) {
            item {
                Text("Available native services", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (available.isEmpty() && !loading && error == null) {
                item {
                    Text("No compatible plugin entries were found in configured repositories.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(available, key = { "${it.entry.pluginId}:${it.repositoryUrl}" }) { plugin ->
                val entry = plugin.entry
                val isInstalled = entry.pluginId in installedIds
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            Brush.linearGradient(
                                listOf(
                                    Color.White,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
                                )
                            ),
                            RoundedCornerShape(20.dp)
                        ),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xF9FFFFFF))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            if (isInstalled) {
                                Text("Installed", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            } else if (!entry.isApiCompatible) {
                                Text("Incompatible", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            entry.description ?: "Native extractor service · ${plugin.repositoryName}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "v${entry.versionName}" + (entry.author?.let { " · $it" } ?: "") + " · API ${entry.apiVersion}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    busyPluginId = entry.pluginId
                                    error = null
                                    try {
                                        withContext(Dispatchers.IO) {
                                            PluginManager.install(context, plugin.repositoryUrl, entry)
                                        }
                                        installed = PluginManager.getInstalled(context)
                                        status = "${entry.name} installed. Fully close Muzik from Recents and reopen it to load the provider."
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (failure: Throwable) {
                                        error = failure.message ?: "Plugin installation failed."
                                    } finally {
                                        busyPluginId = null
                                    }
                                }
                            },
                            enabled = !isInstalled && entry.isApiCompatible && busyPluginId == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (busyPluginId == entry.pluginId) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(if (isInstalled) "Installed" else if (!entry.isApiCompatible) "Incompatible version" else "Install provider")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "External social links (TikTok, Instagram, X and Facebook) are not exposed as native providers until a compatible extractor is available and verified. Sharing a supported YouTube or Bilibili link opens the in-app detail and player flow.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsPage(
    modifier: Modifier,
    onOpenSection: (String) -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                Text(
                    "A Muzik-designed control centre. Extraction engines stay behind the scenes.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { LibraryAction("Platforms & connectors", "Add native services such as SoundCloud, Bandcamp, PeerTube and more", Icons.Default.VideoLibrary) { onOpenSection("platforms") } }
        item { LibraryAction("Playback", "Background playback, player behaviour and queue", Icons.Default.PlayArrow) { onOpenSection("playback") } }
        item { LibraryAction("Search & discovery", "Search history, result layout and recommendations", Icons.Default.Search) { onOpenSection("search") } }
        item { LibraryAction("Appearance", "Muzik colours, cards and visual experience", Icons.Default.Info) { onOpenSection("appearance") } }
        item { LibraryAction("Downloads & storage", "Download preferences and local storage", Icons.Default.Download) { onOpenSection("downloads") } }
        item { LibraryAction("Privacy", "History and local data controls", Icons.Default.Info) { onOpenSection("privacy") } }
        item { LibraryAction("About Muzik", "App information, licences and open-source engines", Icons.Default.Info) { onOpenSection("about") } }
    }
}

@Composable
private fun SettingsSectionPage(
    modifier: Modifier,
    section: String,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    onBack: () -> Unit
) {
    if (section == "platforms") {
        PlatformsAndPluginsPage(modifier = modifier, onBack = onBack)
        return
    }
    if (section == "downloads") {
        DownloadPreferencesPage(modifier = modifier, onBack = onBack)
        return
    }
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<GitHubLatestBuildChecker.LatestBuild?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var pauseVideoOnExit by remember { mutableStateOf(prefs.getBoolean("muzik_pause_video_on_exit", true)) }
    var saveSearchHistory by remember { mutableStateOf(prefs.getBoolean("muzik_save_search_history", true)) }
    val watchHistoryKey = remember(context) { context.getString(R.string.enable_watch_history_key) }
    var saveWatchHistory by remember { mutableStateOf(prefs.getBoolean(watchHistoryKey, true)) }
    var clearingHistory by remember { mutableStateOf(false) }
    var historyActionMessage by remember { mutableStateOf<String?>(null) }
    var rememberLastPlatform by remember { mutableStateOf(prefs.getBoolean("muzik_remember_last_platform", true)) }
    var reduceMotion by remember { mutableStateOf(prefs.getBoolean("muzik_reduce_motion", false)) }
    val title = when (section) {
        "playback" -> "Playback"
        "search" -> "Search & discovery"
        "appearance" -> "Appearance"
        "downloads" -> "Downloads & storage"
        "privacy" -> "Privacy"
        "platforms" -> "Platforms & connectors"
        else -> "About Muzik"
    }
    BackHandler(enabled = true, onBack = onBack)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
        when (section) {
            "playback" -> {
                item {
                    SettingSwitchRow(
                        "Pause video when leaving Muzik",
                        "Audio-only playback is allowed to continue in the background.",
                        pauseVideoOnExit
                    ) {
                        pauseVideoOnExit = it
                        prefs.edit().putBoolean("muzik_pause_video_on_exit", it).apply()
                    }
                }
                item {
                    Text("The video player, queue and transport controls are designed and rendered by Muzik. The playback engine runs separately.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            "search" -> {
                item {
                    SettingSwitchRow("Save recent searches", "Keep up to eight recent queries on this device.", saveSearchHistory) {
                        saveSearchHistory = it
                        prefs.edit().putBoolean("muzik_save_search_history", it).apply()
                        if (!it) prefs.edit().remove("muzik_recent_searches").apply()
                    }
                }
                item {
                    SettingSwitchRow("Remember selected platform", "Keep the last platform chosen in the search view.", rememberLastPlatform) {
                        rememberLastPlatform = it
                        prefs.edit().putBoolean("muzik_remember_last_platform", it).apply()
                    }
                }
            }
            "appearance" -> {
                item {
                    Text("Theme mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = themeMode == "light",
                            onClick = { onThemeModeChange("light") },
                            label = { Text("Classical Light") }
                        )
                        FilterChip(
                            selected = themeMode == "dark",
                            onClick = { onThemeModeChange("dark") },
                            label = { Text("Dark Glass") }
                        )
                    }
                    FilterChip(
                        selected = themeMode == "system",
                        onClick = { onThemeModeChange("system") },
                        label = { Text("Follow System") }
                    )
                }
                item {
                    SettingSwitchRow("Reduce motion", "Prefer calmer transitions and fewer animated effects.", reduceMotion) {
                        reduceMotion = it
                        prefs.edit().putBoolean("muzik_reduce_motion", it).apply()
                    }
                }
                item {
                    Text("Theme choice is saved on this device and restored after app restarts. Follow System tracks Android's current light/dark appearance.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            "privacy" -> {
                item {
                    SettingSwitchRow("Save watch history", "Record online streams in Room and local MediaStore playback on this device.", saveWatchHistory) {
                        saveWatchHistory = it
                        prefs.edit().putBoolean(watchHistoryKey, it).apply()
                    }
                }
                item {
                    SettingSwitchRow("Save recent searches", "Store search history locally on this device.", saveSearchHistory) {
                        saveSearchHistory = it
                        prefs.edit().putBoolean("muzik_save_search_history", it).apply()
                        if (!it) prefs.edit().remove("muzik_recent_searches").apply()
                    }
                }
                item {
                    Button(
                        onClick = {
                            clearingHistory = true
                            historyActionMessage = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        val history = HistoryRecordManager(context)
                                        history.deleteWholeStreamHistory().blockingGet()
                                        history.deleteCompleteStreamStateHistory().blockingGet()
                                        DeviceMediaHistoryStore.clear(context)
                                    }
                                    historyActionMessage = "Watch and local-device history cleared."
                                } catch (failure: Throwable) {
                                    historyActionMessage = failure.localizedMessage ?: "Could not clear history."
                                } finally {
                                    clearingHistory = false
                                }
                            }
                        },
                        enabled = !clearingHistory,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (clearingHistory) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text("Clear watch history")
                    }
                    if (historyActionMessage != null) {
                        Text(historyActionMessage.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    Text("Muzik does not send history to a Muzik account. Online provider requests are sent directly to the selected platform.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> {
                item {
                    Text("Muzik QI Pro", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("A unified video discovery and playback app with a custom-designed interface.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Open-source extraction and playback components remain engine-only dependencies; their original application screens are not part of the Muzik navigation.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    Button(
                        onClick = {
                            checkingUpdate = true
                            updateError = null
                            updateInfo = null
                            scope.launch {
                                try {
                                    updateInfo = withContext(Dispatchers.IO) {
                                        GitHubLatestBuildChecker.fetch()
                                    }
                                } catch (failure: Throwable) {
                                    updateError = failure.localizedMessage ?: "Could not check GitHub Releases."
                                } finally {
                                    checkingUpdate = false
                                }
                            }
                        },
                        enabled = !checkingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (checkingUpdate) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text("Check for latest APK")
                    }
                }
                if (updateInfo != null) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Latest GitHub build found", fontWeight = FontWeight.Bold)
                                Text(updateInfo!!.apkName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (updateInfo!!.apkSizeBytes > 0L) {
                                    Text(formatBytes(updateInfo!!.apkSizeBytes), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, updateInfo!!.apkDownloadUrl.toUri())
                                            )
                                        }.onFailure {
                                            updateError = it.localizedMessage ?: "Could not open the APK download."
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Download latest APK") }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, updateInfo!!.releasePage.toUri())
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Open GitHub Release") }
                            }
                        }
                    }
                }
                if (updateError != null) {
                    item {
                        Text(updateError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.border(
            1.dp,
            Brush.linearGradient(
                listOf(
                    Color.White,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)
                )
            ),
            RoundedCornerShape(18.dp)
        ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xF8FFFFFF)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun LibrarySectionPage(
    modifier: Modifier,
    section: String,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenDeviceMedia: (DeviceMediaItem) -> Unit
) {
    if (section == "favorites") {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var favoriteItems by remember { mutableStateOf<List<StreamInfoItem>>(emptyList()) }
        var loadingFavorites by remember { mutableStateOf(true) }
        var favoriteError by remember { mutableStateOf<String?>(null) }
        var refreshFavorites by remember { mutableStateOf(0) }
        BackHandler(enabled = true, onBack = onBack)
        LaunchedEffect(section, refreshFavorites) {
            loadingFavorites = true
            favoriteError = null
            try {
                favoriteItems = withContext(Dispatchers.IO) {
                    val favorite = MuzikPlaylistRepository.playlists(context)
                        .firstOrNull { it.isFavorites }
                    favorite?.let { MuzikPlaylistRepository.playlistItems(context, it.id) }.orEmpty()
                }
            } catch (failure: Throwable) {
                favoriteError = failure.localizedMessage ?: "Could not load Favorites."
            } finally {
                loadingFavorites = false
            }
        }
        Column(modifier = modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text("Favorites", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${favoriteItems.size} liked items", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { refreshFavorites += 1 }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh Favorites") }
            }
            if (loadingFavorites) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (favoriteError != null) {
                Text(favoriteError.orEmpty(), modifier = Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error)
            } else if (favoriteItems.isEmpty() && !loadingFavorites) {
                Text("Tap the heart on any video to save it here.", modifier = Modifier.padding(18.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(favoriteItems, key = { it.url }) { item ->
                    StreamResultCard(item, imageLoader) { onOpenUrl(item.url) }
                }
            }
        }
        return
    }
    if (section == "device-audio" || section == "device-video") {
        DeviceMediaSectionPage(
            modifier = modifier,
            section = section,
            onBack = onBack,
            onPlay = onOpenDeviceMedia
        )
        return
    }
    if (section == "downloads") {
        DownloadsPage(modifier = modifier, onBack = onBack)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember(section) { mutableStateOf<List<LibraryEntry>>(emptyList()) }
    var loading by remember(section) { mutableStateOf(true) }
    var error by remember(section) { mutableStateOf<String?>(null) }
    var refreshPlaylists by remember(section) { mutableStateOf(0) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var renamePlaylistId by remember { mutableStateOf<Long?>(null) }
    var renamePlaylistName by remember { mutableStateOf("") }
    var deletePlaylistId by remember { mutableStateOf<Long?>(null) }
    var createPlaylistName by remember { mutableStateOf("") }
    var savingPlaylist by remember { mutableStateOf(false) }
    var playlistActionError by remember { mutableStateOf<String?>(null) }
    val sectionTitle = when {
        section == "subscriptions" -> "Subscriptions"
        section == "history" -> "Watch history"
        section == "bookmarks" -> "Playlists"
        section == "downloads" -> "Downloads"
        section == "feed" -> "Your feed"
        section.startsWith("playlist:") -> "Playlist"
        else -> "Library"
    }
    BackHandler(enabled = true, onBack = onBack)

    LaunchedEffect(section, refreshPlaylists) {
        loading = true
        error = null
        try {
            entries = withContext(Dispatchers.IO) {
                val db = NewPipeDatabase.getInstance(context)
                when {
                    section == "subscriptions" -> db.subscriptionDAO().getAll().firstOrError().blockingGet().map {
                        LibraryEntry(
                            title = it.name.orEmpty(),
                            subtitle = "Channel subscription",
                            thumbnailUrl = it.avatarUrl,
                            url = it.url,
                            serviceId = it.serviceId
                        )
                    }
                    section == "history" -> {
                        val remoteHistory = db.streamHistoryDAO().getHistory()
                            .firstOrError().blockingGet().map { record ->
                                val item = record.toStreamInfoItem()
                                LibraryEntry(
                                    title = item.name,
                                    subtitle = item.uploaderName.orEmpty(),
                                    thumbnailUrl = item.thumbnailUrl,
                                    url = item.url,
                                    serviceId = item.serviceId
                                )
                            }
                        val localHistory = DeviceMediaHistoryStore.read(context).map { record ->
                            LibraryEntry(
                                title = record.title,
                                subtitle = if (record.subtitle.isBlank()) {
                                    if (record.isVideo) "Local video" else "Local audio"
                                } else record.subtitle,
                                thumbnailUrl = null,
                                url = record.uri,
                                localDeviceMedia = true,
                                localIsVideo = record.isVideo
                            )
                        }
                        localHistory + remoteHistory
                    }
                    section == "bookmarks" -> db.playlistStreamDAO().getPlaylistMetadata()
                        .firstOrError().blockingGet()
                        .filterNot { it.name.equals(MuzikPlaylistRepository.FAVORITES_NAME, ignoreCase = true) }
                        .map {
                            LibraryEntry(
                                title = it.name,
                                subtitle = "${it.streamCount} saved items",
                                thumbnailUrl = it.thumbnailUrl,
                                playlistId = it.uid
                            )
                        }
                    section == "feed" -> db.feedDAO().getLiveOrNotPlayedStreams().blockingGet().orEmpty().map {
                        val item = it.stream.toStreamInfoItem()
                        LibraryEntry(
                            title = item.name,
                            subtitle = item.uploaderName.orEmpty(),
                            thumbnailUrl = item.thumbnailUrl,
                            url = item.url,
                            serviceId = item.serviceId
                        )
                    }
                    section.startsWith("playlist:") -> {
                        val playlistId = section.substringAfter(":").toLongOrNull()
                            ?: throw IllegalArgumentException("Invalid playlist")
                        db.playlistStreamDAO().getOrderedStreamsOf(playlistId).firstOrError().blockingGet().map {
                            val item = it.toStreamInfoItem()
                            LibraryEntry(
                                title = item.name,
                                subtitle = item.uploaderName.orEmpty(),
                                thumbnailUrl = item.thumbnailUrl,
                                url = item.url,
                                serviceId = item.serviceId
                            )
                        }
                    }
                    else -> emptyList()
                }
            }
            if (entries.isEmpty()) {
                error = when (section) {
                    "subscriptions" -> "Your subscribed channels will appear here."
                    "history" -> "Watched videos will appear here."
                    "bookmarks" -> "Your saved playlists will appear here."
                    "feed" -> "New uploads from your subscriptions will appear here."
                    else -> "This playlist has no saved videos yet."
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = userFacingError(context, t, R.string.muzik_detail_load_error)
        } finally {
            loading = false
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(sectionTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${entries.size} items", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (section == "bookmarks") {
                Button(
                    onClick = {
                        createPlaylistName = ""
                        playlistActionError = null
                        showCreatePlaylist = true
                    },
                    enabled = !savingPlaylist
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" New")
                }
            }
        }
        if (playlistActionError != null) {
            Text(playlistActionError.orEmpty(), modifier = Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error)
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (error != null && !loading) {
            Text(error!!, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            items(entries, key = { it.url ?: "playlist:${it.playlistId}" }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        when {
                            item.localDeviceMedia && item.url != null -> onOpenDeviceMedia(
                                DeviceMediaItem(
                                    uri = android.net.Uri.parse(item.url),
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    durationMs = 0L,
                                    sizeBytes = 0L,
                                    dateAddedSeconds = 0L,
                                    isVideo = item.localIsVideo
                                )
                            )
                            item.url != null -> onOpenUrl(item.url)
                            item.playlistId != null -> onOpenPlaylist(item.playlistId)
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            imageLoader = imageLoader,
                            contentDescription = item.title,
                            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(item.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        if (section == "bookmarks" && item.playlistId != null) {
                            IconButton(
                                onClick = {
                                    renamePlaylistId = item.playlistId
                                    renamePlaylistName = item.title
                                    playlistActionError = null
                                },
                                enabled = !savingPlaylist
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Rename playlist")
                            }
                            IconButton(
                                onClick = {
                                    deletePlaylistId = item.playlistId
                                    playlistActionError = null
                                },
                                enabled = !savingPlaylist
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete playlist", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { if (!savingPlaylist) showCreatePlaylist = false },
            title = { Text("Create playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = createPlaylistName,
                    onValueChange = { createPlaylistName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!savingPlaylist && createPlaylistName.isNotBlank()) {
                            savingPlaylist = true
                            playlistActionError = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        MuzikPlaylistRepository.createPlaylist(context, createPlaylistName)
                                    }
                                    createPlaylistName = ""
                                    showCreatePlaylist = false
                                    refreshPlaylists += 1
                                } catch (failure: Throwable) {
                                    playlistActionError = failure.localizedMessage ?: "Could not create playlist."
                                } finally {
                                    savingPlaylist = false
                                }
                            }
                        }
                    },
                    enabled = !savingPlaylist && createPlaylistName.isNotBlank()
                ) { Text(if (savingPlaylist) "Saving…" else "Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }, enabled = !savingPlaylist) { Text("Cancel") }
            }
        )
    }

    val editingId = renamePlaylistId
    if (editingId != null) {
        AlertDialog(
            onDismissRequest = { if (!savingPlaylist) renamePlaylistId = null },
            title = { Text("Rename playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renamePlaylistName,
                    onValueChange = { renamePlaylistName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!savingPlaylist && renamePlaylistName.isNotBlank()) {
                            savingPlaylist = true
                            playlistActionError = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        MuzikPlaylistRepository.renamePlaylist(context, editingId, renamePlaylistName)
                                    }
                                    renamePlaylistId = null
                                    refreshPlaylists += 1
                                } catch (failure: Throwable) {
                                    playlistActionError = failure.localizedMessage ?: "Could not rename playlist."
                                } finally {
                                    savingPlaylist = false
                                }
                            }
                        }
                    },
                    enabled = !savingPlaylist && renamePlaylistName.isNotBlank()
                ) { Text(if (savingPlaylist) "Saving…" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamePlaylistId = null }, enabled = !savingPlaylist) { Text("Cancel") }
            }
        )
    }

    val deletingId = deletePlaylistId
    if (deletingId != null) {
        AlertDialog(
            onDismissRequest = { if (!savingPlaylist) deletePlaylistId = null },
            title = { Text("Delete playlist?", fontWeight = FontWeight.Bold) },
            text = { Text("This removes the playlist and its saved entries. The original streams and watch history are not deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        if (!savingPlaylist) {
                            savingPlaylist = true
                            playlistActionError = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        MuzikPlaylistRepository.deletePlaylist(context, deletingId)
                                    }
                                    deletePlaylistId = null
                                    refreshPlaylists += 1
                                } catch (failure: Throwable) {
                                    playlistActionError = failure.localizedMessage ?: "Could not delete playlist."
                                } finally {
                                    savingPlaylist = false
                                }
                            }
                        }
                    },
                    enabled = !savingPlaylist
                ) { Text(if (savingPlaylist) "Deleting…" else "Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletePlaylistId = null }, enabled = !savingPlaylist) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DownloadsPage(
    modifier: Modifier,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var binder by remember { mutableStateOf<DownloadManagerService.DownloadManagerBinder?>(null) }
    var rows by remember { mutableStateOf<List<DownloadMissionRow>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var connectionError by remember { mutableStateOf<String?>(null) }

    val serviceConnection = remember(context) {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binder = service as? DownloadManagerService.DownloadManagerBinder
                connectionError = if (binder == null) {
                    "The download manager could not connect."
                } else {
                    null
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                binder = null
                connectionError = "The download manager disconnected."
            }
        }
    }

    DisposableEffect(context, serviceConnection) {
        val serviceIntent = Intent(context, DownloadManagerService::class.java)
        runCatching { context.startService(serviceIntent) }
        val bound = runCatching {
            context.bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) connectionError = "Could not connect to the download service."
        onDispose {
            if (bound) {
                runCatching { context.unbindService(serviceConnection) }
            }
        }
    }

    LaunchedEffect(binder) {
        loading = binder == null
        while (currentCoroutineContext().isActive) {
            val currentBinder = binder
            if (currentBinder != null) {
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        currentBinder.downloadManager.missionsSnapshot
                    }
                    rows = snapshot.mapIndexed { index, mission ->
                        val storageName = runCatching { mission.storage?.name }.getOrNull().orEmpty()
                        val title = storageName.ifBlank {
                            mission.source?.substringBefore("?")?.substringAfterLast("/")?.ifBlank {
                                "Download"
                            } ?: "Download"
                        }
                        val isFinished = mission is FinishedMission
                        val download = mission as? DownloadMission
                        val total = if (download != null) {
                            runCatching { download.getLength() }.getOrDefault(mission.length)
                                .coerceAtLeast(0L)
                        } else {
                            mission.length.coerceAtLeast(0L)
                        }
                        val done = if (download != null) {
                            download.done.coerceAtLeast(0L)
                        } else {
                            runCatching { mission.storage?.length() }.getOrNull()?.coerceAtLeast(0L) ?: 0L
                        }
                        DownloadMissionRow(
                            key = "${mission.timestamp}_${index}_$title",
                            mission = mission,
                            title = title,
                            downloadedBytes = done,
                            totalBytes = total,
                            isFinished = isFinished,
                            isRunning = download?.running == true,
                            isEnqueued = download?.enqueued == true,
                            errorCode = download?.errCode ?: DownloadMission.ERROR_NOTHING
                        )
                    }
                    val activeMission = rows.firstOrNull { it.isRunning || it.isEnqueued }
                    MuzikDownloadBridge.publish(
                        activeMission?.let { active ->
                            val percent = if (active.totalBytes > 0L) {
                                ((active.downloadedBytes * 100L) / active.totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            MuzikDownloadSnapshot(
                                title = active.title,
                                downloadedBytes = active.downloadedBytes,
                                totalBytes = active.totalBytes,
                                progressPercent = percent,
                                isRunning = active.isRunning,
                                isQueued = active.isEnqueued
                            )
                        }
                    )
                    connectionError = null
                    loading = false
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (t: Throwable) {
                    connectionError = userFacingError(context, t, R.string.muzik_detail_load_error)
                    loading = false
                }
            }
            delay(900)
        }
    }

    BackHandler(enabled = true, onBack = onBack)
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text("Downloads", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${rows.size} files · transfer engine connected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { loading = true }) {
                Icon(Icons.Default.Download, contentDescription = "Refresh downloads")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (connectionError != null && rows.isEmpty()) {
            Text(
                connectionError!!,
                modifier = Modifier.padding(18.dp),
                color = MaterialTheme.colorScheme.error
            )
        } else if (rows.isEmpty() && !loading) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No downloads yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Downloads from videos will appear here, with live progress and controls.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(rows, key = { it.key }) { row ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    if (row.isFinished) Icons.Default.VideoLibrary else Icons.Default.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(row.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val status = when {
                                        row.isFinished -> "Completed"
                                        row.isRunning -> "Downloading"
                                        row.isEnqueued -> "Queued"
                                        row.errorCode != DownloadMission.ERROR_NOTHING -> "Needs attention · error ${row.errorCode}"
                                        else -> "Paused"
                                    }
                                    Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                                if (!row.isFinished && row.mission is DownloadMission) {
                                    IconButton(onClick = {
                                        val manager = binder?.downloadManager ?: return@IconButton
                                        val download = row.mission
                                        scope.launch(Dispatchers.IO) {
                                            if (row.isRunning) manager.pauseMission(download)
                                            else manager.resumeMission(download)
                                        }
                                    }) {
                                        Icon(
                                            if (row.isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (row.isRunning) "Pause download" else "Resume download"
                                        )
                                    }
                                }
                                IconButton(onClick = {
                                    val manager = binder?.downloadManager ?: return@IconButton
                                    scope.launch(Dispatchers.IO) { manager.deleteMission(row.mission) }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete download", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            val progress = if (row.totalBytes > 0L) {
                                (row.downloadedBytes.toFloat() / row.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            if (!row.isFinished) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(formatBytes(row.downloadedBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    if (row.isFinished) "Saved" else if (row.totalBytes > 0L) formatBytes(row.totalBytes) else "Size unknown",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = "B"
    for (candidate in units) {
        value /= 1024.0
        unit = candidate
        if (value < 1024.0) break
    }
    return "%.1f %s".format(value, unit)
}

@Composable
private fun NowPlayingPage(
    modifier: Modifier,
    player: Player?,
    snapshot: PlayerSnapshot?,
    imageLoader: ImageLoader,
    isFullscreen: Boolean,
    isPictureInPicture: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findMuzikActivity() }
    var seekFraction by remember(player) { mutableStateOf<Float?>(null) }
    var speedMenuExpanded by remember(player) { mutableStateOf(false) }
    var fullscreenSpeedMenuExpanded by remember(player) { mutableStateOf(false) }
    var sleepMenuExpanded by remember(player) { mutableStateOf(false) }
    var zoomMode by remember(player) { mutableStateOf(false) }
    var fullscreenControlsVisible by remember(player) { mutableStateOf(true) }
    var screenLocked by remember(player) { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (isFullscreen) {
            onFullscreenChange(false)
            fullscreenControlsVisible = true
            screenLocked = false
        } else {
            onBack()
        }
    }

    val currentVideoSize = player?.currentVideoSize
    val videoWidth = snapshot?.videoWidth?.takeIf { it > 0 } ?: currentVideoSize?.width ?: 0
    val videoHeight = snapshot?.videoHeight?.takeIf { it > 0 } ?: currentVideoSize?.height ?: 0
    val pixelRatio = snapshot?.pixelWidthHeightRatio
        ?.takeIf { it.isFinite() && it > 0f }
        ?: currentVideoSize?.pixelWidthHeightRatio?.takeIf { it.isFinite() && it > 0f }
        ?: 1f
    val videoAspectRatio = snapshot?.videoAspectRatio?.takeIf { it.isFinite() && it > 0f }
        ?: if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() * pixelRatio) / videoHeight.toFloat()
        } else {
            16f / 9f
        }
    val isPortraitVideo = if (videoWidth > 0 && videoHeight > 0) {
        videoAspectRatio < 1f
    } else {
        snapshot?.isPortraitVideo ?: false
    }

    LaunchedEffect(activity, isFullscreen, isPortraitVideo) {
        activity?.requestedOrientation = when {
            !isFullscreen -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            isPortraitVideo -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(isFullscreen, snapshot?.isPlaying, fullscreenControlsVisible, screenLocked) {
        if (isFullscreen && snapshot?.isPlaying == true
            && fullscreenControlsVisible && !screenLocked
        ) {
            delay(3_000)
            fullscreenControlsVisible = false
        }
    }

    if (player == null) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(Modifier.size(30.dp))
            Text("Connecting to the video player…", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text("The video surface will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onBack) { Text("Back to Discover") }
        }
    } else {
        val metadata = player.currentMetadata
        val title = snapshot?.title ?: metadata?.title?.takeIf { it.isNotBlank() } ?: "Loading video…"
        val uploader = snapshot?.uploader ?: metadata?.uploader.orEmpty()
        val durationMs = (snapshot?.duration?.toLong() ?: player.duration).coerceAtLeast(0L)
        val positionMs = (snapshot?.currentProgress?.toLong() ?: player.currentPosition)
            .coerceIn(0L, durationMs.coerceAtLeast(0L))
        val isPlaying = snapshot?.isPlaying ?: player.isPlaying
        val currentFraction = seekFraction ?: if (durationMs > 0L) {
            positionMs.toFloat() / durationMs.toFloat()
        } else 0f

        val pipAction = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ratio = videoAspectRatio.coerceIn(1f / 2.39f, 2.39f)
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
                    .build()
                activity?.enterPictureInPictureMode(params)
                    ?: Toast.makeText(context, "Picture-in-picture is unavailable.", Toast.LENGTH_SHORT).show()
            }
        }
        val finishSeek: (Float) -> Unit = { fraction ->
            if (durationMs > 0L) {
                player.seekTo((fraction.coerceIn(0f, 1f) * durationMs).toLong())
            }
            seekFraction = null
        }

        if (isFullscreen) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(player, screenLocked) {
                        detectTapGestures(
                            onTap = {
                                if (!screenLocked) fullscreenControlsVisible = !fullscreenControlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (offset.x < size.width / 2f) player.fastRewind()
                                else player.fastForward()
                                fullscreenControlsVisible = true
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                TextureVideoSurface(
                    player = player, aspectRatio = videoAspectRatio,
                    zoomMode = zoomMode, modifier = Modifier.fillMaxSize()
                )

                if (!isPictureInPicture && fullscreenControlsVisible) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                                ))
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = {
                                onFullscreenChange(false)
                                fullscreenControlsVisible = true
                                screenLocked = false
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Exit fullscreen", tint = Color.White)
                            }
                            Text(title, modifier = Modifier.weight(1f), color = Color.White,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(if (zoomMode) "Zoom" else "Fit", color = Color.White,
                                modifier = Modifier.clickable { zoomMode = !zoomMode }
                                    .padding(horizontal = 8.dp, vertical = 10.dp))
                            Box {
                                Text("Speed", color = Color.White,
                                    modifier = Modifier.clickable { fullscreenSpeedMenuExpanded = true }
                                        .padding(horizontal = 8.dp, vertical = 10.dp))
                                DropdownMenu(expanded = fullscreenSpeedMenuExpanded,
                                    onDismissRequest = { fullscreenSpeedMenuExpanded = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                        DropdownMenuItem(
                                            text = { Text("${speed}×") },
                                            onClick = {
                                                player.setPlaybackSpeed(speed)
                                                fullscreenSpeedMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                            Text(if (screenLocked) "Unlock" else "Lock", color = Color.White,
                                modifier = Modifier.clickable { screenLocked = !screenLocked }
                                    .padding(horizontal = 8.dp, vertical = 10.dp))
                        }

                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.30f)),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("−10s", color = Color.White,
                                modifier = Modifier.clickable { player.fastRewind() }.padding(14.dp))
                            IconButton(onClick = { player.playPause() }, modifier = Modifier.size(60.dp)) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                            Text("+10s", color = Color.White,
                                modifier = Modifier.clickable { player.fastForward() }.padding(14.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .background(Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                ))
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            MuzikSeekBar(
                                progress = currentFraction, enabled = durationMs > 0L,
                                fullscreen = true,
                                onValueChange = { seekFraction = it },
                                onValueChangeFinished = finishSeek
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTime((currentFraction * durationMs / 1000f).toLong()),
                                    color = Color.White, style = MaterialTheme.typography.labelSmall)
                                Text(formatTime(durationMs / 1000L),
                                    color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    Text("PiP", color = Color.White,
                                        modifier = Modifier.clickable { pipAction() }
                                            .padding(vertical = 8.dp, horizontal = 10.dp))
                                } else Spacer(Modifier.size(1.dp))
                                Text("Exit fullscreen", color = Color.White,
                                    modifier = Modifier.clickable {
                                        onFullscreenChange(false)
                                        fullscreenControlsVisible = true
                                        screenLocked = false
                                    }.padding(vertical = 8.dp, horizontal = 10.dp))
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!isPictureInPicture) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Now Playing", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold)
                            Text("Muzik video player", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Box(
                    modifier = (if (isPortraitVideo) {
                        Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 380.dp)
                    } else {
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    }).clip(RoundedCornerShape(18.dp)).background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    TextureVideoSurface(player, videoAspectRatio, zoomMode, Modifier.fillMaxSize())
                    if (!isPictureInPicture) {
                        IconButton(
                            onClick = { onFullscreenChange(true); fullscreenControlsVisible = true },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        ) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Enter fullscreen",
                                tint = Color.White)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            Text("PiP", color = Color.White,
                                modifier = Modifier.align(Alignment.TopStart).padding(14.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .clickable { pipAction() }.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }

                if (!isPictureInPicture) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(uploader, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            OutlinedButton(onClick = { speedMenuExpanded = true }) {
                                Text("Speed · ${"%.2f".format(player.playbackSpeed)}×")
                            }
                            DropdownMenu(expanded = speedMenuExpanded,
                                onDismissRequest = { speedMenuExpanded = false }) {
                                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                    DropdownMenuItem(text = { Text("${speed}×") }, onClick = {
                                        player.setPlaybackSpeed(speed)
                                        speedMenuExpanded = false
                                    })
                                }
                            }
                        }
                        Box {
                            OutlinedButton(onClick = { sleepMenuExpanded = true }) { Text("Sleep timer") }
                            DropdownMenu(expanded = sleepMenuExpanded,
                                onDismissRequest = { sleepMenuExpanded = false }) {
                                DropdownMenuItem(text = { Text("Off") }, onClick = {
                                    context.startService(Intent(context, SleepTimerService::class.java)
                                        .setAction(SleepTimerService.ACTION_STOP_TIMER))
                                    sleepMenuExpanded = false
                                })
                                listOf(15, 30, 45, 60).forEach { minutes ->
                                    DropdownMenuItem(text = { Text("${minutes} minutes") }, onClick = {
                                        val timerIntent = Intent(context, SleepTimerService::class.java)
                                            .setAction(SleepTimerService.ACTION_START_TIMER)
                                            .putExtra("timeInMillis", minutes * 60_000)
                                        ContextCompat.startForegroundService(context, timerIntent)
                                        sleepMenuExpanded = false
                                    })
                                }
                            }
                        }
                        Text(if (zoomMode) "Zoom" else "Fit", color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { zoomMode = !zoomMode }
                                .padding(horizontal = 8.dp, vertical = 12.dp))
                    }

                    MuzikSeekBar(progress = currentFraction, enabled = durationMs > 0L,
                        fullscreen = false, onValueChange = { seekFraction = it },
                        onValueChangeFinished = finishSeek)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime((currentFraction * durationMs / 1000f).toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatTime(durationMs / 1000L), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { player.fastRewind() }) { Text("−10") }
                        IconButton(onClick = { player.playPrevious() }) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                        }
                        androidx.compose.material3.FilledIconButton(onClick = { player.playPause() },
                            modifier = Modifier.size(62.dp)) {
                            Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = { player.playNext() }) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next")
                        }
                        IconButton(onClick = { player.fastForward() }) { Text("+10") }
                    }

                    LyricsPanel(trackName = title, artistName = uploader, positionMs = positionMs,
                        durationMs = durationMs, onSeek = { timestamp -> player.seekTo(timestamp) })

                    val queueItems = player.playQueue?.streams.orEmpty()
                    if (queueItems.isNotEmpty()) {
                        Text("Up next · " + queueItems.size + " items",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(queueItems, key = { it.uuid }) { item ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = item.thumbnailUrl, imageLoader = imageLoader,
                                        contentDescription = null,
                                        modifier = Modifier.size(54.dp).clip(RoundedCornerShape(9.dp)))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Medium)
                                        Text(item.uploader, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextureVideoSurface(
    player: Player,
    aspectRatio: Float,
    zoomMode: Boolean,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier.clipToBounds().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val ratio = aspectRatio.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        val containerAspect = maxWidth.value.coerceAtLeast(1f) / maxHeight.value.coerceAtLeast(1f)
        val fitWidth = if (containerAspect > ratio) maxHeight * ratio else maxWidth
        val fitHeight = if (containerAspect > ratio) maxHeight else maxWidth / ratio
        val cropWidth = if (containerAspect < ratio) maxHeight * ratio else maxWidth
        val cropHeight = if (containerAspect < ratio) maxHeight else maxWidth / ratio
        val viewWidth = if (zoomMode) cropWidth else fitWidth
        val viewHeight = if (zoomMode) cropHeight else fitHeight

        key(player) {
            AndroidView(
                modifier = Modifier.width(viewWidth).height(viewHeight),
                factory = { viewContext -> TextureView(viewContext).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                } },
                update = { texture -> player.attachComposeTextureView(texture) },
                onRelease = { texture -> player.detachComposeTextureView(texture) }
            )
        }
    }
}

@Composable
private fun MuzikSeekBar(
    progress: Float,
    enabled: Boolean,
    fullscreen: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit
) {
    val active = if (fullscreen) Color.White else MaterialTheme.colorScheme.primary
    val inactive = if (fullscreen) Color.White.copy(alpha = 0.26f)
        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Canvas(
        modifier = Modifier.fillMaxWidth().height(26.dp)
            .pointerInput(enabled) {
                val width = size.width.toFloat().coerceAtLeast(1f)
                detectTapGestures { offset ->
                    if (enabled) {
                        val v = (offset.x / width).coerceIn(0f, 1f)
                        onValueChange(v)
                        onValueChangeFinished(v)
                    }
                }
            }
            .pointerInput(enabled) {
                val width = size.width.toFloat().coerceAtLeast(1f)
                var latest = progress.coerceIn(0f, 1f)
                detectDragGestures(
                    onDragStart = { offset ->
                        latest = (offset.x / width).coerceIn(0f, 1f)
                        if (enabled) onValueChange(latest)
                    },
                    onDragEnd = { if (enabled) onValueChangeFinished(latest) }
                ) { change, _ ->
                    if (enabled) {
                        change.consume()
                        latest = (change.position.x / width).coerceIn(0f, 1f)
                        onValueChange(latest)
                    }
                }
            }
    ) {
        val inset = 6.dp.toPx()
        val y = size.height / 2f
        val end = (size.width - inset).coerceAtLeast(inset)
        val fraction = progress.coerceIn(0f, 1f)
        val x = inset + (end - inset) * fraction
        drawLine(inactive, Offset(inset, y), Offset(end, y), 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(active, Offset(inset, y), Offset(x, y),
            if (fullscreen) 3.dp.toPx() else 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(active, 6.dp.toPx(), Offset(x, y))
    }
}

@Composable
private fun LyricsPanel(
    trackName: String,
    artistName: String,
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit
) {
    var lines by remember(trackName, artistName) {
        mutableStateOf<List<SyncedLyricLine>>(emptyList())
    }
    var loading by remember(trackName, artistName) { mutableStateOf(false) }
    var error by remember(trackName, artistName) { mutableStateOf<String?>(null) }

    LaunchedEffect(trackName, artistName) {
        if (trackName.isBlank() || trackName == "Loading video…") return@LaunchedEffect
        loading = true
        error = null
        try {
            lines = withContext(Dispatchers.IO) {
                LyricsEngine.fetch(trackName, artistName, durationMs)
            }
        } catch (failure: Throwable) {
            error = failure.localizedMessage ?: "Synced lyrics could not be loaded."
            lines = emptyList()
        } finally {
            loading = false
        }
    }

    val activeIndex = lines.indexOfLast { it.timestampMs <= positionMs }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Synced lyrics", fontWeight = FontWeight.Bold)
                    Text(
                        "LRCLIB · tap a line to seek",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            when {
                loading && lines.isEmpty() -> Text(
                    "Looking for synced lyrics…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                lines.isEmpty() -> Text(
                    error ?: "No synced lyrics are available for this track.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 176.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(lines.size) { index ->
                        val line = lines[index]
                        TextButton(
                            onClick = { onSeek(line.timestampMs) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                line.text,
                                modifier = Modifier.fillMaxWidth(),
                                color = if (index == activeIndex) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (index == activeIndex) FontWeight.ExtraBold else FontWeight.Normal,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryAction(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f)
                    )
                ),
                RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xF7FFFFFF)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}



