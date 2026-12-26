package org.schabi.newpipe.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat

/**
 * App-only (split-tunnel) VPN service: only QPlay's own traffic enters the
 * tunnel via [Builder.addAllowedApplication]; every other app on the phone
 * keeps its direct connection.
 *
 * HONEST STUB: no WireGuard native backend is bundled in this build
 * (see [QPlayVpnManager.BACKEND_BUNDLED]), so [startTunnel] validates the
 * imported profile and builds the interface configuration, then reports
 * Failed instead of establishing a TUN interface that nothing would drain
 * (that would black-hole QPlay's traffic and fake a "Connected" state).
 * When wireguard-android's GoBackend is added, the marked branch below is
 * where establish() + the backend handshake belong; a health check
 * (DNS + one small HTTPS request) must pass before Connected is reported.
 */
class QPlayVpnService : VpnService() {

    private var tunnelInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel(userInitiated = true)
            else -> startTunnel()
        }
        return START_NOT_STICKY
    }

    /** System revoked VPN permission (another VPN took over, or the user
     *  turned QPlay's VPN off in Android Settings). */
    override fun onRevoke() {
        QPlayVpnManager.onTunnelFailed(
            "VPN permission was revoked (another VPN may have taken over). " +
                "QPlay is back on a direct connection."
        )
        stopTunnel(userInitiated = false)
        super.onRevoke()
    }

    override fun onDestroy() {
        closeInterface()
        QPlayVpnManager.onTunnelStopped()
        super.onDestroy()
    }

    private fun startTunnel() {
        val profile = VpnProfileRepository(this).loadProfile()
        if (profile == null) {
            QPlayVpnManager.onTunnelFailed("No WireGuard profile imported.")
            stopSelf()
            return
        }

        // Build (but do not yet establish) the interface configuration so a
        // malformed profile fails here with a clear reason.
        val builder = try {
            buildBuilder(profile)
        } catch (failure: Exception) {
            QPlayVpnManager.onTunnelFailed(
                "Invalid WireGuard profile: ${failure.message ?: "unknown error"}"
            )
            stopSelf()
            return
        }

        if (!QPlayVpnManager.BACKEND_BUNDLED) {
            QPlayVpnManager.onTunnelFailed(QPlayVpnManager.BACKEND_NOT_BUNDLED_MESSAGE)
            stopSelf()
            return
        }

        // ---- Backend branch (unreachable until BACKEND_BUNDLED) ----
        // TODO(backend): hand `builder` + profile to wireguard-android
        // GoBackend, protect() its sockets, run the health check, and only
        // then report Connected. The establish() below is the shape of it.
        val established = builder.establish()
        if (established == null) {
            QPlayVpnManager.onTunnelFailed("Android refused to establish the VPN interface.")
            stopSelf()
            return
        }
        tunnelInterface = established
        startForegroundNotification(profile)
        QPlayVpnManager.onTunnelConnected(profile.redactedSummary())
    }

    private fun buildBuilder(profile: WireGuardProfile): Builder {
        val builder = Builder()
            .setSession("QPlay VPN")
            .setMtu(profile.mtu)
        // App-only tunnel: only QPlay itself is routed into the VPN.
        try {
            builder.addAllowedApplication(packageName)
        } catch (failure: PackageManager.NameNotFoundException) {
            throw IllegalStateException("QPlay package not found for split tunnel", failure)
        }
        profile.addresses.forEach { cidr ->
            val (address, prefix) = splitCidr(cidr)
            builder.addAddress(address, prefix)
        }
        // DNS inside the tunnel, otherwise QPlay's domains leak to the ISP.
        profile.dnsServers.forEach { builder.addDnsServer(it) }
        var hasIpv6Route = false
        profile.allowedIps.forEach { cidr ->
            val (address, prefix) = splitCidr(cidr)
            if (address.contains(':')) hasIpv6Route = true
            builder.addRoute(address, prefix)
        }
        if (!hasIpv6Route) {
            // IPv6 leak guard: capture IPv6 into the tunnel even when the
            // profile only lists IPv4 routes (black-holed if the server has
            // no IPv6 — still safer than leaking around the tunnel).
            builder.addRoute("::", 0)
        }
        return builder
    }

    private fun splitCidr(cidr: String): Pair<String, Int> {
        val parts = cidr.split('/')
        require(parts.size == 2) { "Bad CIDR: $cidr" }
        val prefix = parts[1].toIntOrNull()
            ?: throw IllegalArgumentException("Bad CIDR prefix: $cidr")
        return parts[0] to prefix
    }

    private fun stopTunnel(userInitiated: Boolean) {
        closeInterface()
        if (userInitiated) QPlayVpnManager.onTunnelStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun closeInterface() {
        try {
            tunnelInterface?.close()
        } catch (ignored: Exception) {
            // Already closed by the system; nothing to recover.
        }
        tunnelInterface = null
    }

    // ---- foreground notification (required while a tunnel runs) ----

    private fun startForegroundNotification(profile: WireGuardProfile) {
        val notification = buildNotification(profile)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(profile: WireGuardProfile): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "QPlay VPN",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shown while the QPlay VPN tunnel is running"
                }
            )
        }

        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, QPlayVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            PendingIntent.getActivity(
                this, 1, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("QPlay VPN is on")
            .setContentText("Only QPlay traffic goes via ${profile.endpoint}")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Turn off", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "org.schabi.newpipe.vpn.action.START"
        const val ACTION_STOP = "org.schabi.newpipe.vpn.action.STOP"
        private const val CHANNEL_ID = "qplay_vpn"
        private const val NOTIFICATION_ID = 4711
    }
}
