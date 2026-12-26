package org.schabi.newpipe.vpn

/**
 * Parser/validator for a standard WireGuard `.conf` (wg-quick) file:
 *
 * ```
 * [Interface]
 * PrivateKey = ...
 * Address = 10.0.0.2/32
 * DNS = 1.1.1.1
 * MTU = 1280
 *
 * [Peer]
 * PublicKey = ...
 * PresharedKey = ...        (optional)
 * Endpoint = host:51820
 * AllowedIPs = 0.0.0.0/0, ::/0
 * PersistentKeepalive = 25  (optional)
 * ```
 *
 * Invalid input yields a readable error, never a crash. Script hooks
 * (PreUp/PostUp/PreDown/PostDown) are rejected outright: importing a config
 * must never become a way to run commands. Only one [Peer] is supported for
 * now; a second peer is an explicit error, not silently dropped.
 */
object ConfigParser {

    /** WireGuard keys are 32 bytes, base64-encoded: 43 chars + '=' padding. */
    private val KEY_REGEX = Regex("^[A-Za-z0-9+/]{43}=$")
    private val IPV4_REGEX = Regex(
        "^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}" +
            "(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])$"
    )
    private val HOST_REGEX = Regex("^[A-Za-z0-9._-]+$")

    private val SCRIPT_KEYS = setOf("preup", "postup", "predown", "postdown")
    // Known wg-quick keys that are meaningless on Android; accepted + ignored.
    private val IGNORED_KEYS = setOf("saveconfig", "table", "fwmark", "listenport")

