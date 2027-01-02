package org.schabi.newpipe

import okio.Path.Companion.toOkioPath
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
import kotlinx.coroutines.channels.Channel
import java.util.Locale
import androidx.compose.material.icons.filled.Mic
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContextWrapper
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.widget.Toast
import android.util.Log
import android.os.Bundle
import android.os.SystemClock
import android.os.Build
import android.content.res.Configuration
import android.util.Rational
import android.webkit.MimeTypeMap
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.BookmarkBorder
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown as ThumbDownOutlined
import androidx.compose.material.icons.outlined.ThumbUp as ThumbUpOutlined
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.EventListener
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import org.schabi.newpipe.util.ExtractorHelper
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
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
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.tiktok.TIKTOK_UNAVAILABLE_MESSAGE
import org.schabi.newpipe.tiktok.TikTokFailureClassifier
import org.schabi.newpipe.tiktok.TikTokLaneState
import org.schabi.newpipe.tiktok.TikTokPlayableShort
import org.schabi.newpipe.error.AntiBotHints
import org.schabi.newpipe.extractor.exceptions.AntiBotException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.tiktok.TikTokShortsProvider
import org.schabi.newpipe.tiktok.TikTokUrlMatcher
import org.schabi.newpipe.tiktok.TikTokYoutubeDlCandidateSource
import org.schabi.newpipe.tiktok.YoutubeDlTikTokStreamResolver
import org.schabi.newpipe.player.PlayerService
import org.schabi.newpipe.player.helper.ReadOnlyPlayerServiceObserver
import org.schabi.newpipe.local.history.HistoryRecordManager
import org.schabi.newpipe.sleep.SleepTimerService
import org.schabi.newpipe.plugin.PluginManager
import org.schabi.newpipe.player.playqueue.PlayQueue
import org.schabi.newpipe.player.playqueue.SinglePlayQueue
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.PicassoHelper
import org.schabi.newpipe.util.PermissionChecker
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.security.SecurityGate
import org.schabi.newpipe.security.SecurityPrefs
import org.schabi.newpipe.security.TermsPrivacyViewer
import us.shandian.giga.get.DownloadMission
import us.shandian.giga.get.FinishedMission
import us.shandian.giga.get.Mission
import us.shandian.giga.service.DownloadManagerService

private enum class MuzikTab { HOME, SEARCH, SHORTS, DETAIL, PLAYER, LIBRARY, SETTINGS }

private object MuzikPipState {
    var isInPictureInPicture by mutableStateOf(false)
    var restoreVideoOnForeground = false
}

/** Bound extractor requests to prevent All sources from bursting a mobile connection. */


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

private data class SearchProviderPage(
    val serviceId: Int,
    val handler: SearchQueryHandler,
    val page: Page
)

private data class SearchProviderAttempt(
    val items: List<InfoItem>,
    val nextPage: SearchProviderPage?,
    val failedProvider: String? = null
)

private data class LoadedSearch(
    val handler: SearchQueryHandler?,
    val items: List<InfoItem>,
    val nextPage: Page?,
    val warning: String? = null,
    val providerPages: List<SearchProviderPage> = emptyList()
)

private const val QPLAY_RECENT_SEARCHES_ORDERED_KEY = "muzik_recent_searches_ordered"

/**
 * Extracts the video id from any YouTube URL shape (shorts/, watch?v=, youtu.be/,
 * embed/, live/, v/). Shorts feed items carry "https://youtube.com/shorts/<id>"
 * while the player's StreamInfo carries the canonical
 * "https://www.youtube.com/watch?v=<id>", so exact URL equality never matches
 * for Shorts and the video surface was never attached (audio-only playback).
 * Always compare Shorts/player URLs by id, never by raw string.
 */
private fun qplayVideoId(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val clean = url.substringBefore('#')
    val patterns = listOf(
        Regex("""[?&]v=([A-Za-z0-9_-]{6,})"""),
        Regex("""/(?:shorts|embed|live|v|w)/([A-Za-z0-9_-]{6,})"""),
        Regex("""youtu\.be/([A-Za-z0-9_-]{6,})""")
    )
    for (pattern in patterns) {
        pattern.find(clean)?.groupValues?.getOrNull(1)?.let { return it }
    }
    return null
}

private fun qplaySameVideo(first: String?, second: String?): Boolean {
    if (first.isNullOrBlank() || second.isNullOrBlank()) return false
    if (first == second) return true
    val firstId = qplayVideoId(first)
    val secondId = qplayVideoId(second)
    return firstId != null && firstId == secondId
}

private fun loadQPlayRecentSearches(
    preferences: android.content.SharedPreferences
): List<String> {
    if (!preferences.getBoolean("muzik_save_search_history", true)) return emptyList()
    val ordered = preferences.getString(QPLAY_RECENT_SEARCHES_ORDERED_KEY, null)
    if (!ordered.isNullOrBlank()) {
        val decoded = runCatching {
            val array = org.json.JSONArray(ordered)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).trim().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
        if (decoded != null) return decoded.distinctBy { it.lowercase(Locale.ROOT) }.take(8)
    }
    return preferences.getStringSet("muzik_recent_searches", emptySet())
        .orEmpty().toList().take(8)
}

private fun saveQPlayRecentSearches(
    preferences: android.content.SharedPreferences,
    searches: List<String>
) {
    val ordered = searches.map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(8)
    preferences.edit()
        .putString(QPLAY_RECENT_SEARCHES_ORDERED_KEY, org.json.JSONArray(ordered).toString())
        .putStringSet("muzik_recent_searches", LinkedHashSet(ordered))
        .apply()
}

private fun clearQPlayRecentSearches(preferences: android.content.SharedPreferences) {
    preferences.edit()
        .remove(QPLAY_RECENT_SEARCHES_ORDERED_KEY)
        .remove("muzik_recent_searches")
        .apply()
}

private class SearchScreenState {
    val query = mutableStateOf("")
    val results = mutableStateOf<List<InfoItem>>(emptyList())
    val handler = mutableStateOf<SearchQueryHandler?>(null)
    val nextPage = mutableStateOf<Page?>(null)
    val providerPages = mutableStateOf<List<SearchProviderPage>>(emptyList())
    val resultsServiceId = mutableStateOf(ServiceList.YouTube.serviceId)
    val resultFilter = mutableStateOf("All")
    val loading = mutableStateOf(false)
    val loadingMore = mutableStateOf(false)
    // Providers still answering after first results are already visible;
    // drives a slim indicator instead of the full spinner.
    val providersPending = mutableStateOf(0)
    val error = mutableStateOf<String?>(null)
    val searchGeneration = mutableStateOf(0)
    val activeSearchJob = mutableStateOf<Job?>(null)
    val activeSearchMoreJob = mutableStateOf<Job?>(null)
    val submittedQuery = mutableStateOf("")
    val liveSuggestions = mutableStateOf<List<String>>(emptyList())
    val suggestionsLoading = mutableStateOf(false)
}

private data class DiscoverFeedSource(
    val serviceId: Int,
    val url: String,
    val page: Page
)

private data class HomeFeedSourceResult(
    val serviceId: Int,
    val url: String?,
    val items: List<StreamInfoItem>,
    val nextPage: Page?,
    val failure: String? = null
)

/** Initial Home load: at most this many items per service, so one
 *  platform returning a huge first page cannot flood All Mix (later
 *  pages still append through load-more). */
internal const val QPLAY_DISCOVER_INITIAL_PER_SERVICE = 12

/**
 * Stable All Mix interleave: within-service order and provider order
 * (map insertion order) are preserved, duplicates by url keep their
 * first occurrence, and no platform runs more than twice in a row
 * while another platform still has items left. A lone remaining
 * platform (including a single-platform filter) keeps all its items
 * instead of being truncated to two.
 */
internal fun qplayDiscoverFeedItems(
    itemsByService: Map<Int, List<StreamInfoItem>>
): List<StreamInfoItem> {
    val seenUrls = mutableSetOf<String>()
    // One queue per service, in provider order; items keep the order
    // their service returned them in.
    val queues = itemsByService.values.map { items ->
        ArrayDeque(items.filter { seenUrls.add(it.url) })
    }.filter { it.isNotEmpty() }
    if (queues.isEmpty()) return emptyList()
    val result = ArrayList<StreamInfoItem>(queues.sumOf { it.size })
    var lastServiceId: Int? = null
    var runLength = 0
    while (true) {
        val available = queues.filter { it.isNotEmpty() }
        if (available.isEmpty()) break
        // Prefer the platform with most items left (ties keep provider
        // order, so the result is deterministic/stable), unless it has
        // already run twice and another platform can go next.
        val candidates = if (runLength >= 2 && available.size > 1) {
            available.filter { it.first().serviceId != lastServiceId }
                .ifEmpty { available }
        } else {
            available
        }
        val nextQueue = candidates.maxByOrNull { it.size } ?: break
        val next = nextQueue.removeFirst()
        if (next.serviceId == lastServiceId) {
            runLength += 1
        } else {
            lastServiceId = next.serviceId
            runLength = 1
        }
        result += next
    }
    return result
}

/**
 * Thumbnail urls from some services arrive protocol-relative
 * (`//i0.hdslb.com/...`), plain-http, or with a mangled scheme
 * (`http//...`); Coil/OkHttp refuse those, leaving blank covers.
 * Normalize all of them to https. Returns null for blank input.
 */
internal fun qplayNormalizeThumbnailUrl(rawUrl: String?): String? {
    val url = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://", ignoreCase = true) ->
            "https://" + url.substring("http://".length)
        url.startsWith("http//", ignoreCase = true) ->
            "https://" + url.substring("http//".length)
        url.startsWith("https//", ignoreCase = true) ->
            "https://" + url.substring("https//".length)
        else -> url
    }
}

private data class DiscoverFeed(
    val title: String,
    val itemsByService: Map<Int, List<StreamInfoItem>>,
    val sources: List<DiscoverFeedSource>,
    val serviceFilterId: Int
) {
    val items: List<StreamInfoItem>
        get() = qplayDiscoverFeedItems(itemsByService)
}

/**
 * Append-only Shorts feed merge: items already in the feed keep their
 * exact index/order (the visible page can never jump or flicker when
 * a new source lands), and new candidates only append at the end.
 * Dedupes by per-platform id key ([QPlayShortsMix.key]) and by url,
 * first occurrence wins; excluded (broken/disliked) keys never enter.
 * Existing items are kept even if "seen" — the current page is marked
 * seen as soon as it settles and must not vanish under the user.
 */
internal fun qplayAppendOnlyShorts(
    existing: List<StreamInfoItem>,
    candidates: List<StreamInfoItem>,
    excludedKeys: Set<String> = emptySet()
): List<StreamInfoItem> {
    val seenKeys = mutableSetOf<String>()
    val seenUrls = mutableSetOf<String>()
    val result = ArrayList<StreamInfoItem>(existing.size + candidates.size)
    for (item in existing) {
        // Already-loaded items stay put even if later excluded/seen:
        // only the explicit broken/dislike handlers may remove one,
        // and they guard the visible index. Removing here would shift
        // every page after it and flicker the pager.
        if (seenKeys.add(QPlayShortsMix.key(item)) && seenUrls.add(item.url)) {
            result += item
        }
    }
    for (item in candidates) {
        if (QPlayShortsMix.key(item) in excludedKeys) continue
        if (seenKeys.add(QPlayShortsMix.key(item)) && seenUrls.add(item.url)) {
            result += item
        }
    }
    return result
}

/**
 * Staged Shorts buffer gate (Vikas's spec): the current Short starts
 * playing at ~20% buffered and keeps loading; it never waits for a
 * full download. A scrolled-to item that was preloaded to the next
 * target (~30% cached) starts instantly once the player reports a
 * small buffer, even if its buffered-percentage lags the cache.
 * Slow-network escape after 6s (0.5s buffered, player/video ready)
 * and the duration-unknown case (percentage stuck at 0, 3s buffered)
 * keep the gate from holding forever; the 7s watchdog is the bound.
 * Audio never starts before video/player readiness.
 */
internal fun qplayShortsGateReady(
    bufferedPct: Int,
    bufferedMs: Long,
    videoReady: Boolean,
    playerReady: Boolean,
    preloadedFraction: Float,
    waitedMs: Long
): Boolean {
    if (!videoReady && !playerReady) return false
    val startPct = (QPlayShortsPreloader.CURRENT_START_FRACTION * 100).toInt()
    if (bufferedPct >= startPct) return true
    if (preloadedFraction >= QPlayShortsPreloader.NEXT_FRACTION &&
        bufferedMs >= 500L
    ) {
        return true
    }
    if (bufferedPct <= 0 && videoReady && bufferedMs >= 3_000L) return true
    return waitedMs > 6_000L && bufferedMs >= 500L
}

private class HomeScreenState {
    val feed = mutableStateOf<DiscoverFeed?>(null)
    val loading = mutableStateOf(false)
    val loadingMore = mutableStateOf(false)
    val activeHomeMoreJob = mutableStateOf<Job?>(null)
    val feedError = mutableStateOf<String?>(null)
    val retryGeneration = mutableStateOf(0)
}

private class ShortsFeedState {
    val items = mutableStateOf<List<StreamInfoItem>>(emptyList())
    var visitedOnce = false
    var sessionSeed = System.nanoTime()
    // Per-source pagination cursors + honest per-source status for the
    // lawful multi-platform Shorts mix (see QPlayShortsMix).
    val cursors = mutableStateOf<List<QPlayShortsCursor>>(emptyList())
    val sourceStatus = mutableStateOf<Map<Int, String>>(emptyMap())
    val loading = mutableStateOf(false)
    val loadingMore = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    // TikTok lane: canonical URL -> resolved native-playable stream.
    // Items also appear in [items] so the pager mixes them with the rest.
    val tiktokStreams = mutableStateOf<Map<String, TikTokPlayableShort>>(emptyMap())
    val generation = mutableStateOf(0)
    val activeJob = mutableStateOf<Job?>(null)
    // Per-platform pools the assembler plans the unshown tail from.
    // Arrivals merge into pools; the shown prefix never moves. TikTok's
    // pool (and resolved streams) survive refresh/re-entry in a session.
    val pools = mutableMapOf<Int, MutableList<StreamInfoItem>>()
    // Broken Shorts, excluded from every re-plan so they never resurrect.
    val excludedKeys = mutableSetOf<String>()
    val tiktokJob = mutableStateOf<Job?>(null)
    // Session scope: feed/TikTok/preload jobs must survive leaving the
    // Shorts tab (the composition scope is cancelled on tab switch,
    // which used to kill the TikTok lane mid-load every time).
    val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var savedDefaultResolution: String? = null
    var resolutionRestoreJob: Job? = null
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
    val tiktokShort: TikTokPlayableShort? = null,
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
) {
    val isPreparing: Boolean
        get() = isRunning && downloadedBytes <= 0L && totalBytes <= 0L
}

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
        const val EXTRA_OPEN_DEVICE_MEDIA_URI = "com.muzikqi.pro.OPEN_DEVICE_MEDIA_URI"
        const val EXTRA_OPEN_DEVICE_MEDIA_TITLE = "com.muzikqi.pro.OPEN_DEVICE_MEDIA_TITLE"
        const val EXTRA_OPEN_DEVICE_MEDIA_MIME_TYPE = "com.muzikqi.pro.OPEN_DEVICE_MEDIA_MIME_TYPE"
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        MuzikPipState.isInPictureInPicture = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Preserve user display preferences. The Compose shell owns its Light/Dark/System theme.
        val uiPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        if (!uiPreferences.getBoolean("muzik_ui_migration_v3", false)) {
            uiPreferences.edit()
                .putBoolean("muzik_ui_migration_v3", true)
                .putString("muzik_theme_mode", "system")
                .apply()
        }
        ThemeHelper.setDayNightMode(this)
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
        setContent {
            MuzikTheme {
                // Animated splash overlays the real UI, which composes and
                // loads underneath from frame one (no startup delay added).
                QPlaySplashOverlay(
                    dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                ) {
                    SecurityGate {
                        MuzikApplication()
                    }
                }
            }
        }
        handleLocalMediaIntent(intent)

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLocalMediaIntent(intent)
    }

    private fun handleLocalMediaIntent(intent: Intent?) {
        val uri = intent?.getStringExtra(EXTRA_OPEN_DEVICE_MEDIA_URI)
            ?.takeIf { it.isNotBlank() } ?: return
        val title = intent.getStringExtra(EXTRA_OPEN_DEVICE_MEDIA_TITLE).orEmpty()
        val mimeType = intent.getStringExtra(EXTRA_OPEN_DEVICE_MEDIA_MIME_TYPE).orEmpty()
        MuzikPlaybackHub.requestLocalMedia(uri, title, mimeType)
        intent.removeExtra(EXTRA_OPEN_DEVICE_MEDIA_URI)
        intent.removeExtra(EXTRA_OPEN_DEVICE_MEDIA_TITLE)
        intent.removeExtra(EXTRA_OPEN_DEVICE_MEDIA_MIME_TYPE)
    }
}

