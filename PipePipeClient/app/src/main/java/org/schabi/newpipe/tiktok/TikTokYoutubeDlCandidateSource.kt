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
    private const val INIT_TIMEOUT_MS = 25_000L
    private const val UPDATE_DELAY_MS = 45_000L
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
 * At most [MAX_CONCURRENT_CREATORS] creators are in flight at once
 * (a slot refills as each answers) and the load returns as soon as
 * [TARGET_CANDIDATES] candidates are in hand, every creator has
 * answered, or [CANDIDATE_DEADLINE_MS] passes. The concurrency cap
 * matters on a VPN: firing all 8 creators (then 4 resolves) as
 * parallel yt-dlp bursts from one datacenter exit IP — e.g. a
 * Switzerland VPN, where TikTok is not banned — is exactly what
 * trips TikTok's captcha/403/rate-limit bot checks. Each creator
 * call is capped at [CREATOR_TIMEOUT_MS] and its yt-dlp process is
 * killed on timeout; abandoned jobs are detached but self-bound by
 * that same timeout/kill, and no queued excess is ever launched, so
 * early return leaks nothing unbounded.
 *
 * No country/IP/VPN detection anywhere: the lane simply tries over
 * whatever connection the phone has (VPN included).
 */
class TikTokYoutubeDlCandidateSource(
    context: Context
) : TikTokCandidateSource {
    private val appContext = context.applicationContext
    private val creatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun loadCandidates(): List<TikTokVideoCandidate> =
        loadCandidates(forceRefresh = false, includeLonger = false)

    suspend fun loadCandidates(
        forceRefresh: Boolean,
        includeLonger: Boolean = false
    ): List<TikTokVideoCandidate> {
        fun applyDurationFilter(items: List<TikTokVideoCandidate>): List<TikTokVideoCandidate> =
            if (includeLonger) items
            else items.filter { it.durationSeconds == null || it.durationSeconds <= MAX_SHORT_SECONDS }

        if (!forceRefresh) {
            cachedCandidates()?.let { cached ->
                val filtered = applyDurationFilter(cached)
                if (filtered.isNotEmpty()) {
                    Log.i(TAG, "Returning ${filtered.size} cached TikTok candidates (includeLonger=$includeLonger)")
                    return filtered
                }
            }
        }
        try {
            TikTokYoutubeDlRuntime.ensureInitialized(appContext)
            val feedUrls = readFeedUrls()
            if (feedUrls.isEmpty()) return emptyList()
            Log.i(
                TAG,
                "Loading candidates from ${feedUrls.size} creators, " +
                    "max $MAX_CONCURRENT_CREATORS in flight " +
                    "(args: force-ipv4, no-geo-bypass, socket-timeout=" +
                    "${SOCKET_TIMEOUT_SECONDS}s)"
            )

            val outcomesChannel = Channel<CreatorOutcome>(Channel.UNLIMITED)
            val outcomes = mutableListOf<CreatorOutcome>()
            val seenIds = mutableSetOf<String>()
            var launched = 0
            val deadlineNs = System.nanoTime() + CANDIDATE_DEADLINE_MS * 1_000_000
            while (outcomes.size < feedUrls.size && seenIds.size < TARGET_CANDIDATES) {
                while (launched < feedUrls.size &&
                    launched - outcomes.size < MAX_CONCURRENT_CREATORS
                ) {
                    val feedUrl = feedUrls[launched++]
                    creatorScope.launch {
                        outcomesChannel.trySend(loadCreator(feedUrl))
                    }
                }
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
            } else {
                storeCachedCandidates(merged)
            }
            return applyDurationFilter(merged)
        } finally {
            TikTokYoutubeDlRuntime.scheduleUpdateAfterFirstLoad(appContext)
        }
    }

    /**
     * Direct try, no country rules: if every fetch was refused, say
     * so plainly instead of returning a silent empty list. The caller
     * decides how to present it (mix: just skip TikTok; Platforms
     * tap: the status text). The unavailable-in-country claim is made
     * only when EVERY creator actually answered AND every error is
     * explicit geo wording/451 (see [TikTokFailureClassifier]) — if
     * some creators never answered before the deadline, or any error
     * is captcha/403/IP-refusal/DNS/timeout, it is a load failure
     * with the honest hint. That keeps a Switzerland-VPN failure
     * (TikTok is not banned there) from ever being reported as a
     * country block. No answered creators at all means the deadline
     * hit: a timeout, plainly.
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
        val allUnavailable = outcomes.size >= creatorCount && errors.all {
            TikTokFailureClassifier.classify(it) ==
                TikTokLaneState.UNAVAILABLE_IN_COUNTRY
        }
        Log.w(
            TAG,
            "No candidates: ${outcomes.size}/$creatorCount creators " +
                "answered, ${errors.size} errors, states=" +
                errors.map { TikTokFailureClassifier.classify(it) }
                    .groupingBy { it }.eachCount() +
                ", firstError=" + errors.first().take(300)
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
        val startedAtNs = System.nanoTime()
        val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            runCatching {
                val request = YoutubeDLRequest(feedUrl)
                    .addOption("--flat-playlist")
                    .addOption("--dump-single-json")
                    .addOption("--skip-download")
                    .addOption("--no-warnings")
                    .addOption("--no-progress")
                    .addOption("--ignore-errors")
                    // Follow the phone's real connection (incl. VPN):
                    // --force-ipv4 keeps yt-dlp on the tunnelled IPv4
                    // path instead of a possibly un-tunnelled/leaking
                    // IPv6 route that TikTok would geo-block, and
                    // --no-geo-bypass sends no faked X-Forwarded-For
                    // that would contradict the VPN exit IP and trip
                    // bot checks. Deliberately NO --geo-bypass /
                    // --geo-bypass-country: nothing here fakes a country.
                    .addOption("--force-ipv4")
                    .addOption("--no-geo-bypass")
                    .addOption("--retries", "1")
                    .addOption("--extractor-retries", "2")
                    // 5s was too tight through a VPN; see constants.
                    .addOption("--socket-timeout", SOCKET_TIMEOUT_SECONDS)
                    .addOption("--playlist-end", MAX_PER_CREATOR)
                val response = YoutubeDL.getInstance().execute(request, processId)
                Log.i(
                    TAG,
                    "Creator $feedUrl yt-dlp exit=${response.exitCode} " +
                        "out=${response.out.orEmpty().length} chars " +
                        "err=${response.err.orEmpty().length} chars"
                )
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
        val elapsedMs = (System.nanoTime() - startedAtNs) / 1_000_000
        Log.i(
            TAG,
            "Creator $feedUrl -> ${outcome.items.size} candidates " +
                "in ${elapsedMs}ms" +
                (outcome.error?.let {
                    ", errorState=${TikTokFailureClassifier.classify(it)}" +
                        ", error=" + it.take(200)
                } ?: "")
        )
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
        val entries = extractPlaylistEntries(output, sourceUrl)
        if (entries.isEmpty()) {
            Log.w(TAG, "No usable entries in yt-dlp output for $sourceUrl")
            return emptyList()
        }
        val fallbackCreator = sourceUrl.substringAfter("/@").substringBefore('/')
            .ifBlank { "TikTok" }

        val items = mutableListOf<TikTokVideoCandidate>()
        var droppedNoIdOrUrl = 0
        for (entry in entries) {
            if (items.size >= MAX_PER_CREATOR.toInt()) break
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
            ).mapNotNull(TikTokUrlMatcher::normalizeVideoUrl).firstOrNull()
                ?: TikTokCanonicalUrl.fromCreatorAndId(creator, id)
            if (id.isBlank() || canonicalUrl == null) {
                droppedNoIdOrUrl++
                continue
            }
            val duration = entry.optDouble("duration", Double.NaN)
                .takeIf { it.isFinite() && it > 0.0 }
                ?.toInt()
            val thumbnail = bestThumbnailUrl(entry)
            val title = entry.optString("title").trim()
                .ifBlank { entry.optString("description").trim().take(80) }
                .ifBlank { "TikTok video" }
            items += TikTokVideoCandidate(
                id = id,
                canonicalUrl = canonicalUrl,
                title = title,
                creator = creator,
                thumbnailUrl = thumbnail,
                durationSeconds = duration
            )
        }
        Log.i(
            TAG,
            "Parse $sourceUrl: raw=${entries.size} kept=${items.size} " +
                "dropped=$droppedNoIdOrUrl (noIdOrUrl=$droppedNoIdOrUrl)"
        )
        return items
    }

    private fun extractPlaylistEntries(
        output: String,
        sourceUrl: String
    ): List<JSONObject> {
        val parsed = runCatching { JSONObject(output) }.getOrNull()
        if (parsed != null) {
            val entriesArray = parsed.optJSONArray("entries")
            if (entriesArray != null) {
                return buildList {
                    for (index in 0 until entriesArray.length()) {
                        entriesArray.optJSONObject(index)?.let(::add)
                    }
                }
            }
            if (parsed.has("id")) return listOf(parsed)
        }
        // Fallback: NDJSON (one JSON object per line) when yt-dlp emits line output.
        val lineItems = mutableListOf<JSONObject>()
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith('{') || !trimmed.endsWith('}')) continue
            runCatching { JSONObject(trimmed) }.getOrNull()?.let { obj ->
                val entriesArray = obj.optJSONArray("entries")
                if (entriesArray != null) {
                    for (index in 0 until entriesArray.length()) {
                        entriesArray.optJSONObject(index)?.let(lineItems::add)
                    }
                } else {
                    lineItems += obj
                }
            }
        }
        if (lineItems.isEmpty()) {
            Log.w(TAG, "Unparseable yt-dlp output for $sourceUrl (${output.length} chars)")
        }
        return lineItems
    }

    private fun bestThumbnailUrl(entry: JSONObject): String? {
        TikTokUrlMatcher.normalizeThumbnailUrl(entry.optString("thumbnail"))?.let { return it }
        val thumbnails = entry.optJSONArray("thumbnails") ?: return null
        for (index in thumbnails.length() - 1 downTo 0) {
            val candidate = thumbnails.optJSONObject(index)?.optString("url")
            TikTokUrlMatcher.normalizeThumbnailUrl(candidate)?.let { return it }
        }
        return null
    }

    private companion object {
        const val TAG = "TikTokYtDlpFeed"
        const val PUBLIC_FEEDS_PREF = "qplay_tiktok_public_creator_urls"
        const val MAX_CREATORS = 8
        const val MAX_PER_CREATOR = "8"
        const val MAX_TOTAL_ITEMS = 24
        const val TARGET_CANDIDATES = 12
        const val MAX_CONCURRENT_CREATORS = 3
        const val CREATOR_TIMEOUT_MS = 18_000L
        const val CANDIDATE_DEADLINE_MS = 20_000L
        const val SOCKET_TIMEOUT_SECONDS = "12"
        const val MAX_SHORT_SECONDS = 180
        const val MAX_ERROR_CHARS = 500
        const val CANDIDATE_CACHE_TTL_MS = 120_000L
        val CREATOR_PATH = Regex("""/@[A-Za-z0-9._-]+/?""")

        @Volatile
        private var cachedItems: List<TikTokVideoCandidate> = emptyList()

        @Volatile
        private var cachedAtMs: Long = 0L

        private fun cachedCandidates(): List<TikTokVideoCandidate>? {
            val snapshot = cachedItems
            val ageMs = System.currentTimeMillis() - cachedAtMs
            return if (snapshot.isNotEmpty() && ageMs in 0..CANDIDATE_CACHE_TTL_MS) {
                snapshot
            } else {
                null
            }
        }

        private fun storeCachedCandidates(items: List<TikTokVideoCandidate>) {
            cachedItems = items
            cachedAtMs = System.currentTimeMillis()
        }

        val DEFAULT_PUBLIC_CREATOR_FEEDS = listOf(
            "https://www.tiktok.com/@tiktok",
            "https://www.tiktok.com/@nasa",
            "https://www.tiktok.com/@natgeo",
            "https://www.tiktok.com/@redbull",
            "https://www.tiktok.com/@olympics",
            "https://www.tiktok.com/@netflix",
            "https://www.tiktok.com/@espn",
            "https://www.tiktok.com/@nba"
        )
    }
}

/**
 * Resolves one public TikTok video through yt-dlp's built-in extractor,
 * preferring progressive HTTPS MP4 (audio+video) before HLS/m3u8 fallback.
 * Also supports pasted/shared full and short TikTok URLs via [resolveUrl].
 */
class YoutubeDlTikTokStreamResolver(
    context: Context
) : TikTokStreamResolver {
    private val appContext = context.applicationContext

    override suspend fun resolve(candidate: TikTokVideoCandidate): TikTokResolvedStream? =
        resolveRawUrl(candidate.canonicalUrl)

    suspend fun resolveUrl(rawUrl: String): TikTokPlayableShort {
        val normalized = TikTokUrlMatcher.normalizeVideoUrl(rawUrl)
            ?: throw TikTokFetchException(
                TikTokLaneState.LOAD_FAILED,
                "This does not look like a valid public TikTok video link."
            )
        val resolved = resolveRawUrl(normalized)
        val safeHeaders = resolved.requestHeaders
            .filterKeys { key ->
                key.equals("User-Agent", true) ||
                    key.equals("Referer", true) ||
                    key.equals("Origin", true) ||
                    key.equals("Cookie", true) ||
                    key.equals("Accept", true) ||
                    key.equals("Accept-Language", true)
            }
            .filterValues { value ->
                value.isNotBlank() && '\r' !in value && '\n' !in value
            }
        return TikTokPlayableShort(
            id = normalized,
            canonicalUrl = normalized,
            title = resolved.title?.takeIf(String::isNotBlank) ?: "TikTok video",
            creator = resolved.creator?.takeIf(String::isNotBlank) ?: "TikTok",
            thumbnailUrl = TikTokUrlMatcher.normalizeThumbnailUrl(resolved.thumbnailUrl),
            mediaUri = resolved.mediaUri,
            requestHeaders = safeHeaders,
            durationSeconds = resolved.durationSeconds,
            isHls = resolved.isHls || TikTokUrlMatcher.isHlsUrl(resolved.mediaUri.toString())
        )
    }

    private suspend fun resolveRawUrl(url: String): TikTokResolvedStream {
        TikTokYoutubeDlRuntime.ensureInitialized(appContext)
        val processId = "qplay-tiktok-resolve-${UUID.randomUUID()}"
        val startedAtNs = System.nanoTime()
        val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            val request = YoutubeDLRequest(url)
                .addOption("--no-playlist")
                .addOption("--dump-single-json")
                .addOption("--skip-download")
                .addOption("--no-warnings")
                .addOption("--no-progress")
                .addOption("--force-ipv4")
                .addOption("--no-geo-bypass")
                .addOption("--retries", "1")
                .addOption("--extractor-retries", "2")
                .addOption("--socket-timeout", "12")
                .addOption(
                    "-f",
                    "best[ext=mp4][acodec!=none][vcodec!=none]" +
                        "/best[acodec!=none][vcodec!=none]/best"
                )
            val response = try {
                YoutubeDL.getInstance().execute(request, processId)
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                val errorText = TikTokFailureClassifier.errorTextOf(failure)
                throw TikTokFetchException(
                    TikTokFailureClassifier.classify(errorText),
                    errorText.takeLast(MAX_ERROR_CHARS),
                    failure
                )
            }
            Log.i(
                TAG,
                "Resolve $url yt-dlp exit=${response.exitCode} " +
                    "out=${response.out.orEmpty().length} chars " +
                    "err=${response.err.orEmpty().length} chars in " +
                    "${(System.nanoTime() - startedAtNs) / 1_000_000}ms"
            )
            parseResolveJson(response.out.orEmpty(), response.err.orEmpty())
        }
        return withTimeoutOrNull(RESOLVE_EXEC_TIMEOUT_MS) { deferred.await() }
            ?: run {
                val killed = TikTokYoutubeDlRuntime.destroyProcess(processId)
                Log.w(
                    TAG,
                    "Resolve timed out after ${RESOLVE_EXEC_TIMEOUT_MS}ms, " +
                        "process killed=$killed: $url"
                )
                throw TikTokFetchException(
                    TikTokLaneState.LOAD_FAILED,
                    "TikTok resolve timed out after ${RESOLVE_EXEC_TIMEOUT_MS}ms"
                )
            }
    }

    internal companion object {
        const val TAG = "TikTokYtDlpFeed"
        const val RESOLVE_EXEC_TIMEOUT_MS = 14_000L
        const val MAX_ERROR_CHARS = 500

        internal fun parseResolveJson(
            output: String,
            errorOutput: String
        ): TikTokResolvedStream {
            val errorTail = errorOutput.trim().takeLast(MAX_ERROR_CHARS)
            if (output.isBlank()) {
                val message = errorTail.ifBlank { "yt-dlp returned no stream info" }
                throw TikTokFetchException(TikTokFailureClassifier.classify(message), message)
            }
            val info = runCatching { JSONObject(output) }.getOrElse {
                val message = errorTail.ifBlank { "yt-dlp returned unreadable stream info" }
                throw TikTokFetchException(TikTokFailureClassifier.classify(message), message)
            }
            val selected = selectBestFormat(info)
                ?: throw TikTokFetchException(
                    TikTokFailureClassifier.classify(errorTail),
                    errorTail.ifBlank { "yt-dlp found no playable stream URL" }
                )

            val headers = LinkedHashMap<String, String>()
            mergeHeaders(info.optJSONObject("http_headers"), headers)
            mergeHeaders(selected.formatObject?.optJSONObject("http_headers"), headers)
            if (headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
                headers["Referer"] = "https://www.tiktok.com/"
            }

            val title = info.optString("title").trim()
                .ifBlank { info.optString("description").trim().take(80) }
                .takeIf(String::isNotBlank)
            val creator = info.optString("uploader")
                .ifBlank { info.optString("channel") }
                .ifBlank { info.optString("creator") }
                .trim().removePrefix("@")
                .takeIf(String::isNotBlank)
            val thumbnail = TikTokUrlMatcher.normalizeThumbnailUrl(info.optString("thumbnail"))
                ?: info.optJSONArray("thumbnails")?.let { thumbs ->
                    var found: String? = null
                    for (index in thumbs.length() - 1 downTo 0) {
                        found = TikTokUrlMatcher.normalizeThumbnailUrl(
                            thumbs.optJSONObject(index)?.optString("url")
                        )
                        if (found != null) break
                    }
                    found
                }
            val duration = info.optDouble("duration", Double.NaN)
                .takeIf { it.isFinite() && it > 0.0 }
                ?.toInt()

            return TikTokResolvedStream(
                mediaUri = URI(selected.url),
                requestHeaders = headers,
                isHls = selected.isHls,
                title = title,
                creator = creator,
                thumbnailUrl = thumbnail,
                durationSeconds = duration
            )
        }

        private data class SelectedFormat(
            val url: String,
            val isHls: Boolean,
            val formatObject: JSONObject?
        )

        private fun selectBestFormat(info: JSONObject): SelectedFormat? {
            val topUrl = info.optString("url").takeIf(::isHttpsUrl)
            val topProtocol = info.optString("protocol")
            val topIsHls = isHlsFormat(topUrl, topProtocol)
            if (topUrl != null && !topIsHls && hasMuxedCodecs(info)) {
                return SelectedFormat(topUrl, isHls = false, formatObject = info)
            }

            val formats = info.optJSONArray("formats")
            if (formats != null) {
                for (index in formats.length() - 1 downTo 0) {
                    val fmt = formats.optJSONObject(index) ?: continue
                    val url = fmt.optString("url").takeIf(::isHttpsUrl) ?: continue
                    val protocol = fmt.optString("protocol")
                    if (!isHlsFormat(url, protocol) && hasMuxedCodecs(fmt)) {
                        return SelectedFormat(url, isHls = false, formatObject = fmt)
                    }
                }
            }

            val requested = info.optJSONArray("requested_formats")
            if (requested != null) {
                for (index in 0 until requested.length()) {
                    val fmt = requested.optJSONObject(index) ?: continue
                    val url = fmt.optString("url").takeIf(::isHttpsUrl) ?: continue
                    if (hasMuxedCodecs(fmt)) {
                        return SelectedFormat(
                            url,
                            isHls = isHlsFormat(url, fmt.optString("protocol")),
                            formatObject = fmt
                        )
                    }
                }
                val first = requested.optJSONObject(0)
                val firstUrl = first?.optString("url")?.takeIf(::isHttpsUrl)
                if (firstUrl != null) {
                    return SelectedFormat(
                        firstUrl,
                        isHls = isHlsFormat(firstUrl, first.optString("protocol")),
                        formatObject = first
                    )
                }
            }

            if (topUrl != null) {
                return SelectedFormat(topUrl, isHls = topIsHls, formatObject = info)
            }

            if (formats != null) {
                for (index in formats.length() - 1 downTo 0) {
                    val fmt = formats.optJSONObject(index) ?: continue
                    val url = fmt.optString("url").takeIf(::isHttpsUrl) ?: continue
                    return SelectedFormat(
                        url,
                        isHls = isHlsFormat(url, fmt.optString("protocol")),
                        formatObject = fmt
                    )
                }
            }
            return null
        }

        private fun hasMuxedCodecs(obj: JSONObject): Boolean {
            val vcodec = obj.optString("vcodec").trim().lowercase(Locale.ROOT)
            val acodec = obj.optString("acodec").trim().lowercase(Locale.ROOT)
            return vcodec.isNotEmpty() && vcodec != "none" &&
                acodec.isNotEmpty() && acodec != "none"
        }

        private fun isHlsFormat(url: String?, protocol: String?): Boolean {
            val proto = protocol.orEmpty().lowercase(Locale.ROOT)
            return proto.contains("m3u8") || TikTokUrlMatcher.isHlsUrl(url)
        }

        private fun mergeHeaders(json: JSONObject?, out: MutableMap<String, String>) {
            if (json == null) return
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.optString(key)
                if (value.isNotBlank()) out[key] = value
            }
        }

        private fun isHttpsUrl(value: String): Boolean {
            val uri = runCatching { URI(value) }.getOrNull() ?: return false
            return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        }
    }
}
