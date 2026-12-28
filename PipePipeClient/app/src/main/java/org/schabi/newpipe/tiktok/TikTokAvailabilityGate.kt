package org.schabi.newpipe.tiktok

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * A fail-closed availability gate for the optional TikTok integration.
 *
 * Only Singapore and Japan are enabled. India is explicitly blocked, and every
 * unknown or unsupported country is unavailable. The region signal comes from
 * the currently registered mobile network, not the device locale (which is
 * user-editable and is not a reliable country signal).
 *
 * No app-managed VPN or proxy is used. If Android reports that the active
 * network is a VPN, the direct reachability probe refuses to run.
 */
data class TikTokAvailability(
    val isAvailable: Boolean,
    val countryCode: String?,
    val reason: Reason
) {
    enum class Reason {
        AVAILABLE,
        REGION_UNKNOWN,
        REGION_BLOCKED,
        REGION_NOT_SUPPORTED,
        DIRECT_NETWORK_UNAVAILABLE,
        DIRECT_HOST_UNREACHABLE
    }
}

fun interface TikTokNetworkRegionProvider {
    fun currentNetworkCountryIso(): String?
}

fun interface TikTokDirectReachabilityProbe {
    suspend fun isDirectlyReachable(): Boolean
}

class TikTokAvailabilityGate(
    private val regionProvider: TikTokNetworkRegionProvider,
    private val reachabilityProbe: TikTokDirectReachabilityProbe,
    private val allowedRegions: Set<String> = setOf("SG", "JP"),
    private val blockedRegions: Set<String> = setOf("IN")
) {
    suspend fun evaluate(): TikTokAvailability {
        val country = regionProvider.currentNetworkCountryIso()
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: return unavailable(null, TikTokAvailability.Reason.REGION_UNKNOWN)

        if (country in blockedRegions) {
            return unavailable(country, TikTokAvailability.Reason.REGION_BLOCKED)
        }
        if (country !in allowedRegions) {
            return unavailable(country, TikTokAvailability.Reason.REGION_NOT_SUPPORTED)
        }

        val reachable = runCatching {
            reachabilityProbe.isDirectlyReachable()
        }.getOrDefault(false)

        return if (reachable) {
            TikTokAvailability(
                isAvailable = true,
                countryCode = country,
                reason = TikTokAvailability.Reason.AVAILABLE
            )
        } else {
            unavailable(country, TikTokAvailability.Reason.DIRECT_HOST_UNREACHABLE)
        }
    }

    private fun unavailable(
        country: String?,
        reason: TikTokAvailability.Reason
    ) = TikTokAvailability(
        isAvailable = false,
        countryCode = country,
        reason = reason
    )
}

/** Uses the registered network operator's country code; no location permission. */
class AndroidTikTokNetworkRegionProvider(
    context: Context
) : TikTokNetworkRegionProvider {
    private val telephonyManager =
        context.applicationContext.getSystemService(TelephonyManager::class.java)

    override fun currentNetworkCountryIso(): String? =
        telephonyManager?.networkCountryIso?.takeIf { it.isNotBlank() }
}

/**
 * Lightweight, direct-only host check. This deliberately does not decide that
 * a video is playable; TikTokShortsProvider requires a real HTTPS media URI
 * from the separately injected resolver before it can emit any item.
 */
class OkHttpTikTokDirectReachabilityProbe(
    context: Context
) : TikTokDirectReachabilityProbe {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()

    override suspend fun isDirectlyReachable(): Boolean = withContext(Dispatchers.IO) {
        val activeNetwork = connectivityManager?.activeNetwork ?: return@withContext false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return@withContext false

        // Do not run the check over an Android VPN transport.
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return@withContext false
        }

        val request = Request.Builder()
            .url("https://www.tiktok.com/")
            .header("Range", "bytes=0-0")
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        }.getOrDefault(false)
    }
}
