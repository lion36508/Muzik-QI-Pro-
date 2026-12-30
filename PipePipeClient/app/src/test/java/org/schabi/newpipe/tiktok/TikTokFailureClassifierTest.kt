package org.schabi.newpipe.tiktok

import org.junit.Assert.assertEquals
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
    }

    @Test
    fun hardNetworkRefusalIsUnavailable() {
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                "Unable to download webpage: HTTP Error 403: Forbidden"
            )
        )
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify(
                "UnknownHostException Unable to resolve host www.tiktok.com"
            )
        )
        assertEquals(
            TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
            TikTokFailureClassifier.classify("HTTP Error 451: Unavailable")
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
            TikTokFailureClassifier.classify("creator feed timed out")
        )
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify(null as String?)
        )
        assertEquals(
            TikTokLaneState.LOAD_FAILED,
            TikTokFailureClassifier.classify("")
        )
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
}
