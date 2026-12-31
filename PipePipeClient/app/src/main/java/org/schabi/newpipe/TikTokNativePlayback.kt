package org.schabi.newpipe

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.PlayerView
import okhttp3.OkHttpClient
import org.schabi.newpipe.player.helper.CacheFactory
import org.schabi.newpipe.tiktok.TikTokHeaderAwareDataSourceFactory
import org.schabi.newpipe.tiktok.TikTokPlayableShort
import java.util.concurrent.TimeUnit

/**
 * Isolated native ExoPlayer lane for TikTok-only media URLs. The existing
 * NewPipe PlayerService pipeline remains the owner of YouTube/Bilibili media.
 */
class TikTokNativePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        // Shorts are <=180s: buffer the whole clip when the network
        // allows instead of stopping at the 50s default.
        .setLoadControl(
            DefaultLoadControl.Builder()
                // Start after ~0.5s of buffer (was 1s/2s): Shorts must
                // feel instant; rebuffering still has the 30s floor.
                .setBufferDurationsMs(30_000, 180_000, 500, 1_000)
                .build()
        )
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
        }

    var currentUrl: String? = null
        private set

    /**
     * True while the current TikTok item has not reached a playable
     * state (idle before prepare, or buffering). Drives the Shorts
     * spinner overlay and the no-progress watchdog in the pager: a
     * TikTok page must never sit on a frozen frame with no feedback
     * and no auto-skip.
     */
    val isWaitingForPlayback: Boolean
        get() = currentUrl != null && player.playWhenReady &&
            (player.playbackState == Player.STATE_BUFFERING ||
                player.playbackState == Player.STATE_IDLE)

    /** Current position, or 0 before the player reports one. */
    fun positionMs(): Long =
        runCatching { player.currentPosition }.getOrDefault(0L)
            .coerceAtLeast(0L)

    fun play(short: TikTokPlayableShort, forceReload: Boolean = false) {
        if (!forceReload && currentUrl == short.canonicalUrl) {
            player.playWhenReady = true
            return
        }

        currentUrl = short.canonicalUrl
        // Same shared SimpleCache as the main player, keyed by the
        // canonical page URL (the resolved CDN URL rotates): preloaded
        // TikTok bytes (QPlayShortsPreloader) are read back here, and
        // replaying a Short comes from disk.
        val dataSourceFactory = CacheFactory(
            appContext,
            null,
            TikTokHeaderAwareDataSourceFactory.create(
                httpClient,
                short.requestHeaders
            )
        )
        val mediaItem = MediaItem.Builder()
            .setUri(short.mediaUri.toString())
            .setCustomCacheKey(short.canonicalUrl)
            .build()
        val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(mediaItem)

        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        player.pause()
        player.stop()
        player.clearMediaItems()
        currentUrl = null
    }

    fun release() {
        stop()
        player.release()
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }
}

/**
 * TikTok surface, same treatment as the main Shorts surface: the video
 * always keeps its correct aspect ratio (FIT — never stretched, never
 * cropped). Empty space around it shows the blurred ambient backdrop
 * the caller draws behind this surface, and the shutter is transparent
 * so loading/reset shows that backdrop instead of a black void.
 */
@Composable
fun TikTokNativeVideoSurface(
    player: ExoPlayer,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            PlayerView(context).apply {
                this.player = player
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(AndroidColor.TRANSPARENT)
                setBackgroundColor(AndroidColor.TRANSPARENT)
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    )
}
