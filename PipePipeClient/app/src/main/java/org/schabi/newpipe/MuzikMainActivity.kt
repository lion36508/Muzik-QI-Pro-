package org.schabi.newpipe

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.core.app.NotificationManagerCompat
import androidx.preference.PreferenceManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import org.schabi.newpipe.player.helper.PlayerHolder
import org.schabi.newpipe.player.playqueue.SinglePlayQueue
import org.schabi.newpipe.settings.SettingsActivity
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.PermissionChecker
import org.schabi.newpipe.util.ThemeHelper

private enum class MuzikTab { HOME, SEARCH, DETAIL, LIBRARY, SETTINGS }

private data class LoadedSearch(
    val handler: SearchQueryHandler,
    val items: List<InfoItem>,
    val nextPage: Page?
)

private data class DiscoverFeed(
    val title: String,
    val items: List<StreamInfoItem>
)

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
        ThemeHelper.setDayNightMode(this)
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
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
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Color(0xFF34D399),
            secondary = Color(0xFF38BDF8),
            tertiary = Color(0xFFF472B6),
            background = Color(0xFF101820),
            surface = Color(0xFF17232D)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF059669),
            secondary = Color(0xFF0284C7),
            tertiary = Color(0xFFDB2777),
            background = Color(0xFFFFFFFF),
            surface = Color(0xFFF8FAFC)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun MuzikApplication() {
    val context = LocalContext.current
    val launcherActivity = context as? MuzikMainActivity
    val incomingUrl = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_OPEN_URL).orEmpty() }
    val incomingQuery = remember { launcherActivity?.intent?.getStringExtra(MuzikMainActivity.EXTRA_SEARCH_QUERY).orEmpty() }
    val incomingAutoPlay = remember { launcherActivity?.intent?.getBooleanExtra(MuzikMainActivity.EXTRA_AUTO_PLAY, false) ?: false }
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerHolder = remember { PlayerHolder.getInstance() }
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

    // Read the current player without registering over PlayerHolder's single legacy UI listener.
    // This keeps the existing video fragment, notification and media-session callbacks intact.
    LaunchedEffect(isResumed, playerHolder) {
        if (isResumed) {
            while (isResumed) {
                val player = playerHolder.player
                val metadata = player?.currentMetadata
                playerSnapshot = if (player != null && metadata != null
                    && metadata.title.isNotBlank() && metadata.title != "Placeholder") {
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
                delay(500)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                playerSnapshot?.let { snapshot ->
                    PlayerMiniBar(
                        snapshot = snapshot,
                        imageLoader = imageLoader,
                        onExpand = { openLegacy(context, "player") },
                        onToggle = { playerHolder.player?.playPause() },
                        onNext = { playerHolder.player?.playNext() }
                    )
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == MuzikTab.HOME,
                        onClick = { tab = MuzikTab.HOME },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = tab == MuzikTab.SEARCH,
                        onClick = { tab = MuzikTab.SEARCH },
                        icon = { Icon(Icons.Default.Search, contentDescription = null) },
                        label = { Text("Search") }
                    )
                    NavigationBarItem(
                        selected = tab == MuzikTab.LIBRARY,
                        onClick = { tab = MuzikTab.LIBRARY },
                        icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
                        label = { Text("Library") }
                    )
                    NavigationBarItem(
                        selected = tab == MuzikTab.SETTINGS,
                        onClick = { tab = MuzikTab.SETTINGS },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { padding ->
        when (tab) {
            MuzikTab.HOME -> HomePage(
                modifier = Modifier.padding(padding),
                imageLoader = imageLoader,
                onSearch = { selectedId, query ->
                    serviceId = selectedId
                    pendingQuery = query
                    tab = MuzikTab.SEARCH
                }
            )
            MuzikTab.SEARCH -> SearchPage(
                modifier = Modifier.padding(padding),
                imageLoader = imageLoader,
                serviceId = serviceId,
                onServiceChanged = { serviceId = it },
                initialQuery = pendingQuery,
                onQueryConsumed = { pendingQuery = "" }
            )
            MuzikTab.DETAIL -> ExternalDetailPage(
                modifier = Modifier.padding(padding),
                url = detailUrl,
                imageLoader = imageLoader,
                autoPlay = incomingAutoPlay,
                onBack = {
                    detailUrl = ""
                    tab = MuzikTab.HOME
                }
            )
            MuzikTab.LIBRARY -> LibraryPage(Modifier.padding(padding))
            MuzikTab.SETTINGS -> SettingsPage(Modifier.padding(padding))
        }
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
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = snapshot.thumbnailUrl,
                contentDescription = null,
                imageLoader = imageLoader,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)),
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
                            append(formatDuration(snapshot.currentProgress.coerceAtLeast(0) / 1000L))
                            append(" / ")
                            append(formatDuration(snapshot.duration.coerceAtLeast(0) / 1000L))
                        } else if (isEmpty()) {
                            append(if (snapshot.isPlaying) "Playing" else "Paused")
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
                    contentDescription = if (snapshot.isPlaying) "Pause" else "Play"
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next")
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
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val detailScope = rememberCoroutineScope()
    var detail by remember(url) { mutableStateOf<ExternalDetailData?>(null) }
    var loading by remember(url) { mutableStateOf(false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<String?>(null) }

    fun loadMore(detailItem: ExternalDetailData) {
        val page = detailItem.nextPage ?: return
        if (loadingMore) return
        loadingMore = true
        detailScope.launch {
            try {
                val more = withContext(Dispatchers.IO) {
                    val service = NewPipe.getServiceByUrl(detailItem.url)
                    when (detailItem.kind) {
                        "Channel" -> ChannelInfo.getMoreItems(service, detailItem.url, page)
                        "Playlist" -> PlaylistInfo.getMoreItems(service, detailItem.url, page)
                        else -> throw IllegalStateException("This page has no additional items.")
                    }
                }
                if (detail?.url == detailItem.url) {
                    detail = detailItem.copy(
                        contentItems = detailItem.contentItems + more.items,
                        nextPage = more.nextPage
                    )
                }
            } catch (t: Throwable) {
                if (detail?.url == detailItem.url) {
                    error = t.localizedMessage ?: "Could not load more videos."
                }
            } finally {
                loadingMore = false
            }
        }
    }

    BackHandler(enabled = true, onBack = onBack)

    LaunchedEffect(url) {
        if (url.isBlank()) {
            error = "No link was provided."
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
                            if (info.duration > 0) add(formatDuration(info.duration))
                            if (info.viewCount >= 0) add("${info.viewCount} views")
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
                            "${info.subscriberCount} subscribers"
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
                        val stats = if (info.streamCount >= 0) "${info.streamCount} videos" else ""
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
                    else -> throw IllegalArgumentException("This link type is not supported in the app.")
                }
            }
            detail = loaded
            if (autoPlay && loaded.playableStream != null) {
                NavigationHelper.playOnMainPlayer(
                    context,
                    SinglePlayQueue(loaded.playableStream),
                    false
                )
            }
        } catch (t: Throwable) {
            error = t.localizedMessage ?: "Could not load this link."
        } finally {
            loading = false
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
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Shared link", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
                Text(error!!, color = MaterialTheme.colorScheme.error)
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
                Text(detailItem.kind.uppercase(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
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
                        Text("Play now")
                    }
                    androidx.compose.material3.OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            try {
                                context.startActivity(
                                    NavigationHelper.getIntentByLink(context, detailItem.url)
                                )
                            } catch (t: Throwable) {
                                error = t.localizedMessage ?: "Could not open full details."
                            }
                        }
                    ) {
                        Text("Open full details")
                    }
                } else {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            try {
                                context.startActivity(
                                    NavigationHelper.getIntentByLink(context, detailItem.url)
                                )
                            } catch (t: Throwable) {
                                error = t.localizedMessage ?: "Could not open this item."
                            }
                        }
                    ) {
                        Text("Open page")
                    }
                }
            }
            if (detailItem.description.isNotBlank()) {
                item {
                    Text("Description", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(detailItem.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (detailItem.contentItems.isNotEmpty()) {
                item {
                    Text(
                        when (detailItem.kind) {
                            "Channel" -> "Videos"
                            "Playlist" -> "Playlist videos"
                            else -> "Related videos"
                        },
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
                            Text("Load more")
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
    onSearch: (Int, String) -> Unit
) {
    val context = LocalContext.current
    var quickQuery by rememberSaveable { mutableStateOf("") }
    var selectedServiceId by rememberSaveable { mutableStateOf(ServiceList.YouTube.serviceId) }
    var feed by remember { mutableStateOf<DiscoverFeed?>(null) }
    var loading by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedServiceId) {
        loading = true
        feed = null
        feedError = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val selected = if (selectedServiceId == ServiceList.BiliBili.serviceId) {
                    ServiceList.BiliBili
                } else {
                    ServiceList.YouTube
                }
                val extractor = selected.kioskList.defaultKioskExtractor
                    ?: throw IllegalStateException("This service has no discovery feed.")
                val info = KioskInfo.getInfo(extractor)
                DiscoverFeed(extractor.name, info.relatedItems)
            }
            feed = loaded
            if (loaded.items.isEmpty()) feedError = "This service did not return featured videos."
        } catch (t: Throwable) {
            feedError = t.localizedMessage ?: "Could not load the discovery feed."
        } finally {
            loading = false
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_pipepipe),
                    contentDescription = "Muzik QI Pro",
                    modifier = Modifier.size(54.dp),
                    tint = Color.Unspecified
                )
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text("Muzik QI Pro", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Video, music and creators in one place", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Text("Discover", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = quickQuery,
                onValueChange = { quickQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search videos, music or channels") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (quickQuery.isNotBlank()) onSearch(selectedServiceId, quickQuery.trim())
                })
            )
        }
        item {
            Text("Choose a service", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedServiceId == ServiceList.YouTube.serviceId,
                    onClick = { selectedServiceId = ServiceList.YouTube.serviceId },
                    label = { Text("YouTube") }
                )
                FilterChip(
                    selected = selectedServiceId == ServiceList.BiliBili.serviceId,
                    onClick = { selectedServiceId = ServiceList.BiliBili.serviceId },
                    label = { Text("Bilibili") }
                )
            }
        }
        item {
            Text("Quick searches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Music", "Live", "Gaming").forEach { term ->
                    FilterChip(
                        selected = false,
                        onClick = { onSearch(selectedServiceId, term) },
                        label = { Text(term) }
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(feed?.title ?: "Featured for you", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            if (feedError != null) {
                Text(feedError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else if (loading) {
                Text("Loading live recommendations…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        items(feed?.items?.take(18).orEmpty(), key = { it.url }) { item ->
            StreamResultCard(item = item, imageLoader = imageLoader, onClick = {
                NavigationHelper.playOnMainPlayer(context, SinglePlayQueue(item), false)
            })
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Your player stays yours", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Streams open in the original playback engine, preserving queues, background audio, downloads and service-specific extraction.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
    serviceId: Int,
    onServiceChanged: (Int) -> Unit,
    initialQuery: String,
    onQueryConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<InfoItem>>(emptyList()) }
    var handler by remember { mutableStateOf<SearchQueryHandler?>(null) }
    var nextPage by remember { mutableStateOf<Page?>(null) }
    var resultsServiceId by remember { mutableStateOf(serviceId) }
    var resultFilter by rememberSaveable { mutableStateOf("All") }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchGeneration by remember { mutableStateOf(0) }
    var activeSearchJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(serviceId) {
        searchGeneration += 1
        activeSearchJob?.cancel()
        activeSearchJob = null
        results = emptyList()
        handler = null
        nextPage = null
        error = null
        loading = false
        loadingMore = false
        resultsServiceId = serviceId
    }

    fun submitSearch(rawQuery: String = query) {
        val term = rawQuery.trim()
        if (term.isEmpty()) return

        activeSearchJob?.cancel()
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
                    val selected = if (searchServiceId == ServiceList.BiliBili.serviceId) {
                        ServiceList.BiliBili
                    } else {
                        ServiceList.YouTube
                    }
                    val searchHandler = selected.searchQHFactory.fromQuery(term)
                    val info = SearchInfo.getInfo(selected, searchHandler)
                    LoadedSearch(searchHandler, info.relatedItems, info.nextPage)
                }
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    handler = loaded.handler
                    results = loaded.items
                    nextPage = loaded.nextPage
                    resultsServiceId = searchServiceId
                    if (loaded.items.isEmpty()) {
                        error = "No results were returned for this search."
                    }
                    onQueryConsumed()
                }
            } catch (t: Throwable) {
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    error = t.localizedMessage ?: "Search could not be completed."
                }
            } finally {
                if (generation == searchGeneration) {
                    loading = false
                    activeSearchJob = null
                }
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
        loadingMore = true
        scope.launch {
            try {
                val pageService = if (pageServiceId == ServiceList.BiliBili.serviceId) {
                    ServiceList.BiliBili
                } else {
                    ServiceList.YouTube
                }
                val more = withContext(Dispatchers.IO) {
                    SearchInfo.getMoreItems(pageService, currentHandler, currentPage)
                }
                // Do not append a previous service/query page after the search context changes.
                if (generation == searchGeneration && pageServiceId == serviceId
                    && currentHandler === handler) {
                    results = results + more.items
                    nextPage = more.nextPage
                }
            } catch (t: Throwable) {
                if (generation == searchGeneration && pageServiceId == serviceId
                    && currentHandler === handler) {
                    error = t.localizedMessage ?: "Could not load the next page."
                }
            } finally {
                if (generation == searchGeneration) {
                    loadingMore = false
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

    Column(
        modifier = modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Search", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Videos", "Channels", "Playlists").forEach { filter ->
                FilterChip(
                    selected = resultFilter == filter,
                    onClick = { resultFilter = filter },
                    label = { Text(filter) }
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search videos or channels") },
            singleLine = true,
            trailingIcon = {
                Button(onClick = { submitSearch() }, enabled = query.isNotBlank() && !loading) {
                    Icon(Icons.Default.Search, contentDescription = "Search")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitSearch() })
        )
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (!loading && visibleResults.isEmpty() && error == null) {
            Text(
                if (results.isNotEmpty()) {
                    "No results in the selected category."
                } else {
                    "Search YouTube or Bilibili to see results here."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visibleResults, key = { it.url }) { item ->
                SearchResultItemCard(item = item, imageLoader = imageLoader, onClick = {
                    if (item is StreamInfoItem) {
                        NavigationHelper.playOnMainPlayer(context, SinglePlayQueue(item), false)
                    } else {
                        try {
                            context.startActivity(NavigationHelper.getIntentByLink(context, item.url))
                        } catch (t: Exception) {
                            error = t.localizedMessage ?: "This creator or playlist could not be opened."
                        }
                    }
                })
            }
            if (nextPage != null) {
                item {
                    Button(
                        onClick = { loadMore() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loadingMore
                    ) {
                        if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text("Load more")
                    }
                }
            }
        }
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
        val kind = when (item.infoType) {
            InfoItem.InfoType.CHANNEL -> "Channel"
            InfoItem.InfoType.PLAYLIST -> "Playlist"
            InfoItem.InfoType.STAFF -> "Creator"
            InfoItem.InfoType.COMMENT -> "Comment"
            InfoItem.InfoType.BULLET_COMMENT -> "Live comment"
            InfoItem.InfoType.STREAM -> "Video"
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
                        kind,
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
                modifier = Modifier.size(width = 120.dp, height = 82.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.uploaderName.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(formatDuration(item.duration), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "Duration unavailable"
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val remainder = seconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remainder)
    else "%d:%02d".format(minutes, remainder)
}

@Composable
private fun LibraryPage(modifier: Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Your Library", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Pick up where you left off.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LibraryAction("Now Playing", "Open the current player and queue", Icons.Default.LibraryMusic) { openLegacy(context, "player") }
        LibraryAction("Subscriptions", "Channels you follow", Icons.Default.Subscriptions) { openLegacy(context, "subscriptions") }
        LibraryAction("Watch history", "Recently played videos", Icons.Default.History) { openLegacy(context, "history") }
        LibraryAction("Bookmarks", "Saved streams and playlists", Icons.Default.LibraryMusic) { openLegacy(context, "bookmarks") }
        LibraryAction("Downloads", "Offline media and download queue", Icons.Default.Download) { openLegacy(context, "downloads") }
        LibraryAction("Feed", "New uploads from your subscriptions", Icons.Default.VideoLibrary) { openLegacy(context, "feed") }
    }
}

@Composable
private fun SettingsPage(modifier: Modifier) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Tune playback, downloads, appearance and your library.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        item {
            Text("Playback", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LibraryAction("Playback & audio", "Quality, audio mode and player behavior", Icons.Default.Settings) {
                openSettingsScreen(context, "playback")
            }
            LibraryAction("Gestures & controls", "Player gestures and control layout", Icons.Default.Settings) {
                openSettingsScreen(context, "gestures")
            }
            LibraryAction("ExoPlayer", "Decoder and playback engine options", Icons.Default.Settings) {
                openSettingsScreen(context, "exoplayer")
            }
        }
        item {
            Text("App experience", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LibraryAction("Appearance", "Theme, language and interface options", Icons.Default.Info) {
                openSettingsScreen(context, "appearance")
            }
            LibraryAction("Notifications & feed", "Subscription feed and notification behavior", Icons.Default.Subscriptions) {
                openSettingsScreen(context, "notifications")
            }
            LibraryAction("Content & language", "Preferred content and localization", Icons.Default.VideoLibrary) {
                openSettingsScreen(context, "content")
            }
        }
        item {
            Text("Library & downloads", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LibraryAction("Downloads", "Storage location and download settings", Icons.Default.Download) {
                openSettingsScreen(context, "downloads")
            }
            LibraryAction("Watch history", "History and cleanup behavior", Icons.Default.History) {
                openSettingsScreen(context, "history")
            }
            LibraryAction("Backup & restore", "Export and restore app data", Icons.Default.LibraryMusic) {
                openSettingsScreen(context, "backup")
            }
        }
        item {
            Text("Services & advanced", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LibraryAction("Accounts", "YouTube, Bilibili and service sign-in", Icons.Default.Subscriptions) {
                openSettingsScreen(context, "accounts")
            }
            LibraryAction("Content filters", "Filter channels and content", Icons.Default.VideoLibrary) {
                openSettingsScreen(context, "filters")
            }
            LibraryAction("SponsorBlock", "Configure sponsored segment skipping", Icons.Default.Settings) {
                openSettingsScreen(context, "sponsorblock")
            }
            LibraryAction("Network & proxy", "Access token and proxy settings", Icons.Default.Settings) {
                openSettingsScreen(context, "proxy")
            }
            LibraryAction("Plugins", "Manage supported extractor plugins", Icons.Default.Settings) {
                openSettingsScreen(context, "plugins")
            }
            LibraryAction("Advanced", "Additional app and network options", Icons.Default.Settings) {
                openSettingsScreen(context, "advanced")
            }
        }
        item {
            LibraryAction("All settings", "Open the complete preference index and search", Icons.Default.Settings) {
                context.startActivity(Intent(context, SettingsActivity::class.java))
            }
            LibraryAction("About Muzik QI Pro", "Version, licenses and app information", Icons.Default.Info) {
                openAbout(context, false)
            }
            LibraryAction("Privacy & data", "What the app stores and which services receive requests", Icons.Default.Info) {
                openAbout(context, true)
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
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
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
