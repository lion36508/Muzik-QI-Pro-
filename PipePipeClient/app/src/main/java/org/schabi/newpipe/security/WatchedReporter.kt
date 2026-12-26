package org.schabi.newpipe.security

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

/**
 * Anonymous watched-stats reporting for the admin panel (total watched /
 * top titles).
 *
 * Sends only the hashed anonymous install ID, the stream title (truncated
 * to 300 chars), the platform name, the app version and the epoch time to
 * POST /watched. The stream URL is NEVER sent; it is used only as a local
 * in-memory de-duplication key so replaying / re-opening the same stream
 * within 10 minutes counts once. Local files never reach here: they have
 * no [StreamInfo] (see PlayerHistoryController.registerStreamViewed).
 *
 * Gated on ALL of: remote control configured, consent accepted (v2+),
 * the "Share anonymous usage stats" opt-out still ON, and the remote
 * config's logging_enabled flag. The server auto-deletes the detailed
 * row after 24 hours; only anonymous aggregates (total counts, top
 * titles with no install ID) are kept longer.
 *
 * Fire-and-forget with 3s timeouts on a plain OkHttpClient (like
 * [PresenceReporter], never the downloader client with service cookies).
 * Fail-silent: a failed report never blocks or crashes playback.
 */
object WatchedReporter {
    private const val DEDUPE_WINDOW_MS = 10L * 60L * 1000L
    private const val MAX_TITLE_CHARS = 300
    private const val MAX_PLATFORM_CHARS = 64

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(Dispatchers.IO)

    /** url -> last reported epoch millis. In-memory only; cleared on process death. */
    private val lastReportedAt = HashMap<String, Long>()

    fun report(context: Context, info: StreamInfo) {
        val appContext = context.applicationContext
        // Snapshot the fields now: the player may move to another stream
        // before the IO coroutine runs.
        val title = runCatching { info.name }.getOrNull()?.trim().orEmpty()
        val url = runCatching { info.url }.getOrNull().orEmpty()
        val serviceId = runCatching { info.serviceId }.getOrDefault(-1)
        if (title.isBlank() || url.isBlank()) return
        scope.launch {
            runCatching {
                if (!SecurityControlManager.isConfigured()) return@runCatching
                if (!SecurityPrefs.hasConsent(appContext)) return@runCatching
                if (!SecurityPrefs.statsSharingEnabled(appContext)) return@runCatching
                if (!SecurityControlManager.currentConfig(appContext).loggingEnabled) {
                    return@runCatching
                }
                if (!markReported(url)) return@runCatching
                val platform = runCatching {
                    NewPipe.getService(serviceId).serviceInfo.name
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "service-$serviceId"
                val payload = JSONObject()
                    .put("install_id", SecurityPrefs.installId(appContext))
                    .put("title", title.take(MAX_TITLE_CHARS))
                    .put("platform", platform.take(MAX_PLATFORM_CHARS))
                    .put("app_version", SecurityControlManager.appVersionName(appContext))
                    .put("watched_at", System.currentTimeMillis() / 1000L)
                val request = Request.Builder()
                    .url(BuildConfig.WORKER_URL.trimEnd('/') + "/watched")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use { /* response intentionally ignored */ }
            }
        }
    }

    /**
     * True (and records now) if [url] was not reported within the dedupe
     * window. Stale entries are pruned so the map stays bounded by the
     * number of distinct streams watched in the last 10 minutes.
     */
    @Synchronized
    private fun markReported(url: String): Boolean {
        val now = System.currentTimeMillis()
        val iterator = lastReportedAt.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value >= DEDUPE_WINDOW_MS) iterator.remove()
        }
        if (lastReportedAt.containsKey(url)) return false
        lastReportedAt[url] = now
        return true
    }
}
