package org.schabi.newpipe.tiktok

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Initializes the bundled yt-dlp/Python runtime once, on an IO dispatcher.
 * No app-managed VPN, proxy, browser, cookie harvesting, or scraper code is used.
 */
internal object TikTokYoutubeDlRuntime {
    private const val TAG = "TikTokYtDlpFeed"
    private val mutex = Mutex()
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    @Volatile
    private var updateStarted = false

    suspend fun ensureInitialized(context: Context) {
        if (!initialized) {
            mutex.withLock {
                if (!initialized) {
                    withContext(Dispatchers.IO) {
                        YoutubeDL.getInstance().init(context.applicationContext)
                    }
                    initialized = true
                }
            }
        }
        updateOnceInBackground(context)
    }

    /**
     * yt-dlp breaks whenever TikTok changes its pages; the bundled copy
     * was never updated, so the lane rotted silently. Update once per
     * process on first lane use, in the background: wait briefly for a
     * fast update, but never block the first load on a slow one.
     */
    private suspend fun updateOnceInBackground(context: Context) {
        if (updateStarted) return
        synchronized(this) {
            if (updateStarted) return
            updateStarted = true
        }
        val appContext = context.applicationContext
        val update = updateScope.async {
            runCatching {
                val status = YoutubeDL.getInstance().updateYoutubeDL(appContext)
                Log.i(TAG, "yt-dlp update finished: $status")
            }.onFailure { failure ->
                Log.w(TAG, "yt-dlp update failed; using bundled copy", failure)
            }
        }
        // Give a fast update a chance to land before the first extraction;
        // a slow one keeps running for the next load instead of blocking.
        withTimeoutOrNull(UPDATE_WAIT_MS) { update.await() }
            ?: Log.i(TAG, "yt-dlp update still running; continuing with bundled copy")
    }

    private const val UPDATE_WAIT_MS = 10_000L
}

/**
 * Uses yt-dlp's built-in flat-playlist mode for public creator profile URLs.
 * The URL list can be overridden through the qplay_tiktok_public_creator_urls
 * preference (one URL per line); otherwise a small public starter list is used.
 */
