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

    /** Consecutive provider failures required before server errors count as an outage. */
    const val MIN_SERVER_FAILURES = 3

    /** Minimum gap between two connection-pool evictions while an outage continues. */
    const val RETRY_GAP_MS = 30_000L

    /** A failure streak with no new failure for this long is stale and forgotten. */
    const val STALE_FAILURE_MS = 150_000L

    /**
     * @param alreadyReset true while still inside the [RETRY_GAP_MS] gap after the last
     * eviction, so a continuing outage cannot evict the pools more often than that.
     */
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
 * Refreshes Android's network view and evicts QPlay's idle HTTP connections after 150s
 * of network loss or at least [QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES] consecutive
 * provider transport/server failures spanning that window. Evictions repeat at most once
 * per [QPlayNetworkRecoveryPolicy.RETRY_GAP_MS] while the outage continues, and the server
 * failure state is cleared after each eviction so a fresh streak must build up before
 * server errors can trigger another one. It never toggles device Wi-Fi or mobile data and
 * never cancels active playback/download calls.
 */
object QPlayNetworkRecovery {
    private const val TAG = "QPlayNetworkRecovery"
    private const val POLL_INTERVAL_MS = 5_000L
    private const val REFRESH_INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var started = false

    // All guarded by this object's monitor (every accessor is @Synchronized).
    private var serverFailureCount = 0
    private var serverFailureStartedAt = 0L
    private var lastServerFailureAt = 0L

    @JvmStatic
    @Synchronized
    fun reportRequestFailure() {
        val now = SystemClock.elapsedRealtime()
        if (lastServerFailureAt != 0L
            && now - lastServerFailureAt > QPlayNetworkRecoveryPolicy.STALE_FAILURE_MS
        ) {
            // The previous streak went quiet long ago; it must not combine with this
            // failure into a fake sustained outage.
            clearServerFailureStateLocked()
        }
        if (serverFailureCount == 0) {
            serverFailureStartedAt = now
        }
        serverFailureCount++
        lastServerFailureAt = now
        if (serverFailureCount == QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES) {
            Log.w(
                TAG,
                "${QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES} consecutive provider " +
                    "failures; monitoring recovery."
            )
        }
    }

    @JvmStatic
    @Synchronized
    fun reportRequestSuccess() {
        if (serverFailureCount != 0) {
            Log.i(TAG, "Provider request succeeded; clearing server failure state.")
        }
        clearServerFailureStateLocked()
    }

    @Synchronized
    private fun clearServerFailureStateLocked() {
        serverFailureCount = 0
        serverFailureStartedAt = 0L
        lastServerFailureAt = 0L
    }

    /** Clears the failure streak after an eviction; a fresh streak is required to re-trigger. */
    @Synchronized
    private fun clearServerFailureStateAfterEviction() {
        clearServerFailureStateLocked()
    }

    /**
     * Start time of the current failure streak, or 0 when server requests are not
     * considered failing. Failing requires at least
     * [QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES] consecutive failures. A partial
     * streak (below that count) expires after
     * [QPlayNetworkRecoveryPolicy.STALE_FAILURE_MS] without a new failure; a full streak
     * is left for the eviction path, which clears it, so expiry cannot pre-empt the
     * eviction that is due at the same 150s mark.
     */
    @Synchronized
    private fun serverFailureStreakStartedAt(now: Long): Long {
        if (serverFailureCount == 0) return 0L
        if (serverFailureCount < QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES
            && lastServerFailureAt != 0L
            && now - lastServerFailureAt > QPlayNetworkRecoveryPolicy.STALE_FAILURE_MS
        ) {
            clearServerFailureStateLocked()
            return 0L
        }
        return if (serverFailureCount >= QPlayNetworkRecoveryPolicy.MIN_SERVER_FAILURES) {
            serverFailureStartedAt
        } else {
            0L
        }
    }

    @JvmStatic
    @Synchronized
    fun start(context: Context) {
        QPlayNetworkMonitor.start(context)
        if (started) return
        started = true

        scope.launch {
            var outageStartedAt = 0L
            var lastEvictionAt = 0L
            var nextRefreshAt = 0L

            while (isActive) {
                val state = QPlayNetworkMonitor.state.value
                val now = SystemClock.elapsedRealtime()
                val serverFailureAt = serverFailureStreakStartedAt(now)
                val networkUnavailable = state.availability == QPlayNetworkAvailability.OFFLINE
                    || state.availability == QPlayNetworkAvailability.LIMITED
                val serverRequestsFailing = serverFailureAt != 0L
                val unhealthy = networkUnavailable || serverRequestsFailing

                if (!unhealthy) {
                    if (outageStartedAt != 0L) {
                        Log.i(TAG, "Validated connectivity and successful provider traffic restored.")
                    }
                    outageStartedAt = 0L
                    nextRefreshAt = 0L
                } else {
                    if (outageStartedAt == 0L) {
                        outageStartedAt = if (serverRequestsFailing && !networkUnavailable) {
                            serverFailureAt
                        } else {
                            now
                        }
                        nextRefreshAt = 0L
                        Log.w(TAG, "QPlay network outage detected; starting recovery timer.")
                    }

                    if (networkUnavailable && now >= nextRefreshAt) {
                        QPlayNetworkMonitor.refreshNow()
                        nextRefreshAt = now + REFRESH_INTERVAL_MS
                    }

                    val outageDuration = (now - outageStartedAt).coerceAtLeast(0L)
                    val withinRetryGap = lastEvictionAt != 0L
                        && now - lastEvictionAt < QPlayNetworkRecoveryPolicy.RETRY_GAP_MS
                    if (QPlayNetworkRecoveryPolicy.shouldReset(
                            state.availability,
                            outageDuration,
                            withinRetryGap,
                            serverRequestsFailing
                        )
                    ) {
                        lastEvictionAt = now
                        Log.w(
                            TAG,
                            "Outage exceeded ${QPlayNetworkRecoveryPolicy.RESET_AFTER_MS / 1_000}s; evicting idle QPlay HTTP connections."
                        )
                        val evicted = runCatching {
                            DownloaderImpl.getInstance()?.recoverNetworkConnections(
                                "150-second network/server outage"
                            )
                        }.onFailure { failure ->
                            Log.w(TAG, "QPlay HTTP connection recovery failed.", failure)
                        }.isSuccess
                        if (evicted) {
                            // Do not let the same streak re-trigger: server errors must
                            // build a fresh streak, and a continuing network outage may
                            // evict again only after the retry gap.
                            clearServerFailureStateAfterEviction()
                        }
                        // On failure the streak is kept (not marked reset), so eviction
                        // is retried once the RETRY_GAP_MS gap above has passed instead
                        // of waiting for a whole new 150s streak.
                        QPlayNetworkMonitor.refreshNow()
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }
}
