package org.schabi.newpipe

import android.app.Activity
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import androidx.compose.material.icons.filled.Mic
import android.content.Context
import android.content.Intent
import android.util.Log
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.activity.compose.BackHandler
import androidx.preference.PreferenceManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import org.schabi.newpipe.player.Player
import org.schabi.newpipe.player.PlayerService
import org.schabi.newpipe.player.helper.ReadOnlyPlayerServiceObserver
import org.schabi.newpipe.player.playqueue.SinglePlayQueue
import org.schabi.newpipe.settings.SettingsActivity
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.PermissionChecker
import org.schabi.newpipe.util.ThemeHelper

private enum class MuzikTab { HOME, SEARCH, DETAIL, LIBRARY, SETTINGS }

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

private data class PlayerSnapshot(
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val isPlaying: Boolean,
    val currentProgress: Int,
    val duration: Int
)

class MuzikMainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_OPEN_URL = "com.muzikqi.pro.OPEN_URL"
        const val EXTRA_SEARCH_QUERY = "com.muzikqi.pro.SEARCH_QUERY"
        const val EXTRA_SERVICE_ID = "com.muzikqi.pro.SERVICE_ID"
        const val EXTRA_AUTO_PLAY = "com.muzikqi.pro.AUTO_PLAY"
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
        setContent {
            MuzikTheme {
                MuzikApplication()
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
private fun MuzikTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Color(0xFF6558D3),
        onPrimary = Color.White,
        secondary = Color(0xFF159C83),
        onSecondary = Color.White,
        tertiary = Color(0xFFE27D9A),
        background = Color(0xFFF7F7FC),
        onBackground = Color(0xFF172038),
        surface = Color.White,
        onSurface = Color(0xFF172038),
        surfaceVariant = Color(0xFFF0EFF8),
        onSurfaceVariant = Color(0xFF717B91),
        outline = Color(0xFFE1E3EE),
        error = Color(0xFFD9576C)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun MuzikApplication() {
    val context = LocalContext.current
    val launcherActivity = context as? MuzikMainActivity
    val incomingUrl = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_OPEN_URL).orEmpty() }
    val incomingQuery = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_SEARCH_QUERY).orEmpty() }
    val incomingAutoPlay = remember { launcherActivity?.intent?.getBooleanExtra(MuzikMainActivity.EXTRA_AUTO_PLAY, false) ?: false }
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
    var playerSnapshot by remember { mutableStateOf<PlayerSnapshot?>(null) }
    var detailUrl by rememberSaveable { mutableStateOf(incomingUrl) }
    var detailReturnTab by rememberSaveable { mutableStateOf(MuzikTab.HOME) }
    var tab by rememberSaveable {
        mutableStateOf(
            when {
                incomingUrl.isNotBlank() -> MuzikTab.DETAIL
                incomingQuery.isNotBlank() -> MuzikTab.SEARCH
                else -> MuzikTab.HOME
            }
        )
    }
    var serviceId by rememberSaveable {
        mutableStateOf(
            launcherActivity?.intent?.getIntExtra(
                MuzikMainActivity.EXTRA_SERVICE_ID,
                ServiceList.YouTube.serviceId
            ) ?: ServiceList.YouTube.serviceId
        )
    }
    var pendingQuery by rememberSaveable { mutableStateOf(incomingQuery) }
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

    // Keep a passive binding for the lifetime of this shell. The process lifecycle, rather
    // than Activity.onPause(), decides when playback must stop: opening another Activity inside
    // Muzik must not look like leaving the app, while switching to Instagram or Home must.
    val processLifecycle = remember { ProcessLifecycleOwner.get().lifecycle }
    val latestObservedPlayer = rememberUpdatedState(observedPlayer)
    DisposableEffect(playerObserver, processLifecycle) {
        val processObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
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
            playerSnapshot = null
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
                playerSnapshot = null
            } else {
                val metadata = player.currentMetadata
                val snapshot: PlayerSnapshot? =
                    if (metadata != null
                        && metadata.title.isNotBlank()
                        && metadata.title != "Placeholder") {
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
                                .toInt()
                        )
                    } else {
                        null
                    }
                playerSnapshot = snapshot
            }
            delay(500)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            playerSnapshot?.let { snapshot ->
                PlayerMiniBar(
                    snapshot = snapshot,
                    imageLoader = imageLoader,
                    onExpand = { openLegacy(context, "player") },
                    onToggle = { observedPlayer?.playPause() },
                    onNext = { observedPlayer?.playNext() }
                )
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color.White,
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = tab == MuzikTab.HOME
                        || (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.HOME),
                    onClick = { tab = MuzikTab.HOME },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text(stringResource(R.string.muzik_nav_home)) }
                )
                NavigationBarItem(
                    selected = tab == MuzikTab.SEARCH
                        || (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.SEARCH),
                    onClick = { tab = MuzikTab.SEARCH },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.search)) }
                )
                NavigationBarItem(
                    selected = tab == MuzikTab.LIBRARY,
                    onClick = { tab = MuzikTab.LIBRARY },
                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
                    label = { Text(stringResource(R.string.muzik_nav_library)) }
                )
                NavigationBarItem(
                    selected = tab == MuzikTab.SETTINGS,
                    onClick = {
                        pauseVideoPlayback(observedPlayer)
                        tab = MuzikTab.SETTINGS
                    },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings)) }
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
                onServiceChanged = { serviceId = it },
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
                }
            )
            MuzikTab.LIBRARY -> LibraryPage(Modifier.padding(padding))
            MuzikTab.SETTINGS -> SettingsPage(Modifier.padding(padding))
        }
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
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F7FF)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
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
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val detailScope = rememberCoroutineScope()
    var detail by remember(url) { mutableStateOf<ExternalDetailData?>(null) }
    var loading by remember(url) { mutableStateOf(false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var retryGeneration by remember(url) { mutableStateOf(0) }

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
                NavigationHelper.playOnMainPlayer(
                    context,
                    SinglePlayQueue(loaded.playableStream!!),
                    false
                )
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
                AsyncImage(
                    model = detailItem.thumbnailUrl,
                    imageLoader = imageLoader,
                    contentDescription = detailItem.title,
                    modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp)),
                    contentScale = ContentScale.Crop
                )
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
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            NavigationHelper.playOnMainPlayer(
                                context,
                                SinglePlayQueue(detailItem.playableStream),
                                false
                            )
                        }
                    ) {
                        Text(stringResource(R.string.muzik_play_now))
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
                        NavigationHelper.playOnMainPlayer(
                            context,
                            SinglePlayQueue(streamItem),
                            false
                        )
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
}

