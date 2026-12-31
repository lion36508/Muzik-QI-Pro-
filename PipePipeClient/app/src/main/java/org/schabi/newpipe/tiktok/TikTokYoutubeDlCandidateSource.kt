package org.schabi.newpipe.tiktok

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.UUID

/**
 * Initializes the bundled yt-dlp/Python runtime once, on an IO dispatcher.
 * No app-managed VPN, proxy, browser, cookie harvesting, or scraper code is used.
 *
 * Hard bounds, after the lane was seen loading forever:
 * - [ensureInitialized] abandons its await after [INIT_TIMEOUT_MS] and
 *   throws a clear failure instead of waiting on a stuck unpack forever.
 *   The init itself keeps running detached; a later load re-awaits the
 *   same attempt and succeeds once it lands.
 * - The yt-dlp self-update never blocks or races extraction. It used to
 *   start on first lane use, block the first load for up to 10s, and
 *   then keep replacing the yt-dlp binary underneath the extraction it
 *   had just unblocked. Now [scheduleUpdateAfterFirstLoad] defers it
 *   until after the first candidate load has finished (plus a delay so
 *   the resolves that follow that load are done too), once per process.
 *   A slow update therefore only ever affects a later load.
 */
internal object TikTokYoutubeDlRuntime {
    private const val TAG = "TikTokYtDlpFeed"
    private const val INIT_TIMEOUT_MS = 10_000L
    private const val UPDATE_DELAY_MS = 30_000L
    private const val UPDATE_INIT_WAIT_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    @Volatile
    private var initDeferred: Deferred<Unit>? = null

    @Volatile
    private var updateScheduled = false

