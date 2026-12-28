package org.schabi.newpipe

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.PlayerView
import okhttp3.OkHttpClient
import org.schabi.newpipe.tiktok.TikTokHeaderAwareDataSourceFactory
import org.schabi.newpipe.tiktok.TikTokPlayableShort
import java.util.concurrent.TimeUnit

/**
 * Isolated native ExoPlayer lane for TikTok-only media URLs. The existing
 * NewPipe PlayerService pipeline remains the owner of YouTube/Bilibili media.
 */
class TikTokNativePlayer(context: Context) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
        }

    var currentUrl: String? = null
        private set

    fun play(short: TikTokPlayableShort, forceReload: Boolean = false) {
        if (!forceReload && currentUrl == short.canonicalUrl) {
            player.playWhenReady = true
            return
        }

        currentUrl = short.canonicalUrl
        val dataSourceFactory = TikTokHeaderAwareDataSourceFactory.create(
            httpClient,
            short.requestHeaders
        )
        val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(short.mediaUri.toString()))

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
                setUseTextureView(true)
                setShutterBackgroundColor(AndroidColor.BLACK)
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    )
}
