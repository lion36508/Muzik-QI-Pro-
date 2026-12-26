package org.schabi.newpipe.security

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.BuildConfig
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit

/**
 * Signed remote control (kill switch) + consent-gated 24h download telemetry.
 *
 * - GET {WORKER_URL}/config returns {payload, payload_raw, signature}; the signature is
 *   ECDSA P-256 / SHA-256 (DER) over payload_raw exactly as received and is verified with
 *   the embedded PUBLIC key only. Tampered/unsigned responses are rejected and the last
 *   good config is kept.
 * - If PUBLIC_KEY_BASE64 is still the empty placeholder, remote control is treated as
 *   "not configured": the app runs normally, downloads are allowed, nothing is logged,
 *   and nothing crashes. Once the real public key ships, >24h without a valid verified
 *   config locks the download engine (local playback/library keep working).
 * - A separate plain OkHttpClient is used on purpose: the app downloader client carries
 *   service cookies and Bilibili DoH routing and must not be reused for Worker calls.
 */
object SecurityControlManager {
    private const val TAG = "MuzikSecurity"
    private const val CACHE_SECONDS = 6L * 60L * 60L
    private const val OFFLINE_LOCK_SECONDS = 24L * 60L * 60L

    data class RemoteConfig(
        val appEnabled: Boolean = true,
        val downloadEngineEnabled: Boolean = true,
        val loggingEnabled: Boolean = false,
        val minVersionCode: Int = 1,
        val latestVersion: String = "",
        val updateUrl: String = "",
        val notice: String = "",
        val blockedHosts: List<String> = emptyList(),
        val issuedAt: Long = 0L,
        val verified: Boolean = false
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(Dispatchers.IO)

    fun isConfigured(): Boolean =
        BuildConfig.WORKER_URL.isNotBlank() && BuildConfig.PUBLIC_KEY_BASE64.isNotBlank()

    /** Last verified config from cache, or a permissive default before first verification. */
    fun currentConfig(context: Context): RemoteConfig {
        val cached = SecurityPrefs.cachedConfigJson(context) ?: return RemoteConfig()
        return runCatching { parsePayload(JSONObject(cached), verified = true) }
            .getOrElse { RemoteConfig() }
    }

    /**
     * Refresh /config. Cold start passes force=true; otherwise the 6h cache is honoured.
     * Never throws: on any failure the last good config is returned.
     */
    suspend fun refresh(context: Context, force: Boolean = false): RemoteConfig =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            if (!isConfigured()) return@withContext currentConfig(appContext)
            val now = System.currentTimeMillis() / 1000L
            if (!force && now - SecurityPrefs.cachedConfigAt(appContext) < CACHE_SECONDS) {
                return@withContext currentConfig(appContext)
            }
            runCatching {
                val request = Request.Builder()
                    .url(BuildConfig.WORKER_URL.trimEnd('/') + "/config")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use currentConfig(appContext)
                    val body = response.body?.string().orEmpty()
                    val root = JSONObject(body)
                    val payloadRaw = root.optString("payload_raw")
                    val signature = root.optString("signature")
                    if (payloadRaw.isBlank() || signature.isBlank() ||
                        !verifySignature(payloadRaw, signature)
                    ) {
                        Log.w(TAG, "Rejected unsigned/invalid /config response")
                        return@use currentConfig(appContext)
                    }
                    SecurityPrefs.saveVerifiedConfig(appContext, payloadRaw, now)
                    parsePayload(JSONObject(payloadRaw), verified = true)
                }
            }.getOrElse {
                Log.w(TAG, "Config refresh failed: ${it.message}")
                currentConfig(appContext)
            }
        }

    private fun verifySignature(payloadRaw: String, signatureBase64: String): Boolean =
        runCatching {
            val keyBytes = Base64.decode(BuildConfig.PUBLIC_KEY_BASE64, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(payloadRaw.toByteArray(Charsets.UTF_8))
            verifier.verify(Base64.decode(signatureBase64, Base64.DEFAULT))
        }.getOrDefault(false)

    private fun parsePayload(payload: JSONObject, verified: Boolean): RemoteConfig {
        val hosts = mutableListOf<String>()
        val array: JSONArray = payload.optJSONArray("blocked_hosts") ?: JSONArray()
        for (i in 0 until array.length()) {
            array.optString(i).trim().lowercase().takeIf { it.isNotBlank() }?.let(hosts::add)
        }
        return RemoteConfig(
            appEnabled = payload.optBoolean("app_enabled", true),
            downloadEngineEnabled = payload.optBoolean("download_engine_enabled", true),
            loggingEnabled = payload.optBoolean("logging_enabled", false),
            minVersionCode = payload.optInt("min_version_code", 1),
            latestVersion = payload.optString("latest_version"),
            updateUrl = payload.optString("update_url"),
            notice = payload.optString("notice"),
            blockedHosts = hosts,
            issuedAt = payload.optLong("issued_at", 0L),
            verified = verified
        )
    }

    fun isHostBlocked(config: RemoteConfig, url: String?): Boolean {
        val host = runCatching { Uri.parse(url.orEmpty()).host?.lowercase() }.getOrNull()
            ?: return false
        return config.blockedHosts.any { blocked ->
            host == blocked || host.endsWith(".$blocked")
        }
    }

    /** True when remote control is configured but no valid config verified for >24h. */
    fun isOfflineLocked(context: Context): Boolean {
        if (!isConfigured()) return false
        val now = System.currentTimeMillis() / 1000L
        val lastVerified = SecurityPrefs.lastVerifiedConfigAt(context)
        val reference = if (lastVerified > 0L) lastVerified else SecurityPrefs.firstSeenAt(context)
        return now - reference > OFFLINE_LOCK_SECONDS
    }

    /**
     * Download gate used by both the Compose sheet and the legacy dialog.
     * Returns null when the download may start, otherwise a user-facing reason.
     * Local playback is never gated by this.
     */
    @JvmStatic
    fun checkDownloadAllowed(context: Context?, url: String?): String? {
        if (context == null) return null
        return runCatching {
            if (!SecurityPrefs.hasConsent(context)) {
                return "Please accept the Terms of Service & Privacy Policy first."
            }
            val config = currentConfig(context)
            if (!config.appEnabled || !config.downloadEngineEnabled) {
                return config.notice.ifBlank {
                    "Downloads are temporarily paused by the developer."
                }
            }
            if (isHostBlocked(config, url)) {
                return config.notice.ifBlank { "This source is currently blocked." }
            }
            if (isOfflineLocked(context)) {
                return "Connection required to verify app status. " +
                    "Please connect to the internet and reopen the app."
            }
            null
        }.getOrNull() // A gate bug must never crash the app; fail open for the check itself.
    }

    /**
     * Fire-and-forget download log. Only after consent and only if logging_enabled.
     * 3s timeout, silent failure, never blocks or crashes the download.
     */
    @JvmStatic
    fun logDownload(context: Context?, url: String?, platform: String?) {
        val appContext = context?.applicationContext ?: return
        scope.launch {
            runCatching {
                if (!isConfigured() || url.isNullOrBlank()) return@runCatching
                if (!SecurityPrefs.hasConsent(appContext)) return@runCatching
                // Opt-out stops ALL anonymous reporting, download logs included.
                if (!SecurityPrefs.statsSharingEnabled(appContext)) return@runCatching
                if (!currentConfig(appContext).loggingEnabled) return@runCatching
                val domain = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull()
                    ?: return@runCatching
                val payload = JSONObject()
                    .put("install_id", SecurityPrefs.installId(appContext))
                    .put("url", url.take(1024))
                    .put("domain", domain)
                    .put("platform", (platform ?: domain).take(64))
                    .put("app_version", appVersionName(appContext))
                val request = Request.Builder()
                    .url(BuildConfig.WORKER_URL.trimEnd('/') + "/log")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use { /* response intentionally ignored */ }
            }
        }
    }

    fun appVersionName(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

    fun appVersionCode(context: Context): Long =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode
            else info.versionCode.toLong()
        }.getOrDefault(0L)

    fun isBelowMinVersion(context: Context, config: RemoteConfig): Boolean =
        config.verified && appVersionCode(context) in 1 until config.minVersionCode.toLong()

    fun isUpdateAvailable(context: Context, config: RemoteConfig): Boolean {
        if (!config.verified || config.latestVersion.isBlank()) return false
        return compareVersions(config.latestVersion, appVersionName(context)) > 0
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }
}
