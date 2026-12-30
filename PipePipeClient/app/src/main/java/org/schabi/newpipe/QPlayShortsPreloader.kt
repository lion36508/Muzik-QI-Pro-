package org.schabi.newpipe

import android.content.Context
import android.util.Log
import com.google.android.exoplayer2.upstream.cache.CacheWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
 * Rolling Shorts preload (Vikas's spec): while the current Short plays,
 * the NEXT Short is preloaded to ~90% of its bytes and the one after to
 * ~50%, into the shared ExoPlayer disk cache, so a swipe starts instantly.
 * As the user swipes, the old next+1 (50%) is upgraded to 90% — resuming
 * from its cached bytes, not restarting — and a new next+1 enters at 50%.
 *
 * One sequential priority writer: next always downloads before next+1, so
 * preloads never compete with each other (and the caller only starts them
 * after the current item's buffer gate opens, so they don't compete with
 * the current stream either). Jobs outside the window are cancelled.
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
        var fraction: Float,
        var priority: Int,
        val sequence: Long
    )

    private val lock = Any()
    private val queue = mutableListOf<Request>()
    private var active: Request? = null
    private var activeWriter: CacheWriter? = null
    private var workerJob: Job? = null
    private var nextSequence = 0L

    /** Highest fraction fully preloaded per item url (for the buffer gate). */
    private val completedFraction = ConcurrentHashMap<String, Float>()

    /** Resolved stream targets per item url, so upgrades don't re-extract. */
    private val targetsCache = ConcurrentHashMap<String, List<Target>>()

    fun isPreloaded(url: String): Boolean = (completedFraction[url] ?: 0f) >= 0.5f

    fun completedFraction(url: String): Float = completedFraction[url] ?: 0f

    /** Keep only [window] urls; cancel queued/active work outside it. */
    fun retainOnly(window: Set<String>) {
        synchronized(lock) {
            queue.removeAll { it.itemUrl !in window }
            val current = active
            if (current != null && current.itemUrl !in window) {
                runCatching { activeWriter?.cancel() }
                // The worker notices its request left the window via
                // isWanted() between targets; the writer cancel stops the
                // in-flight download itself.
                active = null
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
            if (active != null) {
                runCatching { activeWriter?.cancel() }
                active = null
            }
        }
    }

    /**
     * Enqueue/upgrade a preload. [priority] 0 = next (90%), 1 = next+1
     * (50%); lower downloads first. Re-requesting a higher fraction for a
     * queued/active/completed item upgrades it (resume from cache).
     * [scope] must outlive tab switches (the feed session scope).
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
                ?: active?.takeIf { it.itemUrl == url }
            if (existing != null) {
                if (fraction > existing.fraction) existing.fraction = fraction
                if (priority < existing.priority) existing.priority = priority
            } else {
                queue += Request(url, item, tiktok, fraction, priority, nextSequence++)
            }
            if (workerJob?.isActive != true) {
                workerJob = scope.launch(Dispatchers.IO) { runWorker(appContext) }
            }
        }
    }

    private fun isWanted(request: Request): Boolean = synchronized(lock) {
        active === request || queue.any { it === request }
    }

    private suspend fun runWorker(appContext: Context) {
        while (true) {
            val request = synchronized(lock) {
                val next = queue.minWithOrNull(
                    compareBy<Request> { it.priority }.thenBy { it.sequence }
                ) ?: run {
                    workerJob = null
                    return
                }
                queue.remove(next)
                active = next
                next
            }
            try {
                process(appContext, request)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                Log.w(TAG, "Preload failed for ${request.itemUrl}", failure)
            } finally {
                synchronized(lock) {
                    if (active === request) active = null
                    activeWriter = null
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
            for (target in targets) {
                if (!isWanted(request)) return
                CacheFactory.preloadBytes(
                    appContext, target.url, target.bytesFor(fraction),
                    cacheKey = target.cacheKey, headers = target.headers,
                    alsoCacheKeys = target.alsoCacheKeys
                ) { writer ->
                    synchronized(lock) { activeWriter = writer }
                }
            }
            completedFraction[request.itemUrl] = fraction
            Log.i(
                TAG,
                "Preloaded ${(fraction * 100).toInt()}% of ${request.itemUrl} " +
                    "(${targets.size} streams)"
            )
            if (request.fraction <= fraction) return
        }
    }

    private suspend fun resolveTargets(appContext: Context, request: Request): List<Target> {
        request.tiktok?.let { short ->
            val duration = (short.durationSeconds?.toLong() ?: 30L).coerceIn(5L, 180L)
            return listOf(
                Target(
                    url = short.mediaUri.toString(),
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
        // Mixed-platform Shorts: extract with the item's own platform.
        val info = QPlayNetworkRequestGate.withPermit {
            ExtractorHelper.getStreamInfo(item.serviceId, item.url, false).blockingGet()
        }
        val durationSec = info.duration.coerceIn(5L, 180L)
        // Preload must match the format the player will pick, else the
        // cache key differs and the preload is wasted. The player uses
        // the default_resolution pref (720p default).
        val targetHeight = runCatching {
            androidx.preference.PreferenceManager
                .getDefaultSharedPreferences(appContext)
                .getString("default_resolution", "720p")
                ?.filter { it.isDigit() }?.toIntOrNull()
        }.getOrNull() ?: 720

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

    private fun heightOf(resolution: String?): Int =
        resolution?.filter { it.isDigit() }?.toIntOrNull() ?: 720
}