@Composable
private fun MuzikTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) {
        PreferenceManager.getDefaultSharedPreferences(context)
    }
    var themeMode by remember(preferences) {
        mutableStateOf(preferences.getString("muzik_theme_mode", "system") ?: "system")
    }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (key == "muzik_theme_mode") {
                themeMode = store.getString("muzik_theme_mode", "system") ?: "system"
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val useDarkTheme = when (QPlayThemeMode.normalize(themeMode)) {
        QPlayThemeMode.DARK -> true
        QPlayThemeMode.WHITE -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = if (useDarkTheme) {
        darkColorScheme(
            primary = Color(0xFFFF6B91),
            onPrimary = Color(0xFF2A0612),
            primaryContainer = Color(0xFF5A1A31),
            onPrimaryContainer = Color(0xFFFFD9E3),
            secondary = Color(0xFFB8C5D8),
            onSecondary = Color(0xFF17202D),
            secondaryContainer = Color(0xFF263447),
            onSecondaryContainer = Color(0xFFDCE7F7),
            tertiary = Color(0xFF78D6C6),
            onTertiary = Color(0xFF062C27),
            tertiaryContainer = Color(0xFF16483F),
            onTertiaryContainer = Color(0xFFC4F4E9),
            background = Color(0xFF0C111B),
            onBackground = Color(0xFFEAF0FA),
            surface = Color(0xFF121A27),
            onSurface = Color(0xFFEAF0FA),
            surfaceVariant = Color(0xFF1C2737),
            onSurfaceVariant = Color(0xFFB1BDCD),
            outline = Color(0xFF64748B),
            outlineVariant = Color(0xFF303D50),
            error = Color(0xFFFF8B8B),
            errorContainer = Color(0xFF4A1B25),
            onErrorContainer = Color(0xFFFFDADA)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFFD52E62),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFFE1EA),
            onPrimaryContainer = Color(0xFF4B1025),
            secondary = Color(0xFF526174),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE9EEF5),
            onSecondaryContainer = Color(0xFF1E2B3B),
            tertiary = Color(0xFF007F73),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFD0F2EC),
            onTertiaryContainer = Color(0xFF003B35),
            background = Color.White,
            onBackground = Color(0xFF17202D),
            surface = Color.White,
            onSurface = Color(0xFF17202D),
            surfaceVariant = Color(0xFFEDF1F7),
            onSurfaceVariant = Color(0xFF596678),
            outline = Color(0xFF9AA6B6),
            outlineVariant = Color(0xFFDCE2EB),
            error = Color(0xFFB42336),
            errorContainer = Color(0xFFFFE7E8),
            onErrorContainer = Color(0xFF7F1727)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun MuzikMark(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(38.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "Muzik",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun MuzikTopBar(
    snapshot: PlayerSnapshot?,
    downloadSnapshot: MuzikDownloadSnapshot?,
    networkState: QPlayNetworkState,
    imageLoader: ImageLoader,
    onOpenPlayer: () -> Unit,
    onOpenDownloads: () -> Unit,
    onTogglePlayback: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    showPlaybackPill: Boolean,
    showSearchAction: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MuzikMark()
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text("QPlay", color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                Text("VIDEO · MUSIC", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            if (showPlaybackPill && (downloadSnapshot != null || snapshot != null)) {
                Surface(
                    modifier = Modifier.weight(1f).height(44.dp).clickable {
                        if (downloadSnapshot != null) onOpenDownloads() else onOpenPlayer()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (downloadSnapshot != null) {
                            Icon(Icons.Default.Download, contentDescription = "Active download",
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(23.dp))
                        } else if (!snapshot?.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(model = snapshot?.thumbnailUrl, imageLoader = imageLoader,
                                contentDescription = null, modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                downloadSnapshot?.title ?: snapshot?.title?.takeIf { it.isNotBlank() } ?: "Now playing",
                                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                downloadSnapshot?.let {
                                    when {
                                        it.isPreparing -> "Connecting to source…"
                                        it.isRunning -> "Downloading · " + it.progressPercent + "%"
                                        it.isQueued -> "Queued"
                                        else -> "Transfer ready"
                                    }
                                } ?: snapshot?.uploader?.takeIf { it.isNotBlank() } ?: "Open player",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (downloadSnapshot == null) {
                            IconButton(onClick = onTogglePlayback, enabled = snapshot != null) {
                                Icon(if (snapshot?.isPlaying == true) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (snapshot?.isPlaying == true) "Pause playback" else "Resume playback")
                            }
                        } else if (downloadSnapshot.isPreparing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(downloadSnapshot.progressPercent.toString() + "%",
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (networkState.availability != QPlayNetworkAvailability.ONLINE
                || networkState.downstreamKbps in 1..1_200
            ) {
                val statusColor = when (networkState.availability) {
                    QPlayNetworkAvailability.OFFLINE -> MaterialTheme.colorScheme.error
                    QPlayNetworkAvailability.LIMITED -> MaterialTheme.colorScheme.tertiary
                    QPlayNetworkAvailability.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                    QPlayNetworkAvailability.ONLINE -> MaterialTheme.colorScheme.tertiary
                }
                Column(
                    modifier = Modifier.padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(8.dp).background(statusColor, RoundedCornerShape(50)))
                    Text(
                        if (networkState.availability == QPlayNetworkAvailability.ONLINE) "Slow"
                        else networkState.shortLabel.substringBefore(' '),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1
                    )
                }
            }
            if (showSearchAction) {
                IconButton(onClick = onOpenSearch) { Icon(Icons.Default.Search, contentDescription = "Search") }
            }
            if (!showPlaybackPill) {
                IconButton(onClick = onOpenEqualizer) { Icon(Icons.Default.Equalizer, contentDescription = "Equalizer") }
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
        }
    }
}

@Composable
private fun MuzikFloatingDock(
    tab: MuzikTab,
    librarySection: String?,
    settingsSection: String?,
    detailReturnTab: MuzikTab,
    onHome: () -> Unit,
    onExplore: () -> Unit,
    onShorts: () -> Unit,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
    compact: Boolean = false
) {
    val isHomeSelected = tab == MuzikTab.HOME ||
        (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.HOME)
    val isExploreSelected = tab == MuzikTab.SEARCH ||
        (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.SEARCH)
    val isShortsSelected = tab == MuzikTab.SHORTS ||
        (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.SHORTS)
    val isLibrarySelected = tab == MuzikTab.LIBRARY
    val isSettingsSelected = tab == MuzikTab.SETTINGS

    NavigationBar(
        modifier = Modifier.fillMaxWidth()
            .then(if (compact) Modifier.height(52.dp) else Modifier),
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 3.dp
    ) {
        val colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer
        )
        NavigationBarItem(
            selected = tab == MuzikTab.HOME ||
                (tab == MuzikTab.DETAIL && detailReturnTab == MuzikTab.HOME),
            onClick = onHome,
            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
            label = { if (!compact) Text("Home", maxLines = 1) },
            colors = colors
        )
        NavigationBarItem(
            selected = tab == MuzikTab.SEARCH,
            onClick = onExplore,
            icon = { Icon(Icons.Default.Search, contentDescription = "Explore") },
            label = { if (!compact) Text("Explore", maxLines = 1) },
            colors = colors
        )
        NavigationBarItem(
            selected = isShortsSelected,
            onClick = onShorts,
            icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "Shorts") },
            label = { if (!compact) Text("Shorts", maxLines = 1) },
            colors = colors
        )
        NavigationBarItem(
            selected = isLibrarySelected,
            onClick = onLibrary,
            icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
            label = { if (!compact) Text("Library", maxLines = 1) },
            colors = colors
        )
        NavigationBarItem(
            selected = isSettingsSelected,
            onClick = onSettings,
            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
            label = { if (!compact) Text("Settings", maxLines = 1) },
            colors = colors
        )
    }
}
@Composable
private fun MuzikApplication() {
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
        // Dedicated image client. Thumbnails previously rode the
        // extractor OkHttp client: no call timeout (a hung thumbnail
        // host held its slot forever), the extractor's small per-host
        // limit, and no disk cache, so home thumbnails sat as black
        // boxes and re-downloaded on every scroll. Images now get
        // their own dispatcher/timeouts/caches; only the service
        // image-header logic (AcFun/Douyu Referer etc.) is shared.
        val imageDispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        val imageClient = OkHttpClient.Builder()
            .dispatcher(imageDispatcher)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .cache(
                Cache(
                    File(context.cacheDir, "qplay-image-http"),
                    32L * 1024 * 1024
                )
            )
            .addInterceptor(PicassoHelper.serviceImageHeadersInterceptor())
            .build()
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "qplay-image-cache").toOkioPath())
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { imageClient }
                    )
                )
            }
            .eventListener(object : EventListener() {
                override fun onError(request: ImageRequest, result: ErrorResult) {
                    val host = runCatching {
                        java.net.URI(request.data.toString()).host
                    }.getOrNull()
                    Log.w("QPlayImages", "Image load failed host=$host", result.throwable)
                }
            })
            .build()
    }
    val playerSnapshot by MuzikPlaybackHub.state.collectAsStateWithLifecycle()
    val downloadSnapshot by MuzikDownloadBridge.activeDownloads.collectAsStateWithLifecycle()
    val networkState by QPlayNetworkMonitor.state.collectAsStateWithLifecycle()
    var detailUrl by rememberSaveable { mutableStateOf(incomingUrl) }
    var detailReturnTab by rememberSaveable { mutableStateOf(MuzikTab.HOME) }
    var tab by remember {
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
    // Shorts immersive: dock auto-hides, tap video to bring it back.
    var shortsChromeVisible by remember { mutableStateOf(true) }
    LaunchedEffect(tab, shortsChromeVisible) {
        if (tab == MuzikTab.SHORTS && shortsChromeVisible) {
            delay(3_500)
            shortsChromeVisible = false
        }
        if (tab != MuzikTab.SHORTS) shortsChromeVisible = true
    }
    var playerReturnTab by rememberSaveable { mutableStateOf(MuzikTab.HOME) }
    var showAudioFx by rememberSaveable { mutableStateOf(false) }
    var audioFxSessionId by rememberSaveable { mutableStateOf(0) }
    var deviceMediaUri by rememberSaveable { mutableStateOf("") }
    var deviceMediaTitle by rememberSaveable { mutableStateOf("") }
    var deviceMediaSubtitle by rememberSaveable { mutableStateOf("") }
    var deviceMediaIsVideo by rememberSaveable { mutableStateOf(false) }
    var devicePlaylist by remember { mutableStateOf<List<DeviceMediaItem>>(emptyList()) }
    var devicePlaylistIndex by rememberSaveable { mutableStateOf(-1) }

    // Single playback owner (Bikash device bug: opening a new YouTube song
    // kept replaying the mobile/local song). The Player tab shows the local
    // page whenever deviceMediaUri is set, so a stale local URI hijacked
    // online playback and restarted the local track on every return.
    // Clearing the URI disposes LocalDeviceMediaPlayerPage, which stops and
    // releases its ExoPlayer; the local queue is forgotten with it.
    fun clearLocalPlayback() {
        deviceMediaUri = ""
        deviceMediaTitle = ""
        deviceMediaSubtitle = ""
        deviceMediaIsVideo = false
        devicePlaylist = emptyList()
        devicePlaylistIndex = -1
    }
    fun claimLocalPlayback() {
        // Local takes ownership: online service playback pauses and stays
        // paused (its queue is replaced next time online playback starts).
        observedPlayer?.pause()
    }
    // Online starts outside this shell (Shorts pager) claim ownership via
    // the hub; forget local playback the moment that happens.
    val onlinePlaybackClaim by MuzikPlaybackHub.onlinePlaybackClaim
        .collectAsStateWithLifecycle()
    LaunchedEffect(onlinePlaybackClaim) {
        if (onlinePlaybackClaim > 0 && deviceMediaUri.isNotBlank()) {
            clearLocalPlayback()
        }
    }
    // Leaving the Player tab releases the local ExoPlayer (dispose), so a
    // retained URI only caused the same local song to restart on return.
    // Forget it instead: local playback never resurrects by itself.
    LaunchedEffect(tab) {
        if (tab != MuzikTab.PLAYER && deviceMediaUri.isNotBlank()) {
            clearLocalPlayback()
        }
    }

    val localMediaRequest by MuzikPlaybackHub.localMediaRequest.collectAsStateWithLifecycle()
    LaunchedEffect(localMediaRequest) {
        val request = localMediaRequest ?: return@LaunchedEffect
        claimLocalPlayback()
        devicePlaylist = emptyList()
        devicePlaylistIndex = -1
        deviceMediaUri = request.uri
        deviceMediaTitle = request.title
        deviceMediaSubtitle = "Downloaded video or audio"
        deviceMediaIsVideo = request.mimeType.startsWith("video/")
        playerReturnTab = MuzikTab.LIBRARY
        playerFullscreen = false
        tab = MuzikTab.PLAYER
        MuzikPlaybackHub.clearLocalMediaRequest()
    }
    var librarySection by rememberSaveable {
        mutableStateOf(incomingLibrarySection.takeIf { it.isNotBlank() })
    }
    var settingsSection by rememberSaveable {
        mutableStateOf(incomingSettingsSection.takeIf { it.isNotBlank() })
    }
    val searchState = remember { SearchScreenState() }
    val homeState = remember { HomeScreenState() }
    val shortsState = remember { ShortsFeedState() }

    fun openSearchPage(query: String = "") {
        if (query.isBlank()) {
            searchState.activeSearchJob.value?.cancel()
            searchState.activeSearchMoreJob.value?.cancel()
            searchState.searchGeneration.value += 1
            searchState.query.value = ""
            searchState.submittedQuery.value = ""
            searchState.liveSuggestions.value = emptyList()
            searchState.suggestionsLoading.value = false
            searchState.results.value = emptyList()
            searchState.handler.value = null
            searchState.nextPage.value = null
            searchState.providerPages.value = emptyList()
            searchState.loading.value = false
            searchState.loadingMore.value = false
            searchState.providersPending.value = 0
            searchState.error.value = null
        }
        pendingQuery = query
        tab = MuzikTab.SEARCH
    }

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

    val windowColor = MaterialTheme.colorScheme.background
    LaunchedEffect(tab, playerFullscreen, launcherActivity, windowColor) {
        val activity = launcherActivity ?: return@LaunchedEffect
        val useLightSystemBars = windowColor.luminance() > 0.5f
        activity.window.statusBarColor = windowColor.toArgb()
        activity.window.navigationBarColor = windowColor.toArgb()
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = useLightSystemBars
        controller.isAppearanceLightNavigationBars = useLightSystemBars
        if ((tab == MuzikTab.PLAYER && playerFullscreen) || tab == MuzikTab.SHORTS) {
            // Immersive: no status bar (time/speed/battery), no system nav
            // buttons; edge swipe reveals them temporarily, exit restores.
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val playMainQueue: (PlayQueue) -> Unit = { queue ->
        playerReturnTab = tab
        // Online takes ownership: stop/forget local playback first so the
        // Player tab shows this online song, not the previous mobile song.
        clearLocalPlayback()
        MuzikPlaybackHub.claimOnlinePlayback()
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
            if (event == Lifecycle.Event.ON_STOP && !MuzikPipState.isInPictureInPicture) {
                val activePlayer = latestObservedPlayer.value
                if (activePlayer?.isAudioOnlyPlayback() == true) {
                    // Audio-only is a background transport mode. Restore the picture on return.
                    MuzikPipState.restoreVideoOnForeground = true
                } else if (PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean("muzik_pause_video_on_exit", true)
                ) {
                    pauseVideoPlayback(activePlayer)
                }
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

        val playerToRestore = observedPlayer
        if (MuzikPipState.restoreVideoOnForeground && playerToRestore != null) {
            runCatching { playerToRestore.setVideoSourceEnabled(true) }
                .onSuccess { MuzikPipState.restoreVideoOnForeground = false }
                .onFailure { failure ->
                    Log.w("MuzikPlayback", "Could not restore video after background audio", failure)
                }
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
                            isPortraitVideo = videoAspectRatio > 0f && videoAspectRatio < 1f,
                            isLoading = player.currentState.isLoading
                        )
                    } else {
                        null
                    }
                MuzikPlaybackHub.publish(snapshot)
            }
            delay(500)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!MuzikPipState.isInPictureInPicture
                && tab != MuzikTab.HOME
                && tab != MuzikTab.SHORTS
                && !(tab == MuzikTab.PLAYER && playerFullscreen)
            ) {
                MuzikTopBar(
                    snapshot = playerSnapshot,
                    downloadSnapshot = downloadSnapshot,
                    networkState = networkState,
                    imageLoader = imageLoader,
                    onOpenPlayer = { tab = MuzikTab.PLAYER },
                    onOpenDownloads = {
                        librarySection = "downloads"
                        tab = MuzikTab.LIBRARY
                    },
                    onTogglePlayback = {
                        if (observedPlayer?.isPlaying != true) clearLocalPlayback()
                        observedPlayer?.playPause()
                    },
                    onOpenSearch = { openSearchPage() },
                    onOpenEqualizer = {
                        // AudioFxPanel drives the own DjDspController, which
                        // broadcasts to every registered processor (online
                        // and local alike), so no online audio session is
                        // required to open it.
                        audioFxSessionId = observedPlayer?.audioSessionId ?: 0
                        showAudioFx = true
                    },
                    onOpenSettings = {
                        settingsSection = null
                        tab = MuzikTab.SETTINGS
                    },
                    showPlaybackPill = tab != MuzikTab.PLAYER,
                    showSearchAction = tab != MuzikTab.SEARCH
                )
            }
        },
        bottomBar = {
            if (!MuzikPipState.isInPictureInPicture
                && !(tab == MuzikTab.PLAYER && playerFullscreen)
                && (tab != MuzikTab.SHORTS || shortsChromeVisible)
            ) {
                MuzikFloatingDock(
                    compact = tab == MuzikTab.SHORTS,
                    tab = tab,
                    librarySection = librarySection,
                    settingsSection = settingsSection,
                    detailReturnTab = detailReturnTab,
                    onHome = { tab = MuzikTab.HOME },
                    onExplore = { openSearchPage() },
                    onShorts = {
                        playerReturnTab = MuzikTab.SHORTS
                        tab = MuzikTab.SHORTS
                    },
                    onLibrary = {
                        librarySection = null
                        tab = MuzikTab.LIBRARY
                    },
                    onSettings = {
                        settingsSection = null
                        tab = MuzikTab.SETTINGS
                    }
                )
            }
        }
    ) { padding ->
        // Subtle green-red-blue water wash behind the familiar layout.
        // Skipped on immersive Shorts/Player so video surfaces stay clean.
        Box(
            Modifier.fillMaxSize().then(
                if (tab == MuzikTab.SHORTS || tab == MuzikTab.PLAYER) Modifier
                else Modifier.qplayWaterWash(dark = windowColor.luminance() < 0.5f)
            )
        ) {
        when (tab) {
            MuzikTab.HOME -> HomePage(
                modifier = Modifier.padding(padding),
                networkState = networkState,
                imageLoader = imageLoader,
                homeState = homeState,
                serviceId = serviceId,
                playerSnapshot = playerSnapshot,
                onOpenPlayer = { tab = MuzikTab.PLAYER },
                onTogglePlayback = {
                    if (observedPlayer?.isPlaying != true) clearLocalPlayback()
                    observedPlayer?.playPause()
                },
                onOpenShorts = {
                    playerReturnTab = MuzikTab.SHORTS
                    tab = MuzikTab.SHORTS
                },
                onSearch = { selectedId, query ->
                    serviceId = selectedId
                    if (shellPreferences.getBoolean("muzik_remember_last_platform", true)) {
                        shellPreferences.edit().putInt("muzik_last_service_id", selectedId).apply()
                    }
                    openSearchPage(query)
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
                },
                onOpenDeviceMedia = {
                    librarySection = null
                    tab = MuzikTab.LIBRARY
                }
            )
            MuzikTab.SHORTS -> ShortsPage(
                // Full-bleed immersive: ignore Scaffold padding so the
                // pager draws edge-to-edge behind the system bars and
                // the auto-hiding dock (padding here was the black
                // top/bottom bars around Shorts).
                modifier = Modifier.fillMaxSize(),
                chromeVisible = shortsChromeVisible,
                imageLoader = imageLoader,
                feedState = shortsState,
                player = observedPlayer,
                networkState = networkState,
                onOpenPlayer = {
                    playerReturnTab = MuzikTab.SHORTS
                    tab = MuzikTab.PLAYER
                },
                onOpenDetail = { url ->
                    pendingAutoPlay = false
                    detailUrl = url
                    detailReturnTab = MuzikTab.SHORTS
                    tab = MuzikTab.DETAIL
                },
                onToggleChrome = { shortsChromeVisible = !shortsChromeVisible },
                onGoHome = { tab = MuzikTab.HOME }
            )
            MuzikTab.SEARCH -> SearchPage(
                modifier = Modifier.padding(padding),
                imageLoader = imageLoader,
                searchState = searchState,
                serviceId = serviceId,
                onServiceChanged = {
                    serviceId = it
                    if (shellPreferences.getBoolean("muzik_remember_last_platform", true)) {
                        shellPreferences.edit().putInt("muzik_last_service_id", it).apply()
                    }
                },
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
                mainPlayer = observedPlayer,
                onAutoPlayConsumed = { pendingAutoPlay = false },
                onBack = {
                    detailUrl = ""
                    tab = detailReturnTab
                },
                onOpenDownloads = {
                    librarySection = "downloads"
                    tab = MuzikTab.LIBRARY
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
                        claimLocalPlayback()
                        // Keep the queue only when it was just set for this
                        // exact item (device list); a stale queue from an
                        // earlier session must not auto-play old local songs.
                        if (devicePlaylist.getOrNull(devicePlaylistIndex)
                                ?.uri?.toString() != item.uri.toString()
                        ) {
                            devicePlaylist = emptyList()
                            devicePlaylistIndex = -1
                        }
                        deviceMediaUri = item.uri.toString()
                        deviceMediaTitle = item.title
                        deviceMediaSubtitle = item.subtitle
                        deviceMediaIsVideo = item.isVideo
                        playerReturnTab = MuzikTab.LIBRARY
                        playerFullscreen = false
                        tab = MuzikTab.PLAYER
                    },
                    onOpenDeviceQueue = { queue, index ->
                        devicePlaylist = queue
                        devicePlaylistIndex = index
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
                        clearLocalPlayback()
                        tab = playerReturnTab
                    },
                    playlist = devicePlaylist,
                    playlistIndex = devicePlaylistIndex,
                    onSelectPlaylistItem = { index ->
                        devicePlaylist.getOrNull(index)?.let { item ->
                            devicePlaylistIndex = index
                            deviceMediaUri = item.uri.toString()
                            deviceMediaTitle = item.title
                            deviceMediaSubtitle = item.subtitle
                            deviceMediaIsVideo = item.isVideo
                        }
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
                    isAppResumed = isResumed,
                    onFullscreenChange = { playerFullscreen = it },
                    onOpenDownloads = {
                        librarySection = "downloads"
                        tab = MuzikTab.LIBRARY
                    },
                    onBack = {
                        playerFullscreen = false
                        tab = playerReturnTab
                    }
                )
            }
        }
        } // qplayWaterWash Box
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
                MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(28.dp)
            )
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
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
    mainPlayer: Player? = null,
    onAutoPlayConsumed: () -> Unit,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onPlayQueue: (PlayQueue) -> Unit
) {
    val context = LocalContext.current
    val detailScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var detail by remember(url) { mutableStateOf<ExternalDetailData?>(null) }
    var loading by remember(url) { mutableStateOf(false) }
    var loadingMore by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var retryGeneration by remember(url) { mutableStateOf(0) }
    var showDownloadSheet by remember(url) { mutableStateOf(false) }
    var loadJob by remember(url) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var loadGeneration by remember(url) { mutableStateOf(0) }
    var tiktokPlayer by remember { mutableStateOf<TikTokNativePlayer?>(null) }
    var tiktokPlaying by remember(url) { mutableStateOf(false) }
    var tiktokError by remember(url) { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose { runCatching { tiktokPlayer?.release() }; tiktokPlayer = null }
    }
    DisposableEffect(lifecycleOwner, tiktokPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP ->
                    tiktokPlayer?.pause()
                Lifecycle.Event.ON_RESUME ->
                    if (tiktokPlaying) tiktokPlayer?.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun playTikTokDetail(short: TikTokPlayableShort) {
        runCatching { mainPlayer?.pause() }
        tiktokError = null
        val lane = tiktokPlayer ?: TikTokNativePlayer(context).also { created ->
            created.player.addListener(object : com.google.android.exoplayer2.Player.Listener {
                override fun onPlayerError(
                    err: com.google.android.exoplayer2.PlaybackException
                ) {
                    tiktokError = "TikTok stream could not play right now. Tap Retry."
                    tiktokPlaying = false
                }
            })
            tiktokPlayer = created
        }
        runCatching { lane.play(short, forceReload = true) }
            .onSuccess { tiktokPlaying = true }
            .onFailure { tiktokError = "TikTok playback failed right now."; tiktokPlaying = false }
    }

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
                val currentDetail = detail
                if (currentDetail != null && currentDetail.url == detailItem.url &&
                    currentDetail.nextPage == page
                ) {
                    detail = currentDetail.copy(
                        contentItems = currentDetail.contentItems + more.items,
                        nextPage = more.nextPage
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Exception) {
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
      loadJob?.cancel()
      val generation = ++loadGeneration
      loadJob = detailScope.launch {
        if (url.isBlank()) {
            error = context.getString(R.string.muzik_detail_no_link)
            return@launch
        }
        loading = true
        detail = null
        error = null
        tiktokPlayer?.pause()
        tiktokPlaying = false
        tiktokError = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                if (TikTokUrlMatcher.isTikTokVideoUrl(url)) {
                    if (!QPlaySourceSettings.isEnabled(context, QPLAY_TIKTOK_SERVICE_ID)) {
                        throw IllegalStateException(
                            "TikTok is turned off in Settings > Platforms & connectors. " +
                                "Turn it on there to open this link."
                        )
                    }
                    val resolved = YoutubeDlTikTokStreamResolver(context).resolveUrl(url)
                    val stats = resolved.durationSeconds?.takeIf { it > 0 }
                        ?.let { formatTime(it.toLong()) }.orEmpty()
                    return@withContext ExternalDetailData(
                        url = resolved.canonicalUrl,
                        kind = "Video",
                        title = resolved.title,
                        subtitle = "@" + resolved.creator.removePrefix("@"),
                        thumbnailUrl = resolved.thumbnailUrl,
                        description = "Playing natively inside QPlay (no browser).",
                        statText = stats,
                        playableStream = null,
                        tiktokShort = resolved
                    )
                }
                val service = NewPipe.getServiceByUrl(url)
                if (!QPlaySourceSettings.isEnabled(context, service.serviceId)) {
                    throw IllegalStateException(
                        service.serviceInfo.name +
                            " is turned off in Settings > Platforms & connectors. " +
                            "Turn it on there to open this link."
                    )
                }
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
            // Cancel pressed while the blocking extraction ran: drop the result
            // instead of resurrecting a page the user already cancelled.
            if (!currentCoroutineContext().isActive || generation != loadGeneration) return@launch
            detail = loaded
            // Consume before launching playback so an exception cannot leak the intent
            // into a later Detail navigation.
            val shouldAutoPlay = autoPlay &&
                (loaded.playableStream != null || loaded.tiktokShort != null)
            onAutoPlayConsumed()
            if (shouldAutoPlay) {
                loaded.tiktokShort?.let { playTikTokDetail(it) }
                    ?: loaded.playableStream?.let { onPlayQueue(SinglePlayQueue(it)) }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            if (generation == loadGeneration) {
                error = userFacingError(context, t, R.string.muzik_detail_load_error)
            }
        } finally {
            if (generation == loadGeneration && currentCoroutineContext().isActive) loading = false
        }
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
        if (loading && detail == null) {
            item {
                // Skeleton instead of a blank spinner page: the shape of the
                // coming video page, so a slow link still feels responsive.
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(236.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                    Box(
                        Modifier.fillMaxWidth(0.85f).height(22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Box(
                        Modifier.fillMaxWidth(0.5f).height(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Text(
                        "Loading link… slow network can take a while.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = {
                        loadJob?.cancel()
                        loading = false
                        error = "Loading cancelled. Tap Retry when the network is better."
                    }) { Text("Cancel") }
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
                val activeTikTokLane = tiktokPlayer
                val tiktokShort = detailItem.tiktokShort
                val isTikTokLoaded = tiktokShort != null && activeTikTokLane != null &&
                    activeTikTokLane.currentUrl == tiktokShort.canonicalUrl
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (tiktokShort != null) 420.dp else 236.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (tiktokShort != null) Color.Black else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = detailItem.playableStream != null || tiktokShort != null) {
                            if (tiktokShort != null) {
                                if (isTikTokLoaded && tiktokPlaying) {
                                    activeTikTokLane?.pause()
                                    tiktokPlaying = false
                                } else if (isTikTokLoaded) {
                                    activeTikTokLane?.resume()
                                    tiktokPlaying = true
                                } else {
                                    playTikTokDetail(tiktokShort)
                                }
                            } else {
                                detailItem.playableStream?.let { onPlayQueue(SinglePlayQueue(it)) }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = detailItem.thumbnailUrl,
                        imageLoader = imageLoader,
                        contentDescription = detailItem.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = if (tiktokShort != null) ContentScale.Fit else ContentScale.Crop
                    )
                    if (isTikTokLoaded && activeTikTokLane != null) {
                        TikTokNativeVideoSurface(
                            player = activeTikTokLane.player,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    val badgeServiceId = detailItem.playableStream?.serviceId
                        ?: if (tiktokShort != null) QPLAY_TIKTOK_SERVICE_ID else null
                    badgeServiceId?.let { id ->
                        QPlayPlatformIconBadge(
                            serviceId = id,
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        )
                    }
                    if ((detailItem.playableStream != null || tiktokShort != null) && !(isTikTokLoaded && tiktokPlaying)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.16f))
                        )
                        androidx.compose.material3.FilledIconButton(
                            onClick = {
                                if (tiktokShort != null) {
                                    if (isTikTokLoaded) {
                                        activeTikTokLane?.resume()
                                        tiktokPlaying = true
                                    } else {
                                        playTikTokDetail(tiktokShort)
                                    }
                                } else {
                                    detailItem.playableStream?.let { onPlayQueue(SinglePlayQueue(it)) }
                                }
                            },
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
                val tikTokShortItem = detailItem.tiktokShort
                if (tikTokShortItem != null) {
                    var tiktokPosMs by remember(tikTokShortItem.canonicalUrl) { mutableStateOf(0L) }
                    var tiktokDurMs by remember(tikTokShortItem.canonicalUrl) {
                        mutableStateOf((tikTokShortItem.durationSeconds?.toLong() ?: 0L) * 1_000L)
                    }
                    var tiktokScrubbing by remember(tikTokShortItem.canonicalUrl) { mutableStateOf(false) }
                    var tiktokScrubFraction by remember(tikTokShortItem.canonicalUrl) { mutableStateOf(0f) }
                    val laneForSeek = tiktokPlayer
                    val isLaneCurrent = laneForSeek != null &&
                        laneForSeek.currentUrl == tikTokShortItem.canonicalUrl
                    LaunchedEffect(isLaneCurrent, tiktokPlaying, tiktokScrubbing) {
                        while (isLaneCurrent && !tiktokScrubbing) {
                            tiktokPosMs = laneForSeek?.positionMs() ?: 0L
                            val reportedDur = runCatching { laneForSeek?.player?.duration ?: 0L }
                                .getOrDefault(0L)
                            if (reportedDur > 0L) tiktokDurMs = reportedDur
                            delay(250)
                        }
                    }
                    val sliderValue = if (tiktokScrubbing) {
                        tiktokScrubFraction
                    } else if (tiktokDurMs > 0L) {
                        (tiktokPosMs.toFloat() / tiktokDurMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isLaneCurrent && tiktokDurMs > 0L) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Slider(
                                    value = sliderValue,
                                    onValueChange = { fraction ->
                                        tiktokScrubbing = true
                                        tiktokScrubFraction = fraction
                                    },
                                    onValueChangeFinished = {
                                        val target = (tiktokScrubFraction * tiktokDurMs).toLong()
                                        runCatching { laneForSeek?.player?.seekTo(target) }
                                        tiktokPosMs = target
                                        tiktokScrubbing = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        formatTime(((sliderValue * tiktokDurMs).toLong() / 1_000L).coerceAtLeast(0L)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        if (laneForSeek?.isWaitingForPlayback == true) "Buffering…"
                                        else formatTime((tiktokDurMs / 1_000L).coerceAtLeast(0L)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (tiktokPlaying) {
                                        tiktokPlayer?.pause()
                                        tiktokPlaying = false
                                    } else {
                                        playTikTokDetail(tikTokShortItem)
                                    }
                                }
                            ) {
                                Text(if (tiktokPlaying) "Pause" else stringResource(R.string.muzik_play_now))
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { retryGeneration += 1 }
                            ) {
                                Text("Reload stream")
                            }
                        }
                        tiktokError?.let { msg ->
                            Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (detailItem.playableStream != null) {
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
            item {
                // Share + Save only. No Like/Subscribe: this app has no login.
                var detailSaved by remember(detailItem.url) { mutableStateOf(false) }
                var detailSaving by remember(detailItem.url) { mutableStateOf(false) }
                val saveItem = remember(detailItem.url) {
                    detailItem.playableStream?.let { info ->
                        StreamInfoItem(info.serviceId, info.url, info.name, info.streamType).apply {
                            setUploaderName(info.uploaderName)
                            setDuration(info.duration)
                            setViewCount(info.viewCount)
                            setThumbnailUrl(info.thumbnailUrl)
                        }
                    }
                }
                LaunchedEffect(detailItem.url) {
                    if (saveItem != null) {
                        detailSaved = withContext(Dispatchers.IO) {
                            runCatching {
                                MuzikPlaylistRepository.isFavorite(context, saveItem)
                            }.getOrDefault(false)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, detailItem.title)
                                putExtra(Intent.EXTRA_TEXT, detailItem.url)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(share, "Share")
                                )
                            }
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Text(" Share")
                    }
                    if (saveItem != null) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = !detailSaving,
                            onClick = {
                                detailSaving = true
                                detailScope.launch {
                                    detailSaved = withContext(Dispatchers.IO) {
                                        runCatching {
                                            MuzikPlaylistRepository.toggleFavorite(
                                                context, saveItem
                                            )
                                        }.getOrDefault(detailSaved)
                                    }
                                    detailSaving = false
                                    Toast.makeText(
                                        context,
                                        if (detailSaved) "Saved to Library"
                                        else "Removed from Library",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        ) {
                            Icon(
                                if (detailSaved) Icons.Default.Favorite
                                else Icons.Default.BookmarkBorder,
                                contentDescription = null
                            )
                            Text(if (detailSaved) " Saved" else " Save")
                        }
                    }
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
                itemsIndexed(detailItem.contentItems, key = { index, item -> "$index:${item.url}" }) { _, streamItem ->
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
                onDismiss = { showDownloadSheet = false },
                onOpenDownloads = onOpenDownloads
            )
        }
    }
}

// Home backdrop: no opaque base (theme background + shell glass wash show
// through, so White is not plain full-white); only patla RGB water waves.
private fun Modifier.flowRibbonBackdrop(dark: Boolean): Modifier = drawWithCache {
    val blueWave = Path().apply {
        moveTo(-size.width * 0.12f, size.height * 0.30f)
        cubicTo(size.width * 0.18f, size.height * 0.43f, size.width * 0.28f, size.height * 0.43f, size.width * 0.50f, size.height * 0.29f)
        cubicTo(size.width * 0.72f, size.height * 0.14f, size.width * 0.86f, size.height * 0.22f, size.width * 1.12f, size.height * 0.19f)
    }
    val coralWave = Path().apply {
        moveTo(-size.width * 0.12f, size.height * 0.66f)
        cubicTo(size.width * 0.19f, size.height * 0.51f, size.width * 0.31f, size.height * 0.78f, size.width * 0.56f, size.height * 0.69f)
        cubicTo(size.width * 0.80f, size.height * 0.59f, size.width * 0.89f, size.height * 0.79f, size.width * 1.12f, size.height * 0.65f)
    }
    val mintWave = Path().apply {
        moveTo(-size.width * 0.10f, size.height * 0.88f)
        cubicTo(size.width * 0.17f, size.height * 0.75f, size.width * 0.34f, size.height * 0.99f, size.width * 0.58f, size.height * 0.84f)
        cubicTo(size.width * 0.82f, size.height * 0.69f, size.width * 0.93f, size.height * 0.94f, size.width * 1.12f, size.height * 0.81f)
    }
    val blueBrush = Brush.linearGradient(
        listOf(Color(0xFF3A86FF).copy(alpha = if (dark) 0.08f else 0.05f), Color(0xFF8FC1FF).copy(alpha = if (dark) 0.05f else 0.03f))
    )
    val coralBrush = Brush.linearGradient(
        listOf(Color(0xFFE5484D).copy(alpha = if (dark) 0.06f else 0.04f), Color(0xFFFF9AA5).copy(alpha = if (dark) 0.04f else 0.025f))
    )
    val mintBrush = Brush.linearGradient(
        listOf(Color(0xFF2FBF71).copy(alpha = if (dark) 0.07f else 0.045f), Color(0xFF7FE0AE).copy(alpha = if (dark) 0.045f else 0.03f))
    )
    onDrawBehind {
        drawPath(blueWave, blueBrush, style = Stroke(width = 28.dp.toPx(), cap = StrokeCap.Round))
        drawPath(coralWave, coralBrush, style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round))
        drawPath(mintWave, mintBrush, style = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round))
    }
}


/** Platform badge: tiny coloured initial chip in the thumbnail corner,
 *  icon-only (no name text) — see QPlayPlatformBadge.kt. */
private fun qplayPlatformName(item: StreamInfoItem): String =
    ServiceList.getById(item.serviceId)?.serviceInfo?.name
        ?: if (item.serviceId == QPLAY_TIKTOK_SERVICE_ID) "TikTok" else "QPlay"

private fun qplayPlatformColor(serviceId: Int): Color = qplayPlatformDotColor(serviceId)

@Composable
private fun QPlayPlatformBadge(
    item: StreamInfoItem,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 24.dp,
    label: String? = null
) {
    QPlayPlatformIconBadge(
        serviceId = item.serviceId, modifier = modifier, size = size, label = label
    )
}

/** Thumbnail with honest fallback: while loading, a shimmering
 *  gradient + icon placeholder (never a black box); blank/broken
 *  covers (e.g. AcFun) keep the branded placeholder. The request is
 *  size-capped so a full-resolution cover is not decoded for a card. */
@Composable
private fun QPlayThumbnail(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val url = qplayNormalizeThumbnailUrl(item.thumbnailUrl)
    var failed by remember(url) { mutableStateOf(url == null) }
    var loaded by remember(url) { mutableStateOf(false) }
    // Transient CDN/network failures used to leave a permanent
    // placeholder: retry twice with backoff (400ms, then 800ms)
    // before giving up. Keying the image by attempt below forces a
    // fresh load instead of replaying the cached error state.
    var attempt by remember(url) { mutableStateOf(0) }
    var waitingRetry by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url, waitingRetry, attempt) {
        if (waitingRetry) {
            delay(400L shl attempt)
            attempt += 1
            waitingRetry = false
        }
    }
    val request = remember(url, attempt) {
        url?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(720, 720)
                .build()
        }
    }
    Box(modifier.background(Color(0xFF182532)), contentAlignment = Alignment.Center) {
        if (!loaded) {
            // Static gradient placeholder avoids spawning one infinite
            // animation clock per card while scrolling LazyColumn feeds.
            val placeholderBrush = remember {
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF182C42),
                        Color(0xFF26496D),
                        Color(0xFF182C42)
                    )
                )
            }
            Box(Modifier.fillMaxSize().background(placeholderBrush))
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.VideoLibrary, contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(40.dp))
                Text(qplayPlatformName(item), color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (!failed && !waitingRetry && request != null) {
            key(attempt) {
                AsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onSuccess = { loaded = true },
                    onError = {
                        if (attempt < 2) {
                            waitingRetry = true
                        } else {
                            failed = true
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun FlowHeroCard(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    providerName: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(2.05f)
            .border(
                1.5.dp,
                Brush.linearGradient(listOf(Color(0xFF83C9F4), Color(0xFFB8EEDB), Color(0xFFFFCBB8))),
                RoundedCornerShape(26.dp)
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF182532)),
        elevation = CardDefaults.cardElevation(defaultElevation = 7.dp)
    ) {
        Box(Modifier.fillMaxSize()) {
            QPlayThumbnail(item, imageLoader, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.02f), Color.Transparent, Color.Black.copy(alpha = 0.82f))
                    )
                )
            )
            QPlayPlatformBadge(item, Modifier.align(Alignment.TopStart).padding(8.dp))
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(50.dp),
                color = Color.White.copy(alpha = 0.88f),
                shadowElevation = 8.dp
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Open video",
                    tint = Color(0xFF1D3342),
                    modifier = Modifier.padding(12.dp).size(34.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    item.uploaderName.orEmpty().ifBlank { providerName },
                    color = Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.duration > 0L) {
                    Text(formatTime(item.duration), color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun FlowCompactCard(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.height(210.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                QPlayThumbnail(item, imageLoader, Modifier.fillMaxSize())
                QPlayPlatformBadge(item, Modifier.align(Alignment.TopStart).padding(8.dp))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    item.uploaderName.orEmpty().ifBlank { "Video" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FlowFeedRow(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    providerName: String,
    onClick: () -> Unit
) {
    // Clean large video card: full-width 16:9 thumbnail, title, channel,
    // and only Share + Save actions (no Like/Subscribe: no login in this app).
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(item.url) { mutableStateOf(false) }
    var saving by remember(item.url) { mutableStateOf(false) }
    // Offline title translate: per-card toggle, shown only when the
    // dictionary would actually change this title. No network.
    var showTranslatedTitle by remember(item.url) { mutableStateOf(false) }
    val canTranslateTitle = remember(item.name) {
        QPlayTitleTranslate.canTranslate(item.name)
    }
    val translatedTitle = remember(item.name) {
        if (canTranslateTitle) QPlayTitleTranslate.translateTitle(item.name)
        else item.name
    }
    LaunchedEffect(item.url) {
        saved = withContext(Dispatchers.IO) {
            runCatching { MuzikPlaylistRepository.isFavorite(context, item) }
                .getOrDefault(false)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                QPlayThumbnail(item, imageLoader, Modifier.fillMaxSize())
                QPlayPlatformBadge(item, Modifier.align(Alignment.TopStart).padding(8.dp))
                if (item.duration > 0L) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.78f)
                    ) {
                        Text(
                            formatTime(item.duration),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (showTranslatedTitle) translatedTitle else item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOf(item.uploaderName.orEmpty(), qplayPlatformName(item))
                            .filter { it.isNotBlank() }.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (canTranslateTitle) {
                        TextButton(
                            onClick = { showTranslatedTitle = !showTranslatedTitle },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text(
                                if (showTranslatedTitle) "Show original" else "Translate title",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, item.name)
                        putExtra(Intent.EXTRA_TEXT, item.url)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(share, "Share video"))
                    }
                }) {
                    Icon(Icons.Default.Share, contentDescription = "Share")
                }
                IconButton(
                    onClick = {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                saved = withContext(Dispatchers.IO) {
                                    runCatching {
                                        MuzikPlaylistRepository.toggleFavorite(context, item)
                                    }.getOrDefault(saved)
                                }
                                saving = false
                                Toast.makeText(
                                    context,
                                    if (saved) "Saved to Library" else "Removed from Library",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    enabled = !saving
                ) {
                    Icon(
                        if (saved) Icons.Default.Favorite else Icons.Default.BookmarkBorder,
                        contentDescription = if (saved) "Saved" else "Save",
                        tint = if (saved) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun QPlayNetworkBanner(
    networkState: QPlayNetworkState,
    modifier: Modifier = Modifier
) {
    val background = when (networkState.availability) {
        QPlayNetworkAvailability.OFFLINE -> MaterialTheme.colorScheme.errorContainer
        QPlayNetworkAvailability.LIMITED -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val accent = when (networkState.availability) {
        QPlayNetworkAvailability.OFFLINE -> MaterialTheme.colorScheme.error
        QPlayNetworkAvailability.LIMITED -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = background) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(9.dp).background(accent, RoundedCornerShape(50)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(networkState.shortLabel, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge)
                Text(networkState.detailMessage,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomePage(
    modifier: Modifier,
    networkState: QPlayNetworkState,
    imageLoader: ImageLoader,
    homeState: HomeScreenState,
    serviceId: Int,
    playerSnapshot: PlayerSnapshot?,
    onOpenPlayer: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSearch: (Int, String) -> Unit,
    onOpenShorts: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenPlatforms: () -> Unit,
    onOpenDeviceMedia: () -> Unit
) {
    val context = LocalContext.current
    val mediaPermissionPreferences = remember(context) {
        PreferenceManager.getDefaultSharedPreferences(context)
    }
    var showMediaPermissionIntro by rememberSaveable { mutableStateOf(false) }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mediaPermissionPreferences.edit()
            .putBoolean("muzik_media_access_prompted", true)
            .apply()
    }
    LaunchedEffect(context) {
        if (!DeviceMediaStore.hasReadPermissions(context)
            && !mediaPermissionPreferences.getBoolean("muzik_media_access_prompted", false)
        ) {
            showMediaPermissionIntro = true
        }
    }
    var quickQuery by rememberSaveable { mutableStateOf("") }
    var linkQuery by rememberSaveable { mutableStateOf("") }
    var quickSearchServiceId by rememberSaveable { mutableStateOf(-1) }
    val homeScope = rememberCoroutineScope()
    val searchEngines = remember(context) { availableSearchEngines(context) }
    var feed by homeState.feed
    var loading by homeState.loading
    var loadingMore by homeState.loadingMore
    var activeHomeMoreJob by homeState.activeHomeMoreJob
    var feedError by homeState.feedError
    var retryGeneration by homeState.retryGeneration
    var quickSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var suggestionsLoading by remember { mutableStateOf(false) }
    var recentlyWatched by remember { mutableStateOf<List<StreamInfoItem>>(emptyList()) }
    // TikTok chip stays right on Home and loads both short & longer public TikTok videos;
    // users can still open Shorts manually if they want vertical swipe.
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                quickQuery = spoken
                onSearch(quickSearchServiceId, spoken)
            }
        }
    }

    LaunchedEffect(context) {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val historyEnabled = preferences.getBoolean(
            context.getString(R.string.enable_watch_history_key), true
        )
        if (!historyEnabled) {
            recentlyWatched = emptyList()
            return@LaunchedEffect
        }
        recentlyWatched = withContext(Dispatchers.IO) {
            try {
                HistoryRecordManager(context).getStreamHistory()
                    .blockingFirst()
                    .take(8)
                    .map { it.toStreamInfoItem() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    LaunchedEffect(quickQuery, quickSearchServiceId) {
        val term = quickQuery.trim()
        if (term.length < 2) {
            quickSuggestions = emptyList()
            suggestionsLoading = false
            return@LaunchedEffect
        }
        delay(320)
        suggestionsLoading = true
        try {
            val selected = if (quickSearchServiceId == -1 ||
                quickSearchServiceId == QPLAY_TIKTOK_SERVICE_ID
            ) {
                searchEngines.firstOrNull() ?: ServiceList.YouTube
            } else {
                ServiceList.getById(quickSearchServiceId) ?: ServiceList.YouTube
            }
            val suggestions = withContext(Dispatchers.IO) {
                selected.getSuggestionExtractor().suggestionList(term)
            }
            quickSuggestions = suggestions
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(term, ignoreCase = true) }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .take(6)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            quickSuggestions = emptyList()
        } finally {
            suggestionsLoading = false
        }
    }

    DisposableEffect(homeState) {
        onDispose {
            activeHomeMoreJob?.cancel()
            activeHomeMoreJob = null
            loadingMore = false
        }
    }

    fun submitQuickSearch() {
        val term = quickQuery.trim()
        if (term.isEmpty()) return
        if (TikTokUrlMatcher.isTikTokVideoUrl(term)) {
            onOpenDetail(term)
            return
        }
        val targetService = if (quickSearchServiceId == QPLAY_TIKTOK_SERVICE_ID) -1
            else quickSearchServiceId
        onSearch(targetService, term)
    }

    fun submitVideoLink() {
        val link = linkQuery.trim()
        if (!link.startsWith("https://", ignoreCase = true)
            && !link.startsWith("http://", ignoreCase = true)
        ) {
            Toast.makeText(context, "Enter a complete http or https video link.", Toast.LENGTH_SHORT).show()
            return
        }
        onOpenDetail(link)
    }

    // Tapping TikTok stays on Home and shows direct playable video cards (short & long).

    fun loadMoreFeed() {
        val currentFeed = feed ?: return
        if (currentFeed.sources.isEmpty() || loadingMore || activeHomeMoreJob?.isActive == true) return
        loadingMore = true
        feedError = null
        activeHomeMoreJob = homeScope.launch {
            try {
                val pageResults = withContext(Dispatchers.IO) {
                    coroutineScope {
                        currentFeed.sources.map { cursor ->
                            async {
                                try {
                                    val selected = ServiceList.getById(cursor.serviceId)
                                        ?: throw IllegalStateException("This video source is no longer available.")
                                    if (QPlaySourceCircuitBreaker.isOpen(cursor.serviceId)) {
                                        throw IllegalStateException(
                                            "Source temporarily unavailable.")
                                    }
                                    val page = withTimeoutOrNull(25_000L) {
                                        QPlayNetworkRequestGate.withPermit {
                                            KioskInfo.getMoreItems(selected, cursor.url, cursor.page)
                                        }
                                    } ?: throw IllegalStateException(
                                        "Source timed out loading more.")
                                    QPlaySourceCircuitBreaker.recordSuccess(cursor.serviceId)
                                    HomeFeedSourceResult(
                                        serviceId = cursor.serviceId,
                                        url = cursor.url,
                                        items = page.items,
                                        nextPage = page.nextPage
                                    )
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (failure: Throwable) {
                                    QPlaySourceCircuitBreaker.recordFailure(cursor.serviceId, failure = failure)
                                    val name = ServiceList.getById(cursor.serviceId)?.serviceInfo?.name
                                        ?: "Provider"
                                    Log.w("MuzikHome", "Loading another page failed for $name", failure)
                                    HomeFeedSourceResult(
                                        serviceId = cursor.serviceId,
                                        url = cursor.url,
                                        items = emptyList(),
                                        nextPage = cursor.page,
                                        failure = name
                                    )
                                }
                            }
                        }.awaitAll()
                    }
                }
                if (quickSearchServiceId == currentFeed.serviceFilterId
                    && feed?.serviceFilterId == currentFeed.serviceFilterId
                ) {
                    val updatedItems = currentFeed.itemsByService.toMutableMap()
                    pageResults.forEach { result ->
                        if (result.items.isNotEmpty()) {
                            updatedItems[result.serviceId] =
                                updatedItems[result.serviceId].orEmpty() + result.items
                        }
                    }
                    val updatedSources = pageResults.mapNotNull { result ->
                        if (result.nextPage == null) {
                            null
                        } else {
                            DiscoverFeedSource(result.serviceId, result.url.orEmpty(), result.nextPage)
                        }
                    }
                    feed = currentFeed.copy(
                        itemsByService = updatedItems,
                        sources = updatedSources
                    )
                    val failedProviders = pageResults.mapNotNull { it.failure }.distinct()
                    if (failedProviders.isNotEmpty()) {
                        feedError = "Some sources could not load more videos: ${failedProviders.joinToString()}. Tap Retry to continue."
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                if (quickSearchServiceId == currentFeed.serviceFilterId
                    && feed?.serviceFilterId == currentFeed.serviceFilterId
                ) {
                    feedError = userFacingError(context, failure, R.string.muzik_home_feed_error)
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    loadingMore = false
                    activeHomeMoreJob = null
                }
            }
        }
    }

    LaunchedEffect(networkState.availability) {
        if (networkState.hasValidatedInternet && !loading && feedError != null) {
            retryGeneration += 1
        }
    }

    LaunchedEffect(quickSearchServiceId, retryGeneration) {
        if (feed?.serviceFilterId == quickSearchServiceId && feedError == null) return@LaunchedEffect
        activeHomeMoreJob?.cancel()
        activeHomeMoreJob = null
        loadingMore = false
        loading = true
        feed = null
        feedError = null
        try {
            val requestedFilter = quickSearchServiceId
            if (requestedFilter == QPLAY_TIKTOK_SERVICE_ID) {
                if (!QPlaySourceSettings.isEnabled(context, QPLAY_TIKTOK_SERVICE_ID)) {
                    feedError = "TikTok is turned off in Settings > Platforms & connectors."
                    return@LaunchedEffect
                }
                val found = withTimeoutOrNull(30_000L) {
                    TikTokYoutubeDlCandidateSource(context).loadCandidates(
                        forceRefresh = retryGeneration > 0,
                        includeLonger = true
                    )
                }
                if (quickSearchServiceId != requestedFilter) return@LaunchedEffect
                when {
                    found == null -> {
                        feedError = "TikTok timed out on this network. Check connection or VPN and tap Retry."
                    }
                    found.isEmpty() -> {
                        feedError = "TikTok returned no videos right now. You can also paste any public TikTok link above."
                    }
                    else -> {
                        val mapped = found.map { c ->
                            StreamInfoItem(
                                QPLAY_TIKTOK_SERVICE_ID,
                                c.canonicalUrl,
                                c.title,
                                StreamType.VIDEO_STREAM
                            ).apply {
                                thumbnailUrl = c.thumbnailUrl
                                uploaderName = "@" + c.creator.removePrefix("@")
                                duration = c.durationSeconds?.toLong() ?: -1L
                                setShortFormContent((c.durationSeconds ?: 0) in 1..180)
                            }
                        }
                        feed = DiscoverFeed(
                            title = "TikTok videos",
                            itemsByService = mapOf(QPLAY_TIKTOK_SERVICE_ID to mapped),
                            sources = emptyList(),
                            serviceFilterId = QPLAY_TIKTOK_SERVICE_ID
                        )
                        feedError = null
                    }
                }
                return@LaunchedEffect
            }
            val selectedServices = (if (requestedFilter == -1) {
                // All Mix: only feed-capable sources (link-only services
                // have no kiosk and only added failures + gate queueing).
                // YouTube first so something shows fast on slow networks.
                searchEngines
                    .filter { service ->
                        runCatching {
                            service.kioskList.defaultKioskExtractor != null
                        }.getOrDefault(false)
                    }
                    .filter { !QPlaySourceCircuitBreaker.isOpen(it.serviceId) }
                    .sortedBy { if (it.serviceId == ServiceList.YouTube.serviceId) 0 else 1 }
                    .ifEmpty { listOf(ServiceList.YouTube) }
            } else {
                listOf(ServiceList.getById(requestedFilter) ?: ServiceList.YouTube)
            }).distinctBy { it.serviceId }
            val feedTitle = if (requestedFilter == -1) {
                "World Video Hub · All Mix"
            } else {
                "${selectedServices.first().serviceInfo.name} discovery"
            }
            // Progressive: show each source as soon as it lands instead of
            // waiting for the slowest platform (the old awaitAll left All
            // Mix on a spinner for minutes at ~20 KB/s). One broken source
            // never blocks or empties the rest.
            val itemsByService = mutableMapOf<Int, List<StreamInfoItem>>()
            val sources = mutableListOf<DiscoverFeedSource>()
            val failedProviders = mutableListOf<String>()
            coroutineScope {
                selectedServices.map { selected ->
                    async(Dispatchers.IO) {
                        try {
                            val extractor = selected.kioskList.defaultKioskExtractor
                                ?: throw IllegalStateException("No discovery feed is available.")
                            val info = withTimeoutOrNull(15_000L) {
                                QPlayNetworkRequestGate.withPermit {
                                    extractor.fetchPage()
                                    KioskInfo.getInfo(extractor)
                                }
                            } ?: throw IllegalStateException(
                                "${selected.serviceInfo.name} feed timed out.")
                            QPlaySourceCircuitBreaker.recordSuccess(selected.serviceId)
                            HomeFeedSourceResult(
                                serviceId = selected.serviceId,
                                url = extractor.url,
                                items = info.relatedItems,
                                nextPage = info.nextPage
                            )
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (failure: Throwable) {
                            QPlaySourceCircuitBreaker.recordFailure(selected.serviceId, failure = failure)
                            Log.w("MuzikHome", "Initial feed failed for ${selected.serviceInfo.name}", failure)
                            HomeFeedSourceResult(
                                serviceId = selected.serviceId,
                                url = null,
                                items = emptyList(),
                                nextPage = null,
                                failure = selected.serviceInfo.name
                            )
                        }
                    }
                }.forEach { deferred ->
                    launch {
                        val result = deferred.await()
                        if (quickSearchServiceId != requestedFilter) return@launch
                        if (result.items.isNotEmpty()) {
                            // Cap the initial take per service; load-more
                            // appends later pages on top of this.
                            itemsByService[result.serviceId] =
                                result.items.take(QPLAY_DISCOVER_INITIAL_PER_SERVICE)
                        }
                        if (result.url != null && result.nextPage != null) {
                            sources += DiscoverFeedSource(
                                result.serviceId, result.url, result.nextPage
                            )
                        }
                        result.failure?.let { failedProviders += it }
                        if (itemsByService.isNotEmpty()) {
                            feed = DiscoverFeed(
                                title = feedTitle,
                                itemsByService = itemsByService.toMap(),
                                sources = sources.toList(),
                                serviceFilterId = requestedFilter
                            )
                            feedError = null
                        }
                    }
                }
            }
            if (quickSearchServiceId == requestedFilter && feed == null) {
                feedError = if (failedProviders.isNotEmpty()) {
                    "No discovery feed could be loaded from: ${failedProviders.distinct().joinToString()}."
                } else {
                    context.getString(R.string.muzik_home_feed_empty)
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            feedError = if (quickSearchServiceId == QPLAY_TIKTOK_SERVICE_ID) {
                TikTokFailureClassifier.hint(failure)
                    ?: "TikTok videos could not be loaded on this network. Check VPN/connection or paste a public TikTok link above."
            } else {
                userFacingError(context, failure, R.string.muzik_home_feed_error)
            }
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }

    val providerName = when (quickSearchServiceId) {
        -1 -> "All Mix"
        QPLAY_TIKTOK_SERVICE_ID -> "TikTok"
        else -> ServiceList.getById(quickSearchServiceId)?.serviceInfo?.name ?: "Supported source"
    }
    val feedItems = feed?.items.orEmpty()
    val heroItem = remember(feedItems) { feedItems.firstOrNull() }
    val moreCards = remember(feedItems) { feedItems.drop(1).take(2) }
    val rowItems = remember(feedItems) {
        feedItems.drop(3).distinctBy { "${it.serviceId}:${it.url}" }
    }
    val homeListState = rememberLazyListState()

    LaunchedEffect(
        homeListState, feed?.items?.size, feed?.sources?.size,
        loading, loadingMore, feedError, quickSearchServiceId
    ) {
        if (!loading && !loadingMore && feed?.sources?.isNotEmpty() == true && feedError == null) {
            snapshotFlow {
                val layout = homeListState.layoutInfo
                layout.totalItemsCount to (layout.visibleItemsInfo.lastOrNull()?.index ?: -1)
            }.collect { (totalItems, lastVisible) ->
                if (totalItems > 0 && lastVisible >= totalItems - 3) {
                    loadMoreFeed()
                }
            }
        }
    }

    LazyColumn(
        state = homeListState,
        modifier = modifier.fillMaxSize().imePadding().flowRibbonBackdrop(isDark),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    MuzikMark(Modifier.size(32.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(
                            "QPlay",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "WORLD VIDEO HUB",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onOpenShorts) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = "Open QPlay Shorts",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(
                    "YouTube · TikTok · Bilibili · NicoNico · Dailymotion · Odysee · Rumble · more",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (networkState.availability != QPlayNetworkAvailability.ONLINE
                    || networkState.downstreamKbps in 1..1_200
                ) {
                    QPlayNetworkBanner(networkState, Modifier.fillMaxWidth())
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = linkQuery,
                        onValueChange = { linkQuery = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Paste a video URL…") },
                        leadingIcon = { Text("URL", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitVideoLink() })
                    )
                    Button(
                        onClick = { submitVideoLink() },
                        enabled = linkQuery.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(54.dp)
                    ) {
                        Text("Open")
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                OutlinedTextField(
                    value = quickQuery,
                    onValueChange = { quickQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 3.dp),
                    placeholder = { Text("Search videos, creators, or platforms…") },
                    leadingIcon = {
                        IconButton(onClick = { onSearch(quickSearchServiceId, "") }) {
                            Icon(Icons.Default.Search, contentDescription = "Open full search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (quickQuery.isNotBlank()) {
                                IconButton(onClick = { quickQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                            IconButton(onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your search")
                                }
                                runCatching { speechLauncher.launch(intent) }
                                    .onFailure {
                                        Toast.makeText(context, "Voice search is unavailable on this device.", Toast.LENGTH_SHORT).show()
                                    }
                            }) {
                                Icon(Icons.Default.Mic, contentDescription = "Voice search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    shape = RoundedCornerShape(50.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitQuickSearch() })
                )
            }
        }

        if (quickQuery.trim().length >= 2 && (quickSuggestions.isNotEmpty() || suggestionsLoading)) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Search suggestions", style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            if (suggestionsLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        quickSuggestions.forEach { suggestion ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        quickQuery = suggestion
                                        onSearch(quickSearchServiceId, suggestion)
                                    }.padding(vertical = 9.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp))
                                Text(suggestion, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }

        if (playerSnapshot != null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenPlayer),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    shadowElevation = 2.dp
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AsyncImage(
                            model = playerSnapshot.thumbnailUrl,
                            imageLoader = imageLoader,
                            contentDescription = null,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(playerSnapshot.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            Text("Now playing", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onTogglePlayback) {
                            Icon(
                                if (playerSnapshot.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playerSnapshot.isPlaying) "Pause" else "Resume"
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = quickSearchServiceId == -1,
                        onClick = { quickSearchServiceId = -1 },
                        label = { Text("🔥 All Mix") }
                    )
                    searchEngines.forEach { service ->
                        FilterChip(
                            selected = quickSearchServiceId == service.serviceId,
                            onClick = { quickSearchServiceId = service.serviceId },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        Modifier.size(7.dp).background(
                                            qplayPlatformColor(service.serviceId),
                                            RoundedCornerShape(50)
                                        )
                                    )
                                    Text(service.serviceInfo.name, maxLines = 1)
                                }
                            }
                        )
                    }
                    // TikTok tab stays on Home and lists direct short + long video cards.
                    FilterChip(
                        selected = quickSearchServiceId == QPLAY_TIKTOK_SERVICE_ID,
                        onClick = {
                            quickSearchServiceId = QPLAY_TIKTOK_SERVICE_ID
                            feedError = null
                        },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    Modifier.size(7.dp).background(
                                        qplayPlatformColor(QPLAY_TIKTOK_SERVICE_ID),
                                        RoundedCornerShape(50)
                                    )
                                )
                                Text("TikTok", maxLines = 1)
                            }
                        }
                    )
                    AssistChip(
                        onClick = onOpenPlatforms,
                        label = { Text("＋ Platforms") },
                        leadingIcon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) }
                    )
                    AssistChip(
                        onClick = onOpenDeviceMedia,
                        label = { Text("Phone Gallery") },
                        leadingIcon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) }
                    )
                }
                if (quickSearchServiceId == QPLAY_TIKTOK_SERVICE_ID) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Showing direct TikTok videos (short & long)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AssistChip(
                            onClick = onOpenShorts,
                            label = { Text("Shorts mode") }
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Fresh picks  ·  $providerName",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Discover content from the selected source",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }

        if (feedError != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(feedError!!, color = MaterialTheme.colorScheme.onErrorContainer)
                        Button(
                            onClick = {
                                QPlaySourceCircuitBreaker.resetAll()
                                if (feed?.sources?.isNotEmpty() == true) loadMoreFeed()
                                else retryGeneration += 1
                            },
                            enabled = !loading && !loadingMore
                        ) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        } else if (loading && feedItems.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ) {
                    Row(
                        Modifier.padding(20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text("  Finding fresh videos…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (heroItem != null) {
            item {
                FlowHeroCard(
                    item = heroItem,
                    imageLoader = imageLoader,
                    providerName = providerName,
                    onClick = { onOpenDetail(heroItem.url) }
                )
            }
        }

        if (moreCards.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "More to explore",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        moreCards.forEach { item ->
                            FlowCompactCard(
                                item = item,
                                imageLoader = imageLoader,
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenDetail(item.url) }
                            )
                        }
                    }
                }
            }
        }

        if (recentlyWatched.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Recently watched", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Pick up where you left off", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        recentlyWatched.forEach { watched ->
                            Card(
                                modifier = Modifier.width(245.dp).height(94.dp)
                                    .clickable { onOpenDetail(watched.url) },
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(width = 92.dp, height = 72.dp)) {
                                        AsyncImage(
                                            model = watched.thumbnailUrl,
                                            imageLoader = imageLoader,
                                            contentDescription = watched.name,
                                            modifier = Modifier.fillMaxSize()
                                                .clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        QPlayPlatformBadge(
                                            watched,
                                            Modifier.align(Alignment.TopStart).padding(8.dp),
                                            size = 20.dp
                                        )
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(watched.name, style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(watched.uploaderName.orEmpty(), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (rowItems.isNotEmpty()) {
            item {
                Text(
                    "More from $providerName",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            items(
                items = rowItems,
                key = { "${it.serviceId}:${it.url}" },
                contentType = { "feed_row" }
            ) { item ->
                FlowFeedRow(
                    item = item,
                    imageLoader = imageLoader,
                    providerName = providerName,
                    onClick = { onOpenDetail(item.url) }
                )
            }
        }

        if (feed?.sources?.isNotEmpty() == true) {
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
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (showMediaPermissionIntro) {
        AlertDialog(
            onDismissRequest = {
                showMediaPermissionIntro = false
                mediaPermissionPreferences.edit()
                    .putBoolean("muzik_media_access_prompted", true)
                    .apply()
            },
            icon = {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        Icons.Default.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.padding(13.dp).size(34.dp)
                    )
                }
            },
            title = { Text("Access your phone media") },
            text = {
                Text(
                    "Allow Muzik to list and play music and videos stored on this device. Your media stays on your phone and is not uploaded."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMediaPermissionIntro = false
                        mediaPermissionPreferences.edit()
                            .putBoolean("muzik_media_access_prompted", true)
                            .apply()
                        mediaPermissionLauncher.launch(DeviceMediaStore.requestPermissions())
                    }
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showMediaPermissionIntro = false
                        mediaPermissionPreferences.edit()
                            .putBoolean("muzik_media_access_prompted", true)
                            .apply()
                    }
                ) { Text("Not now") }
            }
        )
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

private fun availableSearchEngines(context: Context): List<StreamingService> {
    val builtInIds = ServiceList.builtIn().map { it.serviceId }.toSet()
    val installedPlugins = PluginManager.getInstalled(context)
    // Zero-browser rule: no TikTok; Instagram/Facebook are link-only
    // (no search factory, so they never enter chips/All Mix/search).
    val supportedPluginNames = setOf(
        "SoundCloud", "Bandcamp", "PeerTube", "media.ccc.de", "Twitch"
    )

    return ServiceList.all().filter { service ->
        val approvedProvider = if (service.serviceId in builtInIds) {
            true
        } else {
            val manifest = PluginManager.getLoadedManifest(service.serviceId)
            val installed = manifest?.let { loaded ->
                installedPlugins.firstOrNull { it.pluginId == loaded.pluginId }
            }
            // A third-party source is selectable only after the user has installed it,
            // its signed package has loaded, and its service name is on the supported list.
            installed != null && supportedPluginNames.any {
                it.equals(service.serviceInfo.name, ignoreCase = true)
            }
        }
        // Per-source switch (Platforms page): off = out of All Mix/chips/search.
        approvedProvider && QPlaySourceSettings.isEnabled(context, service.serviceId) &&
            runCatching {
            service.searchQHFactory?.availableContentFilter
                ?.filterGroups
                ?.any { group -> group.filterItems.isNotEmpty() } == true
        }.getOrDefault(false)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortsPage(
    modifier: Modifier,
    chromeVisible: Boolean = true,
    imageLoader: ImageLoader,
    feedState: ShortsFeedState,
    player: Player?,
    networkState: QPlayNetworkState,
    onOpenPlayer: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onToggleChrome: () -> Unit = {},
    onGoHome: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shortsPreferences = remember(context) {
        PreferenceManager.getDefaultSharedPreferences(context)
    }
    fun seenShortIds(): MutableSet<String> =
        (shortsPreferences.getStringSet("qplay_shorts_seen", emptySet())
            ?: emptySet()).toMutableSet()
    fun markShortSeen(item: StreamInfoItem) {
        // Per-platform key: bare ids collide across platforms.
        val seen = seenShortIds()
        if (seen.add(QPlayShortsMix.key(item))) {
            // Cap history so the set never grows without bound.
            val capped = if (seen.size > 600) seen.drop(seen.size - 600).toSet() else seen
            shortsPreferences.edit().putStringSet("qplay_shorts_seen", capped).apply()
        }
    }
    val shorts by feedState.items
    val sourceStatus by feedState.sourceStatus
    val loading by feedState.loading
    val loadingMore by feedState.loadingMore
    val error by feedState.error
    val pagerState = rememberPagerState(pageCount = { shorts.size })
    // The floating dock overlays the full-bleed pager while chrome is
    // visible; bottom overlay UI/progress lift clear of it, then settle
    // to the very bottom edge when it auto-hides.
    val dockClearance by animateDpAsState(
        targetValue = if (chromeVisible) 64.dp else 0.dp,
        label = "shortsDockClearance"
    )
    var lastRequestedShortUrl by remember(feedState) { mutableStateOf("") }
    var requestedAtMs by remember(feedState) { mutableStateOf(0L) }
    var skippingUrl by remember(feedState) { mutableStateOf("") }
    var videoRestoredForUrl by remember(feedState) { mutableStateOf("") }
    // Buffering gate (staged spec): audio must never start before the
    // video; playback starts at ~20% buffered and keeps loading. A
    // next item preloaded to ~30% starts instantly on scroll. After
    // 6s it escapes with 0.5s buffered even if no video size was ever
    // reported (player READY is enough). No spinner while waiting.
    var gateOpenForUrl by remember(feedState) { mutableStateOf("") }
    var gateBufferPercent by remember { mutableStateOf(0) }
    // Post-gate stall tracking: last position that advanced, and when.
    var lastProgressPositionMs by remember(feedState) { mutableStateOf(-1L) }
    var lastProgressAtMs by remember(feedState) { mutableStateOf(0L) }
    // TikTok page settle/progress tracking for its no-progress
    // watchdog (TikTok pages pre-open the gate, so they need their
    // own 7s bound instead of spinning/freezing forever).
    var tiktokSettledUrl by remember(feedState) { mutableStateOf("") }
    var tiktokSettledAtMs by remember(feedState) { mutableStateOf(0L) }
    var tiktokLastPositionMs by remember(feedState) { mutableStateOf(-1L) }
    var tiktokLastProgressAtMs by remember(feedState) { mutableStateOf(0L) }
    // TikTok lane status chip: shown for loading/failed/unavailable
    // even when the mix has items; tap dismisses, failures also
    // auto-dismiss (see LaunchedEffect below).
    var dismissedTiktokStatus by remember(feedState) {
        mutableStateOf<String?>(null)
    }
    // Broken-Short handling: one alternate-quality (360p) retry with a
    // fresh extraction on an explicit failure event only, then
    // auto-skip. The 7s watchdog skips without retrying, and a retry
    // never extends the total wait past the original request. No
    // generic error toast, no stuck spinner; Hindi message only when
    // nothing is left to play.
    var retryCountForUrl by remember(feedState) { mutableStateOf("" to 0) }
    // A load/failure event never skips by itself (metadata errors race
    // extraction and stale failures from before Shorts opened used to
    // remove the visible item instantly). It is only recorded here;
    // the tick loop skips after a real 7s timeout with no progress.
    var pendingFailureUrl by remember(feedState) { mutableStateOf("") }
    var pendingFailureAtMs by remember(feedState) { mutableStateOf(0L) }
    var shortsHindiError by remember(feedState) { mutableStateOf<String?>(null) }
    val brokenShortUrls = remember(feedState) { mutableSetOf<String>() }
    val tiktokStreams by feedState.tiktokStreams
    // TikTok status chip lifetime: loading stays until it resolves;
    // a settled status (videos found / failed / unavailable) shows
    // briefly, then dismisses itself so it never blocks the feed.
    val tiktokLaneStatus = sourceStatus[QPLAY_TIKTOK_SERVICE_ID]
    LaunchedEffect(tiktokLaneStatus) {
        if (tiktokLaneStatus == null ||
            tiktokLaneStatus == "TikTok: loading…"
        ) {
            dismissedTiktokStatus = null
        } else {
            delay(8_000)
            dismissedTiktokStatus = tiktokLaneStatus
        }
    }
    // Isolated ExoPlayer lane for TikTok items only; released with the page.
    val lifecycleOwner = LocalLifecycleOwner.current
    val tiktokPlayer = remember(context) { TikTokNativePlayer(context) }
    DisposableEffect(tiktokPlayer) {
        onDispose { runCatching { tiktokPlayer.release() } }
    }
    DisposableEffect(tiktokPlayer, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP ->
                    tiktokPlayer.pause()
                Lifecycle.Event.ON_RESUME -> {
                    val activeUrl = feedState.items.value.getOrNull(pagerState.currentPage)?.url
                    if (activeUrl != null && feedState.tiktokStreams.value[activeUrl] != null) {
                        tiktokPlayer.resume()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(feedState) {
        MuzikPlaybackHub.shortsActive = true
        onDispose { MuzikPlaybackHub.shortsActive = false }
    }

    // Feed assembly is APPEND-ONLY: arrivals merge into per-platform
    // pools, candidates are ratio-ordered (4 TikTok : 3 YouTube : 3
    // others) among themselves, and only new items append at the end.
    // Already-loaded items never reorder, move index, or disappear on
    // a re-plan — the old tail re-plan rewrote every page after the
    // current one on each progressive arrival, so the first-open feed
    // flickered between platforms and preloads kept invalidating.
    // Staged rolling window of 3: current plays from ~20% buffered
    // (player keeps loading it), next preloads to ~30%, next-next to
    // ~20%, concurrently sharing bandwidth. Nothing is fully loaded
    // up front; scrolling rolls the window (see the pager effect).
    fun schedulePreloads(page: Int) {
        val items = feedState.items.value
        val window = (page..page + 2).mapNotNull { items.getOrNull(it)?.url }.toSet()
        QPlayShortsPreloader.retainOnly(window)
        items.getOrNull(page + 1)?.let { next ->
            QPlayShortsPreloader.preloadNext(
                feedState.sessionScope, context, next,
                QPlayShortsPreloader.NEXT_FRACTION, priority = 0,
                tiktok = feedState.tiktokStreams.value[next.url]
            )
        }
        items.getOrNull(page + 2)?.let { nextNext ->
            QPlayShortsPreloader.preloadNext(
                feedState.sessionScope, context, nextNext,
                QPlayShortsPreloader.NEXT_NEXT_FRACTION, priority = 1,
                tiktok = feedState.tiktokStreams.value[nextNext.url]
            )
        }
    }
    fun replanFeed() {
        val existing = feedState.items.value
        val candidates = QPlayShortsMix.assembleTail(
            pools = feedState.pools,
            seed = feedState.sessionSeed,
            seen = seenShortIds(),
            // Everything already loaded is the frozen prefix: the
            // assembler excludes it and ratio-orders only new items.
            shownPrefix = existing,
            excludedKeys = feedState.excludedKeys,
            // QPlay-local Like/Dislike: disliked videos hard-filtered,
            // liked platform/uploader boosted (see QPlayLikesStore).
            preference = QPlayLikesStore.preference(context)
        )
        // While the initial sources are still landing, append only a
        // small batch per arrival: the first source to answer must not
        // fill the whole feed with one platform before the others (and
        // TikTok) get a chance to interleave in later batches. The
        // rest stays in the pools and appends when initial loading
        // finishes (see loadInitial) or the user nears the end.
        val batch = if (feedState.loading.value) {
            candidates.take(4)
        } else {
            candidates
        }
        val merged = qplayAppendOnlyShorts(
            existing, batch, feedState.excludedKeys
        )
        if (merged != existing) {
            feedState.items.value = merged
        }
        if (feedState.items.value.isNotEmpty()) {
            feedState.error.value = null
            shortsHindiError = null
        }
        // Point the preload window at the (now stable) next item;
        // waiting for the gate left every swipe landing on a cold item.
        if (feedState.items.value.getOrNull(pagerState.currentPage) != null) {
            schedulePreloads(pagerState.currentPage)
        }
    }
    fun mergeIntoPools(serviceId: Int, newItems: List<StreamInfoItem>) {
        if (newItems.isEmpty()) return
        val pool = feedState.pools.getOrPut(serviceId) { mutableListOf() }
        // Dedupe by per-platform id key against the pool, the loaded
        // feed, and within this batch itself (the old set snapshot let
        // intra-batch duplicates through).
        val known = pool.map { QPlayShortsMix.key(it) }.toMutableSet()
        known += feedState.items.value.map { QPlayShortsMix.key(it) }
        // Disliked videos never re-enter a pool.
        val dislikedKeys = QPlayLikesStore.dislikedKeys(context)
        for (item in newItems) {
            val key = QPlayShortsMix.key(item)
            if (known.add(key) &&
                key !in feedState.excludedKeys &&
                key !in dislikedKeys
            ) {
                pool += item
            }
        }
    }
    fun setSourceStatus(serviceId: Int, status: String?) {
        feedState.sourceStatus.value = if (status == null) {
            feedState.sourceStatus.value - serviceId
        } else {
            feedState.sourceStatus.value + (serviceId to status)
        }
    }

    fun playShortItem(item: StreamInfoItem) {
        lastRequestedShortUrl = item.url
        requestedAtMs = SystemClock.elapsedRealtime()
        gateOpenForUrl = ""
        videoRestoredForUrl = ""
        lastProgressPositionMs = -1L
        lastProgressAtMs = 0L
        pendingFailureUrl = ""
        pendingFailureAtMs = 0L
        MuzikPlaybackHub.clearShortsFailure()
        MuzikPlaybackHub.claimOnlinePlayback()
        NavigationHelper.playOnMainPlayer(context, SinglePlayQueue(item), false)
    }
    fun handleBrokenShort(item: StreamInfoItem, allowRetry: Boolean = true) {
        if (item.url in brokenShortUrls || skippingUrl == item.url) return
        // Freeze the visible page: a broken item that is not on screen
        // must never shift the current index or steal playback. Tail
        // items can drop out; already-passed items stay in place (only
        // excluded from future appends) so indices never move.
        val itemIndex = feedState.items.value.indexOfFirst { it.url == item.url }
        if (itemIndex >= 0 && itemIndex != pagerState.currentPage) {
            feedState.excludedKeys += QPlayShortsMix.key(item)
            feedState.pools[item.serviceId]?.removeAll { it.url == item.url }
            if (itemIndex > pagerState.currentPage) {
                brokenShortUrls += item.url
                feedState.items.value =
                    feedState.items.value.filter { it.url != item.url }
            }
            return
        }
        pendingFailureUrl = ""
        pendingFailureAtMs = 0L
        val attempts = if (retryCountForUrl.first == item.url) retryCountForUrl.second else 0
        // Total-wait cap: if this item has already kept the user
        // waiting >7s, skip it — never stack a retry (which used to
        // reset the clock and spin another 15s) on top of that wait.
        val waitedMs = if (item.url == lastRequestedShortUrl && requestedAtMs > 0L) {
            SystemClock.elapsedRealtime() - requestedAtMs
        } else {
            0L
        }
        // The 360p alternate-quality retry only makes sense for YouTube
        // (resolution pref + fresh extraction), and only on an explicit
        // failure event ([allowRetry]); the watchdog passes false.
        // Other platforms (Odysee paid/disabled, Bilibili, TikTok) skip
        // straight to the next Short instead of erroring twice.
        if (allowRetry && waitedMs <= 7_000L && attempts < 1 &&
            item.serviceId == ServiceList.YouTube.serviceId
        ) {
            retryCountForUrl = item.url to attempts + 1
            runCatching {
                org.schabi.newpipe.util.InfoCache.getInstance().removeInfo(
                    item.serviceId, item.url,
                    org.schabi.newpipe.extractor.InfoItem.InfoType.STREAM
                )
            }
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            if (feedState.savedDefaultResolution == null) {
                feedState.savedDefaultResolution = prefs.getString("default_resolution", "720p")
            }
            val original = feedState.savedDefaultResolution ?: "720p"
            prefs.edit().putString("default_resolution", "360p").apply()
            val firstRequestedAtMs = requestedAtMs
            playShortItem(item)
            if (firstRequestedAtMs > 0L) requestedAtMs = firstRequestedAtMs
            feedState.resolutionRestoreJob?.cancel()
            feedState.resolutionRestoreJob = feedState.sessionScope.launch {
                try {
                    delay(6_000)
                } finally {
                    prefs.edit().putString("default_resolution", original).apply()
                    feedState.savedDefaultResolution = null
                }
            }
            return
        }
        // Still broken (or not YouTube): exclude it from every re-plan,
        // remove it, and move to the following Short automatically.
        // Stop whichever lane was playing it so a broken item cannot
        // keep sounding under the next page (or the empty state).
        if (feedState.tiktokStreams.value[item.url] != null) {
            runCatching { tiktokPlayer.stop() }
            tiktokSettledUrl = ""
        } else if (item.url == lastRequestedShortUrl) {
            runCatching { player?.pause() }
        }
        skippingUrl = item.url
        brokenShortUrls += item.url
        feedState.excludedKeys += QPlayShortsMix.key(item)
        feedState.pools[item.serviceId]?.removeAll { it.url == item.url }
        val before = feedState.items.value
        val brokenIndex = before.indexOfFirst { it.url == item.url }
        val remaining = before.filter { it.url !in brokenShortUrls }
        feedState.items.value = remaining
        if (item.serviceId == QPLAY_TIKTOK_SERVICE_ID) {
            val leftInFeed = remaining.count { it.serviceId == QPLAY_TIKTOK_SERVICE_ID }
            if (leftInFeed == 0 && feedState.tiktokJob.value?.isActive != true) {
                setSourceStatus(
                    QPLAY_TIKTOK_SERVICE_ID,
                    "TikTok · Loaded clips couldn't play on this network (try VPN or Retry)"
                )
            } else if (leftInFeed == 0) {
                setSourceStatus(
                    QPLAY_TIKTOK_SERVICE_ID,
                    "TikTok · Checking more clips…"
                )
            } else {
                setSourceStatus(
                    QPLAY_TIKTOK_SERVICE_ID,
                    "TikTok · $leftInFeed playable"
                )
            }
        }
        val next = remaining.getOrNull(brokenIndex.coerceAtLeast(0))
            ?: remaining.firstOrNull { it.url != item.url }
        if (next == null) {
            shortsHindiError = "कोई Short चल नहीं पाया। Internet check करके फिर try करो।"
            lastRequestedShortUrl = ""
            skippingUrl = ""
        } else {
            val nextIndex = remaining.indexOfFirst { it.url == next.url }
            scope.launch {
                try {
                    runCatching { pagerState.scrollToPage(nextIndex.coerceAtLeast(0)) }
                    if (feedState.tiktokStreams.value[next.url] == null) {
                        playShortItem(next)
                    } else {
                        // TikTok page: the pager effect owns playback; just
                        // forget the broken request so it can fire.
                        lastRequestedShortUrl = ""
                    }
                } finally {
                    skippingUrl = ""
                }
            }
        }
    }
    // Dislike: the video leaves the feed immediately and, via the
    // persisted blocklist (QPlayLikesStore), never comes back. Mirrors
    // the broken-Short removal so the next Short starts playing.
    fun removeDislikedFromFeed(item: StreamInfoItem) {
        feedState.excludedKeys += QPlayShortsMix.key(item)
        feedState.pools[item.serviceId]?.removeAll { it.url == item.url }
        // Same visible-page freeze as handleBrokenShort.
        val itemIndex = feedState.items.value.indexOfFirst { it.url == item.url }
        if (itemIndex >= 0 && itemIndex != pagerState.currentPage) {
            if (itemIndex > pagerState.currentPage) {
                feedState.items.value =
                    feedState.items.value.filter { it.url != item.url }
            }
            return
        }
        val before = feedState.items.value
        val removedIndex = before.indexOfFirst { it.url == item.url }
        val remaining = before.filter { it.url != item.url }
        feedState.items.value = remaining
        val next = remaining.getOrNull(removedIndex.coerceAtLeast(0))
            ?: remaining.lastOrNull()
        if (next == null) {
            runCatching { tiktokPlayer.stop() }
            shortsHindiError = "कोई Short नहीं बचा। फिर try करो।"
            lastRequestedShortUrl = ""
        } else {
            val nextIndex = remaining.indexOfFirst { it.url == next.url }
            scope.launch {
                runCatching { pagerState.scrollToPage(nextIndex.coerceAtLeast(0)) }
                if (feedState.tiktokStreams.value[next.url] == null) {
                    playShortItem(next)
                } else {
                    // TikTok page: the pager effect owns playback.
                    lastRequestedShortUrl = ""
                }
            }
        }
    }
    // TikTok lane errors are recorded, not acted on instantly: the
    // tick loop skips only after a real 7s timeout with no progress
    // (the TikTok no-progress watchdog bounds it the same way).
    DisposableEffect(tiktokPlayer) {
        val listener = object : com.google.android.exoplayer2.Player.Listener {
            override fun onPlayerError(
                error: com.google.android.exoplayer2.PlaybackException
            ) {
                Log.w("QPlayShorts", "TikTok playback error", error)
                val url = tiktokPlayer.currentUrl ?: return
                val current = feedState.items.value
                    .getOrNull(pagerState.currentPage) ?: return
                if (current.url == url && pendingFailureUrl != url) {
                    pendingFailureUrl = url
                    pendingFailureAtMs = SystemClock.elapsedRealtime()
                }
            }
        }
        tiktokPlayer.player.addListener(listener)
        onDispose { tiktokPlayer.player.removeListener(listener) }
    }
    val shortsFailure by MuzikPlaybackHub.shortsFailure.collectAsState()
    LaunchedEffect(shortsFailure) {
        val failure = shortsFailure ?: return@LaunchedEffect
        // Consume immediately so a stale failure can never replay on
        // re-entry, and match the visible item by exact video id only.
        // The old `|| it.url == lastRequestedShortUrl` clause matched
        // ANY leftover failure to the current item and removed it the
        // moment Shorts first opened.
        MuzikPlaybackHub.clearShortsFailure()
        val current = feedState.items.value
            .getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        if (!qplaySameVideo(current.url, failure.url)) {
            Log.w(
                "QPlayShorts",
                "Ignoring Shorts failure for non-visible item: ${failure.url}"
            )
            return@LaunchedEffect
        }
        if (pendingFailureUrl != current.url) {
            pendingFailureUrl = current.url
            pendingFailureAtMs = SystemClock.elapsedRealtime()
        }
    }
    val latestPlayer by rememberUpdatedState(player)
    // Player state is not Compose state: tick so the pager re-checks it,
    // and loop a finished Short instead of leaving a dead frame.
    LaunchedEffect(player, lifecycleOwner) {
        while (true) {
            delay(250)
            if (feedState.items.value.isEmpty() ||
                !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) continue
            val nowMs = SystemClock.elapsedRealtime()
            val active = latestPlayer
            val requestedUrl = lastRequestedShortUrl
            val currentPageItem = feedState.items.value
                .getOrNull(pagerState.currentPage)
            // Watchdogs only act on the settled current page: during a
            // swipe (or after leaving Shorts) the requested item is no
            // longer what the user is looking at.
            val requestedIsCurrentPage = currentPageItem != null &&
                qplaySameVideo(currentPageItem.url, requestedUrl)

            // --- Pending-failure timeout ---------------------------
            // Failure events only record (see above); skip happens
            // here, after a real 7s with no playback progress since
            // the failure. If the item recovered and is progressing,
            // the pending failure is discarded instead.
            if (pendingFailureUrl.isNotEmpty() && currentPageItem != null &&
                qplaySameVideo(currentPageItem.url, pendingFailureUrl)
            ) {
                val progressedSinceFailure =
                    maxOf(lastProgressAtMs, tiktokLastProgressAtMs) >
                        pendingFailureAtMs &&
                        (gateOpenForUrl == currentPageItem.url ||
                            feedState.tiktokStreams.value[currentPageItem.url] != null)
                if (progressedSinceFailure) {
                    pendingFailureUrl = ""
                    pendingFailureAtMs = 0L
                } else if (pendingFailureAtMs > 0L &&
                    nowMs - pendingFailureAtMs > 7_000L
                ) {
                    Log.w(
                        "MuzikShorts",
                        "Failure timeout skip: ${currentPageItem.url}"
                    )
                    pendingFailureUrl = ""
                    pendingFailureAtMs = 0L
                    handleBrokenShort(currentPageItem, allowRetry = false)
                }
            } else if (pendingFailureUrl.isNotEmpty() &&
                currentPageItem != null &&
                !qplaySameVideo(currentPageItem.url, pendingFailureUrl)
            ) {
                // User moved on; the recorded failure is stale.
                pendingFailureUrl = ""
                pendingFailureAtMs = 0L
            }

            // --- TikTok watchdog -----------------------------------
            // TikTok pages pre-open the gate, so the main watchdog
            // never covered them: a buffering TikTok item froze
            // forever. If it makes no progress for 7s after settling,
            // skip it like any other broken Short.
            if (currentPageItem != null &&
                feedState.tiktokStreams.value[currentPageItem.url] != null &&
                tiktokPlayer.currentUrl == currentPageItem.url
            ) {
                if (tiktokSettledUrl != currentPageItem.url) {
                    tiktokSettledUrl = currentPageItem.url
                    tiktokSettledAtMs = nowMs
                    tiktokLastPositionMs = tiktokPlayer.positionMs()
                    tiktokLastProgressAtMs = nowMs
                }
                val tiktokPositionMs = tiktokPlayer.positionMs()
                val tiktokState = tiktokPlayer.player.playbackState
                val tiktokProgressed =
                    tiktokPositionMs > tiktokLastPositionMs + 250L ||
                        // Repeat-one loop wraps back to ~0.
                        (tiktokState ==
                            com.google.android.exoplayer2.Player.STATE_READY &&
                            tiktokPositionMs < tiktokLastPositionMs - 1_000L)
                if (tiktokProgressed ||
                    !tiktokPlayer.player.playWhenReady ||
                    tiktokState ==
                    com.google.android.exoplayer2.Player.STATE_ENDED
                ) {
                    tiktokLastPositionMs = tiktokPositionMs
                    tiktokLastProgressAtMs = nowMs
                } else if (
                    (tiktokPlayer.lastError != null &&
                        nowMs - maxOf(tiktokSettledAtMs, tiktokLastProgressAtMs) > 4_500L) ||
                    (tiktokPlayer.isWaitingForPlayback &&
                        nowMs - maxOf(tiktokSettledAtMs, tiktokLastProgressAtMs) > 12_000L)
                ) {
                    Log.w(
                        "MuzikShorts",
                        "TikTok watchdog skip: ${currentPageItem.url}"
                    )
                    tiktokSettledUrl = ""
                    handleBrokenShort(currentPageItem, allowRetry = false)
                }
            }

            // --- Pre-gate watchdog ---------------------------------
            // Runs even when player == null (the old watchdog sat
            // inside the player != null guard, so a player that never
            // bound spun forever). 7s without the gate opening means
            // skip, with NO 360p retry: retrying here reset the clock
            // and doubled the spin. Retry is for explicit failures.
            if (requestedUrl.isNotEmpty() && requestedIsCurrentPage &&
                gateOpenForUrl != requestedUrl && requestedAtMs > 0L &&
                feedState.tiktokStreams.value[requestedUrl] == null &&
                nowMs - requestedAtMs > 7_000L
            ) {
                Log.w("MuzikShorts", "Gate watchdog skip: $requestedUrl")
                val broken = feedState.items.value
                    .firstOrNull { it.url == requestedUrl }
                if (broken != null) {
                    handleBrokenShort(broken, allowRetry = false)
                } else {
                    lastRequestedShortUrl = ""
                }
            }

            if (active != null && requestedUrl.isNotEmpty()) {
                val currentUrl = runCatching {
                    active.currentStreamInfo.orElse(null)?.url
                }.getOrNull()
                // Compare by video id: feed items use /shorts/<id> URLs while
                // the player reports watch?v=<id>; raw equality never matched.
                val matches = qplaySameVideo(currentUrl, requestedUrl)
                if (matches && videoRestoredForUrl != requestedUrl) {
                    if (active.isAudioOnlyPlayback()) {
                        // Audio-only leftover: video track is disabled, so only
                        // sound plays over a black/thumbnail frame. Restore video.
                        runCatching { active.setVideoSourceEnabled(true) }
                            .onSuccess { videoRestoredForUrl = requestedUrl }
                            .onFailure { failure ->
                                Log.w("MuzikShorts", "Could not restore Shorts video", failure)
                                videoRestoredForUrl = requestedUrl
                            }
                    } else {
                        videoRestoredForUrl = requestedUrl
                    }
                }
                if (matches && gateOpenForUrl != requestedUrl) {
                    val videoSize = runCatching { active.currentVideoSize }.getOrNull()
                    val videoReady = videoSize != null
                        && videoSize.width > 0 && videoSize.height > 0
                        && !active.isAudioOnlyPlayback()
                    // PipePipe state over ExoPlayer: PLAYING/PAUSED both
                    // mean STATE_READY (PAUSED is the gate holding it);
                    // BUFFERING/PREFLIGHT/BLOCKED are not ready yet.
                    val playerReady = active.currentState.isPlaying ||
                        active.currentState.isPaused || active.isPlaying
                    val bufferedMs = runCatching { active.bufferedPosition }.getOrDefault(0L)
                    val bufferedPct = runCatching { active.bufferedPercentage }.getOrDefault(0)
                    gateBufferPercent = bufferedPct.coerceIn(0, 100)
                    val waitedMs = if (requestedAtMs > 0L) {
                        nowMs - requestedAtMs
                    } else {
                        0L
                    }
                    // Staged gate: start at ~20% buffered and keep
                    // loading (see qplayShortsGateReady). A next item
                    // preloaded to ~30% therefore starts instantly on
                    // scroll; no spinner is shown while waiting, only
                    // the thumbnail/ambient scene.
                    val bufferReady = qplayShortsGateReady(
                        bufferedPct = bufferedPct,
                        bufferedMs = bufferedMs,
                        videoReady = videoReady,
                        playerReady = playerReady,
                        preloadedFraction =
                            QPlayShortsPreloader.completedFraction(requestedUrl),
                        waitedMs = waitedMs
                    )
                    if (bufferReady) {
                        gateOpenForUrl = requestedUrl
                        lastProgressPositionMs = runCatching {
                            active.currentPosition
                        }.getOrDefault(0L)
                        lastProgressAtMs = nowMs
                        Log.i(
                            "MuzikShorts",
                            "Gate open: bufferedMs=$bufferedMs pct=$bufferedPct " +
                                "videoReady=$videoReady waitedMs=$waitedMs"
                        )
                        runCatching { active.play() }
                        // Preloads were already scheduled on page
                        // settle; re-scheduling upgrades the window if
                        // the tail changed while the gate was closed.
                        val page = feedState.items.value
                            .indexOfFirst { it.url == requestedUrl }
                        if (page >= 0) schedulePreloads(page)
                    } else {
                        // Hold audio back until video + buffer are ready.
                        if (active.isPlaying || active.playWhenReady) {
                            runCatching { active.pause() }
                        }
                    }
                }
                // --- Post-gate stall watchdog ----------------------
                // Gate open but position frozen while buffering for
                // >8s: skip instead of leaving a dead frame. A user
                // pause (PAUSED, not loading) never counts as a stall.
                if (matches && gateOpenForUrl == requestedUrl &&
                    requestedIsCurrentPage &&
                    !active.currentState.isCompleted
                ) {
                    val positionMs = runCatching { active.currentPosition }
                        .getOrDefault(0L)
                    val progressed =
                        positionMs > lastProgressPositionMs + 250L ||
                            positionMs < lastProgressPositionMs - 1_000L
                    if (progressed || active.currentState.isPaused ||
                        lastProgressAtMs == 0L
                    ) {
                        lastProgressPositionMs = positionMs
                        lastProgressAtMs = nowMs
                    } else if (active.currentState.isLoading &&
                        nowMs - lastProgressAtMs > 8_000L
                    ) {
                        Log.w(
                            "MuzikShorts",
                            "Post-gate stall skip: $requestedUrl " +
                                "at ${positionMs}ms"
                        )
                        feedState.items.value
                            .firstOrNull { it.url == requestedUrl }
                            ?.let { handleBrokenShort(it, allowRetry = false) }
                    }
                }
                if (matches && active.currentState.isCompleted
                    && gateOpenForUrl == requestedUrl
                ) {
                    runCatching { active.seekTo(0); active.play() }
                }
            }
        }
    }

    fun loadInitial(refresh: Boolean = false) {
        if (feedState.loading.value) return
        if (!refresh && feedState.items.value.isNotEmpty()) return
        if (refresh) {
            QPlaySourceCircuitBreaker.resetAll()
            brokenShortUrls.clear()
            feedState.excludedKeys.clear()
            shortsHindiError = null
            skippingUrl = ""
            feedState.sessionSeed = System.nanoTime()
            // Cached TikTok items/streams survive refresh and re-entry;
            // only the extractor sources restart. A still-running TikTok
            // job keeps going and merges its batches into the pools.
            val tiktokPool = feedState.pools[QPLAY_TIKTOK_SERVICE_ID]
            feedState.pools.clear()
            if (tiktokPool != null) {
                feedState.pools[QPLAY_TIKTOK_SERVICE_ID] = tiktokPool
            }
            feedState.items.value = emptyList()
            feedState.cursors.value = emptyList()
            feedState.sourceStatus.value = feedState.sourceStatus.value
                .filterKeys { it == QPLAY_TIKTOK_SERVICE_ID }
            runCatching { tiktokPlayer.stop() }
            tiktokSettledUrl = ""
            lastRequestedShortUrl = ""
            gateOpenForUrl = ""
            pendingFailureUrl = ""
            pendingFailureAtMs = 0L
            // Loading first so the retained TikTok pool appends only a
            // small first batch, not a whole block ahead of the mix.
            feedState.loading.value = true
            replanFeed()
        }
        feedState.generation.value += 1
        val generation = feedState.generation.value
        val seed = feedState.sessionSeed
        feedState.loading.value = true
        feedState.error.value = null
        feedState.activeJob.value?.cancel()

        // TikTok lane (parallel, never blocks the mix): no country
        // detection and no gate — it simply tries to fetch. If TikTok
        // is banned/blocked where the phone is, the lane produces
        // nothing and the mix fills from the platforms that work, with
        // no error shown in the feed. Progressive batches merge into
        // the pools and re-plan into the tail at the 4/3/3 ratio. The
        // job is stored in feedState and runs on the session scope, so
        // leaving the tab or refreshing does not discard its results.
        if (!QPlaySourceSettings.isEnabled(context, QPLAY_TIKTOK_SERVICE_ID)) {
            setSourceStatus(
                QPLAY_TIKTOK_SERVICE_ID, "TikTok is turned off in Platforms."
            )
            feedState.pools.remove(QPLAY_TIKTOK_SERVICE_ID)
            replanFeed()
        } else if (feedState.tiktokJob.value?.isActive != true) {
            feedState.tiktokJob.value = feedState.sessionScope.launch {
                try {
                    TikTokShortsProvider(
                        candidateSource = TikTokYoutubeDlCandidateSource(context),
                        streamResolver = YoutubeDlTikTokStreamResolver(context)
                    ).loadPlayableShorts(
                        onStatus = { status ->
                            setSourceStatus(QPLAY_TIKTOK_SERVICE_ID, status)
                        },
                        onBatch = { batch ->
                            feedState.tiktokStreams.value =
                                feedState.tiktokStreams.value +
                                    batch.associateBy { it.canonicalUrl }
                            mergeIntoPools(
                                QPLAY_TIKTOK_SERVICE_ID,
                                batch.map { short ->
                                    StreamInfoItem(
                                        QPLAY_TIKTOK_SERVICE_ID,
                                        short.canonicalUrl,
                                        short.title,
                                        StreamType.VIDEO_STREAM
                                    ).apply {
                                        thumbnailUrl = short.thumbnailUrl
                                        uploaderName = short.creator
                                        duration =
                                            short.durationSeconds?.toLong() ?: -1L
                                        setShortFormContent(true)
                                    }
                                }
                            )
                            replanFeed()
                        }
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Throwable) {
                    Log.w("QPlayShorts", "TikTok lane unavailable", failure)
                    setSourceStatus(
                        QPLAY_TIKTOK_SERVICE_ID,
                        "TikTok: could not load videos right now"
                    )
                }
            }
        }

        // Progressive world mix: each lawful source (YouTube, Bilibili,
        // NicoNico, Dailymotion, Odysee, Rumble) merges into its pool as
        // soon as it lands and the tail is re-planned; a failed/off/empty
        // source reports honest status and never blocks the rest.
        // Instagram/Facebook stay public-link-only.
        feedState.activeJob.value = feedState.sessionScope.launch {
            try {
                QPlayShortsMix.loadInitial(context, seed) { result ->
                    if (generation != feedState.generation.value) return@loadInitial
                    mergeIntoPools(result.serviceId, result.items)
                    result.cursor?.let { cursor ->
                        feedState.cursors.value =
                            (feedState.cursors.value.filter { it.serviceId != cursor.serviceId } +
                                cursor)
                    }
                    setSourceStatus(result.serviceId, result.status)
                    replanFeed()
                }
                if (generation == feedState.generation.value &&
                    feedState.items.value.isEmpty()
                ) {
                    feedState.error.value =
                        "No short videos could be loaded from any source right now."
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                Log.w("QPlayShorts", "Could not load Shorts mix", failure)
                if (generation == feedState.generation.value &&
                    feedState.items.value.isEmpty()
                ) {
                    feedState.error.value = userFacingError(
                        context, failure, R.string.muzik_search_error
                    )
                }
            } finally {
                if (generation == feedState.generation.value) {
                    feedState.loading.value = false
                    feedState.activeJob.value = null
                    // Initial sources done: append everything left in
                    // the pools (ratio-ordered) after the frozen
                    // already-loaded items. Append-only, so the
                    // visible page does not move.
                    replanFeed()
                }
            }
        }
    }

    fun loadMore() {
        val currentCursors = feedState.cursors.value
        if (currentCursors.isEmpty() || feedState.loadingMore.value ||
            feedState.loading.value || feedState.activeJob.value?.isActive == true
        ) return
        val generation = feedState.generation.value
        feedState.loadingMore.value = true
        feedState.activeJob.value = feedState.sessionScope.launch {
            try {
                val advancedCursors = mutableMapOf<Int, QPlayShortsCursor?>()
                var arrived = 0
                QPlayShortsMix.loadMore(currentCursors) { result ->
                    if (generation != feedState.generation.value) return@loadMore
                    arrived += result.items.size
                    mergeIntoPools(result.serviceId, result.items)
                    advancedCursors[result.serviceId] = result.cursor
                    setSourceStatus(result.serviceId, result.status)
                    // Re-plan the tail as each source lands; the boundary
                    // with the shown prefix keeps no-adjacent intact.
                    replanFeed()
                }
                if (generation == feedState.generation.value) {
                    feedState.cursors.value = currentCursors.mapNotNull { cursor ->
                        if (cursor.serviceId in advancedCursors) {
                            advancedCursors[cursor.serviceId]
                        } else {
                            cursor
                        }
                    }
                    if (arrived == 0 && feedState.cursors.value.isEmpty()) {
                        feedState.error.value = "You have reached the end of the available Shorts."
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                Log.w("QPlayShorts", "Could not load more Shorts", failure)
            } finally {
                if (generation == feedState.generation.value) {
                    feedState.loadingMore.value = false
                    feedState.activeJob.value = null
                }
            }
        }
    }

    LaunchedEffect(feedState) {
        // Keep loaded Shorts and scroll position when returning from Detail/Player;
        // explicit Retry/Refresh still reloads fresh.
        if (!feedState.visitedOnce) {
            feedState.visitedOnce = true
        }
        if (feedState.items.value.isEmpty()) {
            loadInitial()
        }
    }

    // Rolling preload window: as soon as the pager's current page
    // rolls during a scroll (before settle), retarget the staged
    // 3-item window so next/next-next are already loading when the
    // swipe lands. schedulePreloads is idempotent for the same page.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (feedState.items.value.getOrNull(page) != null) {
                    schedulePreloads(page)
                }
            }
    }

    // Keyed by pagerState only, NOT by the whole shorts list: the old
    // LaunchedEffect(pagerState, shorts) restarted on every progressive
    // arrival, resetting distinctUntilChanged and re-firing settle
    // handling (preload churn, seen marking, playback claims) while
    // the first item was still loading. The snapshot instead tracks
    // the settled page's item url, so appends that do not change the
    // visible item emit nothing, while the first arrival at page 0
    // (url null -> item) still starts playback.
    LaunchedEffect(pagerState) {
        // Only act on the settled page: firing mid-swipe thrashes the player
        // and starts competing extractions for pages swiped past.
        snapshotFlow {
            val page = pagerState.currentPage
            Triple(
                page,
                pagerState.isScrollInProgress,
                feedState.items.value.getOrNull(page)?.url
            )
        }
            .filter { !it.second }
            .distinctUntilChanged()
            .collect { (page, _, _) ->
                val item = feedState.items.value.getOrNull(page)
                    ?: return@collect
                if (item.url != lastRequestedShortUrl) {
                    lastRequestedShortUrl = item.url
                    requestedAtMs = SystemClock.elapsedRealtime()
                    pendingFailureUrl = ""
                    pendingFailureAtMs = 0L
                    // Drop any failure recorded before this item was
                    // requested; it cannot belong to this page.
                    MuzikPlaybackHub.clearShortsFailure()
                    markShortSeen(item)
                    MuzikPlaybackHub.claimOnlinePlayback()
                    val tiktokShort = feedState.tiktokStreams.value[item.url]
                    if (tiktokShort != null) {
                        // Pause main PlayerService so YouTube/Bilibili audio
                        // never overlaps the TikTok native ExoPlayer lane.
                        runCatching { latestPlayer?.pause() }
                        gateOpenForUrl = item.url
                        tiktokSettledUrl = item.url
                        tiktokSettledAtMs = SystemClock.elapsedRealtime()
                        tiktokLastPositionMs = -1L
                        tiktokLastProgressAtMs = tiktokSettledAtMs
                        runCatching { tiktokPlayer.play(tiktokShort) }
                            .onFailure { failure ->
                                Log.w("QPlayShorts", "TikTok playback failed", failure)
                            }
                        // Preload next/next+1 regardless of the current
                        // platform (TikTok items preload through the same
                        // cache; the old lane skipped scheduling here).
                        schedulePreloads(page)
                        if (page > 0 &&
                            feedState.items.value.size - page <= 5
                        ) {
                            // Top up from pools first (append-only),
                            // then fetch more pages if needed.
                            replanFeed()
                            if (feedState.cursors.value.isNotEmpty()) {
                                loadMore()
                            }
                        }
                        return@collect
                    }
                    runCatching { tiktokPlayer.stop() }
                    tiktokSettledUrl = ""
                    gateOpenForUrl = ""
                    lastProgressPositionMs = -1L
                    lastProgressAtMs = 0L
                    NavigationHelper.playOnMainPlayer(context, SinglePlayQueue(item), false)
                    // Schedule next (~30%) / next-next (~20%) immediately on
                    // settle. The old pauseAll-until-gate-open left the
                    // next item cold on every swipe; retainOnly inside
                    // schedulePreloads still cancels out-of-window work.
                    schedulePreloads(page)
                } else {
                    // Same page re-settled (feed re-planned under it):
                    // keep the preload window pointed at the real next.
                    schedulePreloads(page)
                }
                if (page > 0 && feedState.items.value.size - page <= 5) {
                    replanFeed()
                    if (feedState.cursors.value.isNotEmpty()) {
                        loadMore()
                    }
                }
            }
    }

    Box(
        modifier = modifier.fillMaxSize().background(Color(0xFF0B2A4A))
    ) {
        if (shorts.isEmpty()) {
            // Loading/error states sit on the same cute sky scene as
            // the pager pages, never a black void.
            QPlayShortsAmbientBackground(
                seedKey = "qplay-shorts-empty",
                thumbnailUrl = null,
                imageLoader = imageLoader,
                animate = true,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (shorts.isNotEmpty()) {
            VerticalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
                // Page identity follows the item id, not the index, so
                // appends/removals elsewhere never recompose the
                // visible page as a different video.
                key = { page ->
                    shorts.getOrNull(page)
                        ?.let { QPlayShortsMix.key(it) } ?: "page-$page"
                }
            ) { page ->
                val item = shorts.getOrNull(page) ?: return@VerticalPager
                val isCurrentPage = page == pagerState.currentPage
                val tiktokShort = tiktokStreams[item.url]
                // Match by video id, not raw URL: /shorts/<id> vs watch?v=<id>.
                val matchesPlayer = tiktokShort == null && player != null && runCatching {
                    qplaySameVideo(player.currentStreamInfo.orElse(null)?.url, item.url)
                }.getOrDefault(false)
                val videoSize = if (matchesPlayer) player?.currentVideoSize else null
                val ratio = if (videoSize != null && videoSize.width > 0 && videoSize.height > 0) {
                    (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                } else {
                    9f / 16f
                }

                Box(
                    Modifier.fillMaxSize().pointerInput(item.url) {
                        detectTapGestures(onTap = { onToggleChrome() })
                    }
                ) {
                    // Empty letterbox/pillarbox space is never plain black:
                    // cute animated sky/pond scene + blurred thumbnail
                    // tint, unique per video. Video itself is FIT at its
                    // correct aspect ratio (no stretch, no crop).
                    QPlayShortsAmbientBackground(
                        seedKey = item.url,
                        thumbnailUrl = item.thumbnailUrl,
                        imageLoader = imageLoader,
                        animate = page == pagerState.currentPage &&
                            !pagerState.isScrollInProgress,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (tiktokShort != null && page == pagerState.currentPage) {
                        TikTokNativeVideoSurface(
                            player = tiktokPlayer.player,
                            modifier = Modifier.fillMaxSize()
                        )
                        // No spinner while buffering (staged spec):
                        // the thumbnail/ambient scene behind the
                        // transparent surface is the loading state.
                        // The 7s no-progress watchdog auto-skips if
                        // playback never starts.
                    } else if (matchesPlayer && player != null) {
                        TextureVideoSurface(
                            player = player,
                            aspectRatio = ratio,
                            zoomMode = false,
                            thumbnailUrl = item.thumbnailUrl,
                            imageLoader = imageLoader,
                            // No spinner in Shorts (staged spec):
                            // thumbnail/ambient shows until first frame.
                            isLoading = false,
                            loadingMessage = "",
                            modifier = Modifier.fillMaxSize(),
                            transparentBars = true
                        )
                    } else {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            imageLoader = imageLoader,
                            contentDescription = item.name,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                        // The 7s watchdog normally skips before this
                        // shows; it remains as the manual-retry fallback
                        // if skipping could not move to another item.
                        val stuck = page == pagerState.currentPage &&
                            requestedAtMs > 0L &&
                            SystemClock.elapsedRealtime() - requestedAtMs > 7_000L
                        if (stuck) {
                            Box(
                                Modifier.align(Alignment.Center)
                                    .background(Color(0xA8000000), RoundedCornerShape(30.dp))
                                    .padding(14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "ये Short चल नहीं पाया।",
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Button(onClick = {
                                        lastRequestedShortUrl = item.url
                                        gateOpenForUrl = ""
                                        videoRestoredForUrl = ""
                                        requestedAtMs = SystemClock.elapsedRealtime()
                                        MuzikPlaybackHub.claimOnlinePlayback()
                                        NavigationHelper.playOnMainPlayer(
                                            context, SinglePlayQueue(item), false
                                        )
                                    }) { Text("फिर try करो") }
                                }
                            }
                        }
                        // Not stuck: thumbnail/ambient only, no spinner.
                    }

                    // ---- Immersive overlay (video keeps its correct
                    // aspect ratio over the ambient sky scene; nothing
                    // is stretched or cropped). Scrims top/bottom keep
                    // text readable over bright scenes/video.
                    Box(
                        Modifier.fillMaxWidth().height(130.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x8C000000), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        Modifier.fillMaxWidth().height(240.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color(0x59000000),
                                        Color(0xD9000000)
                                    )
                                )
                            )
                    )
                    // TikTok lane status in the mix: loading, failed
                    // and unavailable-in-this-country all show as a
                    // small non-blocking chip even when other platforms
                    // filled the mix (failure statuses used to be
                    // filtered out, so TikTok silently vanished).
                    // Tap dismisses; settled statuses auto-dismiss
                    // after 8s (LaunchedEffect at the top of the page).
                    val tiktokStatus = sourceStatus[QPLAY_TIKTOK_SERVICE_ID]
                    if (page == pagerState.currentPage &&
                        tiktokStatus != null &&
                        tiktokStatus != dismissedTiktokStatus
                    ) {
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(top = 54.dp, start = 16.dp, end = 16.dp)
                                .background(Color(0xA8000000), RoundedCornerShape(16.dp))
                                .clickable { dismissedTiktokStatus = tiktokStatus }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                tiktokStatus,
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    // Top bar: platform badge with name (left), full
                    // player (right), clear of the status bar.
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        QPlayPlatformBadge(
                            item,
                            size = 26.dp,
                            label = qplayPlatformName(item)
                        )
                        IconButton(
                            onClick = onOpenPlayer,
                            modifier = Modifier.size(42.dp)
                                .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                                .border(
                                    0.75.dp,
                                    Color.White.copy(alpha = 0.25f),
                                    CircleShape
                                )
                        ) {
                            Icon(
                                Icons.Default.Fullscreen,
                                contentDescription = "Open full player",
                                tint = Color.White
                            )
                        }
                    }

                    // Bottom-left: channel + title (2 lines), clear of
                    // the action rail, nav bar and the floating dock.
                    Column(
                        modifier = Modifier.align(Alignment.BottomStart)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(
                                start = 14.dp,
                                end = 86.dp,
                                bottom = 18.dp + dockClearance
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val uploader = item.uploaderName.orEmpty().trim()
                        Text(
                            text = if (uploader.isNotBlank()) {
                                if (uploader.startsWith("@")) uploader else "@$uploader"
                            } else {
                                qplayPlatformName(item)
                            },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.5f), 4f)
                            )
                        )
                        Text(
                            text = item.name.orEmpty().ifBlank {
                                qplayPlatformName(item) + " Short"
                            },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.5f), 4f)
                            )
                        )
                    }

                    // Right action rail: QPlay-local Like/Dislike, Save
                    // (Library favourites) and Share — all wired to real
                    // handlers, no fake buttons, no platform login.
                    var shortLiked by remember(QPlayShortsMix.key(item)) {
                        mutableStateOf(QPlayLikesStore.isLiked(context, item))
                    }
                    var shortDisliked by remember(QPlayShortsMix.key(item)) {
                        mutableStateOf(QPlayLikesStore.isDisliked(context, item))
                    }
                    var shortSaved by remember(item.url) { mutableStateOf(false) }
                    var shortSaving by remember(item.url) { mutableStateOf(false) }
                    LaunchedEffect(item.url) {
                        shortSaved = withContext(Dispatchers.IO) {
                            runCatching {
                                MuzikPlaylistRepository.isFavorite(context, item)
                            }.getOrDefault(false)
                        }
                    }
                    Column(
                        modifier = Modifier.align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(end = 10.dp, bottom = 18.dp + dockClearance),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Like (QPlay's own; persisted, Library > Liked).
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = {
                                    shortLiked = QPlayLikesStore.toggleLike(context, item)
                                    if (shortLiked) shortDisliked = false
                                    Toast.makeText(
                                        context,
                                        if (shortLiked) "Liked · Library mein save ho gaya"
                                        else "Like hataya gaya",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.size(52.dp)
                                    .background(
                                        if (shortLiked) MaterialTheme.colorScheme.primary
                                        else Color.Black.copy(alpha = 0.38f),
                                        CircleShape
                                    )
                                    .border(
                                        0.75.dp,
                                        Color.White.copy(alpha = 0.25f),
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    if (shortLiked) Icons.Default.ThumbUp
                                    else Icons.Outlined.ThumbUpOutlined,
                                    contentDescription = if (shortLiked) "Liked" else "Like Short",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                "Like",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 3f)
                                )
                            )
                        }
                        // Dislike: removes this Short now and blocks it
                        // from the feed for good.
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = {
                                    shortDisliked =
                                        QPlayLikesStore.toggleDislike(context, item)
                                    if (shortDisliked) {
                                        shortLiked = false
                                        Toast.makeText(
                                            context,
                                            "Disliked · ye Short dobara nahi aayega",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        removeDislikedFromFeed(item)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Dislike hataya gaya",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier.size(52.dp)
                                    .background(
                                        if (shortDisliked) Color(0xFF374151)
                                        else Color.Black.copy(alpha = 0.38f),
                                        CircleShape
                                    )
                                    .border(
                                        0.75.dp,
                                        Color.White.copy(alpha = 0.25f),
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    if (shortDisliked) Icons.Default.ThumbDown
                                    else Icons.Outlined.ThumbDownOutlined,
                                    contentDescription = if (shortDisliked) "Disliked" else "Dislike Short",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                "Dislike",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 3f)
                                )
                            )
                        }
                        // Save to Library favourites (existing handler).
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = {
                                    if (!shortSaving) {
                                        shortSaving = true
                                        scope.launch {
                                            shortSaved = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    MuzikPlaylistRepository.toggleFavorite(context, item)
                                                }.getOrDefault(shortSaved)
                                            }
                                            shortSaving = false
                                            Toast.makeText(
                                                context,
                                                if (shortSaved) "Saved to Library"
                                                else "Removed from Library",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                enabled = !shortSaving,
                                modifier = Modifier.size(52.dp)
                                    .background(Color.Black.copy(alpha = 0.38f), CircleShape)
                                    .border(
                                        0.75.dp,
                                        Color.White.copy(alpha = 0.25f),
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    if (shortSaved) Icons.Default.Favorite
                                    else Icons.Default.BookmarkBorder,
                                    contentDescription = if (shortSaved) "Saved" else "Save Short",
                                    tint = if (shortSaved) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White
                                    },
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                if (shortSaved) "Saved" else "Save",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 3f)
                                )
                            )
                        }
                        // Share (existing intent).
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, item.name + "\n" + item.url)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share Short")
                                        )
                                    }.onFailure {
                                        Toast.makeText(context, "Sharing is unavailable.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(52.dp)
                                    .background(Color.Black.copy(alpha = 0.38f), CircleShape)
                                    .border(
                                        0.75.dp,
                                        Color.White.copy(alpha = 0.25f),
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Share Short",
                                    tint = Color.White,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                            Text(
                                "Share",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 3f)
                                )
                            )
                        }
                    }

                    // Isolated progress strip: only this 3dp bar ticks every 250ms,
                    // never recomposing the video surface or ambient scene.
                    if (isCurrentPage) {
                        var progressFraction by remember(item.url) { mutableStateOf<Float?>(null) }
                        LaunchedEffect(item.url, isCurrentPage, tiktokShort, matchesPlayer, lifecycleOwner) {
                            while (isCurrentPage) {
                                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                    val posMs: Long
                                    val durMs: Long
                                    if (tiktokShort != null) {
                                        posMs = tiktokPlayer.positionMs()
                                        durMs = runCatching { tiktokPlayer.player.duration }.getOrDefault(0L)
                                    } else if (matchesPlayer && player != null) {
                                        posMs = runCatching { player.currentPosition }.getOrDefault(0L)
                                        durMs = runCatching { player.duration }.getOrDefault(0L)
                                    } else {
                                        posMs = 0L
                                        durMs = 0L
                                    }
                                    progressFraction = if (durMs > 0L) {
                                        (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                                    } else null
                                }
                                delay(250)
                            }
                        }
                        val fraction = progressFraction
                        if (fraction != null) {
                            Box(
                                Modifier.fillMaxWidth().height(3.dp)
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = dockClearance)
                                    .background(Color.White.copy(alpha = 0.28f))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(fraction)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }

                    shortsHindiError?.let { message ->
                        Box(
                            Modifier.align(Alignment.Center)
                                .background(Color(0xCC000000), RoundedCornerShape(16.dp))
                                .padding(16.dp)
                        ) {
                            Text(message, color = Color.White,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    // No loading indicator in Shorts (staged spec).
                }
            }
        } else if (loading) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp)),
                color = Color(0xCC091728),
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Finding playable Shorts…",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 28.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(26.dp)),
                color = Color(0xDF0A1829),
                shape = RoundedCornerShape(26.dp),
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = Color(0xFFFF6B96),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        error ?: "No Shorts available right now",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Surface(
                        color = when (networkState.availability) {
                            QPlayNetworkAvailability.OFFLINE -> Color(0xFF5C1D24)
                            QPlayNetworkAvailability.LIMITED -> Color(0xFF594115)
                            else -> Color(0xFF133A3A)
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            networkState.shortLabel,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                    val statusRows = sourceStatus.entries.map { it.value }.distinct()
                    if (statusRows.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            statusRows.forEach { status ->
                                val lower = status.lowercase(Locale.ROOT)
                                val dotColor = when {
                                    "loading" in lower || "resolving" in lower ||
                                        "waiting" in lower -> Color(0xFFFFC14D)
                                    "playable" in lower || ("videos" in lower &&
                                        "no " !in lower && "couldn't" !in lower) -> Color(0xFF4ADE80)
                                    else -> Color(0xFFFF7B7B)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        Modifier.size(7.dp).background(dotColor, CircleShape)
                                    )
                                    Text(
                                        status,
                                        color = Color(0xFFE6EEF8),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "Instagram / Facebook: paste a public link on Home to play natively.",
                        color = Color(0xFFB7C7DA),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onGoHome,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Home", color = Color.White)
                        }
                        Button(
                            onClick = {
                                feedState.error.value = null
                                loadInitial(refresh = true)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Try again")
                        }
                    }
                }
            }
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
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val searchEngines = remember(context) { availableSearchEngines(context) }
    var recentSearches by rememberSaveable {
        mutableStateOf(
            loadQPlayRecentSearches(preferences)
        )
    }
    var submittedQuery by searchState.submittedQuery
    var liveSuggestions by searchState.liveSuggestions
    var suggestionsLoading by searchState.suggestionsLoading

    val recentSearchPreferencesListener = remember(preferences) {
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (key == "muzik_save_search_history"
                || key == "muzik_recent_searches"
                || key == QPLAY_RECENT_SEARCHES_ORDERED_KEY
            ) {
                recentSearches = loadQPlayRecentSearches(sharedPreferences)
            }
        }
    }

    DisposableEffect(preferences, recentSearchPreferencesListener) {
        preferences.registerOnSharedPreferenceChangeListener(recentSearchPreferencesListener)
        onDispose {
            preferences.unregisterOnSharedPreferenceChangeListener(recentSearchPreferencesListener)
        }
    }
    var query by searchState.query
    LaunchedEffect(Unit) {
        if (initialQuery.isBlank()) {
            delay(140)
            runCatching {
                searchFocusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }
    var results by searchState.results
    var handler by searchState.handler
    var nextPage by searchState.nextPage
    var providerPages by searchState.providerPages
    var resultsServiceId by searchState.resultsServiceId
    var resultFilter by searchState.resultFilter
    var loading by searchState.loading
    var loadingMore by searchState.loadingMore
    var providersPending by searchState.providersPending
    var error by searchState.error
    var searchGeneration by searchState.searchGeneration
    var activeSearchJob by searchState.activeSearchJob
    var activeSearchMoreJob by searchState.activeSearchMoreJob

    fun rememberSearch(term: String) {
        if (!preferences.getBoolean("muzik_save_search_history", true)) return
        val updated = (listOf(term) + recentSearches.filterNot { it.equals(term, ignoreCase = true) }).take(8)
        recentSearches = updated
        saveQPlayRecentSearches(preferences, updated)
    }

    fun createSearchHandler(selected: StreamingService, term: String): SearchQueryHandler {
        val factory = selected.searchQHFactory
            ?: throw IllegalStateException(selected.serviceInfo.name + " does not provide search.")
        val defaultFilter = factory.availableContentFilter
            ?.filterGroups
            ?.firstOrNull { group -> group.filterItems.isNotEmpty() }
            ?.filterItems
            ?.firstOrNull()
            ?: throw IllegalStateException(selected.serviceInfo.name + " does not expose a default search category.")
        // Cross-language: English/Hindi keywords also search in Chinese
        // (Bilibili/AcFun) or Japanese (NicoNico) via the offline dictionary.
        // Original query stays first; other sources are unchanged.
        val expanded = QPlayTitleTranslate.expandSearchQuery(term, selected.serviceId)
        return factory.fromQuery(expanded, listOf(defaultFilter), null)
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
            providersPending = 0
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
            providerPages = emptyList()
            error = null
            loading = false
            loadingMore = false
            providersPending = 0
            resultsServiceId = serviceId
        }
    }

    fun submitSearch(rawQuery: String = query) {
        val term = rawQuery.trim()
        if (term.isEmpty()) return
        submittedQuery = term
        liveSuggestions = emptyList()
        // Latest query wins: cancel the previous request instead of silently ignoring
        // a new search while an older provider request is still running.
        rememberSearch(term)
        activeSearchJob?.cancel()
        activeSearchMoreJob?.cancel()
        activeSearchMoreJob = null
        searchGeneration += 1
        val generation = searchGeneration
        val searchServiceId = serviceId
        loading = true
        loadingMore = false
        providersPending = 0
        error = null
        results = emptyList()
        handler = null
        nextPage = null
        providerPages = emptyList()

        activeSearchJob = scope.launch {
            try {
                val loaded = if (searchServiceId == -1) {
                    val services = searchEngines.filter {
                        !QPlaySourceCircuitBreaker.isOpen(it.serviceId)
                    }.ifEmpty { searchEngines }
                    if (services.isEmpty()) {
                        LoadedSearch(
                            null,
                            emptyList(),
                            null,
                            "No approved search providers are currently available. Enable a supported provider in Platforms."
                        )
                    } else {
                        if (generation == searchGeneration) {
                            providersPending = services.size
                        }
                        // Do not let one slow provider block results from every other source.
                        // Each provider runs on IO and publishes its page as soon as it completes.
                        val outcomes = Channel<SearchProviderAttempt>(Channel.UNLIMITED)
                        val failedProviders = mutableListOf<String>()
                        try {
                            coroutineScope {
                                services.forEach { selected ->
                                    launch(Dispatchers.IO) {
                                        val attempt = try {
                                            val searchHandler = createSearchHandler(selected, term)
                                            val info = withTimeoutOrNull(25_000L) {
                                                QPlayNetworkRequestGate.withPermit {
                                                    SearchInfo.getInfo(selected, searchHandler)
                                                }
                                            } ?: throw IllegalStateException(
                                                "${selected.serviceInfo.name} search timed out.")
                                            QPlaySourceCircuitBreaker.recordSuccess(selected.serviceId)
                                            SearchProviderAttempt(
                                                info.relatedItems,
                                                info.nextPage?.let { page ->
                                                    SearchProviderPage(selected.serviceId, searchHandler, page)
                                                }
                                            )
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (failure: Throwable) {
                                            QPlaySourceCircuitBreaker.recordFailure(selected.serviceId, failure = failure)
                                            Log.w(
                                                "MuzikSearch",
                                                "All sources search failed for ${selected.serviceInfo.name}",
                                                failure
                                            )
                                            SearchProviderAttempt(emptyList(), null, selected.serviceInfo.name)
                                        }
                                        outcomes.send(attempt)
                                    }
                                }

                                repeat(services.size) {
                                    val attempt = outcomes.receive()
                                    if (generation == searchGeneration && searchServiceId == serviceId) {
                                        providersPending =
                                            (providersPending - 1).coerceAtLeast(0)
                                        if (attempt.failedProvider != null) {
                                            failedProviders += attempt.failedProvider
                                        } else {
                                            results = (results + attempt.items).distinctBy { it.url }
                                            attempt.nextPage?.let { page ->
                                                providerPages = (providerPages + page)
                                                    .distinctBy { it.serviceId }
                                            }
                                            nextPage = providerPages.firstOrNull()?.page
                                            resultsServiceId = searchServiceId
                                            if (results.isNotEmpty()) {
                                                error = null
                                                // First results are visible:
                                                // the full spinner goes away
                                                // even while slow providers
                                                // (25s timeouts) still answer;
                                                // providersPending drives the
                                                // slim indicator instead.
                                                loading = false
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            outcomes.close()
                        }

                        val warning = when {
                            results.isEmpty() && failedProviders.isNotEmpty() ->
                                "No provider could complete this search: ${failedProviders.joinToString()}. Check the platforms and retry."
                            results.isEmpty() ->
                                context.getString(R.string.muzik_search_no_results)
                            failedProviders.isNotEmpty() ->
                                "Some providers were unavailable: ${failedProviders.joinToString()}."
                            else -> null
                        }
                        LoadedSearch(null, results, null, warning, providerPages)
                    }
                } else {
                    if (generation == searchGeneration) providersPending = 1
                    withContext(Dispatchers.IO) {
                        val selected = ServiceList.getById(searchServiceId) ?: ServiceList.YouTube
                        val searchHandler = createSearchHandler(selected, term)
                        val info = QPlayNetworkRequestGate.withPermit {
                            SearchInfo.getInfo(selected, searchHandler)
                        }
                        LoadedSearch(
                            searchHandler,
                            info.relatedItems,
                            info.nextPage,
                            providerPages = info.nextPage?.let { page ->
                                listOf(SearchProviderPage(selected.serviceId, searchHandler, page))
                            }.orEmpty()
                        )
                    }
                }
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    handler = loaded.handler
                    results = loaded.items.distinctBy { it.url }
                    nextPage = loaded.nextPage
                    providerPages = loaded.providerPages
                    resultsServiceId = searchServiceId
                    error = loaded.warning
                        ?: if (loaded.items.isEmpty()) context.getString(R.string.muzik_search_no_results) else null
                    onQueryConsumed()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Exception) {
                Log.e("MuzikSearch", "Search request failed for service id $searchServiceId (${t.javaClass.simpleName})", t)
                if (generation == searchGeneration && searchServiceId == serviceId) {
                    error = if (t is IndexOutOfBoundsException) {
                        "The selected platform returned an incomplete search response. Please retry or switch to another source."
                    } else {
                        userFacingError(context, t, R.string.muzik_search_error)
                    }
                }
            } finally {
                if (generation == searchGeneration) {
                    loading = false
                    providersPending = 0
                    if (currentCoroutineContext().isActive) {
                        activeSearchJob = null
                    }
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
        val pageServiceId = resultsServiceId
        val currentPages = providerPages
        val generation = searchGeneration
        if (currentPages.isEmpty() || loadingMore || pageServiceId != serviceId ||
            loading || providersPending > 0) return
        activeSearchMoreJob?.cancel()
        loadingMore = true
        error = null
        activeSearchMoreJob = scope.launch {
            try {
                val pageResults = withContext(Dispatchers.IO) {
                    coroutineScope {
                        currentPages.map { cursor ->
                            async {
                                try {
                                    val pageService = ServiceList.getById(cursor.serviceId)
                                        ?: throw IllegalStateException("Search provider ${cursor.serviceId} is no longer available.")
                                    val more = QPlayNetworkRequestGate.withPermit {
                                        SearchInfo.getMoreItems(pageService, cursor.handler, cursor.page)
                                    }
                                    SearchProviderAttempt(
                                        more.items,
                                        more.nextPage?.let { page ->
                                            SearchProviderPage(cursor.serviceId, cursor.handler, page)
                                        }
                                    )
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (failure: Throwable) {
                                    val name = ServiceList.getById(cursor.serviceId)?.serviceInfo?.name
                                        ?: "Provider ${cursor.serviceId}"
                                    Log.w("MuzikSearch", "Loading another page failed for $name", failure)
                                    // Keep this cursor so that the failed provider can be retried
                                    // without preventing successful providers from advancing.
                                    SearchProviderAttempt(emptyList(), cursor, name)
                                }
                            }
                        }.awaitAll()
                    }
                }
                if (generation == searchGeneration && pageServiceId == serviceId) {
                    results = (results + pageResults.flatMap { it.items }).distinctBy { it.url }
                    providerPages = pageResults.mapNotNull { it.nextPage }
                    nextPage = providerPages.firstOrNull()?.page
                    handler = providerPages.firstOrNull()?.handler
                    val failedProviders = pageResults.mapNotNull { it.failedProvider }
                    error = if (failedProviders.isEmpty()) null else
                        "Some providers could not load another page: ${failedProviders.joinToString()}. Tap Load more to retry."
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                Log.e("MuzikSearch", "Loading search continuation failed (${failure.javaClass.simpleName})", failure)
                if (generation == searchGeneration && pageServiceId == serviceId) {
                    error = userFacingError(context, failure, R.string.muzik_search_more_error)
                }
            } finally {
                if (generation == searchGeneration && currentCoroutineContext().isActive) {
                    loadingMore = false
                    activeSearchMoreJob = null
                }
            }
        }
    }

    LaunchedEffect(query, serviceId, submittedQuery) {
        val term = query.trim()
        if (term.length < 2 || term == submittedQuery) {
            liveSuggestions = emptyList()
            suggestionsLoading = false
            return@LaunchedEffect
        }
        delay(320)
        suggestionsLoading = true
        try {
            val selected = if (serviceId == -1) {
                searchEngines.firstOrNull() ?: ServiceList.YouTube
            } else {
                ServiceList.getById(serviceId) ?: ServiceList.YouTube
            }
            val remote = withContext(Dispatchers.IO) {
                QPlayNetworkRequestGate.withPermit {
                    selected.getSuggestionExtractor().suggestionList(term)
                }
            }
            val local = recentSearches.filter { it.contains(term, ignoreCase = true) }
            liveSuggestions = (remote + local)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(term, ignoreCase = true) }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .take(7)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            liveSuggestions = recentSearches
                .filter { it.contains(term, ignoreCase = true) }
                .take(7)
        } finally {
            suggestionsLoading = false
        }
    }

    val visibleResults = results.filter { item ->
        when (resultFilter) {
            "Videos" -> item.infoType == InfoItem.InfoType.STREAM
            "Channels" -> item.infoType == InfoItem.InfoType.CHANNEL
            "Playlists" -> item.infoType == InfoItem.InfoType.PLAYLIST
            else -> true
        }
    }.distinctBy { "${it.serviceId}:${it.url}" }
    val noResultsMessage = error == context.getString(R.string.muzik_search_no_results)
    var searchBarVisible by rememberSaveable { mutableStateOf(true) }
    val resultsListState = rememberLazyListState()
    val searchScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -8f) {
                    searchBarVisible = false
                } else if (available.y > 8f) {
                    searchBarVisible = true
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(
        resultsListState, visibleResults.size, providerPages.size,
        loading, loadingMore, error, serviceId, resultFilter
    ) {
        if (visibleResults.isNotEmpty() && providerPages.isNotEmpty()
            && !loading && !loadingMore && providersPending == 0 && error == null
        ) {
            snapshotFlow {
                val layout = resultsListState.layoutInfo
                layout.totalItemsCount to (layout.visibleItemsInfo.lastOrNull()?.index ?: -1)
            }.collect { (totalItems, lastVisible) ->
                if (totalItems > 0 && lastVisible >= totalItems - 2) {
                    loadMore()
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().imePadding().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Search",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                FilterChip(
                    selected = serviceId == -1,
                    onClick = { onServiceChanged(-1) },
                    label = { Text("All sources") }
                )
                searchEngines.forEach { service ->
                    FilterChip(
                        selected = serviceId == service.serviceId,
                        onClick = { onServiceChanged(service.serviceId) },
                        label = { Text(service.serviceInfo.name, maxLines = 1) }
                    )
                }
                AssistChip(onClick = onOpenPlatforms, label = { Text("＋ Add platforms") })
        }

        if (serviceId != -1 && QPlayTitleTranslate.canExpandSearch(query, serviceId)) {
            Text(
                "Cross-language search: also searching \"" +
                    QPlayTitleTranslate.expandSearchQuery(query, serviceId) + "\"",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(
            visible = searchBarVisible,
            enter = fadeIn(animationSpec = tween(160)) +
                slideInVertically(animationSpec = tween(180)) { -it / 3 },
            exit = fadeOut(animationSpec = tween(120)) +
                slideOutVertically(animationSpec = tween(140)) { -it / 3 }
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                submittedQuery = ""
            },
            modifier = Modifier.fillMaxWidth().padding(4.dp).focusRequester(searchFocusRequester),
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
                        enabled = query.isNotBlank(),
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
        }

        if (query.trim().length >= 2 && query.trim() != submittedQuery
            && (liveSuggestions.isNotEmpty() || suggestionsLoading)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Search suggestions", style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        if (suggestionsLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                    liveSuggestions.forEach { suggestion ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    query = suggestion
                                    submitSearch(suggestion)
                                }.padding(vertical = 9.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp))
                            Text(suggestion, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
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

        if (loading && visibleResults.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Searching…", modifier = Modifier.padding(start = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (providersPending > 0 && visibleResults.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "Loading more sources… ($providersPending pending)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (error != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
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
                        else MaterialTheme.colorScheme.error
                    )
                    Text(
                        error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!noResultsMessage) {
                        Button(
                            onClick = {
                                if (error?.startsWith("Some providers could not load another page") == true) {
                                    loadMore()
                                } else {
                                    submitSearch()
                                }
                            },
                            enabled = query.isNotBlank() && !loading && !loadingMore
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Text(
                                if (error?.startsWith("Some providers could not load another page") == true) "Retry page"
                                else "Retry",
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        if (!loading && visibleResults.isEmpty() && error == null && query.isBlank()) {
            if (recentSearches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Search history", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        TextButtonCompat(
                            label = "Clear all",
                            onClick = {
                                recentSearches = emptyList()
                                clearQPlayRecentSearches(preferences)
                            }
                        )
                    }
                    recentSearches.forEach { recent ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { query = recent; submitSearch(recent) }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                recent,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            IconButton(
                                onClick = {
                                    recentSearches = recentSearches.filterNot { it == recent }
                                    saveQPlayRecentSearches(preferences, recentSearches)
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Remove search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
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
                    listOf("Music", "Gaming", "Technology", "Science", "Education", "Sports", "Podcasts", "Live", "Documentaries", "News", "Travel", "Movie trailers").forEach { suggestion ->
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
                state = resultsListState,
                modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(searchScrollConnection),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("Results for “$query”", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(
                    items = visibleResults,
                    key = { "${it.serviceId}:${it.url}" },
                    contentType = { "search_row" }
                ) { item ->
                    SearchResultItemCard(
                        item = item,
                        imageLoader = imageLoader,
                        showProvider = resultsServiceId == -1,
                        onClick = {
                        when (item.infoType) {
                            InfoItem.InfoType.STREAM,
                            InfoItem.InfoType.CHANNEL,
                            InfoItem.InfoType.PLAYLIST -> onOpenDetail(item.url)
                            else -> error = "This result type is not available in the Muzik player."
                        }
                    })
                }
                if (providerPages.isNotEmpty()) {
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
        } else if (providerPages.isNotEmpty()) {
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
    showProvider: Boolean = false,
    onClick: () -> Unit
) {
    val providerName = if (showProvider) {
        ServiceList.getById(item.serviceId)?.serviceInfo?.name
    } else {
        null
    }
    if (item is StreamInfoItem) {
        StreamResultCard(item, imageLoader, providerName = providerName, onClick = onClick)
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
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(20.dp)
                )
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(72.dp)) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.name,
                        imageLoader = imageLoader,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                    QPlayPlatformIconBadge(
                        serviceId = item.serviceId,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                        size = 20.dp
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(kindResource),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!providerName.isNullOrBlank()) {
                        Text(
                            providerName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamResultCard(
    item: StreamInfoItem,
    imageLoader: ImageLoader,
    providerName: String? = null,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(116.dp).aspectRatio(16f / 9f)) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.name,
                    imageLoader = imageLoader,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
                QPlayPlatformBadge(
                    item,
                    Modifier.align(Alignment.TopStart).padding(8.dp),
                    size = 20.dp
                )
            }
            Column(
                modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!providerName.isNullOrBlank()) {
                        Text(
                            providerName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (item.duration > 0L) {
                        Text(
                            formatTime(item.duration),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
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
            is ReCaptchaException -> {
                val site = AntiBotHints.serviceName(cause) ?: "This site"
                val isCloudflare = cause.message?.contains("cloudflare", ignoreCase = true) == true
                return if (isCloudflare) {
                    "$site requested a Cloudflare verification check that QPlay's browser-free app cannot solve. Try again later, switch networks, or choose another platform."
                } else {
                    "$site requested a bot/captcha verification check that QPlay's browser-free app cannot solve. Try again later or switch networks."
                }
            }
            is AntiBotException -> {
                val site = AntiBotHints.serviceName(cause) ?: "This site"
                return "$site is limiting requests from this network right now. Wait a moment, switch networks, or try another platform."
            }
            is UnknownHostException ->
                return "No internet or the server name could not be found. Check mobile data/Wi-Fi, then tap Retry."
            is SocketTimeoutException, is InterruptedIOException ->
                return "The connection timed out — the network is very slow right now. Move to a stronger signal or Wi-Fi, then tap Retry."
            is NoRouteToHostException ->
                return "The server cannot be reached from this network. Try Wi-Fi or another network, then tap Retry."
            is ConnectException ->
                return "Could not connect to the server. It may be down or blocked on this network — tap Retry, or try another network."
            is SSLHandshakeException, is CertificateException ->
                return "Secure connection failed (certificate problem). Check the device date/time is correct, then tap Retry. Do not use an untrusted network."
            is SSLException ->
                return "A secure connection could not be established. Check your network and device date/time, then tap Retry."
            is EOFException, is SocketException ->
                return "The connection dropped midway. Check your signal, then tap Retry — it will reconnect fresh."
        }
        val next = cause.cause
        if (next === cause) break
        cause = next
    }

    val detail = rootMessage.orEmpty()
    if (detail.contains("contentFilters", ignoreCase = true)) {
        return "The search provider did not supply its default category. Muzik applies the provider default; tap Retry."
    }
    if (detail.contains("429")) {
        return "The platform is temporarily rate-limiting requests. Wait a moment, then retry."
    }
    if (detail.contains("403")) {
        return "The platform refused this request (403). Retrying immediately will not help — wait a bit, switch network/platform, then tap Retry."
    }
    if (detail.contains("404") || detail.contains("410")) {
        return "This link was not found (404) — it may be deleted, private, or the link is incomplete. Check the link and try again."
    }
    if (detail.contains("401")) {
        return "This content needs sign-in on the platform (401), so QPlay cannot open it without login."
    }
    if (detail.contains("500") || detail.contains("502") ||
        detail.contains("503") || detail.contains("504")
    ) {
        return "The platform server had a problem (5xx). Wait a moment, then tap Retry."
    }
    if (detail.contains("400")) {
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
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.muzik_library_title),
                    style = MaterialTheme.typography.headlineSmall,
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.muzik_library_now_playing), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Current track & queue", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Default.SkipNext, contentDescription = "Open now playing", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // QPlay-local Shorts likes (QPlayLikesStore), not a
                // platform account list.
                LibraryAction("Liked", "", Icons.Default.ThumbUp, Modifier.weight(1f)) { onOpenSection("liked") }
                LibraryAction("Saved", "", Icons.Default.BookmarkBorder, Modifier.weight(1f)) { onOpenSection("favorites") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryAction(stringResource(R.string.muzik_library_history), "", Icons.Default.History, Modifier.weight(1f)) { onOpenSection("history") }
                LibraryAction("Playlists", "", Icons.Default.PlaylistAdd, Modifier.weight(1f)) { onOpenSection("bookmarks") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryAction("Device videos", "", Icons.Default.VideoLibrary, Modifier.weight(1f)) { onOpenSection("device-video") }
                LibraryAction("Device music", "", Icons.Default.LibraryMusic, Modifier.weight(1f)) { onOpenSection("device-audio") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryAction(stringResource(R.string.muzik_library_downloads), "", Icons.Default.Download, Modifier.weight(1f)) { onOpenSection("downloads") }
                Spacer(Modifier.weight(1f))
            }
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
            // Per-source switches: off removes the source from All Mix,
            // chips and search; link-only sources then refuse pasted links
            // with a clear message. At least one feed source stays on.
            var sourceStates by remember {
                mutableStateOf(
                    ServiceList.builtIn().associate { service ->
                        service.serviceId to
                            QPlaySourceSettings.isEnabled(context, service.serviceId)
                    } + (QPLAY_TIKTOK_SERVICE_ID to
                        QPlaySourceSettings.isEnabled(context, QPLAY_TIKTOK_SERVICE_ID))
                )
            }
            val feedSourceIds = remember {
                ServiceList.builtIn()
                    .filter { it.searchQHFactory != null }
                    .map { it.serviceId }
                    .toSet()
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Sources", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Turn a source off to remove it from All Mix, chips and search. " +
                            "Link-only sources open pasted links only, no feed or search.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ServiceList.builtIn().forEach { service ->
                        val enabled = sourceStates[service.serviceId] ?: true
                        val linkOnly = service.serviceId !in feedSourceIds
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(service.serviceInfo.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (linkOnly) "Link only · paste a link to play" else "Feed + search + play",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { turnOn ->
                                    val enabledFeedCount = feedSourceIds.count {
                                        sourceStates[it] ?: true
                                    }
                                    if (!turnOn && !linkOnly && enabledFeedCount <= 1) {
                                        status = "Keep at least one feed source on."
                                    } else {
                                        QPlaySourceSettings.setEnabled(
                                            context, service.serviceId, turnOn
                                        )
                                        sourceStates = sourceStates +
                                            (service.serviceId to turnOn)
                                        status = service.serviceInfo.name +
                                            if (turnOn) " turned on." else " turned off."
                                    }
                                }
                            )
                        }
                    }
                    // TikTok has no extractor service; it is a Shorts-only
                    // lane with the same per-source switch (synthetic id
                    // -1001, checked at lane launch). No country rules:
                    // tapping the row tries TikTok directly and reports
                    // plainly if its videos are not available here.
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            status = "Checking TikTok…"
                            scope.launch {
                                status = try {
                                    // Bounded check: a hung TikTok probe
                                    // must not leave "Checking…" forever.
                                    val found = withTimeoutOrNull(25_000L) {
                                        TikTokYoutubeDlCandidateSource(context)
                                            .loadCandidates()
                                    }
                                    if (found == null) {
                                        "TikTok check timed out. Try again."
                                    } else if (found.isEmpty()) {
                                        "TikTok: no videos returned right now."
                                    } else {
                                        "TikTok is available."
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (failure: Throwable) {
                                    TikTokFailureClassifier.hint(failure)
                                        ?: "TikTok videos could not be loaded right now."
                                }
                            }
                        },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("TikTok", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Shorts only · tap to check availability",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sourceStates[QPLAY_TIKTOK_SERVICE_ID] ?: true,
                            onCheckedChange = { turnOn ->
                                QPlaySourceSettings.setEnabled(
                                    context, QPLAY_TIKTOK_SERVICE_ID, turnOn
                                )
                                sourceStates = sourceStates +
                                    (QPLAY_TIKTOK_SERVICE_ID to turnOn)
                                status = "TikTok" +
                                    if (turnOn) " turned on." else " turned off."
                            }
                        )
                    }
                }
            }
        }
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(24.dp)
                    ),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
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
            items(installed.distinctBy { it.pluginId }, key = { it.pluginId }) { plugin ->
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
            items(available.distinctBy { "${it.entry.pluginId}:${it.repositoryUrl}" }, key = { "${it.entry.pluginId}:${it.repositoryUrl}" }) { plugin ->
                val entry = plugin.entry
                val isInstalled = entry.pluginId in installedIds
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(20.dp)
                        ),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                "QPlay has no in-app browser: every source above plays natively inside the app, and link-only sources need a pasted public link.",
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
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.qplay_logo),
                    contentDescription = "QPlay logo",
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
        item { LibraryAction("Platforms & connectors", "Add native services such as SoundCloud, Bandcamp, PeerTube and more", Icons.Default.VideoLibrary) { onOpenSection("platforms") } }
        item { LibraryAction("Playback", "Background playback, player behaviour and queue", Icons.Default.PlayArrow) { onOpenSection("playback") } }
        item { LibraryAction("Search & discovery", "Search history, result layout and recommendations", Icons.Default.Search) { onOpenSection("search") } }
        item { LibraryAction("Appearance", "Dark / White theme with subtle glass colour", Icons.Default.Settings) { onOpenSection("appearance") } }
        item { LibraryAction("Downloads & storage", "Download preferences and local storage", Icons.Default.Download) { onOpenSection("downloads") } }
        item { LibraryAction("Privacy", "Watch history and on-device data controls", Icons.Default.Info) { onOpenSection("privacy") } }
        item { LibraryAction("VPN (WireGuard)", "Your own server config; only QPlay traffic goes through it", Icons.Default.Lock) { onOpenSection("vpn") } }
        item { LibraryAction("Terms & Privacy Policy", "Re-read the terms, remote config and anonymous usage stats", Icons.Default.Info) { onOpenSection("terms") } }
        item { LibraryAction("About Muzik", "App information, licences and open-source engines", Icons.Default.Info) { onOpenSection("about") } }
    }
}

@Composable
private fun SettingsSectionPage(
    modifier: Modifier,
    section: String,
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
    if (section == "terms") {
        TermsPrivacyViewer(onBack = onBack, modifier = modifier)
        return
    }
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<GitHubLatestBuildChecker.LatestBuild?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var pauseVideoOnExit by remember { mutableStateOf(prefs.getBoolean("muzik_pause_video_on_exit", true)) }
    var resumePlayback by remember {
        mutableStateOf(!prefs.getBoolean(context.getString(R.string.always_start_from_beginning_key), false))
    }
    var dataSaverCap by remember {
        mutableStateOf(prefs.getString(context.getString(R.string.limit_mobile_data_usage_key),
            context.getString(R.string.limit_data_usage_none_key))
            ?: context.getString(R.string.limit_data_usage_none_key))
    }
    var saveSearchHistory by remember { mutableStateOf(prefs.getBoolean("muzik_save_search_history", true)) }
    val watchHistoryKey = remember(context) { context.getString(R.string.enable_watch_history_key) }
    var saveWatchHistory by remember { mutableStateOf(prefs.getBoolean(watchHistoryKey, true)) }
    var shareAnonymousStats by remember { mutableStateOf(SecurityPrefs.statsSharingEnabled(context)) }
    var clearingHistory by remember { mutableStateOf(false) }
    var historyActionMessage by remember { mutableStateOf<String?>(null) }
    var rememberLastPlatform by remember { mutableStateOf(prefs.getBoolean("muzik_remember_last_platform", true)) }
    var themeMode by remember {
        mutableStateOf(QPlayThemeMode.normalize(prefs.getString(QPlayThemeMode.KEY, QPlayThemeMode.SYSTEM)))
    }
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
                        "Resume where you left off",
                        "Reopen a video or local file at the last watched position instead of the start.",
                        resumePlayback
                    ) {
                        resumePlayback = it
                        prefs.edit().putBoolean(
                            context.getString(R.string.always_start_from_beginning_key), !it
                        ).apply()
                    }
                }
                item {
                    // Default OFF: leaving QPlay pauses video; user turns this on.
                    // Audio-only mode always continues in the background either way.
                    SettingSwitchRow(
                        "Background audio",
                        "Keep the sound playing when you leave QPlay. Off by default; turn it on only if you want it.",
                        !pauseVideoOnExit
                    ) {
                        pauseVideoOnExit = !it
                        prefs.edit().putBoolean("muzik_pause_video_on_exit", !it).apply()
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Data saver quality", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(
                            "Cap video quality on mobile (metered) data. Off by default; Wi-Fi is never capped.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val noneKey = context.getString(R.string.limit_data_usage_none_key)
                            listOf(noneKey to "Off", "360p" to "360p", "480p" to "480p", "720p" to "720p")
                                .forEach { (value, label) ->
                                    FilterChip(
                                        selected = dataSaverCap == value,
                                        onClick = {
                                            dataSaverCap = value
                                            prefs.edit().putString(
                                                context.getString(R.string.limit_mobile_data_usage_key), value
                                            ).apply()
                                        },
                                        label = { Text(label) }
                                    )
                                }
                        }
                    }
                }
                item {
                    Text(
                        "Sleep timer and PiP (small floating window) are in the player controls while a video plays. " +
                            "Wi-Fi-only downloads are in Downloads settings and are off by default.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            "search" -> {
                item {
                    SettingSwitchRow("Save recent searches", "Keep up to eight recent queries on this device.", saveSearchHistory) {
                        saveSearchHistory = it
                        prefs.edit().putBoolean("muzik_save_search_history", it).apply()
                        if (!it) {
                            prefs.edit()
                                .remove("muzik_recent_searches")
                                .remove("muzik_recent_searches_ordered")
                                .apply()
                        }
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
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Choose your appearance", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(
                            "Dark, or White with subtle blue, red and green glass colour in between — never plain or heavy.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                QPlayThemeMode.DARK to "Dark",
                                QPlayThemeMode.WHITE to "White",
                                QPlayThemeMode.SYSTEM to "System"
                            ).forEach { (value, label) ->
                                FilterChip(
                                    selected = themeMode == value,
                                    onClick = {
                                        themeMode = value
                                        prefs.edit().putString(QPlayThemeMode.KEY, value).apply()
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    if (themeMode == "dark") Icons.Default.Settings
                                    else Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        when (themeMode) {
                                            QPlayThemeMode.DARK -> "Dark appearance"
                                            QPlayThemeMode.WHITE -> "White appearance"
                                            else -> "Follow device appearance"
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "The change applies across Discover, Search, Library and Settings.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            "privacy" -> {
                item {
                    SettingSwitchRow(
                        "Share anonymous usage stats",
                        "Anonymous live presence, watched title + platform (never the link, never local files), download link/domain and crash reports, with a hashed device ID and no name, location or contacts. Detailed records auto-delete after 24 hours; only anonymous totals/top titles with no ID are kept longer. Turning this off stops all of it.",
                        shareAnonymousStats
                    ) {
                        shareAnonymousStats = it
                        SecurityPrefs.setStatsSharingEnabled(context, it)
                    }
                }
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
                        if (!it) {
                            prefs.edit()
                                .remove("muzik_recent_searches")
                                .remove("muzik_recent_searches_ordered")
                                .apply()
                        }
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
                    Text("There is no Muzik account, and your full watch history stays on this device. If \"Share anonymous usage stats\" above is on, the title and platform of online streams you watch (not the link, and never local files) are sent to the developer's server with a hashed anonymous ID; detailed records auto-delete after 24 hours and only anonymous totals/top titles with no ID are kept longer. Online provider requests are sent directly to the selected platform.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> {
                item {
                    Image(
                        painter = painterResource(R.drawable.qplay_logo),
                        contentDescription = "QPlay logo",
                        modifier = Modifier.size(76.dp).clip(RoundedCornerShape(20.dp))
                    )
                    Text("QPlay", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("QPlay is a world video hub: watch and discover videos and Shorts from YouTube, Bilibili, NicoNico, Dailymotion, Odysee, Rumble and more in one place, plus your own local videos and DJ player.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                            val request = android.app.DownloadManager.Request(
                                                updateInfo!!.apkDownloadUrl.toUri()
                                            )
                                                .setTitle(updateInfo!!.apkName)
                                                .setDescription("Downloading the latest Muzik QI Pro APK")
                                                .setMimeType("application/vnd.android.package-archive")
                                                .setNotificationVisibility(
                                                    android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                                                )
                                            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE)
                                                as android.app.DownloadManager
                                            val downloadId = manager.enqueue(request)
                                            updateError = "Download queued (#$downloadId). Use the Android Downloads notification to install."
                                        }.onFailure {
                                            updateError = it.localizedMessage ?: "Could not queue the APK download."
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Download latest APK") }
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                            as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(
                                            android.content.ClipData.newPlainText(
                                                "GitHub release URL", updateInfo!!.releasePage
                                            )
                                        )
                                        updateError = "GitHub release URL copied to clipboard."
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
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    onOpenDeviceMedia: (DeviceMediaItem) -> Unit,
    onOpenDeviceQueue: (List<DeviceMediaItem>, Int) -> Unit = { _, _ -> }
) {
    if (section == "liked") {
        val context = LocalContext.current
        var likedItems by remember { mutableStateOf<List<QPlayLikedVideo>>(emptyList()) }
        var refreshLiked by remember { mutableStateOf(0) }
        BackHandler(enabled = true, onBack = onBack)
        LaunchedEffect(section, refreshLiked) {
            likedItems = withContext(Dispatchers.IO) { QPlayLikesStore.liked(context) }
        }
        Column(modifier = modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text("Liked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${likedItems.size} liked Shorts · sirf QPlay mein save",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                IconButton(onClick = { refreshLiked += 1 }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Liked")
                }
            }
            if (likedItems.isEmpty()) {
                Text(
                    "Shorts mein Like dabao, video yahan save ho jayega.",
                    modifier = Modifier.padding(18.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(likedItems, key = { _, item -> item.key }) { _, liked ->
                    Box {
                        StreamResultCard(liked.toStreamInfoItem(), imageLoader) {
                            onOpenUrl(liked.url)
                        }
                        IconButton(
                            onClick = {
                                QPlayLikesStore.removeLike(context, liked.key)
                                refreshLiked += 1
                            },
                            modifier = Modifier.align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(38.dp)
                                .background(
                                    MaterialTheme.colorScheme.primary,
                                    CircleShape
                                )
                        ) {
                            Icon(
                                Icons.Default.ThumbUp,
                                contentDescription = "Remove from Liked",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
        return
    }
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
                itemsIndexed(favoriteItems, key = { index, item -> "$index:${item.url}" }) { _, item ->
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
            onPlay = onOpenDeviceMedia,
            onPlayQueue = onOpenDeviceQueue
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
            itemsIndexed(entries, key = { index, item -> index.toString() + ":" + (item.url ?: ("playlist:" + item.playlistId)) }) { _, item ->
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
                        Box(Modifier.size(88.dp)) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                imageLoader = imageLoader,
                                contentDescription = item.title,
                                modifier = Modifier.fillMaxSize()
                                    .clip(RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop
                            )
                            if (!item.localDeviceMedia && item.url != null) {
                                QPlayPlatformIconBadge(
                                    serviceId = item.serviceId,
                                    modifier = Modifier.align(Alignment.TopStart)
                                        .padding(8.dp),
                                    size = 20.dp
                                )
                            }
                        }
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
    var deleteTarget by remember { mutableStateOf<DownloadMissionRow?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val fileCountLabel = if (rows.size == 1) "1 file" else rows.size.toString() + " files"
    val activeDownload = rows.firstOrNull { it.isRunning || it.isEnqueued }
    val transferStatus = when {
        loading -> "preparing download engine…"
        connectionError != null -> "engine unavailable"
        activeDownload?.isPreparing == true -> "connecting to source…"
        activeDownload?.isRunning == true -> "transfer active"
        activeDownload?.isEnqueued == true -> "queued"
        else -> "ready"
    }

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
        loading = binder?.isReady != true
        while (currentCoroutineContext().isActive) {
            val currentBinder = binder
            if (currentBinder != null) {
                val manager = currentBinder.downloadManager
                if (!currentBinder.isReady || manager == null) {
                    val failure = currentBinder.initializationError
                    connectionError = failure?.let { "Download engine could not start: $it" }
                    loading = failure == null
                } else try {
                    val snapshot = withContext(Dispatchers.IO) {
                        manager.missionsSnapshot
                    }
                    val refreshedRows = snapshot.map { mission ->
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
                            key = "${mission.timestamp}_${mission.kind}_$title",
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
                    rows = refreshedRows
                    val activeMission = refreshedRows.firstOrNull { it.isRunning || it.isEnqueued }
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
                                isQueued = active.isEnqueued,
                                isPreparing = active.isPreparing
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
            } else {
                loading = true
            }
            delay(if (loading) 140 else 900)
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
                    "$fileCountLabel · $transferStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { loading = true }) {
                Icon(Icons.Default.Download, contentDescription = "Refresh downloads")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        // Storage manager: totals + free space + cache clear (downloads untouched).
        var cacheCleared by remember { mutableStateOf<String?>(null) }
        val downloadedTotal = rows.filter { it.isFinished }.sumOf { it.downloadedBytes }
        val freeBytes = remember(rows.size) {
            runCatching {
                android.os.StatFs(context.filesDir.absolutePath).availableBytes
            }.getOrDefault(0L)
        }
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Storage", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Downloads " + formatBytes(downloadedTotal) +
                            " · Free " + formatBytes(freeBytes) +
                            (cacheCleared?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = {
                    scope.launch(Dispatchers.IO) {
                        val freed = runCatching {
                            fun sizeOf(f: java.io.File): Long =
                                if (f.isDirectory) f.listFiles()?.sumOf { sizeOf(it) } ?: 0L
                                else f.length()
                            val before = sizeOf(context.cacheDir)
                            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            before
                        }.getOrDefault(0L)
                        cacheCleared = "Cache cleared " + formatBytes(freed)
                    }
                }) { Text("Clear cache") }
            }
        }
        if (deleteError != null) {
            Text(
                deleteError.orEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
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
                itemsIndexed(rows, key = { index, row -> "$index:${row.key}" }) { _, row ->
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
                                        row.isPreparing -> "Connecting to source…"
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
                                    deleteError = null
                                    deleteTarget = row
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete download", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            val progress = if (row.totalBytes > 0L) {
                                (row.downloadedBytes.toFloat() / row.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            if (!row.isFinished) {
                                if (row.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                } else if (row.isRunning) {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(formatBytes(row.downloadedBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        if (row.isFinished) "Saved on this device"
                                        else if (row.totalBytes > 0L) "of ${formatBytes(row.totalBytes)}"
                                        else if (row.isPreparing) "Resolving file size and opening connection…"
                                        else "File size not provided by source",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (row.isFinished) {
                                    Button(
                                        onClick = { openDownloadedMission(context, row.mission) },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                                        Text(" Play")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val selectedDeleteTarget = deleteTarget
    if (selectedDeleteTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = { Text("Delete download?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (selectedDeleteTarget.isFinished) {
                        "This permanently removes ${selectedDeleteTarget.title} from the device."
                    } else {
                        "This stops the transfer and removes its partial download file."
                    }
                )
            },
            confirmButton = {
                Button(
                    enabled = !deleting,
                    onClick = {
                        val target = selectedDeleteTarget
                        deleting = true
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) {
                                binder?.downloadManager?.deleteMission(target.mission) == true
                            }
                            if (removed) {
                                rows = rows.filterNot { it.key == target.key }
                                deleteError = null
                                Toast.makeText(context, "Download deleted.", Toast.LENGTH_SHORT).show()
                            } else {
                                deleteError = "Could not delete this file. Check the app's storage-folder access and try again."
                            }
                            deleting = false
                            deleteTarget = null
                        }
                    }
                ) {
                    Text(if (deleting) "Deleting…" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }, enabled = !deleting) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun openDownloadedMission(context: Context, mission: Mission) {
    val storage = mission.storage
    if (storage == null || !storage.existsAsFile()) {
        Toast.makeText(context, "The downloaded file is missing or its storage permission has expired.",
            Toast.LENGTH_LONG).show()
        return
    }

    val name = storage.name.orEmpty()
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val storedMime = runCatching { storage.type.orEmpty() }.getOrDefault("")
    val mimeType = if (mission.kind == 'a') {
        storedMime.takeIf { it.startsWith("audio/") } ?: when (extension) {
            "m4a", "mp4" -> "audio/mp4"
            "webm" -> "audio/webm"
            "opus", "ogg" -> "audio/ogg"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            else -> "audio/mp4"
        }
    } else {
        storedMime.takeIf { it.startsWith("video/") }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?.takeIf { it.startsWith("video/") }
            ?: "video/mp4"
    }

    MuzikPlaybackHub.requestLocalMedia(storage.uri.toString(), name, mimeType)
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
    isAppResumed: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onOpenDownloads: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        // Start warming Giga while the user watches/controls a stream, not after pressing Download.
        // The service initializes storage and its mission database on its own worker thread.
        runCatching {
            context.startService(Intent(context, DownloadManagerService::class.java))
        }.onFailure { failure ->
            Log.w("QPlayDownload", "Download engine warm-up was deferred", failure)
        }
    }
    val activity = remember(context) { context.findMuzikActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                player?.refreshComposeTextureView()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var seekFraction by remember(player) { mutableStateOf<Float?>(null) }
    var speedMenuExpanded by remember(player) { mutableStateOf(false) }
    var fullscreenSpeedMenuExpanded by remember(player) { mutableStateOf(false) }
    var sleepMenuExpanded by remember(player) { mutableStateOf(false) }
    var qualityMenuExpanded by remember(player) { mutableStateOf(false) }
    var showDownloadSheet by remember(player) { mutableStateOf(false) }
    var audioOnlyMode by remember(player) { mutableStateOf(player?.isAudioOnlyPlayback() == true) }
    var zoomMode by remember(player) { mutableStateOf(false) }
    var fullscreenControlsVisible by remember(player) { mutableStateOf(true) }
    var inlineControlsVisible by remember(player) { mutableStateOf(true) }
    var inlineControlsVersion by remember(player) { mutableStateOf(0) }
    var screenLocked by remember(player) { mutableStateOf(false) }

    val revealInlineControls: () -> Unit = {
        inlineControlsVisible = true
        inlineControlsVersion++
    }

    LaunchedEffect(player, snapshot?.title, isAppResumed) {
        if (isAppResumed) {
            audioOnlyMode = player?.isAudioOnlyPlayback() == true
        }
    }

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
        val currentStreamInfo = player.currentStreamInfo.orElse(null)
        val playerServiceId = currentStreamInfo?.serviceId ?: -1
        val mediaQuality = metadata?.maybeQuality?.orElse(null)
        val availableVideoStreams = mediaQuality?.sortedVideoStreams.orEmpty()
        val selectedVideoStream = mediaQuality?.selectedVideoStream
        val audioStreamAvailable = currentStreamInfo?.audioStreams?.isNotEmpty() == true
        val title = snapshot?.title ?: metadata?.title?.takeIf { it.isNotBlank() } ?: "Loading video…"
        val uploader = snapshot?.uploader ?: metadata?.uploader.orEmpty()
        val durationMs = (snapshot?.duration?.toLong() ?: player.duration).coerceAtLeast(0L)
        val positionMs = (snapshot?.currentProgress?.toLong() ?: player.currentPosition)
            .coerceIn(0L, durationMs.coerceAtLeast(0L))
        val isPlaying = snapshot?.isPlaying ?: player.isPlaying
        val isLoading = player.currentState.isLoading || snapshot?.isLoading == true
        val loadingMessage = when {
            player.currentState.isPreflight || player.currentState.isBlocked -> "Connecting to stream…"
            audioOnlyMode -> "Buffering audio…"
            else -> "Buffering video…"
        }
        val currentFraction = seekFraction ?: if (durationMs > 0L) {
            positionMs.toFloat() / durationMs.toFloat()
        } else 0f

        // Inline YouTube-style controls stay visible while paused and fade after playback
        // resumes. Each gesture/button press restarts the hide timer.
        LaunchedEffect(isFullscreen, isPictureInPicture, isPlaying,
            inlineControlsVisible, inlineControlsVersion) {
            if (!isFullscreen && !isPictureInPicture && isPlaying && inlineControlsVisible) {
                delay(3_500)
                inlineControlsVisible = false
            }
        }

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

        if (isFullscreen || isPictureInPicture) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(player, screenLocked) {
                        detectTapGestures(
                            onTap = {
                                if (!screenLocked) fullscreenControlsVisible = !fullscreenControlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (!screenLocked) {
                                    if (offset.x < size.width / 2f) player.fastRewind()
                                    else player.fastForward()
                                    fullscreenControlsVisible = true
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (audioOnlyMode) {
                    QPlayAudioSurface(
                        title = title,
                        uploader = uploader,
                        thumbnailUrl = snapshot?.thumbnailUrl,
                        imageLoader = imageLoader,
                        isLoading = isLoading,
                        loadingMessage = loadingMessage,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    )
                } else {
                    TextureVideoSurface(
                        player = player,
                        aspectRatio = videoAspectRatio,
                        zoomMode = zoomMode,
                        thumbnailUrl = snapshot?.thumbnailUrl,
                        imageLoader = imageLoader,
                        isLoading = isLoading,
                        loadingMessage = loadingMessage,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Platform glass badge; hides together with the controls.
                if (!isPictureInPicture && fullscreenControlsVisible) {
                    QPlayPlatformIconBadge(
                        serviceId = playerServiceId,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    )
                }
                if (!isPictureInPicture && fullscreenControlsVisible) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                                .background(Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                                ))
                                .padding(start = 56.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(34.dp).clickable {
                                    onFullscreenChange(false)
                                    fullscreenControlsVisible = true
                                    screenLocked = false
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Exit fullscreen", tint = Color.White,
                                    modifier = Modifier.size(19.dp))
                            }
                            Text(title, modifier = Modifier.weight(1f), color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(if (zoomMode) "Zoom" else "Fit", color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.clickable { zoomMode = !zoomMode }
                                    .padding(horizontal = 5.dp, vertical = 4.dp))
                            Box {
                                Text("Speed", color = Color.White, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clickable { fullscreenSpeedMenuExpanded = true }
                                        .padding(horizontal = 5.dp, vertical = 4.dp))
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
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.clickable { screenLocked = !screenLocked }
                                    .padding(horizontal = 5.dp, vertical = 4.dp))
                        }

                        Spacer(Modifier.weight(1f))
                        if (!isLoading) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                                    .background(Color.Black.copy(alpha = 0.30f)),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("−10s", color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.clickable { player.fastRewind() }
                                        .padding(horizontal = 12.dp, vertical = 4.dp))
                                Box(
                                    modifier = Modifier.size(40.dp).clickable { player.playPause() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = Color.White, modifier = Modifier.size(27.dp))
                                }
                                Text("+10s", color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.clickable { player.fastForward() }
                                        .padding(horizontal = 12.dp, vertical = 4.dp))
                            }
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
                                onValueChangeFinished = finishSeek,
                                durationMs = durationMs
                            )
                            QPlayTimeRow((currentFraction * durationMs).toLong(), durationMs)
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
                modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isPictureInPicture) {
                    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text(if (audioOnlyMode) "Music" else "Video",
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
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
                    if (audioOnlyMode) {
                        QPlayAudioSurface(
                            title = title,
                            uploader = uploader,
                            thumbnailUrl = snapshot?.thumbnailUrl,
                            imageLoader = imageLoader,
                            isLoading = isLoading,
                            loadingMessage = loadingMessage,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        TextureVideoSurface(
                            player = player,
                            aspectRatio = videoAspectRatio,
                            zoomMode = zoomMode,
                            thumbnailUrl = snapshot?.thumbnailUrl,
                            imageLoader = imageLoader,
                            isLoading = isLoading,
                            loadingMessage = loadingMessage,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Platform glass badge; hides together with the controls.
                    if (!isPictureInPicture && inlineControlsVisible) {
                        QPlayPlatformIconBadge(
                            serviceId = playerServiceId,
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        )
                    }
                    if (!isPictureInPicture && !audioOnlyMode) {
                        // This transparent gesture layer sits above the video but below the
                        // buttons, so tapping Play/Pause never toggles the overlay itself.
                        Box(
                            modifier = Modifier.fillMaxSize().pointerInput(player, audioOnlyMode) {
                                detectTapGestures(
                                    onTap = {
                                        if (inlineControlsVisible) inlineControlsVisible = false
                                        else revealInlineControls()
                                    },
                                    onDoubleTap = { offset ->
                                        when {
                                            offset.x < size.width * 0.36f -> player.fastRewind()
                                            offset.x > size.width * 0.64f -> player.fastForward()
                                            else -> player.playPause()
                                        }
                                        revealInlineControls()
                                    }
                                )
                            }
                        )
                        QPlayInlinePlaybackControls(
                            visible = inlineControlsVisible && !isLoading,
                            isPlaying = isPlaying,
                            modifier = Modifier.align(Alignment.Center),
                            onRewind = {
                                player.fastRewind()
                                revealInlineControls()
                            },
                            onPlayPause = {
                                player.playPause()
                                revealInlineControls()
                            },
                            onFastForward = {
                                player.fastForward()
                                revealInlineControls()
                            }
                        )
                        if (inlineControlsVisible) {
                            IconButton(
                                onClick = {
                                    onFullscreenChange(true)
                                    fullscreenControlsVisible = true
                                },
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            ) {
                                Icon(Icons.Default.Fullscreen, contentDescription = "Enter fullscreen",
                                    tint = Color.White)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                Text("PiP", color = Color.White,
                                    modifier = Modifier.align(Alignment.TopStart)
                                        .padding(start = 56.dp, top = 8.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                        .clickable { pipAction() }.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                    }
                }

                if (!isPictureInPicture) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (uploader.isNotBlank()) Text(uploader, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { showDownloadSheet = true },
                            enabled = currentStreamInfo != null
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                            Text(" Download")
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
                        Box {
                            OutlinedButton(
                                onClick = { qualityMenuExpanded = true },
                                enabled = availableVideoStreams.isNotEmpty() && !audioOnlyMode
                            ) {
                                Text("Quality · ${selectedVideoStream?.resolution ?: "Auto"}")
                            }
                            DropdownMenu(
                                expanded = qualityMenuExpanded,
                                onDismissRequest = { qualityMenuExpanded = false }
                            ) {
                                if (availableVideoStreams.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Quality options unavailable") },
                                        onClick = { qualityMenuExpanded = false },
                                        enabled = false
                                    )
                                } else {
                                    availableVideoStreams.forEachIndexed { index, stream ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stream.codec.uppercase(Locale.getDefault()).substringBefore(".")
                                                        + " · " + stream.resolution.orEmpty()
                                                )
                                            },
                                            onClick = {
                                                if (mediaQuality?.selectedVideoStreamIndex != index) {
                                                    player.selectVideoQuality(stream)
                                                }
                                                qualityMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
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
                        FilterChip(selected = !audioOnlyMode, onClick = {
                            runCatching { player.setVideoSourceEnabled(true); audioOnlyMode = false }
                                .onFailure { Toast.makeText(context, "Video mode could not be enabled for this stream.", Toast.LENGTH_SHORT).show() }
                        }, label = { Text("Video") },
                            leadingIcon = { Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) })
                        FilterChip(selected = audioOnlyMode, onClick = {
                            runCatching { player.setVideoSourceEnabled(false); audioOnlyMode = true }
                                .onFailure { Toast.makeText(context, "Music mode could not be enabled for this stream.", Toast.LENGTH_SHORT).show() }
                        }, enabled = audioStreamAvailable || audioOnlyMode, label = { Text("Music") },
                            leadingIcon = { Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(16.dp)) })
                        Text(if (zoomMode) "Zoom" else "Fit", color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { zoomMode = !zoomMode }
                                .padding(horizontal = 8.dp, vertical = 12.dp))
                    }
                    MuzikSeekBar(progress = currentFraction, enabled = durationMs > 0L,
                        fullscreen = false, onValueChange = { seekFraction = it },
                        onValueChangeFinished = finishSeek, durationMs = durationMs)
                    QPlayTimeRow((currentFraction * durationMs).toLong(), durationMs,
                        lightOnDark = false)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { player.fastRewind() }) { Text("−10") }
                        IconButton(onClick = { player.playPrevious() }) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                        }
                        androidx.compose.material3.FilledIconButton(onClick = { player.playPause() },
                            modifier = Modifier.size(56.dp)) {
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
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(queueItems, key = { index, item -> "$index:${item.uuid}" }) { _, item ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(96.dp).aspectRatio(16f / 9f)) {
                                        AsyncImage(model = item.thumbnailUrl, imageLoader = imageLoader,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)),
                                            contentScale = ContentScale.Crop)
                                        QPlayPlatformIconBadge(
                                            serviceId = item.serviceId,
                                            modifier = Modifier.align(Alignment.TopStart)
                                                .padding(8.dp),
                                            size = 20.dp
                                        )
                                    }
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
        if (showDownloadSheet) {
            currentStreamInfo?.let { info ->
                GigaDownloadQualitySheet(
                    info = info,
                    onDismiss = { showDownloadSheet = false },
                    onOpenDownloads = onOpenDownloads
                )
            }
        }
    }
}

@Composable
private fun QPlayLoadingOverlay(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.qplayGlassCard(),
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(25.dp),
                color = Color.White,
                strokeWidth = 3.dp
            )
            if (message.isNotBlank()) {
                Text(
                    message,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun QPlayAudioSurface(
    title: String,
    uploader: String,
    thumbnailUrl: String?,
    imageLoader: ImageLoader,
    isLoading: Boolean,
    loadingMessage: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(
                listOf(Color(0xFF101B2A), Color(0xFF253A50), Color(0xFF472E4A))
            )),
        contentAlignment = Alignment.Center
    ) {
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xB80C1420), Color(0xD90C1420), Color(0xE60C1420))
                    )
                )
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    modifier = Modifier.size(104.dp).clip(RoundedCornerShape(18.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(
                    modifier = Modifier.size(104.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.12f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.LibraryMusic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }
            Text(
                "QPLAY MUSIC",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.8.sp
            )
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                uploader.ifBlank { "Now playing" },
                color = Color.White.copy(alpha = 0.76f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isLoading) {
            QPlayLoadingOverlay(
                message = loadingMessage,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun TextureVideoSurface(
    player: Player,
    aspectRatio: Float,
    zoomMode: Boolean,
    thumbnailUrl: String?,
    imageLoader: ImageLoader,
    isLoading: Boolean,
    loadingMessage: String,
    modifier: Modifier = Modifier,
    transparentBars: Boolean = false
) {
    BoxWithConstraints(
        // Shorts passes transparentBars so its ambient waterflow glass
        // shows in the empty space instead of black bars.
        modifier = modifier.clipToBounds()
            .then(if (transparentBars) Modifier else Modifier.background(Color.Black)),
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

        if (!thumbnailUrl.isNullOrBlank() && !transparentBars) {
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else if (!transparentBars) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(Brush.linearGradient(
                        listOf(Color(0xFF111827), Color(0xFF202B3B), Color(0xFF10131B))
                    )),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.VideoLibrary,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.38f),
                    modifier = Modifier.size(42.dp)
                )
            }
        }

        key(player) {
            AndroidView(
                modifier = Modifier.width(viewWidth).height(viewHeight),
                // A transparent TextureView lets the stream thumbnail remain visible until
                // ExoPlayer renders its first frame; video frames cover it normally.
                factory = { viewContext -> TextureView(viewContext).apply { setOpaque(false) } },
                update = { texture -> player.attachComposeTextureView(texture) },
                onRelease = { texture -> player.detachComposeTextureView(texture) }
            )
        }
        if (isLoading) {
            QPlayLoadingOverlay(
                message = loadingMessage,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun QPlayInlinePlaybackControls(
    visible: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onRewind: () -> Unit,
    onPlayPause: () -> Unit,
    onFastForward: () -> Unit
) {
    // Keep animation outside BoxScope/ColumnScope receiver nesting so the generic
    // AnimatedVisibility overload is selected consistently by Compose.
    QPlayChromeVisibility(visible = visible, modifier = modifier) {
        QPlayTransportRow(
            isPlaying = isPlaying,
            onRewind = onRewind,
            onPlayPause = onPlayPause,
            onFastForward = onFastForward
        )
    }
}
@Composable
private fun MuzikSeekBar(
    progress: Float,
    enabled: Boolean,
    fullscreen: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    durationMs: Long = 0L
) {
    // Same premium scrubber as the local player: thickens while scrubbing,
    // haptic ticks, glass time bubble when a duration is known upstream.
    QPlayScrubBar(
        progress = progress,
        durationMs = durationMs,
        enabled = enabled,
        onScrub = onValueChange,
        onScrubFinished = onValueChangeFinished
    )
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

    if (lines.isEmpty()) return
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
            }
            LazyColumn(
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

@Composable
private fun LibraryAction(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit
) {
    // Smart space: blank subtitle = compact grid tile (icon+title only);
    // with subtitle = slim single row. Same component, no wasted height.
    Card(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        if (subtitle.isBlank()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp))
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
