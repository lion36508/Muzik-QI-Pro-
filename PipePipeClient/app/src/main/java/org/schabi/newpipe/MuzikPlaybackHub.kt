package org.schabi.newpipe

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide playback snapshot shared by the shell, player screen and Dynamic Island.
 * It is intentionally in-memory: PipePipe PlayerService remains the source of truth and
 * this hub only mirrors the latest observable metadata/control state.
 */
data class PlayerSnapshot(
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val isPlaying: Boolean,
    val currentProgress: Int,
    val duration: Int,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val pixelWidthHeightRatio: Float = 1f,
    val videoAspectRatio: Float = 0f,
    val isPortraitVideo: Boolean = false,
    val isLoading: Boolean = false
)

data class LocalMediaRequest(
    val uri: String,
    val title: String,
    val mimeType: String
)

object MuzikPlaybackHub {
    private val mutableState = MutableStateFlow<PlayerSnapshot?>(null)
    val state: StateFlow<PlayerSnapshot?> = mutableState.asStateFlow()

    private val mutableLocalMediaRequest = MutableStateFlow<LocalMediaRequest?>(null)
    val localMediaRequest: StateFlow<LocalMediaRequest?> =
        mutableLocalMediaRequest.asStateFlow()

    internal fun publish(snapshot: PlayerSnapshot?) {
        mutableState.value = snapshot
    }

    internal fun requestLocalMedia(uri: String, title: String, mimeType: String) {
        mutableLocalMediaRequest.value = LocalMediaRequest(uri, title, mimeType)
    }

    internal fun clearLocalMediaRequest() {
        mutableLocalMediaRequest.value = null
    }

    // Single playback owner: starting online (YouTube/Shorts/detail) must
    // stop and forget local device playback, and vice versa. Online starts
    // that happen outside the shell (Shorts pager) claim ownership here;
    // the shell collects this and clears its local-player state/queue, so
    // the Player tab can never resurrect the previous mobile song.
    private val mutableOnlinePlaybackClaim = MutableStateFlow(0)
    val onlinePlaybackClaim: StateFlow<Int> = mutableOnlinePlaybackClaim.asStateFlow()

    internal fun claimOnlinePlayback() {
        mutableOnlinePlaybackClaim.value += 1
    }

    // Shorts failure routing: while the Shorts pager owns playback, a
    // player error must NOT become the generic "An error occurred, see
    // the notification" toast. The error handler reports it here and
    // ShortsPage auto-retries (alternate quality) then auto-skips the
    // broken Short; Hindi message only if everything fails.
    @Volatile var shortsActive: Boolean = false
    data class ShortsFailure(val url: String, val atMs: Long)
    private val mutableShortsFailure = MutableStateFlow<ShortsFailure?>(null)
    val shortsFailure: StateFlow<ShortsFailure?> = mutableShortsFailure.asStateFlow()
    fun reportShortsFailure(url: String) {
        mutableShortsFailure.value = ShortsFailure(url, System.currentTimeMillis())
    }
    fun clearShortsFailure() { mutableShortsFailure.value = null }
}

/**
 * Live transfer summary from the existing Giga mission manager. This does not manage
 * downloads; it only publishes the most relevant mission for the top-bar island.
 */
data class MuzikDownloadSnapshot(
    val title: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val progressPercent: Int,
    val isRunning: Boolean,
    val isQueued: Boolean,
    val isPreparing: Boolean = false
)

object MuzikDownloadBridge {
    private val mutableActiveDownload = MutableStateFlow<MuzikDownloadSnapshot?>(null)
    val activeDownloads: StateFlow<MuzikDownloadSnapshot?> =
        mutableActiveDownload.asStateFlow()

    fun publish(snapshot: MuzikDownloadSnapshot?) {
        mutableActiveDownload.value = snapshot
    }
}