    fun parse(text: String, name: String = "My WireGuard server"): Result<WireGuardProfile> {
        val errors = mutableListOf<String>()
        var section: String? = null
        var peerCount = 0
        val iface = mutableMapOf<String, String>()
        val peer = mutableMapOf<String, String>()

        text.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) return@forEachIndexed
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                if (section == "peer") peerCount++
                if (section != "interface" && section != "peer") {
                    errors += "Line ${index + 1}: unknown section [$section]"
                }
                return@forEachIndexed
            }
            val eq = line.indexOf('=')
            if (eq <= 0) {
                errors += "Line ${index + 1}: expected Key = Value"
                return@forEachIndexed
            }
            val key = line.substring(0, eq).trim().lowercase()
            // Values (keys, endpoints) never contain '#' or ';' comments here.
            val value = line.substring(eq + 1).trim()
            if (key in SCRIPT_KEYS) {
                errors += "Line ${index + 1}: script hooks ($key) are not allowed in QPlay"
                return@forEachIndexed
            }
            when (section) {
                "interface" -> iface[key] = value
                "peer" -> peer[key] = value
                else -> errors += "Line ${index + 1}: entry outside [Interface]/[Peer]"
            }
        }

        if (peerCount == 0) errors += "Missing [Peer] section"
        if (peerCount > 1) errors += "Only one [Peer] is supported for now (found $peerCount)"

        val privateKey = iface["privatekey"].orEmpty()
        if (!KEY_REGEX.matches(privateKey)) {
            errors += "[Interface] PrivateKey is missing or not a valid WireGuard key"
        }
        val addresses = splitList(iface["address"])
        if (addresses.isEmpty()) errors += "[Interface] Address is required (e.g. 10.0.0.2/32)"
        addresses.forEach { if (!isValidCidr(it)) errors += "Invalid Address CIDR: $it" }

        val dnsServers = splitList(iface["dns"])
        dnsServers.forEach { if (!isIpLiteral(it)) errors += "DNS must be an IP address: $it" }

        val mtu = iface["mtu"]?.toIntOrNull() ?: WireGuardProfile.DEFAULT_MTU
        if (iface.containsKey("mtu") && (mtu !in 576..9000)) {
            errors += "MTU must be between 576 and 9000"
        }

        val publicKey = peer["publickey"].orEmpty()
        if (!KEY_REGEX.matches(publicKey)) {
            errors += "[Peer] PublicKey is missing or not a valid WireGuard key"
        }
        val presharedKey = peer["presharedkey"]?.takeIf { it.isNotEmpty() }
        if (presharedKey != null && !KEY_REGEX.matches(presharedKey)) {
            errors += "[Peer] PresharedKey is not a valid WireGuard key"
        }

        val endpoint = peer["endpoint"].orEmpty()
        if (!isValidEndpoint(endpoint)) {
            errors += "[Peer] Endpoint must be host:port (e.g. vpn.example.com:51820)"
        }

        val allowedIps = splitList(peer["allowedips"])
            .ifEmpty { listOf("0.0.0.0/0", "::/0") }
        allowedIps.forEach { if (!isValidCidr(it)) errors += "Invalid AllowedIPs CIDR: $it" }

        val keepalive = peer["persistentkeepalive"]?.toIntOrNull() ?: 0
        if (peer.containsKey("persistentkeepalive") && keepalive !in 0..65535) {
            errors += "PersistentKeepalive must be between 0 and 65535"
        }

        (iface.keys + peer.keys)
            .filter { it !in KNOWN_KEYS && it !in IGNORED_KEYS }
            .forEach { errors += "Unknown setting: $it" }

        if (errors.isNotEmpty()) {
            return Result.failure(IllegalArgumentException(errors.joinToString("\n")))
        }
        return Result.success(
            WireGuardProfile(
                name = name,
                privateKey = privateKey,
                addresses = addresses,
                dnsServers = dnsServers,
                mtu = mtu,
                peerPublicKey = publicKey,
                presharedKey = presharedKey,
                endpoint = endpoint,
                allowedIps = allowedIps,
                persistentKeepalive = keepalive
            )
        )
    }

    /** Serializes back to `.conf` text. Contains the private key: for the
     *  future tunnel backend only, never for display or sharing. */
    fun toConf(profile: WireGuardProfile): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = ${profile.privateKey}")
        appendLine("Address = ${profile.addresses.joinToString(", ")}")
        if (profile.dnsServers.isNotEmpty()) {
            appendLine("DNS = ${profile.dnsServers.joinToString(", ")}")
        }
        appendLine("MTU = ${profile.mtu}")
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = ${profile.peerPublicKey}")
        profile.presharedKey?.let { appendLine("PresharedKey = $it") }
        appendLine("Endpoint = ${profile.endpoint}")
        appendLine("AllowedIPs = ${profile.allowedIps.joinToString(", ")}")
        if (profile.persistentKeepalive > 0) {
            appendLine("PersistentKeepalive = ${profile.persistentKeepalive}")
        }
    }

    private val KNOWN_KEYS = setOf(
        "privatekey", "address", "dns", "mtu",
        "publickey", "presharedkey", "endpoint", "allowedips", "persistentkeepalive"
    )

    private fun splitList(value: String?): List<String> =
        value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    fun isIpLiteral(value: String): Boolean =
        IPV4_REGEX.matches(value) || isIpv6Literal(value)

    /** Conservative IPv6 check: hex groups and colons, at least one colon. */
    fun isIpv6Literal(value: String): Boolean {
        if (!value.contains(':') || value.count { it == ':' } > 7) return false
        if (value.contains(":::")) return false
        return value.split(':').all { group ->
            group.isEmpty() || (group.length <= 4 && group.all { it in "0123456789abcdefABCDEF" })
        }
    }

    fun isValidCidr(value: String): Boolean {
        val parts = value.split('/')
        if (parts.size != 2) return false
        val prefix = parts[1].toIntOrNull() ?: return false
        return when {
            IPV4_REGEX.matches(parts[0]) -> prefix in 0..32
            isIpv6Literal(parts[0]) -> prefix in 0..128
            else -> false
        }
    }

    fun isValidEndpoint(value: String): Boolean {
        val host: String
        val portText: String
        if (value.startsWith("[")) {
            val close = value.indexOf(']')
            if (close < 0 || close + 1 >= value.length || value[close + 1] != ':') return false
            host = value.substring(1, close)
            portText = value.substring(close + 2)
            if (!isIpv6Literal(host)) return false
        } else {
            val colon = value.lastIndexOf(':')
            if (colon <= 0) return false
            host = value.substring(0, colon)
            portText = value.substring(colon + 1)
            if (!IPV4_REGEX.matches(host) && !HOST_REGEX.matches(host)) return false
        }
        val port = portText.toIntOrNull() ?: return false
        return port in 1..65535
    }
}
