package org.schabi.newpipe

import android.content.Context
import android.util.Log
import com.google.android.exoplayer2.upstream.cache.CacheWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.player.helper.CacheFactory
import org.schabi.newpipe.util.ExtractorHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Shorts preload pipeline (Bikash's 100/50/10 rule):
 * current Short plays and buffers to 100% in the player; the NEXT Short is
 * preloaded to about 50% of its bytes and the one after to about 10%, into
 * the shared ExoPlayer disk cache, so a swipe starts instantly with no
 * spinner. Jobs outside the window are cancelled (writer + coroutine), so
 * fast swiping never piles up downloads or steals the current stream's
 * bandwidth for long. Sequential: next first, then next-next.
 */
object QPlayShortsPreloader {
    private const val TAG = "QPlayShortsPreload"
    private val jobs = ConcurrentHashMap<String, Job>()
    private val writers = ConcurrentHashMap<String, CacheWriter>()
    private val preloaded = ConcurrentHashMap.newKeySet<String>()

    fun isPreloaded(url: String): Boolean = url in preloaded

    /** Keep only [window] urls; cancel everything else. */
    fun retainOnly(window: Set<String>) {
        jobs.keys.filter { it !in window }.forEach { url ->
            writers.remove(url)?.let { runCatching { it.cancel() } }
            jobs.remove(url)?.cancel()
        }
        preloaded.retainAll(window + preloaded.filter { it in window })
    }

    fun preloadNext(
        scope: CoroutineScope,
        context: Context,
        item: StreamInfoItem,
        fraction: Float
    ) {
        val url = item.url
        if (url in preloaded || jobs[url]?.isActive == true) return
        val appContext = context.applicationContext
        jobs[url] = scope.launch(Dispatchers.IO) {
            try {
                // Mixed-platform Shorts: extract with the item's own
                // platform, never hardcoded YouTube.
                val info = QPlayNetworkRequestGate.withPermit {
                    ExtractorHelper.getStreamInfo(
                        item.serviceId, url, false
                    ).blockingGet()
                }
                val durationSec = info.duration.coerceIn(5L, 180L)
                // Preload MUST match the format the player will pick,
                // else the cache misses and the spinner returns. Player
                // uses the default_resolution pref (720p default).
                val targetHeight = runCatching {
                    androidx.preference.PreferenceManager
                        .getDefaultSharedPreferences(appContext)
                        .getString("default_resolution", "720p")
                        ?.filter { it.isDigit() }?.toIntOrNull()
                }.getOrNull() ?: 720
                // Prefer a ~720p video-only stream (what the player picks
                // for Shorts by default) plus the best audio stream; fall
                // back to a muxed stream when that is all there is.
                val video = info.videoOnlyStreams
                    .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .minByOrNull { kotlin.math.abs(heightOf(it.resolution) - targetHeight) }
                val audio = info.audioStreams
                    .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .maxByOrNull { it.averageBitrate }
                val muxed = info.videoStreams
                    .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .minByOrNull { kotlin.math.abs(heightOf(it.resolution) - targetHeight) }
                val targets = mutableListOf<Pair<String, Long>>()
                if (video != null) {
                    targets += video.content to bytesFor(
                        video.bitrate, durationSec, fraction, 8L * 1024 * 1024
                    )
                    if (audio != null) {
                        targets += audio.content to bytesFor(
                            audio.averageBitrate, durationSec, fraction, 2L * 1024 * 1024
                        )
                    }
                } else if (muxed != null) {
                    targets += muxed.content to bytesFor(
                        muxed.bitrate, durationSec, fraction, 8L * 1024 * 1024
                    )
                }
                if (targets.isEmpty()) return@launch
                for ((streamUrl, bytes) in targets) {
                    CacheFactory.preloadBytes(appContext, streamUrl, bytes) { writer ->
                        writers[url] = writer
                    }
                }
                preloaded += url
                Log.i(TAG, "Preloaded ${(fraction * 100).toInt()}% of $url")
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                Log.w(TAG, "Preload failed for $url", failure)
            } finally {
                writers.remove(url)
                jobs.remove(url)
            }
        }
    }

    private fun bytesFor(bitrate: Int, durationSec: Long, fraction: Float, cap: Long): Long {
        val rate = if (bitrate > 0) bitrate.toLong() else 800_000L
        val total = rate / 8L * durationSec
        return (total * fraction).toLong().coerceIn(256L * 1024, cap)
    }

    private fun heightOf(resolution: String?): Int =
        resolution?.filter { it.isDigit() }?.toIntOrNull() ?: 720
}
