package org.schabi.newpipe.tiktok

/**
 * Outcome of directly trying to fetch TikTok.
 *
 * There is deliberately NO country detection here: no SIM country, no IP
 * region lookup, no allowlist/blocklist. The app simply tries. If TikTok
 * answers, videos show. If the network/server refuses (e.g. TikTok is
 * banned where the phone is), the failure is classified after the fact
 * and the UI can say the videos are not available in this country.
 */
enum class TikTokLaneState {
    /** Fetch worked and playable videos were produced. */
    AVAILABLE,

    /** Server/network refused: banned or blocked where the phone is. */
    UNAVAILABLE_IN_COUNTRY,

    /** Fetch reached TikTok but returned nothing usable right now. */
    EMPTY,

    /** Something else failed (extractor, resolve, unexpected error). */
    LOAD_FAILED
}

const val TIKTOK_UNAVAILABLE_MESSAGE =
    "TikTok videos are not available in this country."

/** Thrown by a candidate source when every direct fetch was refused. */
class TikTokFetchException(
    val state: TikTokLaneState,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Builds a canonical TikTok video URL from a creator handle and a bare
 * video id, for flat-playlist entries that carry an id but no usable
 * webpage_url/original_url/url. Pure and unit-tested; returns null for
 * anything that is not a plain handle/id pair, so a malformed entry is
 * dropped instead of producing a guessed URL.
 */
internal object TikTokCanonicalUrl {
    private val CREATOR = Regex("[A-Za-z0-9._-]+")
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]+")

    fun fromCreatorAndId(creator: String, id: String): String? {
        val cleanCreator = creator.trim().removePrefix("@")
        val cleanId = id.trim()
        if (!CREATOR.matches(cleanCreator) || !VIDEO_ID.matches(cleanId)) {
            return null
        }
        return "https://www.tiktok.com/@$cleanCreator/video/$cleanId"
    }
}

/** Pure URL helpers for TikTok video/short links and HTTPS thumbnail URLs. */
object TikTokUrlMatcher {
    private val SHORT_HOSTS = setOf("vm.tiktok.com", "vt.tiktok.com")
    private val FULL_HOSTS = setOf("tiktok.com", "www.tiktok.com", "m.tiktok.com")
    private val VIDEO_PATH = Regex(
        """/(?:@[A-Za-z0-9._-]+/video/[A-Za-z0-9_-]+|v/[A-Za-z0-9_-]+|t/[A-Za-z0-9_-]+)"""
    )

    fun isTikTokVideoUrl(rawUrl: String?): Boolean = normalizeVideoUrl(rawUrl) != null

    fun normalizeVideoUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) ->
                "https://" + trimmed.substring("http://".length)
            else -> trimmed
        }
        val uri = runCatching { java.net.URI(normalized) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path.orEmpty()
        return when {
            host in SHORT_HOSTS && path.length > 1 -> uri.toString()
            host in FULL_HOSTS && VIDEO_PATH.containsMatchIn(path) -> uri.toString()
            else -> null
        }
    }

    fun normalizeThumbnailUrl(rawUrl: String?): String? {
        val url = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("http://", ignoreCase = true) ->
                "https://" + url.substring("http://".length)
            else -> url
        }.takeIf {
            it.startsWith("https://", ignoreCase = true)
        }
    }

    fun isHlsUrl(rawUrl: String?): Boolean {
        val lower = rawUrl?.lowercase().orEmpty()
        return ".m3u8" in lower || "format=hls" in lower || "/hls/" in lower
    }
}

/**
 * Classifies a fetch failure from its message. Pure and unit-tested.
 *
 * ONLY explicit geo wording or HTTP 451 counts as
 * unavailable-in-country — i.e. the server itself said the content
 * is not available where this connection appears to be. That is the
 * only evidence that justifies the "not available in this country"
 * message.
 *
 * Everything else is [TikTokLaneState.LOAD_FAILED] with an honest
 * [hint], in particular on a VPN in a country where TikTok is NOT
 * banned (e.g. a Switzerland VPN exit):
 * - "your IP address is blocked" means TikTok refused that (often
 *   datacenter/VPN) address, not the country — another VPN server
 *   may work, so it must never be reported as a country block.
 * - DNS failure / connection refused/reset / failed-to-connect are
 *   just as likely a VPN tunnel/DNS hiccup or a reset aimed at the
 *   VPN range as a national ban.
 * - A bare HTTP 403 is captcha/bot/login in countries where TikTok
 *   works fine (that misclassification hid the real Japan failure).
 */
