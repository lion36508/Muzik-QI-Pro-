package org.schabi.newpipe.tiktok

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Fail-closed availability gate for the optional TikTok Shorts lane.
 *
 * Only Singapore and Japan are enabled; India is explicitly blocked.
 * Region signals, in order:
 *  1. IP country from a trace endpoint (works on WiFi-only / roaming-off /
 *     dual-SIM devices where TelephonyManager.networkCountryIso is empty —
 *     the old gate silently failed closed for exactly those users, e.g. a
 *     phone on Tokyo WiFi with no registered mobile network).
 *  2. networkCountryIso of every subscription (registered network country,
 *     NOT simCountryIso: an Indian SIM roaming in Tokyo registers on a
 *     Japanese network and must not be treated as "in India").
 *
 * India is absolute: an IN signal from IP *or* any registered network
 * blocks, even if another signal says SG/JP. Unknown from both signals
 * fails closed. No app-managed VPN/proxy is used; if Android reports a
 * VPN transport the lane refuses and says so (instead of failing silently).
 */
data class TikTokAvailability(
    val isAvailable: Boolean,
    val countryCode: String?,
    val reason: Reason,
    /** Human-readable detail for logs / source status UI; never a secret. */
    val detail: String? = null
) {
    enum class Reason {
        AVAILABLE,
        REGION_UNKNOWN,
        REGION_BLOCKED,
        REGION_NOT_SUPPORTED,
        DIRECT_NETWORK_UNAVAILABLE,
        DIRECT_HOST_UNREACHABLE
    }

    /** One-line status for the Shorts source-status UI. */
    fun statusText(): String = when (reason) {
        Reason.AVAILABLE -> "TikTok: available (${countryCode ?: "?"})"
        Reason.REGION_BLOCKED ->
            "TikTok: blocked in ${countryCode ?: "this region"}"
        Reason.REGION_NOT_SUPPORTED ->
            "TikTok: not available in ${countryCode ?: "this region"} (SG/JP only)"
        Reason.REGION_UNKNOWN ->
            "TikTok: region could not be determined"
        Reason.DIRECT_NETWORK_UNAVAILABLE ->
            "TikTok: ${detail ?: "direct network unavailable"}"
        Reason.DIRECT_HOST_UNREACHABLE ->
            "TikTok: unreachable${detail?.let { " ($it)" } ?: ""}"
    }
}

/** Raw region signals; [ipCountry] is primary, [networkCountries] fallback. */
data class TikTokRegionSignals(
    val ipCountry: String? = null,
    val networkCountries: List<String> = emptyList(),
    val vpnActive: Boolean = false
)

fun interface TikTokRegionSignalsProvider {
    suspend fun signals(): TikTokRegionSignals
}

data class TikTokProbeOutcome(
    val reachable: Boolean,
    val detail: String? = null,
    val httpStatus: Int? = null
)

fun interface TikTokDirectReachabilityProbe {
    suspend fun probe(): TikTokProbeOutcome
}

/**
 * Pure region decision (unit-tested): returns the effective country and a
 * blocking reason, or a null reason when the probe may run.
 */
object TikTokRegionDecision {
    data class Decision(
        val countryCode: String?,
        val blockingReason: TikTokAvailability.Reason?,
        val detail: String? = null
    )

    fun normalize(raw: String?): String? = raw
        ?.trim()
        ?.uppercase(Locale.ROOT)
        ?.takeIf { it.length == 2 && it.all(Char::isLetter) }

