package org.schabi.newpipe.tiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokFailureClassifierTest {

    @Test
    fun geoBlockWordingIsUnavailable() {
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                "ERROR: This video is not available in your country"
            )
        )
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify("Your IP address is blocked")
        )
        assertEquals(
            TIKTOK_UNAVAILABLE_MESSAGE,
            TikTokFailureClassifier.hint(
                "ERROR: This video is not available in your country"
            )
        )
    }

    @Test
    fun http451IsUnavailable() {
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                "HTTP Error 451: Unavailable For Legal Reasons"
            )
        )
    }

    @Test
    fun hardNetworkRefusalIsUnavailable() {
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                "UnknownHostException Unable to resolve host www.tiktok.com"
            )
        )
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify("Connection refused")
        )
    }

    /**
     * Regression: a bare 403 (captcha/bot check in a country where
     * TikTok works, e.g. Japan) must not be reported as a country
     * block. Only geo wording or 451 may claim that.
     */
    @Test
    fun bare403IsLoadFailedNotUnavailable() {
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify(
                "Unable to download webpage: HTTP Error 403: Forbidden"
            )
        )
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify("HTTP Error 403: Forbidden")
        )
        assertTrue(
            TikTokFailureClassifier.hint("HTTP Error 403: Forbidden")
                ?.contains("403") == true
        )
    }

    @Test
    fun captchaLoginTimeoutAndRateLimitAreLoadFailedWithHints() {
        val cases = mapOf(
            "ERROR: captcha challenge, verify you are human" to "captcha",
            "ERROR: Login required, use --cookies" to "login",
            "creator feed timed out after 10000ms" to "timed out",
            "resolve timed out after 9000ms" to "timed out",
            "HTTP Error 429: Too Many Requests" to "rate-limited"
        )
        for ((error, hintWord) in cases) {
            assertEquals(
                error,
                TikTokLaneState.LOAD_FAILED,
                TikTokFailureClassifier.classify(error)
            )
            assertTrue(
                error,
                TikTokFailureClassifier.hint(error)?.contains(hintWord) == true
            )
        }
    }

    /** Captcha wording wins over a generic download/403 prefix. */
    @Test
    fun captchaBeatsGenericDownloadFailure() {
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify(
                "Unable to download webpage: HTTP Error 403: Forbidden (captcha)"
            )
        )
    }

    @Test
    fun unrelatedErrorsAreLoadFailed() {
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify("extractor exploded")
        )
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify(null as String?)
        )
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify("")
        )
        assertNull(TikTokFailureClassifier.hint("extractor exploded"))
    }

    @Test
    fun fetchExceptionStateWins() {
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                TikTokFetchException(
                    TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
                    TIKTOK_UNAVAILABLE_MESSAGE
                )
            )
        )
    }

    @Test
    fun bareIdBuildsCanonicalUrl() {
        assertEquals(
            "https://www.tiktok.com/@nasa/video/7300000000000000001",
            TikTokCanonicalUrl.fromCreatorAndId("nasa", "7300000000000000001")
        )
        assertEquals(
            "https://www.tiktok.com/@nasa/video/abc-123",
            TikTokCanonicalUrl.fromCreatorAndId("@nasa", " abc-123 ")
        )
    }

    @Test
    fun malformedCreatorOrIdBuildsNothing() {
        assertNull(TikTokCanonicalUrl.fromCreatorAndId("na/sa", "123"))
        assertNull(TikTokCanonicalUrl.fromCreatorAndId("nasa", "12/34"))
        assertNull(TikTokCanonicalUrl.fromCreatorAndId("", "123"))
        assertNull(TikTokCanonicalUrl.fromCreatorAndId("nasa", ""))
        assertNull(TikTokCanonicalUrl.fromCreatorAndId("na sa", "123"))
    }
}