object TikTokFailureClassifier {
    private val geoMarkers = listOf(
        "not available in your country",
        "not available in this country",
        "unavailable in your country",
        "unavailable in this country",
        "not available in your region",
        "unavailable in your region",
        "blocked in your country",
        "blocked in your region",
        // NOTE: "your ip address is blocked" is deliberately NOT a
        // geo marker — see the class doc (VPN/datacenter IP refusal).
        "geo-restricted",
        "geo restricted",
        "geoblocked",
        "geo-blocked",
        "http error 451",
        "451 unavailable for legal reasons"
    )

    /** Specific non-country failures, in priority order, with status text. */
    private val loadFailedHints: List<Pair<List<String>, String>> = listOf(
        // TikTok refused this connection's address (typical for a
        // VPN/datacenter exit IP, e.g. Switzerland): not a country
        // ban, and a different VPN server may well work.
        listOf(
            "your ip address is blocked",
            "ip address is blocked",
            "ip is blocked",
            "blocked ip"
        ) to "TikTok: this network/VPN address was refused, " +
            "try another VPN server",
        listOf(
            "captcha",
            "verify you are human",
            "verify you're human",
            "are you a robot",
            "bot detection",
            "cloudflare",
            "cf-mitigated",
            "cf-ray",
            "turnstile",
            "just a moment",
            "challenge-platform"
        ) to "TikTok: blocked by a Cloudflare/captcha check right now",
        listOf(
            "login required",
            "log in",
            "sign in",
            "cookies are needed",
            "use --cookies",
            "age-restricted",
            "age restricted"
        ) to "TikTok: asking for login right now",
        listOf(
            "timed out",
            "timeout",
            "deadline exceeded"
        ) to "TikTok: timed out, please try again",
        listOf(
            "http error 429",
            "429 too many",
            "too many requests",
            "rate limit",
            "rate-limit",
            "rate limited"
        ) to "TikTok: rate-limited right now, please try again later",
        listOf(
            "http error 403",
            "403 forbidden",
            "forbidden"
        ) to "TikTok: request refused (403) right now",
        // DNS/connect failures: on a VPN these are tunnel/DNS
        // hiccups at least as often as any national block, so they
        // are a plain load failure — never a country claim.
        listOf(
            "unknownhost",
            "unable to resolve host",
            "no address associated with hostname",
            "connection refused",
            "connection reset",
            "failed to connect",
            "network is unreachable",
            "name or service not known",
            "temporary failure in name resolution"
        ) to "TikTok: network connection failed, " +
            "check the connection/VPN and try again"
    )

    fun classify(errorText: String?): TikTokLaneState {
        val text = errorText?.lowercase().orEmpty()
        if (text.isBlank()) return TikTokLaneState.LOAD_FAILED
        // The unavailable-in-country claim requires the server's own
        // explicit geo wording / 451; nothing else qualifies.
        return if (geoMarkers.any { it in text }) {
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY
        } else {
            TikTokLaneState.LOAD_FAILED
        }
    }

    fun classify(failure: Throwable): TikTokLaneState {
        if (failure is TikTokFetchException) return failure.state
        return classify(errorTextOf(failure))
    }

    /**
     * Honest, specific status text for a failure, or null when the
     * caller should fall back to its generic message. Geo blocks return
     * [TIKTOK_UNAVAILABLE_MESSAGE]; IP/VPN refusal, captcha, login,
     * timeout, rate-limit, 403 and network failures return their own
     * text instead of a country claim.
     */
    fun hint(errorText: String?): String? {
        val text = errorText?.lowercase().orEmpty()
        if (text.isBlank()) return null
        if (geoMarkers.any { it in text }) return TIKTOK_UNAVAILABLE_MESSAGE
        return loadFailedHints
            .firstOrNull { (markers, _) -> markers.any { it in text } }
            ?.second
    }

    fun hint(failure: Throwable): String? = hint(errorTextOf(failure))

    /** Flattened "ClassName message" chain, for classification/logging. */
    fun errorTextOf(failure: Throwable): String =
        generateSequence(failure) { it.cause }
            .joinToString(" ") {
                "${it.javaClass.simpleName} ${it.message.orEmpty()}"
            }
}
