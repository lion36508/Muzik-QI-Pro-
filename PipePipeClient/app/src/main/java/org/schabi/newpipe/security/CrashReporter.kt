package org.schabi.newpipe.security

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.TimeUnit

/**
 * Anonymous crash reporting for the admin panel's "Crash Reports" section.
 *
 * On an uncaught exception the full stack trace is written synchronously to a
 * private file, then the previous default handler runs so the app crashes
 * exactly as before. On the next launch (after consent) pending reports are
 * uploaded to POST /crash and deleted on success. The server strips URL query
 * strings and purges reports after 24 hours. Only the hashed anonymous
 * install ID, app/Android version and device model are sent — no personal
 * data. Fail-silent everywhere: reporting must never crash the app itself.
 */
object CrashReporter {
    private const val DIR = "pending_crashes"
    private const val MAX_PENDING = 10
    private const val MAX_STACK_CHARS = 60_000

    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { save(appContext, "crash", throwable) }
            // Chain: ACRA / system handler still runs, crash behaviour unchanged.
            if (previous != null) previous.uncaughtException(thread, throwable)
            else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    /** For the "Sorry, that should not have happened / Guru Meditation" screen. */
    fun reportErrorText(context: Context, message: String?, stackText: String?) {
        if (stackText.isNullOrBlank()) return
        // Opt-out stops ALL anonymous reporting: do not even queue a report
        // while opted out, or it would upload if the setting is turned back on.
        if (!runCatching { SecurityPrefs.statsSharingEnabled(context) }.getOrDefault(true)) return
        runCatching {
            val appContext = context.applicationContext
            val dir = File(appContext.filesDir, DIR).apply { mkdirs() }
            val payload = JSONObject()
                .put("install_id", SecurityPrefs.installId(appContext))
                .put("app_version", SecurityControlManager.appVersionName(appContext))
                .put("android_version", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                .put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}")
                .put("kind", "error_screen")
                .put("message", (message ?: "error screen").take(1024))
                .put("stack", stackText.take(MAX_STACK_CHARS))
                .put("crashed_at", System.currentTimeMillis() / 1000)
            File(dir, "crash_${System.currentTimeMillis()}.json")
                .writeText(payload.toString())
        }
        uploadPending(context)
    }

    private fun save(context: Context, kind: String, throwable: Throwable) {
        // Opt-out stops ALL anonymous reporting (see reportErrorText).
        if (!SecurityPrefs.statsSharingEnabled(context)) return
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        // Keep only the newest few reports; oldest are dropped first.
        dir.listFiles()?.sortedBy { it.lastModified() }
            ?.dropLast(MAX_PENDING - 1)?.forEach { it.delete() }
        val writer = StringWriter()
        throwable.printStackTrace(PrintWriter(writer))
        val payload = JSONObject()
            .put("install_id", SecurityPrefs.installId(context))
            .put("app_version", SecurityControlManager.appVersionName(context))
            .put("android_version", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            .put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("kind", kind)
            .put("message", (throwable.message ?: throwable.javaClass.name).take(1024))
            .put("stack", writer.toString().take(MAX_STACK_CHARS))
            .put("crashed_at", System.currentTimeMillis() / 1000)
        File(dir, "crash_${System.currentTimeMillis()}.json")
            .writeText(payload.toString())
    }

    /** Call after consent on app start. Uploads and deletes pending reports. */
    fun uploadPending(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                if (!SecurityControlManager.isConfigured()) return@runCatching
                if (!SecurityPrefs.hasConsent(appContext)) return@runCatching
                val dir = File(appContext.filesDir, DIR)
                if (!SecurityPrefs.statsSharingEnabled(appContext)) {
                    // Opt-out stops ALL anonymous reporting: discard anything
                    // queued before the opt-out instead of holding it for a
                    // later re-enable.
                    dir.listFiles()?.forEach { it.delete() }
                    return@runCatching
                }
                val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return@runCatching
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .writeTimeout(5, TimeUnit.SECONDS)
                    .build()
                for (file in files) {
                    val ok = runCatching {
                        val request = Request.Builder()
                            .url(BuildConfig.WORKER_URL.trimEnd('/') + "/crash")
                            .post(file.readText()
                                .toRequestBody("application/json".toMediaType()))
                            .build()
                        client.newCall(request).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                    if (ok) file.delete() else break // retry next launch
                }
            }
        }
    }
}
