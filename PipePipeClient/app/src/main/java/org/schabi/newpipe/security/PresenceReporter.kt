package org.schabi.newpipe.security

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.BuildConfig
import java.util.concurrent.TimeUnit

/**
 * Anonymous live-user heartbeat for the admin panel's "Live users now" count.
 *
 * Sends only the hashed anonymous install ID + app version to POST /presence,
 * only after consent, on start and then every 60s while the app is in the
 * foreground. The server counts an install as live for 2 minutes after its
 * last heartbeat and purges rows older than 24 hours. Fail-silent: a failed
 * heartbeat never blocks or crashes the app. No personal data is sent.
 */
object PresenceReporter {
    private const val INTERVAL_MS = 60_000L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(Dispatchers.IO)
    private var job: Job? = null

    @Synchronized
    fun start(context: Context) {
        val appContext = context.applicationContext
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                sendOnce(appContext)
                delay(INTERVAL_MS)
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    private fun sendOnce(context: Context) {
        runCatching {
            if (!SecurityControlManager.isConfigured()) return
            if (!SecurityPrefs.hasConsent(context)) return
            // Opt-out stops ALL anonymous reporting. Checked every heartbeat,
            // so turning the setting back on resumes without an app restart.
            if (!SecurityPrefs.statsSharingEnabled(context)) return
            val payload = JSONObject()
                .put("install_id", SecurityPrefs.installId(context))
                .put("app_version", SecurityControlManager.appVersionName(context))
            val request = Request.Builder()
                .url(BuildConfig.WORKER_URL.trimEnd('/') + "/presence")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { /* response intentionally ignored */ }
        }
    }
}
