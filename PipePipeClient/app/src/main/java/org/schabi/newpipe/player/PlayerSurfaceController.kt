package org.schabi.newpipe.player

import android.os.Build
import android.view.TextureView
import org.schabi.newpipe.player.playback.SurfaceHolderCallback

/**
 * Owns the video surface of a [Player].
 *
 * The [SurfaceHolderCallback] that detaches the surface from ExoPlayer while it is not writable
 * lives here. [Player] only keeps delegate methods with the same names, so the player setup and
 * teardown are unaffected.
 */
class PlayerSurfaceController(private val player: Player) {

    private var surfaceHolderCallback: SurfaceHolderCallback? = null
    private var composeTextureView: TextureView? = null
    private var composeTextureAttached = false

    /** Attach the Compose output to the existing ExoPlayer instance. */
    fun attachTextureView(textureView: TextureView) {
        if (composeTextureView !== textureView) {
            clearComposeTextureOutput()
            removeSurfaceHolderCallback()
            composeTextureView = textureView
        }
        if (!player.exoPlayerIsNull() && !composeTextureAttached) {
            removeSurfaceHolderCallback()
            player.simpleExoPlayer.setVideoTextureView(textureView)
            composeTextureAttached = true
        }
    }

    /** Restore PipePipe's native SurfaceView after AndroidView releases the texture. */
    fun detachTextureView(textureView: TextureView) {
        if (composeTextureView !== textureView) return
        clearComposeTextureOutput()
        composeTextureView = null
        setupVideoSurface()
    }

    /** Re-attach the Compose video output after the Activity returns from background/PiP. */
    fun refreshTextureView() {
        val textureView = composeTextureView ?: return
        if (player.exoPlayerIsNull()) {
            composeTextureAttached = false
            return
        }
        if (composeTextureAttached) {
            player.simpleExoPlayer.clearVideoTextureView(textureView)
        }
        composeTextureAttached = false
        player.simpleExoPlayer.setVideoTextureView(textureView)
        composeTextureAttached = true
    }

    fun setupVideoSurface() {
        cleanupVideoSurface()
        val textureView = composeTextureView
        if (textureView != null) {
            attachTextureView(textureView)
            return
        }

        val simpleExoPlayer = player.simpleExoPlayer
        val binding = player.binding
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val callback = SurfaceHolderCallback(simpleExoPlayer)
            surfaceHolderCallback = callback
            binding.surfaceView.holder.addCallback(callback)
            val surface = binding.surfaceView.holder.surface
            if (surface.isValid) simpleExoPlayer.setVideoSurface(surface)
        } else {
            simpleExoPlayer.setVideoSurfaceView(binding.surfaceView)
        }
    }

    fun cleanupVideoSurface() {
        removeSurfaceHolderCallback()
        clearComposeTextureOutput()
    }

    private fun removeSurfaceHolderCallback() {
        surfaceHolderCallback?.let { callback ->
            player.binding?.surfaceView?.holder?.removeCallback(callback)
        }
        surfaceHolderCallback = null
    }

    private fun clearComposeTextureOutput() {
        val textureView = composeTextureView
        if (textureView != null && composeTextureAttached && !player.exoPlayerIsNull()) {
            player.simpleExoPlayer.clearVideoTextureView(textureView)
        }
        composeTextureAttached = false
    }
}
