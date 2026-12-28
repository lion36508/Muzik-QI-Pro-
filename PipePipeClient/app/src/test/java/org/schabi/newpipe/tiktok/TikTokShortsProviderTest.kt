package org.schabi.newpipe.tiktok

import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokShortsProviderTest {
    private val candidate = TikTokVideoCandidate(
        id = "fixture-1",
        canonicalUrl = "https://www.tiktok.com/@creator/video/fixture-1",
        title = "Test fixture",
        creator = "Creator",
        thumbnailUrl = null
    )

    @Test
    fun blockedRegionEmitsZeroItemsAndDoesNotFetchCandidates() = runBlocking {
        var sourceCalled = false
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                regionProvider = TikTokNetworkRegionProvider { "IN" },
                reachabilityProbe = TikTokDirectReachabilityProbe { true }
            ),
            candidateSource = TikTokCandidateSource {
                sourceCalled = true
                listOf(candidate)
            },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(Uri.parse("https://media.example.test/video.mp4"))
            }
        )

        assertTrue(provider.loadPlayableShorts().isEmpty())
        assertTrue(!sourceCalled)
    }

    @Test
    fun allowedRegionMergesOnlyActuallyResolvedHttpsItems() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                regionProvider = TikTokNetworkRegionProvider { "SG" },
                reachabilityProbe = TikTokDirectReachabilityProbe { true }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(
                    mediaUri = Uri.parse("https://media.example.test/video.mp4"),
                    requestHeaders = mapOf(
                        "User-Agent" to "QPlay-Test",
                        "X-Unsafe" to "discard"
                    )
                )
            }
        )

        val items = provider.loadPlayableShorts()

        assertEquals(1, items.size)
        assertEquals("fixture-1", items.single().id)
        assertEquals("https", items.single().mediaUri.scheme)
        assertEquals(mapOf("User-Agent" to "QPlay-Test"), items.single().requestHeaders)
    }

    @Test
    fun resolverFailureProducesZeroItems() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                regionProvider = TikTokNetworkRegionProvider { "JP" },
                reachabilityProbe = TikTokDirectReachabilityProbe { true }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver { null }
        )

        assertTrue(provider.loadPlayableShorts().isEmpty())
    }

    @Test
    fun insecureResolvedMediaUrlIsRejected() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                regionProvider = TikTokNetworkRegionProvider { "SG" },
                reachabilityProbe = TikTokDirectReachabilityProbe { true }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(Uri.parse("http://media.example.test/video.mp4"))
            }
        )

        assertTrue(provider.loadPlayableShorts().isEmpty())
    }
}
