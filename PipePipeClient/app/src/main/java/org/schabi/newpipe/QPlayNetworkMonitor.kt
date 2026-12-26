package org.schabi.newpipe

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

enum class QPlayNetworkAvailability { UNKNOWN, OFFLINE, LIMITED, ONLINE }
enum class QPlayNetworkTransport { UNKNOWN, WIFI, CELLULAR, ETHERNET, OTHER }

data class QPlayNetworkState(
    val availability: QPlayNetworkAvailability = QPlayNetworkAvailability.UNKNOWN,
    val transport: QPlayNetworkTransport = QPlayNetworkTransport.UNKNOWN,
    val metered: Boolean = true,
    val downstreamKbps: Int = 0
) {
    val hasValidatedInternet: Boolean get() = availability == QPlayNetworkAvailability.ONLINE
    /** A limited network has an Internet capability even if Android has not validated it. */
    val hasInternetCapability: Boolean
        get() = availability == QPlayNetworkAvailability.ONLINE
            || availability == QPlayNetworkAvailability.LIMITED

    val maxConcurrentRequests: Int
        get() = when {
            !hasInternetCapability -> 0
            availability == QPlayNetworkAvailability.LIMITED -> 1
            downstreamKbps in 1..1_200 -> 1
            transport == QPlayNetworkTransport.CELLULAR -> 2
            transport == QPlayNetworkTransport.WIFI -> 3
            transport == QPlayNetworkTransport.ETHERNET -> 3
            metered -> 1
            else -> 2
        }
    val shortLabel: String
        get() = when (availability) {
            QPlayNetworkAvailability.UNKNOWN -> "Checking network"
            QPlayNetworkAvailability.OFFLINE -> "Offline"
            QPlayNetworkAvailability.LIMITED -> "Limited internet"
            QPlayNetworkAvailability.ONLINE -> when {
                downstreamKbps in 1..1_200 -> "Slow connection"
                metered -> "Mobile data"
                else -> "Online"
            }
        }
    val detailMessage: String
        get() = when (availability) {
            QPlayNetworkAvailability.UNKNOWN -> "QPlay is checking internet access."
            QPlayNetworkAvailability.OFFLINE -> "No network is available. Search and streaming will resume after reconnecting."
            QPlayNetworkAvailability.LIMITED -> "Android cannot fully validate this network. QPlay will still try one provider request at a time and recover if it fails."
            QPlayNetworkAvailability.ONLINE -> when {
                downstreamKbps in 1..1_200 -> "Your network reports a low link speed. QPlay is reducing parallel provider requests to keep playback responsive."
                metered -> "You are using a metered connection. Provider requests are kept conservative."
                else -> "Internet access is verified."
            }
        }
}

object QPlayNetworkMonitor {
    private const val TAG = "QPlayNetwork"
    private val mutableState = MutableStateFlow(QPlayNetworkState())
    val state: StateFlow<QPlayNetworkState> = mutableState.asStateFlow()
    @Volatile private var started = false
    @Volatile private var manager: ConnectivityManager? = null

    @JvmStatic
    @Synchronized
    fun start(context: Context) {
        if (started) return
        val connectivity = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        manager = connectivity
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                update(capabilities)
            }
            override fun onLost(network: Network) = refresh()
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connectivity.registerDefaultNetworkCallback(callback)
            } else {
                connectivity.registerNetworkCallback(
                    NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(), callback
                )
            }
            started = true
            refresh()
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Could not register the default network callback", failure)
            refresh()
        }
    }

    @JvmStatic
    fun refreshNow() {
        refresh()
    }

    private fun refresh() {
        val connectivity = manager ?: return
        try {
            val active = connectivity.activeNetwork
            val capabilities = active?.let { connectivity.getNetworkCapabilities(it) }
            if (capabilities == null) {
                mutableState.value = QPlayNetworkState(QPlayNetworkAvailability.OFFLINE)
            } else update(capabilities)
        } catch (failure: SecurityException) {
            Log.w(TAG, "Network state permission was unavailable", failure)
            mutableState.value = QPlayNetworkState()
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Could not refresh network state", failure)
            mutableState.value = QPlayNetworkState()
        }
    }

    private fun update(capabilities: NetworkCapabilities) {
        val connectivity = manager
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val availability = when {
            !hasInternet -> QPlayNetworkAvailability.OFFLINE
            validated -> QPlayNetworkAvailability.ONLINE
            else -> QPlayNetworkAvailability.LIMITED
        }
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> QPlayNetworkTransport.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> QPlayNetworkTransport.CELLULAR
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> QPlayNetworkTransport.ETHERNET
            else -> QPlayNetworkTransport.OTHER
        }
        val metered = runCatching { connectivity?.isActiveNetworkMetered ?: true }.getOrDefault(true)
        mutableState.value = QPlayNetworkState(
            availability, transport, metered,
            capabilities.linkDownstreamBandwidthKbps.coerceAtLeast(0)
        )
    }

    suspend fun awaitInternetCapability(timeoutMs: Long = 12_000L): Boolean {
        if (state.value.hasInternetCapability) return true
        return withTimeoutOrNull(timeoutMs) {
            state.first { it.hasInternetCapability }
            true
        } ?: false
    }
}