    fun decide(
        signals: TikTokRegionSignals,
        allowedRegions: Set<String> = setOf("SG", "JP"),
        blockedRegions: Set<String> = setOf("IN")
    ): Decision {
        val ip = normalize(signals.ipCountry)
        val networks = signals.networkCountries.mapNotNull(::normalize).distinct()

        // India is absolute, from either signal.
        val blocked = (listOfNotNull(ip) + networks).firstOrNull { it in blockedRegions }
        if (blocked != null) {
            return Decision(
                blocked, TikTokAvailability.Reason.REGION_BLOCKED,
                "blocked region signal (ip=${ip ?: "?"}, network=$networks)"
            )
        }
        if (signals.vpnActive) {
            return Decision(
                ip ?: networks.firstOrNull(),
                TikTokAvailability.Reason.DIRECT_NETWORK_UNAVAILABLE,
                "VPN active; TikTok lane needs a direct connection"
            )
        }
        // IP is primary when known (WiFi in Tokyo => JP even with no SIM
        // registration); subscriptions are only a fallback.
        if (ip != null) {
            return if (ip in allowedRegions) {
                Decision(ip, null, "ip region")
            } else {
                Decision(
                    ip, TikTokAvailability.Reason.REGION_NOT_SUPPORTED,
                    "ip region not supported"
                )
            }
        }
        if (networks.isNotEmpty()) {
            val allowed = networks.firstOrNull { it in allowedRegions }
            return if (allowed != null) {
                Decision(allowed, null, "network region $networks")
            } else {
                Decision(
                    networks.first(),
                    TikTokAvailability.Reason.REGION_NOT_SUPPORTED,
                    "network region $networks not supported"
                )
            }
        }
        return Decision(
            null, TikTokAvailability.Reason.REGION_UNKNOWN,
            "no ip or network region signal"
        )
    }
}

class TikTokAvailabilityGate(
    private val signalsProvider: TikTokRegionSignalsProvider,
    private val reachabilityProbe: TikTokDirectReachabilityProbe,
    private val allowedRegions: Set<String> = setOf("SG", "JP"),
    private val blockedRegions: Set<String> = setOf("IN")
) {
    suspend fun evaluate(): TikTokAvailability {
        val signals = runCatching { signalsProvider.signals() }
            .getOrElse { failure ->
                if (failure is CancellationException) throw failure
                Log.w(TAG, "Region signals failed", failure)
                TikTokRegionSignals()
            }
        val decision = TikTokRegionDecision.decide(signals, allowedRegions, blockedRegions)
        Log.i(
            TAG,
            "Gate: ip=${signals.ipCountry} network=${signals.networkCountries} " +
                "vpn=${signals.vpnActive} -> country=${decision.countryCode} " +
                "reason=${decision.blockingReason ?: "probe"} (${decision.detail})"
        )
        if (decision.blockingReason != null) {
            return TikTokAvailability(
                isAvailable = false,
                countryCode = decision.countryCode,
                reason = decision.blockingReason,
                detail = decision.detail
            )
        }
        val outcome = runCatching { reachabilityProbe.probe() }
            .getOrElse { failure ->
                if (failure is CancellationException) throw failure
                TikTokProbeOutcome(false, failure.javaClass.simpleName)
            }
        Log.i(
            TAG,
            "Probe: reachable=${outcome.reachable} http=${outcome.httpStatus} " +
                "detail=${outcome.detail}"
        )
        return if (outcome.reachable) {
            TikTokAvailability(
                isAvailable = true,
                countryCode = decision.countryCode,
                reason = TikTokAvailability.Reason.AVAILABLE,
                detail = outcome.detail
            )
        } else {
            TikTokAvailability(
                isAvailable = false,
                countryCode = decision.countryCode,
                reason = TikTokAvailability.Reason.DIRECT_HOST_UNREACHABLE,
                detail = outcome.detail
                    ?: outcome.httpStatus?.let { "HTTP $it" }
            )
        }
    }

    private companion object {
        const val TAG = "TikTokGate"
    }
}

internal const val TIKTOK_BROWSER_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/**
 * Android signals: IP country via Cloudflare trace (primary) plus the
 * registered-network country of every subscription we can see without
 * READ_PHONE_STATE (default/data/voice/sms ids + active list when the
 * platform allows it). All lookups are best-effort and fail soft.
 */
