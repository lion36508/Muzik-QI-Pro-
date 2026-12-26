package org.schabi.newpipe

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single-shot policy for a sustained outage. LIMITED also counts because the active network
 * has Internet capability but Android has not validated working connectivity.
 */
internal object QPlayNetworkRecoveryPolicy {
    const val RESET_AFTER_MS = 150_000L

    fun shouldReset(
        availability: QPlayNetworkAvailability,
        outageDurationMs: Long,
        alreadyReset: Boolean,
        serverRequestsFailing: Boolean = false
    ): Boolean {
        val networkUnavailable = availability == QPlayNetworkAvailability.OFFLINE
            || availability == QPlayNetworkAvailability.LIMITED
        return !alreadyReset
            && outageDurationMs >= RESET_AFTER_MS
            && (networkUnavailable || serverRequestsFailing)
    }
}

/**
 * Refreshes Android's network view and evicts QPlay's idle HTTP connections once after 150s
 * of network loss or consecutive provider transport failures. It never toggles device Wi-Fi
 * or mobile data and never cancels active playback/download calls.
 */
object QPlayNetworkRecovery {
    private const val TAG = "QPlayNetworkRecovery"
    private const val POLL_INTERVAL_MS = 5_000L
    private const val REFRESH_INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var started = false

    private var serverFailureStartedAt = 0L

    @JvmStatic
    @Synchronized
    fun reportRequestFailure() {
        if (serverFailureStartedAt == 0L) {
            serverFailureStartedAt = SystemClock.elapsedRealtime()
            Log.w(TAG, "A provider transport request failed; monitoring recovery.")
        }
    }

    @JvmStatic
    @Synchronized
    fun reportRequestSuccess() {
        if (serverFailureStartedAt != 0L) {
            Log.i(TAG, "Provider request succeeded; clearing server failure timer.")
        }
        serverFailureStartedAt = 0L
    }

    @Synchronized
    private fun getServerFailureStartedAt(): Long = serverFailureStartedAt

    @JvmStatic
    @Synchronized
    fun start(context: Context) {
        QPlayNetworkMonitor.start(context)
        if (started) return
        started = true

        scope.launch {
            var outageStartedAt = 0L
            var resetThisOutage = false
            var nextRefreshAt = 0L

            while (isActive) {
                val state = QPlayNetworkMonitor.state.value
                val now = SystemClock.elapsedRealtime()
                val serverFailureAt = getServerFailureStartedAt()
                val networkUnavailable = state.availability == QPlayNetworkAvailability.OFFLINE
                    || state.availability == QPlayNetworkAvailability.LIMITED
                val serverRequestsFailing = serverFailureAt != 0L
                val unhealthy = networkUnavailable || serverRequestsFailing

                if (!unhealthy) {
                    if (outageStartedAt != 0L) {
                        Log.i(TAG, "Validated connectivity and successful provider traffic restored.")
                    }
                    outageStartedAt = 0L
                    resetThisOutage = false
                    nextRefreshAt = 0L
                } else {
                    if (outageStartedAt == 0L) {
                        outageStartedAt = if (serverRequestsFailing && !networkUnavailable) {
                            serverFailureAt
                        } else {
                            now
                        }
                        resetThisOutage = false
                        nextRefreshAt = 0L
                        Log.w(TAG, "QPlay network outage detected; starting recovery timer.")
                    }

                    if (networkUnavailable && now >= nextRefreshAt) {
                        QPlayNetworkMonitor.refreshNow()
                        nextRefreshAt = now + REFRESH_INTERVAL_MS
                    }

                    val outageDuration = (now - outageStartedAt).coerceAtLeast(0L)
                    if (QPlayNetworkRecoveryPolicy.shouldReset(
                            state.availability,
                            outageDuration,
                            resetThisOutage,
                            serverRequestsFailing
                        )
                    ) {
                        resetThisOutage = true
                        Log.w(
                            TAG,
                            "Outage exceeded ${QPlayNetworkRecoveryPolicy.RESET_AFTER_MS / 1_000}s; evicting idle QPlay HTTP connections once."
                        )
                        runCatching {
                            DownloaderImpl.getInstance()?.recoverNetworkConnections(
                                "150-second network/server outage"
                            )
                        }.onFailure { failure ->
                            Log.w(TAG, "QPlay HTTP connection recovery failed.", failure)
                        }
                        QPlayNetworkMonitor.refreshNow()
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }
}
