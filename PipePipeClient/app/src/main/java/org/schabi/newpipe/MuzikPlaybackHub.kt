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
