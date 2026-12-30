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
 * Classifies a fetch failure from its message. Pure and unit-tested.
 *
 * Explicit geo/block wording and hard network refusals (DNS failure,
 * connection refused/reset, HTTP 403/451 from TikTok) count as
 * unavailable-in-country: in a banned country that is exactly how the
 * block shows up, and there is no pre-decided country rule to consult.
 */
object TikTokFailureClassifier {
    private val unavailableMarkers = listOf(
        "not available in your country",
        "not available in this country",
        "unavailable in your country",
        "unavailable in this country",
        "not available in your region",
        "blocked in your country",
        "blocked in your region",
        "your ip address is blocked",
        "ip address is blocked",
        "geo-restricted",
        "geo restricted",
        "geoblocked",
        "geo-blocked",
        "http error 403",
        "http error 451",
        "403 forbidden",
        "451 unavailable",
        "unknownhost",
        "unable to resolve host",
        "no address associated with hostname",
        "connection refused",
        "connection reset",
        "failed to connect",
        "unable to download webpage",
        "unable to download api page"
    )

    fun classify(errorText: String?): TikTokLaneState {
        val text = errorText?.lowercase().orEmpty()
        if (text.isBlank()) return TikTokLaneState.LOAD_FAILED
        return if (unavailableMarkers.any { it in text }) {
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY
        } else {
            TikTokLaneState.LOAD_FAILED
        }
    }

    fun classify(failure: Throwable): TikTokLaneState {
        if (failure is TikTokFetchException) return failure.state
        val chain = generateSequence(failure) { it.cause }
            .joinToString(" ") {
                "${it.javaClass.simpleName} ${it.message.orEmpty()}"
            }
        return classify(chain)
    }
}
