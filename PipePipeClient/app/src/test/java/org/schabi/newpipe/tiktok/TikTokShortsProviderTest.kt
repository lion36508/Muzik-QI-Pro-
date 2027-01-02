package org.schabi.newpipe.tiktok

import java.net.URI
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun candidates(count: Int): List<TikTokVideoCandidate> =
        (1..count).map { index ->
            candidate.copy(
                id = "fixture-$index",
                canonicalUrl = "https://www.tiktok.com/@creator/video/fixture-$index"
            )
        }

    private fun successResolver() = TikTokStreamResolver {
        TikTokResolvedStream(URI("https://media.example.test/video.mp4"))
    }

    /**
     * Regression (loading forever): a candidate source that never
     * answers must produce a terminal timeout status at the candidate
     * phase cap, not sit on "loading…".
     */
    @Test
    fun stuckCandidateSourceHitsDeadlineWithTimeoutStatus() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource {
                delay(60_000)
                listOf(candidate)
            },
            streamResolver = successResolver(),
            overallDeadlineMs = 2_000,
            candidatePhaseMs = 300
        )

        val statuses = mutableListOf<String>()
        val startedAt = System.currentTimeMillis()
        val result = provider.loadPlayableShorts(onStatus = { statuses += it })
        val elapsedMs = System.currentTimeMillis() - startedAt

        assertEquals(TikTokLaneState.LOAD_FAILED, result.state)
        assertTrue(result.items.isEmpty())
        assertTrue(result.statusText.contains("timed out"))
        assertEquals(result.statusText, statuses.last())
        assertFalse(statuses.last().contains("loading"))
        assertTrue("elapsed ${elapsedMs}ms", elapsedMs < 5_000)
    }

    /** A stuck resolve is abandoned at its cap and classified timeout. */
    @Test
    fun stuckResolveHitsDeadlineWithTimeoutStatus() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                delay(60_000)
                TikTokResolvedStream(URI("https://media.example.test/video.mp4"))
            },
            overallDeadlineMs = 2_000,
            candidatePhaseMs = 1_000,
            resolveTimeoutMs = 300
        )

        val startedAt = System.currentTimeMillis()
        val result = provider.loadPlayableShorts()
        val elapsedMs = System.currentTimeMillis() - startedAt

        assertEquals(TikTokLaneState.LOAD_FAILED, result.state)
        assertTrue(result.items.isEmpty())
        assertTrue(result.statusText.contains("timed out"))
        assertTrue("elapsed ${elapsedMs}ms", elapsedMs < 5_000)
    }

    /**
     * Every batch updates the status, including failed ones, and the
     * terminal status carries the classified reason (captcha), not a
     * country claim and not a stuck "resolving…".
     */
    @Test
    fun failedBatchesUpdateStatusAndClassifyCaptcha() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { candidates(8) },
            streamResolver = TikTokStreamResolver {
                throw RuntimeException(
                    "ERROR: Unable to download webpage: HTTP Error 403: " +
                        "Forbidden, captcha challenge"
                )
            }
        )

        val statuses = mutableListOf<String>()
        val result = provider.loadPlayableShorts(onStatus = { statuses += it })

        assertEquals(TikTokLaneState.LOAD_FAILED, result.state)
        assertTrue(result.items.isEmpty())
        assertTrue(statuses.any { it.contains("resolving") })
        assertTrue(statuses.any { it.contains("some videos failed") })
        assertTrue(result.statusText.contains("captcha"))
        assertEquals(result.statusText, statuses.last())
    }

    /** Resolve errors are classified, not swallowed: all-geo is unavailable. */
    @Test
    fun geoResolveFailuresAreUnavailable() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { candidates(4) },
            streamResolver = TikTokStreamResolver {
                throw RuntimeException(
                    "ERROR: This video is not available in your country"
                )
            }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.UNAVAILABLE_IN_COUNTRY, result.state)
        assertEquals(TIKTOK_UNAVAILABLE_MESSAGE, result.statusText)
        assertTrue(result.items.isEmpty())
    }

    /**
     * Returns after the first successful batch instead of resolving
     * the whole candidate list before reporting anything.
     */
    @Test
    fun returnsAfterFirstSuccessfulBatch() = runBlocking {
        var resolveCalls = 0
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { candidates(12) },
            streamResolver = TikTokStreamResolver {
                resolveCalls++
                TikTokResolvedStream(URI("https://media.example.test/video.mp4"))
            }
        )

        val batches = mutableListOf<List<TikTokPlayableShort>>()
        val result = provider.loadPlayableShorts(onBatch = { batches += it })

        assertEquals(TikTokLaneState.AVAILABLE, result.state)
        assertEquals(4, result.items.size)
        assertEquals(4, batches.flatten().size)
        assertEquals(4, resolveCalls)
        assertEquals("TikTok: 4 videos", result.statusText)
    }

    /** A partially failed first batch tops up from the next batch. */
    @Test
    fun partialBatchTopsUpWithinDeadline() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { candidates(8) },
            streamResolver = TikTokStreamResolver { toResolve ->
                if (toResolve.id == "fixture-1" || toResolve.id == "fixture-2") {
                    null
                } else {
                    TikTokResolvedStream(
                        URI("https://media.example.test/video.mp4")
                    )
                }
            }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.AVAILABLE, result.state)
        assertEquals(6, result.items.size)
        assertEquals("TikTok: 6 videos", result.statusText)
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

    @Test
    fun hlsFlagOriginHeaderAndMetadataArePropagated() = runBlocking {
        val provider = TikTokShortsProvider(
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(
                    mediaUri = URI("https://cdn.example.test/video/master.m3u8"),
                    requestHeaders = mapOf(
                        "Origin" to "https://www.tiktok.com",
                        "Referer" to "https://www.tiktok.com/",
                        "X-Drop" to "nope"
                    ),
                    isHls = true,
                    title = "Updated Title",
                    creator = "UpdatedCreator",
                    thumbnailUrl = "//p16.tiktokcdn.com/cover.jpg",
                    durationSeconds = 42
                )
            }
        )

        val result = provider.loadPlayableShorts()
        assertEquals(TikTokLaneState.AVAILABLE, result.state)
        val item = result.items.single()
        assertTrue(item.isHls)
        assertEquals("Updated Title", item.title)
        assertEquals("UpdatedCreator", item.creator)
        assertEquals("https://p16.tiktokcdn.com/cover.jpg", item.thumbnailUrl)
        assertEquals(42, item.durationSeconds)
        assertEquals(
            mapOf(
                "Origin" to "https://www.tiktok.com",
                "Referer" to "https://www.tiktok.com/"
            ),
            item.requestHeaders
        )
    }
}
