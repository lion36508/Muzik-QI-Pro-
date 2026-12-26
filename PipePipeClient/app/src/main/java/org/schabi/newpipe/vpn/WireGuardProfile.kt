package org.schabi.newpipe.vpn

/**
 * One user-supplied (bring-your-own) WireGuard profile.
 *
 * QPlay does not operate a VPN server and does not embed any free/third-party
 * server list (no VPN Gate or similar): a profile only exists because the
 * user imported their own WireGuard `.conf`. [privateKey] is a secret: it is
 * stored encrypted (see [VpnProfileRepository]), never logged, and never
 * shown in the UI after import.
 */
data class WireGuardProfile(
    val name: String = "My WireGuard server",
    val privateKey: String,
    /** Interface addresses in CIDR form, e.g. "10.0.0.2/32", "fd00::2/128". */
    val addresses: List<String>,
    /** DNS servers (IP literals) used inside the tunnel, so DNS cannot leak. */
    val dnsServers: List<String> = emptyList(),
    /** 1280 is the safe default on mobile networks (design doc). */
    val mtu: Int = DEFAULT_MTU,
    val peerPublicKey: String,
    val presharedKey: String? = null,
    /** "host:port" or "[ipv6]:port". */
    val endpoint: String,
    val allowedIps: List<String> = listOf("0.0.0.0/0", "::/0"),
    /** Seconds; 0 = off. Only enable (e.g. 25) when NAT requires it. */
    val persistentKeepalive: Int = 0
) {
    /** Safe to display/log: endpoint only, never any key material. */
    fun redactedSummary(): String = "$name ($endpoint)"

    companion object {
        const val DEFAULT_MTU = 1280
    }
}

/** When the tunnel should be on. Default state is OFF; once the user sets
 *  VPN up, the default mode is [DOWNLOAD_ONLY] (design doc section 3). */
enum class VpnMode {
    /** Only the settings toggle turns the tunnel on/off. */
    MANUAL,

    /** Auto-on for download/extraction, auto-off afterwards. Default mode. */
    DOWNLOAD_ONLY,

    /** On whenever QPlay is in use. */
    ALWAYS;

    companion object {
        val DEFAULT = DOWNLOAD_ONLY

        fun fromStored(value: String?): VpnMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

/** What happens if the tunnel drops mid-use. Default is fail-closed:
 *  traffic stops instead of silently leaking onto the direct connection. */
enum class TunnelDropBehavior {
    FAIL_CLOSED,
    FALL_BACK_DIRECT
}
