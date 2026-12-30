package org.schabi.newpipe.tiktok

import java.net.URI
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
                signalsProvider = TikTokRegionSignalsProvider {
                    TikTokRegionSignals(ipCountry = "IN")
                },
                reachabilityProbe = TikTokDirectReachabilityProbe {
                    TikTokProbeOutcome(true)
                }
            ),
            candidateSource = TikTokCandidateSource {
                sourceCalled = true
                listOf(candidate)
            },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(URI("https://media.example.test/video.mp4"))
            }
        )

        assertTrue(provider.loadPlayableShorts().items.isEmpty())
        assertTrue(!sourceCalled)
    }

    @Test
    fun allowedRegionEmitsOnlyActuallyResolvedHttpsItems() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                signalsProvider = TikTokRegionSignalsProvider {
                    TikTokRegionSignals(ipCountry = "SG")
                },
                reachabilityProbe = TikTokDirectReachabilityProbe {
                    TikTokProbeOutcome(true)
                }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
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
        val items = result.items
        assertEquals(1, batches.flatten().size)
        assertEquals("TikTok: 1 videos", result.statusText)

        assertEquals(1, items.size)
        assertEquals("fixture-1", items.single().id)
        assertEquals("https", items.single().mediaUri.scheme)
        assertEquals(mapOf("User-Agent" to "QPlay-Test"), items.single().requestHeaders)
    }

    @Test
    fun resolverFailureProducesZeroItems() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                signalsProvider = TikTokRegionSignalsProvider {
                    TikTokRegionSignals(ipCountry = "JP")
                },
                reachabilityProbe = TikTokDirectReachabilityProbe {
                    TikTokProbeOutcome(true)
                }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver { null }
        )

        assertTrue(provider.loadPlayableShorts().items.isEmpty())
    }

    @Test
    fun insecureResolvedMediaUrlIsRejected() = runBlocking {
        val provider = TikTokShortsProvider(
            availabilityGate = TikTokAvailabilityGate(
                signalsProvider = TikTokRegionSignalsProvider {
                    TikTokRegionSignals(ipCountry = "SG")
                },
                reachabilityProbe = TikTokDirectReachabilityProbe {
                    TikTokProbeOutcome(true)
                }
            ),
            candidateSource = TikTokCandidateSource { listOf(candidate) },
            streamResolver = TikTokStreamResolver {
                TikTokResolvedStream(URI("http://media.example.test/video.mp4"))
            }
        )

        assertTrue(provider.loadPlayableShorts().items.isEmpty())
    }
}