@Composable
private fun HomePage(
    modifier: Modifier,
    imageLoader: ImageLoader,
    homeState: HomeScreenState,
    serviceId: Int,
    onServiceChanged: (Int) -> Unit,
    onSearch: (Int, String) -> Unit,
    onOpenDetail: (String) -> Unit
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
                    val selected = if (currentFeed.serviceId == ServiceList.BiliBili.serviceId) {
                        ServiceList.BiliBili
                    } else {
                        ServiceList.YouTube
                    }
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
                val selected = if (serviceId == ServiceList.BiliBili.serviceId) {
                    ServiceList.BiliBili
                } else {
                    ServiceList.YouTube
                }
                val extractor = selected.kioskList.defaultKioskExtractor
                    ?: throw IllegalStateException(context.getString(R.string.muzik_home_no_feed))
                extractor.fetchPage()
                val info = KioskInfo.getInfo(extractor)
                DiscoverFeed(
                    title = extractor.name,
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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 164.dp),
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("✦", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(R.string.muzik_home_discover),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text("✧", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    "A calmer way to discover videos",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(
                value = quickQuery,
                onValueChange = { quickQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.muzik_home_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (quickQuery.isNotBlank()) {
                            IconButton(onClick = { quickQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                        IconButton(onClick = { submitQuickSearch() }, enabled = quickQuery.isNotBlank()) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitQuickSearch() })
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = serviceId == ServiceList.YouTube.serviceId,
                    onClick = { onServiceChanged(ServiceList.YouTube.serviceId) },
                    label = { Text("YouTube") }
                )
                FilterChip(
                    selected = serviceId == ServiceList.BiliBili.serviceId,
                    onClick = { onServiceChanged(ServiceList.BiliBili.serviceId) },
                    label = { Text("Bilibili") }
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            feed?.title ?: stringResource(R.string.muzik_home_featured),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Fresh picks from your selected platform",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
                if (feedError != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(feedError!!, color = MaterialTheme.colorScheme.onErrorContainer)
                            Button(
                                onClick = {
                                    if (feed?.nextPage != null) loadMoreFeed() else retryGeneration += 1
                                },
                                enabled = !loading && !loadingMore
                            ) { Text(stringResource(R.string.retry)) }
                        }
                    }
                } else if (loading) {
                    Text(
                        stringResource(R.string.muzik_home_loading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        gridItems(feed?.items.orEmpty(), key = { it.url }) { item ->
            StreamResultCard(item = item, imageLoader = imageLoader, onClick = { onOpenDetail(item.url) })
        }
        if (feed?.nextPage != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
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

@Composable
private fun SearchPage(
    modifier: Modifier,
    imageLoader: ImageLoader,
    searchState: SearchScreenState,
    serviceId: Int,
    onServiceChanged: (Int) -> Unit,
    initialQuery: String,
    onQueryConsumed: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var recentSearches by rememberSaveable {
        mutableStateOf(preferences.getStringSet("muzik_recent_searches", emptySet()).orEmpty().toList())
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
        if (serviceId == -2) {
            val url = "https://www.tiktok.com/search?q=" + android.net.Uri.encode(term)
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                .onFailure { error = "Could not open TikTok search. Check that a browser is installed." }
            return
        }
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
                        val services = listOf(ServiceList.YouTube, ServiceList.BiliBili, ServiceList.NicoNico)
                        val serviceResults = coroutineScope {
                            services.map { selected ->
                                async {
                                    try {
                                        val searchHandler = selected.searchQHFactory.fromQuery(term)
                                        SearchInfo.getInfo(selected, searchHandler).relatedItems
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (_: Throwable) {
                                        emptyList()
                                    }
                                }
                            }.awaitAll()
                        }
                        LoadedSearch(null, serviceResults.flatten(), null)
                    } else {
                        val selected = when (searchServiceId) {
                            ServiceList.BiliBili.serviceId -> ServiceList.BiliBili
                            ServiceList.NicoNico.serviceId -> ServiceList.NicoNico
                            else -> ServiceList.YouTube
                        }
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
                    error = userFacingError(context, t, R.string.muzik_search_error)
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
                val pageService = when (pageServiceId) {
                    ServiceList.BiliBili.serviceId -> ServiceList.BiliBili
                    ServiceList.NicoNico.serviceId -> ServiceList.NicoNico
                    else -> ServiceList.YouTube
                }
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

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = serviceId == -1, onClick = { onServiceChanged(-1) }, label = { Text("All") })
            FilterChip(selected = serviceId == ServiceList.YouTube.serviceId, onClick = { onServiceChanged(ServiceList.YouTube.serviceId) }, label = { Text("YouTube") })
            FilterChip(selected = serviceId == ServiceList.BiliBili.serviceId, onClick = { onServiceChanged(ServiceList.BiliBili.serviceId) }, label = { Text("Bilibili") })
            FilterChip(selected = serviceId == ServiceList.NicoNico.serviceId, onClick = { onServiceChanged(ServiceList.NicoNico.serviceId) }, label = { Text("NicoNico") })
            FilterChip(selected = serviceId == -2, onClick = { onServiceChanged(-2) }, label = { Text("TikTok · Web") })
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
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
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Results for “$query”", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                gridItems(visibleResults, key = { it.url }) { item ->
                    SearchResultItemCard(item = item, imageLoader = imageLoader, onClick = {
                        if (
                            item.infoType == InfoItem.InfoType.STREAM
                            || item.infoType == InfoItem.InfoType.CHANNEL
                            || item.infoType == InfoItem.InfoType.PLAYLIST
                        ) {
                            onOpenDetail(item.url)
                        } else {
                            try {
                                context.startActivity(NavigationHelper.getIntentByLink(context, item.url))
                            } catch (t: Exception) {
                                error = userFacingError(context, t, R.string.muzik_search_open_error)
                            }
                        }
                    })
                }
                if (nextPage != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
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
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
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
                    .aspectRatio(16f / 9f),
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
                Text(
                    formatDuration(item.duration, "Duration unavailable"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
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
private fun LibraryPage(modifier: Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.muzik_library_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.muzik_library_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LibraryAction(stringResource(R.string.muzik_library_now_playing), stringResource(R.string.muzik_library_now_playing_summary), Icons.Default.LibraryMusic) { openLegacy(context, "player") }
        LibraryAction(stringResource(R.string.muzik_library_subscriptions), stringResource(R.string.muzik_library_subscriptions_summary), Icons.Default.Subscriptions) { openLegacy(context, "subscriptions") }
        LibraryAction(stringResource(R.string.muzik_library_history), stringResource(R.string.muzik_library_history_summary), Icons.Default.History) { openLegacy(context, "history") }
        LibraryAction(stringResource(R.string.muzik_library_bookmarks), stringResource(R.string.muzik_library_bookmarks_summary), Icons.Default.LibraryMusic) { openLegacy(context, "bookmarks") }
        LibraryAction(stringResource(R.string.muzik_library_downloads), stringResource(R.string.muzik_library_downloads_summary), Icons.Default.Download) { openLegacy(context, "downloads") }
        LibraryAction(stringResource(R.string.muzik_library_feed), stringResource(R.string.muzik_library_feed_summary), Icons.Default.VideoLibrary) { openLegacy(context, "feed") }
    }
}

@Composable
private fun SettingsPage(modifier: Modifier) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.settings),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Only the controls you need, with advanced options kept out of the way.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        item {
            Text(
                "Playback",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            LibraryAction(
                stringResource(R.string.muzik_settings_playback),
                stringResource(R.string.muzik_settings_playback_summary),
                Icons.Default.Settings
            ) { openSettingsScreen(context, "playback") }
            LibraryAction(
                stringResource(R.string.muzik_settings_gestures),
                stringResource(R.string.muzik_settings_gestures_summary),
                Icons.Default.Settings
            ) { openSettingsScreen(context, "gestures") }
        }
        item {
            Text(
                "App experience",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            LibraryAction(
                stringResource(R.string.muzik_settings_appearance),
                stringResource(R.string.muzik_settings_appearance_summary),
                Icons.Default.Info
            ) { openSettingsScreen(context, "appearance") }
            LibraryAction(
                stringResource(R.string.muzik_settings_content),
                stringResource(R.string.muzik_settings_content_summary),
                Icons.Default.VideoLibrary
            ) { openSettingsScreen(context, "content") }
            LibraryAction(
                stringResource(R.string.muzik_settings_notifications),
                stringResource(R.string.muzik_settings_notifications_summary),
                Icons.Default.Subscriptions
            ) { openSettingsScreen(context, "notifications") }
            LibraryAction(
                stringResource(R.string.updates_setting_title),
                stringResource(R.string.updates_setting_description),
                Icons.Default.Info
            ) { openSettingsScreen(context, "updates") }
        }
        item {
            Text(
                "Storage",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            LibraryAction(
                stringResource(R.string.muzik_settings_downloads),
                stringResource(R.string.muzik_settings_downloads_summary),
                Icons.Default.Download
            ) { openSettingsScreen(context, "downloads") }
            LibraryAction(
                stringResource(R.string.muzik_settings_backup),
                stringResource(R.string.muzik_settings_backup_summary),
                Icons.Default.LibraryMusic
            ) { openSettingsScreen(context, "backup") }
        }
        item {
            LibraryAction(
                "Advanced settings",
                "Accounts, filters, codecs, network and specialist controls",
                Icons.Default.Settings
            ) { context.startActivity(Intent(context, SettingsActivity::class.java)) }
            LibraryAction(
                stringResource(R.string.muzik_settings_about),
                stringResource(R.string.muzik_settings_about_summary),
                Icons.Default.Info
            ) { openAbout(context, false) }
            LibraryAction(
                stringResource(R.string.muzik_settings_privacy),
                stringResource(R.string.muzik_settings_privacy_summary),
                Icons.Default.Info
            ) { openAbout(context, true) }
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
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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


private fun openSettingsScreen(context: Context, screen: String) {
    context.startActivity(
        Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_SETTINGS_SCREEN, screen)
    )
}

private fun openLegacy(context: Context, destination: String) {
    context.startActivity(
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_MUZIK_DESTINATION, destination)
    )
}

private fun openAbout(context: Context, openPrivacy: Boolean) {
    val intent = Intent(context, AboutActivity::class.java)
    if (openPrivacy) {
        intent.putExtra(AboutActivity.EXTRA_OPEN_PRIVACY, true)
    }
    context.startActivity(intent)
}