class TikTokYoutubeDlCandidateSource(
    context: Context
) : TikTokCandidateSource {
    private val appContext = context.applicationContext

    override suspend fun loadCandidates(): List<TikTokVideoCandidate> {
        TikTokYoutubeDlRuntime.ensureInitialized(appContext)
        val feedUrls = readFeedUrls()
        Log.i(TAG, "Loading candidates from ${feedUrls.size} creators (parallel $PARALLELISM)")
        val semaphore = Semaphore(PARALLELISM)
        val outcomes = coroutineScope {
            feedUrls.map { feedUrl ->
                async(Dispatchers.IO) {
                    semaphore.withPermit { loadCreator(feedUrl) }
                }
            }.awaitAll()
        }
        val perCreator = outcomes.map { it.items }
        // Round-robin across creators so one prolific account cannot fill
        // the whole lane, then cap the total supply.
        val merged = mutableListOf<TikTokVideoCandidate>()
        val seenIds = mutableSetOf<String>()
        var index = 0
        while (merged.size < MAX_TOTAL_ITEMS) {
            var progressed = false
            for (creatorItems in perCreator) {
                val item = creatorItems.getOrNull(index) ?: continue
                progressed = true
                if (seenIds.add(item.id)) merged += item
                if (merged.size >= MAX_TOTAL_ITEMS) break
            }
            if (!progressed) break
            index++
        }
        Log.i(TAG, "Candidates ready: ${merged.size} from ${feedUrls.size} creators")
        if (merged.isEmpty()) {
            // Direct try, no country rules: if every fetch was refused,
            // say so plainly instead of returning a silent empty list.
            // The caller decides how to present it (mix: just skip
            // TikTok; Platforms tap: unavailable-in-this-country).
            val errors = outcomes.mapNotNull { it.error }
            if (errors.isNotEmpty()) {
                val state = errors
                    .map(TikTokFailureClassifier::classify)
                    .firstOrNull { it == TikTokLaneState.UNAVAILABLE_IN_COUNTRY }
                    ?: TikTokLaneState.LOAD_FAILED
                throw TikTokFetchException(
                    state,
                    if (state == TikTokLaneState.UNAVAILABLE_IN_COUNTRY) {
                        TIKTOK_UNAVAILABLE_MESSAGE
                    } else {
                        "TikTok videos could not be loaded right now."
                    }
                )
            }
        }
        return merged
    }

    private data class CreatorOutcome(
        val items: List<TikTokVideoCandidate>,
        val error: String? = null
    )

    private suspend fun loadCreator(feedUrl: String): CreatorOutcome {
        // yt-dlp execute() blocks and ignores cancellation, so run it in
        // a detached scope and abandon the await on timeout: one stuck
        // creator must not hold the lane hostage.
        val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            runCatching {
                val request = YoutubeDLRequest(feedUrl)
                    .addOption("--flat-playlist")
                    .addOption("--dump-single-json")
                    .addOption("--skip-download")
                    .addOption("--no-warnings")
                    .addOption("--no-progress")
                    .addOption("--socket-timeout", "15")
                    .addOption("--playlist-end", MAX_PER_CREATOR)
                val output = YoutubeDL.getInstance().execute(request).out
                CreatorOutcome(parseFlatPlaylist(output, feedUrl))
            }.onFailure { failure ->
                if (failure is CancellationException) throw failure
                Log.w(TAG, "Unable to load public TikTok creator feed: $feedUrl", failure)
            }.getOrElse { failure ->
                CreatorOutcome(
                    emptyList(),
                    "${failure.javaClass.simpleName} ${failure.message.orEmpty()}"
                )
            }
        }
        val outcome = withTimeoutOrNull(CREATOR_TIMEOUT_MS) { deferred.await() }
        if (outcome == null) {
            Log.w(TAG, "Creator feed timed out after ${CREATOR_TIMEOUT_MS}ms: $feedUrl")
            return CreatorOutcome(emptyList(), "creator feed timed out")
        }
        Log.i(TAG, "Creator $feedUrl -> ${outcome.items.size} candidates")
        return outcome
    }

    private fun readFeedUrls(): List<String> {
        val preferences = PreferenceManager.getDefaultSharedPreferences(appContext)
        val configured = preferences.getString(PUBLIC_FEEDS_PREF, null)
            ?.lineSequence()
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.filter(::isPublicCreatorUrl)
            ?.distinct()
            ?.take(MAX_CREATORS)
            ?.toList()
            .orEmpty()

        return (configured.ifEmpty { DEFAULT_PUBLIC_CREATOR_FEEDS })
            .filter(::isPublicCreatorUrl)
            .take(MAX_CREATORS)
    }

    private fun isPublicCreatorUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val path = uri.path.orEmpty()
        return uri.scheme.equals("https", ignoreCase = true) &&
            (host == "tiktok.com" || host == "www.tiktok.com") &&
            CREATOR_PATH.matches(path)
    }

    private fun parseFlatPlaylist(
        output: String,
        sourceUrl: String
    ): List<TikTokVideoCandidate> {
        val playlist = JSONObject(output)
        val entries = playlist.optJSONArray("entries") ?: return emptyList()
        val fallbackCreator = sourceUrl.substringAfter("/@").substringBefore('/').ifBlank { "TikTok" }

        return buildList {
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val id = entry.optString("id").trim()
                val canonicalUrl = entry.optString("webpage_url")
                    .ifBlank { entry.optString("original_url") }
                    .ifBlank { entry.optString("url") }
                    .trim()
                val title = entry.optString("title").trim().ifBlank { "TikTok video" }
                val thumbnail = entry.optString("thumbnail").takeIf(String::isNotBlank)
                    ?: entry.optJSONArray("thumbnails")
                        ?.optJSONObject(0)
                        ?.optString("url")
                        ?.takeIf(String::isNotBlank)
                if (id.isBlank() || !isTikTokVideoUrl(canonicalUrl)) continue

                val duration = entry.optDouble("duration", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?.toInt()
                // Keep the Shorts feed short-form; unknown durations are retained.
                if (duration != null && duration > MAX_SHORT_SECONDS) continue

                add(
                    TikTokVideoCandidate(
                        id = id,
                        canonicalUrl = canonicalUrl,
                        title = title,
                        creator = entry.optString("uploader")
                            .ifBlank { entry.optString("channel") }
                            .ifBlank { fallbackCreator },
                        thumbnailUrl = thumbnail,
                        durationSeconds = duration
                    )
                )
                if (size >= MAX_PER_CREATOR.toInt()) break
            }
        }
    }

    private fun isTikTokVideoUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            (host == "tiktok.com" || host == "www.tiktok.com") &&
            uri.path.orEmpty().contains("/video/")
    }

    private companion object {
        const val TAG = "TikTokYtDlpFeed"
        const val PUBLIC_FEEDS_PREF = "qplay_tiktok_public_creator_urls"
        const val MAX_CREATORS = 8
        const val MAX_PER_CREATOR = "8"
        const val MAX_TOTAL_ITEMS = 40
        const val PARALLELISM = 4
        const val CREATOR_TIMEOUT_MS = 25_000L
        const val MAX_SHORT_SECONDS = 180
        val CREATOR_PATH = Regex("""/@[A-Za-z0-9._-]+/?""")
        val DEFAULT_PUBLIC_CREATOR_FEEDS = listOf(
            "https://www.tiktok.com/@tiktok",
            "https://www.tiktok.com/@nasa",
            "https://www.tiktok.com/@natgeo",
            "https://www.tiktok.com/@redbull",
            "https://www.tiktok.com/@netflix",
            "https://www.tiktok.com/@espn",
            "https://www.tiktok.com/@nba",
            "https://www.tiktok.com/@olympics"
        )
    }
}

/**
 * Resolves one already-listed public TikTok video through yt-dlp's built-in
 * extractor, then returns the direct HTTPS URL and yt-dlp-provided headers.
 */
class YoutubeDlTikTokStreamResolver(
    context: Context
) : TikTokStreamResolver {
    private val appContext = context.applicationContext

    override suspend fun resolve(candidate: TikTokVideoCandidate): TikTokResolvedStream? =
        withContext(Dispatchers.IO) {
            TikTokYoutubeDlRuntime.ensureInitialized(appContext)

            val request = YoutubeDLRequest(candidate.canonicalUrl)
                .addOption("--no-playlist")
                .addOption("--no-warnings")
                .addOption("--socket-timeout", "15")
                .addOption("-f", "best[ext=mp4]/best")

            val info = YoutubeDL.getInstance().getInfo(request)
            val directUrl = info.url?.takeIf(::isHttpsUrl) ?: return@withContext null
            TikTokResolvedStream(
                mediaUri = URI(directUrl),
                requestHeaders = info.httpHeaders.orEmpty()
            )
        }

    private fun isHttpsUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }
}
