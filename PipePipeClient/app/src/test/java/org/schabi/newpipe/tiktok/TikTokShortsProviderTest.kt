package org.schabi.newpipe.tiktok

import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No country gate: the lane always tries directly. Success shows videos;
 * a refused fetch (banned/blocked country) is reported as
 * UNAVAILABLE_IN_COUNTRY with zero items, so the Shorts mix simply fills
 * from the platforms that work.
 */
class TikTokShortsProviderTest {
    private val candidate = TikTokVideoCandidate(
        id = "fixture-1",
        canonicalUrl = "https://www.tiktok.com/@creator/video/fixture-1",
        title = "Test fixture",
        creator = "Creator",
        thumbnailUrl = null
    )

    @Test
    fun directTryEmitsOnlyActuallyResolvedHttpsItems() = runBlocking {
        var sourceCalled = false
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource {
                sourceCalled = true
                listOf(candidate)
            },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(
                    mediaUri = URI("https://media.example.test/video.mp4"),
                    requestHeaders = mapOf(
                        "User-Agent" to "QPlay-Test",
                        "X-Unsafe" to "discard"
                    )
                )
            }
        )

        val batches = mutableListOf<List<TikTokPlayableShort>>()
        val result = provider.loadPlayableShorts(onBatch = { batches += it })

        assertTrue(sourceCalled)
        assertEquals(TikTokLaneState.AVAILABLE, result.state)
        assertEquals(1, batches.flatten().size)
        assertEquals("TikTok: 1 videos", result.statusText)
        assertEquals(1, result.items.size)
        assertEquals("fixture-1", result.items.single().id)
        assertEquals("https", result.items.single().mediaUri.scheme)
        assertEquals(
            mapOf("User-Agent" to "QPlay-Test"),
            result.items.single().requestHeaders
        )
    }

    @Test
    fun bannedCountryFetchRefusalIsUnavailableWithZeroItems() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource {
                throw TikTokFetchException(
                    TikTokLaneState.UNAVAILABLE_IN_COUNTRY,
                    TIKTOK_UNAVAILABLE_MESSAGE
                )
            },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(URI("https://media.example.test/video.mp4"))
            }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.UNAVAILABLE_IN_COUNTRY, result.state)
        assertEquals(TIKTOK_UNAVAILABLE_MESSAGE, result.statusText)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun rawGeoBlockErrorIsClassifiedUnavailable() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource {
                throw RuntimeException(
                    "ERROR: This video is not available in your country"
                )
            },
            streamResolver = TikTokStreamResolver { null }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.UNAVAILABLE_IN_COUNTRY, result.state)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun genericFetchFailureIsLoadFailedNotUnavailable() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource {
                throw RuntimeException("extractor exploded")
            },
            streamResolver = TikTokStreamResolver { null }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.LOAD_FAILED, result.state)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun emptyFetchIsEmptyState() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { emptyList() },
            streamResolver = TikTokStreamResolver { null }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.EMPTY, result.state)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun resolverFailureProducesZeroItems() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver { null }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.LOAD_FAILED, result.state)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun insecureResolvedMediaUrlIsRejected() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(URI("http://media.example.test/video.mp4"))
            }
        )

        assertTrue(provider.loadPlayableShorts().items.isEmpty())
    }
}
