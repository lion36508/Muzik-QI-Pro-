package org.schabi.newpipe

import android.content.Context
import android.util.Log
import com.google.android.exoplayer2.upstream.cache.CacheWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.player.helper.CacheFactory
import org.schabi.newpipe.player.helper.PlayerHelper
import org.schabi.newpipe.tiktok.TikTokPlayableShort
import org.schabi.newpipe.util.ExtractorHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Rolling staged Shorts preload (Vikas's YouTube-style spec): never
 * fully load one item at once. Three items load staged and share
 * bandwidth — the CURRENT Short starts playing at ~20% buffered (the
 * player keeps loading it; see the buffer gate in MuzikMainActivity),
 * the NEXT is preloaded to ~30% and NEXT-NEXT to ~20% into the shared
 * ExoPlayer disk cache, so a swipe starts instantly from cache. As
 * the user scrolls, the window rolls: next-next (20%) upgrades to
 * next (30%, resuming from cached bytes), a new next-next enters at
 * 20%, and work outside the 3-item window is cancelled.
 *
 * Bandwidth-shared scheduler: up to [MAX_CONCURRENT_PRELOADS] writers
 * run concurrently (next + next-next) instead of one sequential
 * writer finishing a whole target before the other starts; priority
 * still decides start order (next before next-next). The caller
 * schedules them as soon as a page settles / the window rolls (not
 * after the current item's buffer gate opens — that left the next
 * item cold on every swipe).
 *
 * Cache-key and header parity with playback is essential. Progressive
 * playback reads under PlayerHelper.cacheKeyOf(info, stream) (TikTok:
 * canonical URL); DASH playback (YouTube/Bilibili generated manifests)
 * reads under the plain segment URL. Preload writes both keys (one
 * download, spans duplicated locally) with exactly playback's headers
 * (Bilibili Referer, stream-declared headers, YouTube client UA, TikTok
 * resolved headers). The old pipeline wrote one key with no headers, so
 * preloaded bytes were refused or never read back.
 */
object QPlayShortsPreloader {
    /** Current Short starts playing once ~20% is buffered. */
    internal const val CURRENT_START_FRACTION = 0.20f

    /** Next Short preload target (~30%: past the 20% start gate). */
    internal const val NEXT_FRACTION = 0.30f

    /** Next-next Short preload target (~20%). */
    internal const val NEXT_NEXT_FRACTION = 0.20f

    /** Concurrent staged writers sharing bandwidth (next + next-next). */
    internal const val MAX_CONCURRENT_PRELOADS = 2

    private const val TAG = "QPlayShortsPreload"
    private const val MAX_VIDEO_BYTES = 16L * 1024 * 1024
    private const val MAX_AUDIO_BYTES = 3L * 1024 * 1024

    private data class Target(
        val url: String,
        val cacheKey: String,
        val alsoCacheKeys: List<String> = emptyList(),
        val headers: Map<String, String>,
        val bitrate: Int,
        val durationSec: Long,
        val capBytes: Long
    ) {
        fun bytesFor(fraction: Float): Long {
            val rate = if (bitrate > 0) bitrate.toLong() else 1_200_000L
            val total = rate / 8L * durationSec
            return (total * fraction).toLong()
                .coerceIn(256L * 1024, capBytes)
        }
    }

    private class Request(
        val itemUrl: String,
        val item: StreamInfoItem?,
        val tiktok: TikTokPlayableShort?,
        @Volatile var fraction: Float,
        @Volatile var priority: Int,
        val sequence: Long
    )

    private val lock = Any()
    private val queue = mutableListOf<Request>()
    private val activeRequests = mutableSetOf<Request>()
    private val activeWriters = mutableMapOf<Request, CacheWriter>()
    private var workerCount = 0
    private var nextSequence = 0L

    /** Highest fraction fully preloaded per item url (for the buffer gate). */
    private val completedFraction = ConcurrentHashMap<String, Float>()

    /** Resolved stream targets per item url, so upgrades don't re-extract. */
    private val targetsCache = ConcurrentHashMap<String, List<Target>>()

    /** True once at least the ~20% start threshold is cached. */
    fun isPreloaded(url: String): Boolean =
        (completedFraction[url] ?: 0f) >= CURRENT_START_FRACTION

    fun completedFraction(url: String): Float = completedFraction[url] ?: 0f

    /** Keep only [window] urls; cancel queued/active work outside it. */
    fun retainOnly(window: Set<String>) {
        synchronized(lock) {
            queue.removeAll { it.itemUrl !in window }
            val leaving = activeRequests.filter { it.itemUrl !in window }
            for (request in leaving) {
                runCatching { activeWriters[request]?.cancel() }
                // The worker notices its request left the window via
                // isWanted() between targets; the writer cancel stops the
                // in-flight download itself.
                activeRequests.remove(request)
                activeWriters.remove(request)
            }
            // Completed fractions stay: the buffer gate reads them for
            // the item that just became current, and upgrades resume
            // from cached bytes regardless.
            targetsCache.keys.retainAll(window)
        }
    }

    /**
     * Pause all preload work (current item's buffer gate still closed).
     * Cached bytes, completed fractions and resolved targets are kept,
     * so resuming upgrades from where it stopped.
     */
    fun pauseAll() {
        synchronized(lock) {
            queue.clear()
            for (writer in activeWriters.values) {
                runCatching { writer.cancel() }
            }
            activeRequests.clear()
            activeWriters.clear()
        }
    }

    /**
     * Enqueue/upgrade a staged preload. [priority] 0 = next
     * ([NEXT_FRACTION]), 1 = next-next ([NEXT_NEXT_FRACTION]); lower
     * starts first, then both share bandwidth concurrently.
     * Re-requesting a higher fraction for a queued/active/completed
     * item upgrades it (resume from cache). [scope] must outlive tab
     * switches (the feed session scope).
     */
    fun preloadNext(
        scope: CoroutineScope,
        context: Context,
        item: StreamInfoItem,
        fraction: Float,
        priority: Int = 0,
        tiktok: TikTokPlayableShort? = null
    ) {
        val url = item.url
        if ((completedFraction[url] ?: 0f) >= fraction) return
        val appContext = context.applicationContext
        synchronized(lock) {
            val existing = queue.firstOrNull { it.itemUrl == url }
                ?: activeRequests.firstOrNull { it.itemUrl == url }
            if (existing != null) {
                if (fraction > existing.fraction) existing.fraction = fraction
                if (priority < existing.priority) existing.priority = priority
            } else {
                queue += Request(url, item, tiktok, fraction, priority, nextSequence++)
            }
            // Bandwidth-shared: keep up to MAX_CONCURRENT_PRELOADS
            // workers running so next and next-next progress together
            // in stages instead of one finishing before the other.
            while (workerCount < MAX_CONCURRENT_PRELOADS &&
                workerCount < queue.size + activeRequests.size
            ) {
                workerCount++
                scope.launch(Dispatchers.IO) { runWorker(appContext) }
            }
        }
    }

    private fun isWanted(request: Request): Boolean = synchronized(lock) {
        request in activeRequests || queue.any { it === request }
    }

    private suspend fun runWorker(appContext: Context) {
        while (true) {
            val request = synchronized(lock) {
                val next = queue.minWithOrNull(
                    compareBy<Request> { it.priority }.thenBy { it.sequence }
                ) ?: run {
                    workerCount--
                    return
                }
                queue.remove(next)
                activeRequests += next
                next
            }
            try {
                process(appContext, request)
            } catch (cancel: CancellationException) {
                synchronized(lock) { workerCount-- }
                throw cancel
            } catch (failure: Throwable) {
                Log.w(TAG, "Preload failed for ${request.itemUrl}", failure)
            } finally {
                synchronized(lock) {
                    activeRequests.remove(request)
                    activeWriters.remove(request)
                }
            }
        }
    }

    private suspend fun process(appContext: Context, request: Request) {
        val targets = targetsCache[request.itemUrl]
            ?: resolveTargets(appContext, request).also { resolved ->
                if (resolved.isNotEmpty()) targetsCache[request.itemUrl] = resolved
            }
        if (targets.isEmpty()) {
            Log.i(TAG, "No preloadable stream for ${request.itemUrl}")
            return
        }
        // Fraction may be upgraded while downloading (next+1 becomes
        // next); loop until the desired fraction is on disk. CacheWriter
        // skips already-cached spans, so each pass only fetches the gap.
        while (isWanted(request)) {
            val fraction = request.fraction
            if ((completedFraction[request.itemUrl] ?: 0f) >= fraction) return
            // Only mark the fraction whose bytes are verified in the
            // cache. preloadBytes returns the cached byte count; a
            // short/EOF stream or a rejected (HTML) response must not
            // be recorded as a full preload the gate then trusts.
            var achievedRatio = 1f
            for (target in targets) {
                if (!isWanted(request)) return
                val requestedBytes = target.bytesFor(fraction)
                val verifiedBytes = CacheFactory.preloadBytes(
                    appContext, target.url, requestedBytes,
                    cacheKey = target.cacheKey, headers = target.headers,
                    alsoCacheKeys = target.alsoCacheKeys
                ) { writer ->
                    synchronized(lock) { activeWriters[request] = writer }
                }
                if (verifiedBytes <= 0L) {
                    Log.w(
                        TAG,
                        "Preload wrote no verified bytes for ${request.itemUrl}"
                    )
                    return
                }
                if (requestedBytes > 0L) {
                    achievedRatio = minOf(
                        achievedRatio,
                        (verifiedBytes.toFloat() / requestedBytes.toFloat())
                            .coerceIn(0f, 1f)
                    )
                }
            }
            val achieved = fraction * achievedRatio
            val previous = completedFraction[request.itemUrl] ?: 0f
            if (achieved > previous) {
                completedFraction[request.itemUrl] = achieved
            }
            Log.i(
                TAG,
                "Preloaded ${(achieved * 100).toInt()}% of ${request.itemUrl} " +
                    "(${targets.size} streams, target " +
                    "${(fraction * 100).toInt()}%)"
            )
            if (request.fraction <= fraction) return
        }
    }

    private suspend fun resolveTargets(appContext: Context, request: Request): List<Target> {
        request.tiktok?.let { short ->
            val mediaUrl = short.mediaUri.toString()
            if (short.isHls ||
                org.schabi.newpipe.tiktok.TikTokUrlMatcher.isHlsUrl(mediaUrl)
            ) {
                // Preloading an .m3u8 URL would cache the playlist text, not media.
                return emptyList()
            }
            val duration = (short.durationSeconds?.toLong() ?: 30L).coerceIn(5L, 180L)
            return listOf(
                Target(
                    url = mediaUrl,
                    // Canonical URL key: same key TikTokNativePlayer plays
                    // under (the resolved CDN URL rotates, the canonical
                    // page URL does not).
                    cacheKey = short.canonicalUrl,
                    headers = short.requestHeaders,
                    bitrate = 1_500_000,
                    durationSec = duration,
                    capBytes = MAX_VIDEO_BYTES
                )
            )
        }
        val item = request.item ?: return emptyList()
        // Dispose the RxJava Single on timeout/cancel so timed-out preloads
        // release their QPlayNetworkRequestGate permit promptly.
        val info = withTimeoutOrNull(8_000L) {
            QPlayNetworkRequestGate.withPermit(isBackground = true, timeoutMs = 6_000L) {
                kotlinx.coroutines.suspendCancellableCoroutine<
                    org.schabi.newpipe.extractor.stream.StreamInfo
                > { continuation ->
                    val disposable = ExtractorHelper.getStreamInfo(
                        item.serviceId, item.url, false
                    )
                        .subscribeOn(io.reactivex.rxjava3.schedulers.Schedulers.io())
                        .subscribe(
                        { result ->
                            if (continuation.isActive) {
                                continuation.resumeWith(Result.success(result))
                            }
                        },
                        { error ->
                            if (continuation.isActive) {
                                continuation.resumeWith(Result.failure(error))
                            }
                        }
                    )
                    continuation.invokeOnCancellation { disposable.dispose() }
                }
            }
        } ?: run {
            Log.w(TAG, "Preload extraction timed out for ${request.itemUrl}")
            return emptyList()
        }
        val durationSec = info.duration.coerceIn(5L, 180L)
        // Preload must match the format the player will pick, else the
        // cache key differs and the preload is wasted. The player uses
        // the default_resolution pref (720p default).
        val targetHeight = runCatching {
            heightOf(
                androidx.preference.PreferenceManager
                    .getDefaultSharedPreferences(appContext)
                    .getString("default_resolution", "720p")
            )
        }.getOrDefault(720)

        // DASH delivery only where content is the media file itself
        // (YouTube/Bilibili single-segment); elsewhere it is a manifest
        // URL and preloading it would cache the manifest, not media.
        fun playable(delivery: DeliveryMethod): Boolean =
            delivery == DeliveryMethod.PROGRESSIVE_HTTP ||
                (delivery == DeliveryMethod.DASH &&
                    (item.serviceId == ServiceList.YouTube.serviceId ||
                        item.serviceId == ServiceList.BiliBili.serviceId))

        // Prefer a ~target-height video-only stream plus best audio (what
        // the player merges for Shorts); fall back to a muxed stream.
        val video = info.videoOnlyStreams
            .filter { it.isUrl && playable(it.deliveryMethod) }
            .minByOrNull { kotlin.math.abs(heightOf(it.resolution) - targetHeight) }
        val audio = info.audioStreams
            .filter { it.isUrl && playable(it.deliveryMethod) }
            .maxByOrNull { it.averageBitrate }
        val muxed = info.videoStreams
            .filter { it.isUrl && playable(it.deliveryMethod) }
            .minByOrNull { kotlin.math.abs(heightOf(it.resolution) - targetHeight) }

        val targets = mutableListOf<Target>()
        if (video != null) {
            targets += Target(
                url = video.content,
                cacheKey = PlayerHelper.cacheKeyOf(info, video),
                alsoCacheKeys = listOf(video.content),
                headers = playbackHeaders(item.serviceId, video.content, video.requestHeaders),
                bitrate = video.bitrate,
                durationSec = durationSec,
                capBytes = MAX_VIDEO_BYTES
            )
            if (audio != null) {
                targets += Target(
                    url = audio.content,
                    cacheKey = PlayerHelper.cacheKeyOf(info, audio),
                    alsoCacheKeys = listOf(audio.content),
                    headers = playbackHeaders(item.serviceId, audio.content, audio.requestHeaders),
                    bitrate = audio.averageBitrate,
                    durationSec = durationSec,
                    capBytes = MAX_AUDIO_BYTES
                )
            }
        } else if (muxed != null) {
            targets += Target(
                url = muxed.content,
                cacheKey = PlayerHelper.cacheKeyOf(info, muxed),
                alsoCacheKeys = listOf(muxed.content),
                headers = playbackHeaders(item.serviceId, muxed.content, muxed.requestHeaders),
                bitrate = muxed.bitrate,
                durationSec = durationSec,
                capBytes = MAX_VIDEO_BYTES
            )
        }
        return targets
    }

    /**
     * Headers playback sends for this stream (MediaSourceBuilder:
     * service defaults overlaid with stream-declared headers; YouTube
     * uses a client-specific UA chosen by URL shape).
     */
    private fun playbackHeaders(
        serviceId: Int,
        streamUrl: String,
        streamHeaders: Map<String, String>?
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        when (serviceId) {
            ServiceList.BiliBili.serviceId ->
                headers["Referer"] = "https://www.bilibili.com"
            ServiceList.YouTube.serviceId -> {
                val ua = when {
                    YoutubeParsingHelper.isAndroidStreamingUrl(streamUrl) ->
                        YoutubeParsingHelper.getAndroidUserAgent(null)
                    YoutubeParsingHelper.isIosStreamingUrl(streamUrl) ->
                        YoutubeParsingHelper.getIosUserAgent(null)
                    else -> null
                }
                if (ua != null) headers["User-Agent"] = ua
            }
        }
        streamHeaders?.let { headers.putAll(it) }
        return headers
    }

    /**
     * Height from a resolution label. The old digit-filter turned
     * "720p60" into 72060, so 60fps streams never matched the target
     * height and the wrong format was preloaded. Handles "720p",
     * "720p60", "1280x720" and bare numbers.
     */
    private fun heightOf(resolution: String?): Int {
        if (resolution.isNullOrBlank()) return 720
        Regex("""(\d{3,4})\s*p""", RegexOption.IGNORE_CASE)
            .find(resolution)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.let { return it }
        Regex("""\d{3,4}\s*x\s*(\d{3,4})""", RegexOption.IGNORE_CASE)
            .find(resolution)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.let { return it }
        return resolution.filter { it.isDigit() }.toIntOrNull()
            ?.takeIf { it in 144..4320 } ?: 720
    }
}