class AndroidTikTokRegionSignalsProvider(
    context: Context
) : TikTokRegionSignalsProvider {
    private val appContext = context.applicationContext

    override suspend fun signals(): TikTokRegionSignals = withContext(Dispatchers.IO) {
        val vpn = isVpnActive()
        val networks = networkCountries()
        // Through a VPN the trace would report the VPN exit country, which
        // must not decide the gate; the lane refuses VPNs anyway.
        val ip = if (vpn) null else ipCountry()
        TikTokRegionSignals(ipCountry = ip, networkCountries = networks, vpnActive = vpn)
    }

    private fun isVpnActive(): Boolean = runCatching {
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        val active = cm?.activeNetwork ?: return@runCatching false
        cm.getNetworkCapabilities(active)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }.getOrDefault(false)

    private fun networkCountries(): List<String> {
        val telephony = appContext.getSystemService(TelephonyManager::class.java)
            ?: return emptyList()
        val countries = linkedSetOf<String>()
        runCatching { telephony.networkCountryIso }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let(countries::add)
        val subscriptionIds = linkedSetOf<Int>()
        runCatching {
            subscriptionIds += SubscriptionManager.getDefaultDataSubscriptionId()
            subscriptionIds += SubscriptionManager.getDefaultSubscriptionId()
            subscriptionIds += SubscriptionManager.getDefaultVoiceSubscriptionId()
            subscriptionIds += SubscriptionManager.getDefaultSmsSubscriptionId()
        }
        runCatching {
            appContext.getSystemService(SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList
                ?.forEach { subscriptionIds += it.subscriptionId }
        }
        subscriptionIds
            .filter { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
            .forEach { subId ->
                runCatching {
                    telephony.createForSubscriptionId(subId).networkCountryIso
                }.getOrNull()?.takeIf { it.isNotBlank() }?.let(countries::add)
            }
        return countries.toList()
    }

    private fun ipCountry(): String? {
        cachedIpCountry()?.let { return it }
        repeat(2) { attempt ->
            val country = runCatching {
                val request = Request.Builder()
                    .url(TRACE_URL)
                    .header("User-Agent", TIKTOK_BROWSER_USER_AGENT)
                    .get()
                    .build()
                traceClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "IP trace HTTP ${response.code} (attempt $attempt)")
                        null
                    } else {
                        parseTraceCountry(response.body?.string().orEmpty())
                    }
                }
            }.onFailure { failure ->
                Log.w(TAG, "IP trace failed (attempt $attempt)", failure)
            }.getOrNull()
            if (country != null) {
                cacheIpCountry(country)
                return country
            }
        }
        return null
    }

    companion object {
        private const val TAG = "TikTokGate"
        private const val TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"
        private const val IP_CACHE_TTL_MS = 10 * 60 * 1000L

        private val traceClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()

        @Volatile
        private var cachedCountry: String? = null

        @Volatile
        private var cachedAtMs: Long = 0L

        private fun cachedIpCountry(): String? =
            cachedCountry?.takeIf {
                System.currentTimeMillis() - cachedAtMs < IP_CACHE_TTL_MS
            }

        private fun cacheIpCountry(country: String) {
            cachedCountry = country
            cachedAtMs = System.currentTimeMillis()
        }

        /** `loc=JP` line of the Cloudflare trace body; pure for tests. */
        internal fun parseTraceCountry(body: String): String? = body
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("loc=") }
            ?.removePrefix("loc=")
            ?.let(TikTokRegionDecision::normalize)
    }
}

/**
 * Direct-only reachability check. A bot-wall 403 still proves the host is
 * reachable (the old probe demanded 2xx with a Range header and no browser
 * UA, so TikTok's bot wall read as "unreachable" forever). Any HTTP
 * response below 500 counts; one retry on failure.
 */
class OkHttpTikTokDirectReachabilityProbe(
    context: Context
) : TikTokDirectReachabilityProbe {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    override suspend fun probe(): TikTokProbeOutcome = withContext(Dispatchers.IO) {
        val activeNetwork = connectivityManager?.activeNetwork
            ?: return@withContext TikTokProbeOutcome(false, "no active network")
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return@withContext TikTokProbeOutcome(false, "no network capabilities")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return@withContext TikTokProbeOutcome(
                false, "VPN active; TikTok lane needs a direct connection"
            )
        }
        var lastDetail: String? = null
        repeat(2) { attempt ->
            val outcome = runCatching {
                val request = Request.Builder()
                    .url("https://www.tiktok.com/")
                    .header("User-Agent", TIKTOK_BROWSER_USER_AGENT)
                    .header(
                        "Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                    )
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    TikTokProbeOutcome(
                        reachable = response.code < 500,
                        detail = "HTTP ${response.code}",
                        httpStatus = response.code
                    )
                }
            }.onFailure { failure ->
                Log.w(TAG, "Probe attempt $attempt failed", failure)
            }.getOrElse { failure ->
                TikTokProbeOutcome(false, failure.javaClass.simpleName)
            }
            if (outcome.reachable) return@withContext outcome
            lastDetail = outcome.detail
        }
        TikTokProbeOutcome(false, lastDetail)
    }

    private companion object {
        const val TAG = "TikTokGate"
    }
}