    suspend fun ensureInitialized(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        val deferred = synchronized(this) {
            if (initialized) {
                null
            } else {
                initDeferred ?: scope.async {
                    YoutubeDL.getInstance().init(appContext)
                    initialized = true
                }.also { initDeferred = it }
            }
        } ?: return
        try {
            withTimeoutOrNull(INIT_TIMEOUT_MS) { deferred.await() }
                ?: throw TikTokFetchException(
                    TikTokLaneState.LOAD_FAILED,
                    "TikTok extractor timed out starting up, please try again"
                )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (timeout: TikTokFetchException) {
            // Keep the deferred: init is still running detached and the
            // next load should await the same attempt, not start over.
            throw timeout
        } catch (failure: Throwable) {
            // Real init failure: clear the attempt so the next load
            // retries instead of re-throwing this failure forever.
            synchronized(this) {
                if (initDeferred === deferred) initDeferred = null
            }
            throw TikTokFetchException(
                TikTokLaneState.LOAD_FAILED,
                "TikTok extractor failed to start: ${failure.message.orEmpty()}",
                failure
            )
        }
    }

    /**
     * yt-dlp breaks whenever TikTok changes its pages; the bundled copy
     * was never updated, so the lane rotted silently. Update once per
     * process, but only after the first candidate load is done (plus
     * [UPDATE_DELAY_MS] so that load's resolves have finished): the
     * update replaces the yt-dlp binary and must not race an extraction
     * reading it, and must never block a load. If init has not landed
     * yet, wait for it briefly; if it never does, unschedule so a later
     * load can try again.
     */
    fun scheduleUpdateAfterFirstLoad(context: Context) {
        synchronized(this) {
            if (updateScheduled) return
            updateScheduled = true
        }
        val appContext = context.applicationContext
        scope.launch {
            delay(UPDATE_DELAY_MS)
            var waitedMs = 0L
            while (!initialized && waitedMs < UPDATE_INIT_WAIT_MS) {
                delay(1_000L)
                waitedMs += 1_000L
            }
            if (!initialized) {
                Log.w(TAG, "yt-dlp update skipped: runtime never initialized")
                synchronized(this@TikTokYoutubeDlRuntime) {
                    updateScheduled = false
                }
                return@launch
            }
            runCatching {
                val status = YoutubeDL.getInstance().updateYoutubeDL(appContext)
                Log.i(TAG, "yt-dlp update finished: $status")
            }.onFailure { failure ->
                Log.w(TAG, "yt-dlp update failed; using bundled copy", failure)
            }
        }
    }

    /**
     * Kills a yt-dlp process started with [processId] via
     * `execute(request, processId)`. The library (0.18.1) supports this
     * for execute(); getInfo() has no processId variant, which is why
     * the resolver below also goes through execute(). Returns false if
     * the process had not registered yet or already finished.
     */
    fun destroyProcess(processId: String): Boolean =
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
            .onFailure { Log.w(TAG, "destroyProcessById failed for $processId", it) }
            .getOrDefault(false)
}

/**
 * Uses yt-dlp's built-in flat-playlist mode for public creator profile URLs.
 * The URL list can be overridden through the qplay_tiktok_public_creator_urls
 * preference (one URL per line); otherwise a small public starter list is used.
 *
 * Creators race in parallel and the load returns as soon as
 * [TARGET_CANDIDATES] candidates are in hand, every creator has
 * answered, or [CANDIDATE_DEADLINE_MS] passes — whichever comes first.
 * Each creator call is capped at [CREATOR_TIMEOUT_MS] and its yt-dlp
 * process is killed on timeout, so one stuck creator cannot hold the
 * lane (previously: 8 creators, semaphore 4, 25s each, awaitAll, no
 * progressive return). Abandoned creator jobs are detached but
 * self-bound by that same timeout/kill, so early return leaks nothing
 * unbounded.
 */
class TikTokYoutubeDlCandidateSource(
    context: Context
) : TikTokCandidateSource {
    private val appContext = context.applicationContext
    private val creatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun loadCandidates(): List<TikTokVideoCandidate> {
        try {
            TikTokYoutubeDlRuntime.ensureInitialized(appContext)
            val feedUrls = readFeedUrls()
            if (feedUrls.isEmpty()) return emptyList()
            Log.i(TAG, "Racing ${feedUrls.size} creators for candidates")

            val outcomesChannel = Channel<CreatorOutcome>(Channel.UNLIMITED)
            feedUrls.forEach { feedUrl ->
                creatorScope.launch {
                    outcomesChannel.trySend(loadCreator(feedUrl))
                }
            }
            val outcomes = mutableListOf<CreatorOutcome>()
            val seenIds = mutableSetOf<String>()
            val deadlineNs = System.nanoTime() + CANDIDATE_DEADLINE_MS * 1_000_000
            while (outcomes.size < feedUrls.size && seenIds.size < TARGET_CANDIDATES) {
                val remainingMs = (deadlineNs - System.nanoTime()) / 1_000_000
                if (remainingMs <= 0) break
                val outcome = withTimeoutOrNull(remainingMs) {
                    outcomesChannel.receive()
                } ?: break
                outcomes += outcome
                outcome.items.forEach { seenIds += it.id }
            }
            if (outcomes.size < feedUrls.size) {
                Log.i(
                    TAG,
                    "Returning early: ${outcomes.size}/${feedUrls.size} creators " +
                        "answered, ${seenIds.size} candidates; the rest are " +
                        "abandoned and self-terminate on their own timeout"
                )
            }

            // Round-robin across creators so one prolific account cannot
            // fill the whole lane, then cap the total supply.
            val perCreator = outcomes.map { it.items }
            val merged = mutableListOf<TikTokVideoCandidate>()
            val mergedIds = mutableSetOf<String>()
            var index = 0
            while (merged.size < MAX_TOTAL_ITEMS) {
                var progressed = false
                for (creatorItems in perCreator) {
                    val item = creatorItems.getOrNull(index) ?: continue
                    progressed = true
                    if (mergedIds.add(item.id)) merged += item
                    if (merged.size >= MAX_TOTAL_ITEMS) break
                }
                if (!progressed) break
                index++
            }
            Log.i(
                TAG,
                "Candidates ready: ${merged.size} from " +
                    "${outcomes.size}/${feedUrls.size} creators"
            )
            if (merged.isEmpty()) {
                throwIfAllFailed(outcomes, feedUrls.size)
            }
            return merged
        } finally {
            // Defer the yt-dlp self-update until after this first load;
            // see TikTokYoutubeDlRuntime.scheduleUpdateAfterFirstLoad.
            TikTokYoutubeDlRuntime.scheduleUpdateAfterFirstLoad(appContext)
        }
    }

    /**
     * Direct try, no country rules: if every answered fetch was
     * refused, say so plainly instead of returning a silent empty list.
     * The caller decides how to present it (mix: just skip TikTok;
     * Platforms tap: unavailable-in-this-country). The country claim is
     * made only when EVERY error classifies as unavailable — a mix of
     * e.g. captcha 403s and one DNS hiccup is a load failure with the
     * honest hint, not a country block. No answered creators at all
     * means the deadline hit: a timeout, plainly.
     */
    private fun throwIfAllFailed(outcomes: List<CreatorOutcome>, creatorCount: Int) {
        if (outcomes.isEmpty()) {
            throw TikTokFetchException(
                TikTokLaneState.LOAD_FAILED,
                "TikTok loading timed out, please try again"
            )
        }
        val errors = outcomes.mapNotNull { it.error }
        if (errors.isEmpty()) return // answered, genuinely no videos: EMPTY upstream
        val allUnavailable = errors.all {
            TikTokFailureClassifier.classify(it) ==
                TikTokLaneState.UNAVAILABLE_IN_COUNTRY
        }
        Log.w(
            TAG,
            "All $creatorCount creators failed (${errors.size} errors): " +
                errors.first().take(300)
        )
        throw TikTokFetchException(
            if (allUnavailable) {
                TikTokLaneState.UNAVAILABLE_IN_COUNTRY
            } else {
                TikTokLaneState.LOAD_FAILED
            },
            if (allUnavailable) {
                TIKTOK_UNAVAILABLE_MESSAGE
            } else {
                errors.firstNotNullOfOrNull { TikTokFailureClassifier.hint(it) }
                    ?: "TikTok videos could not be loaded right now."
            }
        )
    }

    private data class CreatorOutcome(
        val items: List<TikTokVideoCandidate>,
        val error: String? = null
    )

    private suspend fun loadCreator(feedUrl: String): CreatorOutcome {
        // yt-dlp execute() blocks and ignores cancellation, so run it in
        // a detached scope and abandon the await on timeout, killing the
        // process by its unique id: one stuck creator must not hold the
        // lane hostage or keep running after being abandoned.
        val processId = "qplay-tiktok-creator-${UUID.randomUUID()}"
        val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            runCatching {
                val request = YoutubeDLRequest(feedUrl)
                    .addOption("--flat-playlist")
                    .addOption("--dump-single-json")
                    .addOption("--skip-download")
                    .addOption("--no-warnings")
                    .addOption("--no-progress")
                    .addOption("--ignore-errors")
                    .addOption("--retries", "1")
                    .addOption("--extractor-retries", "1")
                    .addOption("--socket-timeout", "5")
                    .addOption("--playlist-end", MAX_PER_CREATOR)
                val response = YoutubeDL.getInstance().execute(request, processId)
                val items = parseFlatPlaylist(response.out.orEmpty(), feedUrl)
                if (items.isNotEmpty()) {
                    CreatorOutcome(items)
                } else {
                    // --ignore-errors keeps partial results but also
                    // swallows the failure into stderr; surface it so
                    // the classifier sees captcha/geo/timeout wording
                    // instead of a silent empty list.
                    val errorTail = response.err.orEmpty().trim()
                        .takeLast(MAX_ERROR_CHARS)
                    CreatorOutcome(
                        emptyList(),
                        when {
                            errorTail.isNotBlank() -> errorTail
                            response.exitCode != 0 ->
                                "creator feed returned no videos " +
                                    "(exit ${response.exitCode})"
                            // Clean exit with no stderr is a genuinely
                            // empty feed (EMPTY upstream), not a failure.
                            else -> null
                        }
                    )
                }
            }.onFailure { failure ->
                if (failure is CancellationException) throw failure
                Log.w(TAG, "Unable to load public TikTok creator feed: $feedUrl", failure)
            }.getOrElse { failure ->
                CreatorOutcome(
                    emptyList(),
                    TikTokFailureClassifier.errorTextOf(failure)
                )
            }
        }
        val outcome = withTimeoutOrNull(CREATOR_TIMEOUT_MS) { deferred.await() }
        if (outcome == null) {
            val killed = TikTokYoutubeDlRuntime.destroyProcess(processId)
            Log.w(
                TAG,
                "Creator feed timed out after ${CREATOR_TIMEOUT_MS}ms, " +
                    "process killed=$killed: $feedUrl"
            )
            return CreatorOutcome(
                emptyList(),
                "creator feed timed out after ${CREATOR_TIMEOUT_MS}ms"
            )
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
        if (output.isBlank()) {
            Log.w(TAG, "Empty yt-dlp output for $sourceUrl")
            return emptyList()
        }
        val playlist = runCatching { JSONObject(output) }.getOrElse { failure ->
            Log.w(
                TAG,
                "Unparseable yt-dlp output for $sourceUrl " +
                    "(${output.length} chars)",
                failure
            )
            return emptyList()
        }
        val entries = playlist.optJSONArray("entries")
        if (entries == null) {
            Log.w(TAG, "No entries array in yt-dlp output for $sourceUrl")
            return emptyList()
        }
        val fallbackCreator = sourceUrl.substringAfter("/@").substringBefore('/')
            .ifBlank { "TikTok" }

        val items = mutableListOf<TikTokVideoCandidate>()
        var droppedNoIdOrUrl = 0
        var droppedTooLong = 0
        var droppedNonObject = 0
        for (index in 0 until entries.length()) {
            if (items.size >= MAX_PER_CREATOR.toInt()) break
            val entry = entries.optJSONObject(index)
            if (entry == null) {
                droppedNonObject++
                continue
            }
            val id = entry.optString("id").trim()
            val creator = entry.optString("uploader")
                .ifBlank { entry.optString("channel") }
                .trim().removePrefix("@")
                .ifBlank { fallbackCreator }
            // Flat entries sometimes carry only a bare id (url == id,
            // no webpage_url); construct the canonical URL from the
            // creator handle instead of silently dropping the entry.
            val canonicalUrl = listOf(
                entry.optString("webpage_url"),
                entry.optString("original_url"),
                entry.optString("url")
            ).map(String::trim).firstOrNull(::isTikTokVideoUrl)
                ?: TikTokCanonicalUrl.fromCreatorAndId(creator, id)
            if (id.isBlank() || canonicalUrl == null) {
                droppedNoIdOrUrl++
                continue
            }
            val duration = entry.optDouble("duration", Double.NaN)
                .takeIf { it.isFinite() && it > 0.0 }
                ?.toInt()
            // Keep the Shorts feed short-form; unknown durations are retained.
            if (duration != null && duration > MAX_SHORT_SECONDS) {
                droppedTooLong++
                continue
            }
            val thumbnail = entry.optString("thumbnail").takeIf(String::isNotBlank)
                ?: entry.optJSONArray("thumbnails")
                    ?.optJSONObject(0)
                    ?.optString("url")
                    ?.takeIf(String::isNotBlank)
            items += TikTokVideoCandidate(
                id = id,
                canonicalUrl = canonicalUrl,
                title = entry.optString("title").trim().ifBlank { "TikTok video" },
                creator = creator,
                thumbnailUrl = thumbnail,
                durationSeconds = duration
            )
        }
        Log.i(
            TAG,
            "Parse $sourceUrl: raw=${entries.length()} kept=${items.size} " +
                "dropped=${droppedNoIdOrUrl + droppedTooLong + droppedNonObject} " +
                "(noIdOrUrl=$droppedNoIdOrUrl tooLong=$droppedTooLong " +
                "nonObject=$droppedNonObject)"
        )
        return items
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
        const val MAX_TOTAL_ITEMS = 24

        /** Return as soon as this many distinct candidates are in hand. */
        const val TARGET_CANDIDATES = 12
        const val CREATOR_TIMEOUT_MS = 10_000L
        const val CANDIDATE_DEADLINE_MS = 12_000L
        const val MAX_SHORT_SECONDS = 180
        const val MAX_ERROR_CHARS = 500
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
 *
 * Goes through `execute(request, processId)` with `--dump-single-json`
 * rather than `getInfo(request)`: the library's getInfo has no
 * processId variant, so a stuck getInfo could never be killed. Here a
 * resolve exceeding [RESOLVE_EXEC_TIMEOUT_MS] destroys its yt-dlp
 * process and throws a classified timeout instead of running on
 * abandoned. Failures throw with yt-dlp's stderr tail so the provider
 * can classify them (captcha/login/geo/...) instead of swallowing a
 * bare null.
 */
class YoutubeDlTikTokStreamResolver(
    context: Context
) : TikTokStreamResolver {
    private val appContext = context.applicationContext

    override suspend fun resolve(candidate: TikTokVideoCandidate): TikTokResolvedStream? {
        TikTokYoutubeDlRuntime.ensureInitialized(appContext)
        val processId = "qplay-tiktok-resolve-${UUID.randomUUID()}"
        val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            val request = YoutubeDLRequest(candidate.canonicalUrl)
                .addOption("--no-playlist")
                .addOption("--dump-single-json")
                .addOption("--skip-download")
                .addOption("--no-warnings")
                .addOption("--no-progress")
                .addOption("--ignore-errors")
                .addOption("--retries", "1")
                .addOption("--extractor-retries", "1")
                .addOption("--socket-timeout", "5")
                // Progressive (audio+video in one file) first: a merged
                // format would need ffmpeg and has no single URL.
                .addOption(
                    "-f",
                    "best[ext=mp4][acodec!=none][vcodec!=none]" +
                        "/best[acodec!=none][vcodec!=none]/best"
                )
            val response = YoutubeDL.getInstance().execute(request, processId)
            parseResolveOutput(response.out.orEmpty(), response.err.orEmpty())
        }
        return withTimeoutOrNull(RESOLVE_EXEC_TIMEOUT_MS) { deferred.await() }
            ?: run {
                val killed = TikTokYoutubeDlRuntime.destroyProcess(processId)
                Log.w(
                    TAG,
                    "Resolve timed out after ${RESOLVE_EXEC_TIMEOUT_MS}ms, " +
                        "process killed=$killed: ${candidate.id}"
                )
                throw TikTokFetchException(
                    TikTokLaneState.LOAD_FAILED,
                    "TikTok resolve timed out after ${RESOLVE_EXEC_TIMEOUT_MS}ms"
                )
            }
    }

    private fun parseResolveOutput(
        output: String,
        errorOutput: String
    ): TikTokResolvedStream {
        val errorTail = errorOutput.trim().takeLast(MAX_ERROR_CHARS)
        if (output.isBlank()) {
            throw IllegalStateException(
                errorTail.ifBlank { "yt-dlp returned no stream info" }
            )
        }
        val info = runCatching { JSONObject(output) }.getOrElse {
            throw IllegalStateException(
                errorTail.ifBlank { "yt-dlp returned unreadable stream info" }
            )
        }
        val requestedFormat = info.optJSONArray("requested_formats")
            ?.optJSONObject(0)
        val directUrl = info.optString("url").takeIf(::isHttpsUrl)
            ?: requestedFormat?.optString("url")?.takeIf(::isHttpsUrl)
            ?: lastFormatUrl(info)
            ?: throw IllegalStateException(
                errorTail.ifBlank { "yt-dlp found no playable stream URL" }
            )
        val headersJson = info.optJSONObject("http_headers")
            ?: requestedFormat?.optJSONObject("http_headers")
        val headers = mutableMapOf<String, String>()
        if (headersJson != null) {
            val keys = headersJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headersJson.optString(key)
                if (value.isNotBlank()) headers[key] = value
            }
        }
        return TikTokResolvedStream(
            mediaUri = URI(directUrl),
            requestHeaders = headers
        )
    }

    /** Last (usually best) format entry carrying an HTTPS URL, if any. */
    private fun lastFormatUrl(info: JSONObject): String? {
        val formats = info.optJSONArray("formats") ?: return null
        for (index in formats.length() - 1 downTo 0) {
            val url = formats.optJSONObject(index)?.optString("url")
            if (url != null && isHttpsUrl(url)) return url
        }
        return null
    }

    private fun isHttpsUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    private companion object {
        const val TAG = "TikTokYtDlpFeed"

        /** Shorter than the provider's per-resolve cap, so the kill
         *  lands before the provider abandons its await. */
        const val RESOLVE_EXEC_TIMEOUT_MS = 9_000L
        const val MAX_ERROR_CHARS = 500
    }
}
