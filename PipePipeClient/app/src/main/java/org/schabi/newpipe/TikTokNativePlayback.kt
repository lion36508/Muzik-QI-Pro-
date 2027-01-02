package org.schabi.newpipe

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.video.VideoSize
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.schabi.newpipe.player.datasource.QPlayLoadErrorHandlingPolicy
import org.schabi.newpipe.player.helper.CacheFactory
import org.schabi.newpipe.tiktok.TikTokHeaderAwareDataSourceFactory
import org.schabi.newpipe.tiktok.TikTokPlayableShort
import org.schabi.newpipe.tiktok.TikTokUrlMatcher
import java.util.concurrent.TimeUnit

/**
 * Isolated native ExoPlayer lane for TikTok-only media URLs. The existing
 * NewPipe PlayerService pipeline remains the owner of YouTube/Bilibili media.
 */
class TikTokNativePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .fastFallback(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    private val loadErrorPolicy = QPlayLoadErrorHandlingPolicy()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        // Shorts are <=180s: buffer the whole clip when the network
        // allows instead of stopping at the 50s default.
        .setLoadControl(
            DefaultLoadControl.Builder()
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

    @Volatile
    var lastError: PlaybackException? = null
        private set

    private val errorListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            lastError = error
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                lastError = null
            }
        }
    }

    init {
        player.addListener(errorListener)
    }

    /**
     * True while the current TikTok item has not reached a playable
     * state (idle before prepare, or buffering) and has not failed.
     */
    val isWaitingForPlayback: Boolean
        get() = currentUrl != null && lastError == null && player.playWhenReady &&
            (player.playbackState == Player.STATE_BUFFERING ||
                player.playbackState == Player.STATE_IDLE)

    /** Current position, or 0 before the player reports one. */
    fun positionMs(): Long =
        runCatching { player.currentPosition }.getOrDefault(0L)
            .coerceAtLeast(0L)

    fun play(short: TikTokPlayableShort, forceReload: Boolean = false) {
        if (!forceReload && currentUrl == short.canonicalUrl && lastError == null) {
            player.playWhenReady = true
            return
        }

        currentUrl = short.canonicalUrl
        lastError = null
        val uriString = short.mediaUri.toString()
        val isHls = short.isHls || TikTokUrlMatcher.isHlsUrl(uriString)
        val headerDataSourceFactory = TikTokHeaderAwareDataSourceFactory.create(
            httpClient,
            short.requestHeaders
        )
        val mediaItem = MediaItem.Builder()
            .setUri(uriString)
            .apply {
                if (!isHls) setCustomCacheKey(short.canonicalUrl)
            }
            .build()
        val mediaSource = if (isHls) {
            HlsMediaSource.Factory(headerDataSourceFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(mediaItem)
        } else {
            val dataSourceFactory = CacheFactory(
                appContext,
                null,
                headerDataSourceFactory
            )
            ProgressiveMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(mediaItem)
        }

        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    fun pause() {
        runCatching { player.playWhenReady = false }
    }

    fun resume() {
        if (currentUrl != null) {
            runCatching { player.playWhenReady = true }
        }
    }

    fun stop() {
        player.pause()
        player.stop()
        player.clearMediaItems()
        currentUrl = null
        lastError = null
    }

    fun release() {
        stop()
        player.removeListener(errorListener)
        player.release()
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }
}

/**
 * TikTok video surface backed by a transparent TextureView (not SurfaceView-based
 * PlayerView) so VerticalPager scrolling, clipping, z-ordering, and ambient
 * backdrops stay smooth without hole-punch flicker or stretched frames.
 * No background setter is called on TextureView (Android 11 compatibility).
 */
@Composable
fun TikTokNativeVideoSurface(
    player: ExoPlayer,
    modifier: Modifier = Modifier
) {
    var aspectRatio by remember(player) { mutableFloatStateOf(9f / 16f) }
    var attachedTexture by remember(player) { mutableStateOf<TextureView?>(null) }
    DisposableEffect(player) {
        fun updateRatio(size: VideoSize) {
            if (size.width > 0 && size.height > 0) {
                val computed = (size.width.toFloat() * size.pixelWidthHeightRatio) /
                    size.height.toFloat()
                if (computed.isFinite() && computed > 0f &&
                    kotlin.math.abs(computed - aspectRatio) > 0.01f
                ) {
                    aspectRatio = computed
                }
            }
        }
        updateRatio(player.videoSize)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                updateRatio(videoSize)
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            attachedTexture = null
        }
    }

    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val ratio = aspectRatio.takeIf { it.isFinite() && it > 0f } ?: (9f / 16f)
        val containerAspect = maxWidth.value.coerceAtLeast(1f) / maxHeight.value.coerceAtLeast(1f)
        val fitWidth = if (containerAspect > ratio) maxHeight * ratio else maxWidth
        val fitHeight = if (containerAspect > ratio) maxHeight else maxWidth / ratio

        AndroidView(
            modifier = Modifier.width(fitWidth).height(fitHeight),
            factory = { context ->
                TextureView(context).apply { setOpaque(false) }
            },
            update = { texture ->
                if (attachedTexture !== texture) {
                    player.setVideoTextureView(texture)
                    attachedTexture = texture
                }
            },
            onRelease = { texture ->
                if (attachedTexture === texture) {
                    attachedTexture = null
                }
                player.clearVideoTextureView(texture)
            }
        )
    }
}
