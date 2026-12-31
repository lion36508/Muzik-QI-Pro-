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

/**
 * Classifies a fetch failure from its message. Pure and unit-tested.
 *
 * Only explicit geo/block wording, HTTP 451, or a hard network refusal
 * (DNS failure, connection refused/reset) count as
 * unavailable-in-country: in a banned country that is how the block
 * shows up, and there is no pre-decided country rule to consult.
 *
 * A bare HTTP 403 is NOT proof of a country block: TikTok also answers
 * 403 for captcha/bot checks and login walls in countries where it
 * works fine (that misclassification hid the real Japan failure behind
 * "not available in this country"). Captcha/login/timeout/rate-limit
 * failures are therefore checked before the hard-network markers and
 * reported honestly as [TikTokLaneState.LOAD_FAILED], with [hint]
 * giving the specific reason for the status line.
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
        "your ip address is blocked",
        "ip address is blocked",
        "geo-restricted",
        "geo restricted",
        "geoblocked",
        "geo-blocked",
        "http error 451",
        "451 unavailable for legal reasons"
    )

    /** Specific non-country failures, in priority order, with status text. */
    private val loadFailedHints: List<Pair<List<String>, String>> = listOf(
        listOf(
            "captcha",
            "verify you are human",
            "verify you're human",
            "are you a robot",
            "bot detection"
        ) to "TikTok: blocked by a captcha check right now",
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
        ) to "TikTok: request refused (403) right now"
    )

    private val hardNetworkMarkers = listOf(
        "unknownhost",
        "unable to resolve host",
        "no address associated with hostname",
        "connection refused",
        "connection reset",
        "failed to connect"
    )

    fun classify(errorText: String?): TikTokLaneState {
        val text = errorText?.lowercase().orEmpty()
        if (text.isBlank()) return TikTokLaneState.LOAD_FAILED
        if (geoMarkers.any { it in text }) {
            return TikTokLaneState.UNAVAILABLE_IN_COUNTRY
        }
        if (loadFailedHints.any { (markers, _) -> markers.any { it in text } }) {
            return TikTokLaneState.LOAD_FAILED
        }
        return if (hardNetworkMarkers.any { it in text }) {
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
     * [TIKTOK_UNAVAILABLE_MESSAGE]; captcha/login/timeout/rate-limit/403
     * return their own text instead of a country claim.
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
