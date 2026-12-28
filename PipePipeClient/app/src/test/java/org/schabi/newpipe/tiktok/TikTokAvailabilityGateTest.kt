package org.schabi.newpipe.tiktok

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokAvailabilityGateTest {
    @Test
    fun indiaIsBlockedBeforeAnyNetworkProbe() = runBlocking {
        var probeCalled = false
        val gate = TikTokAvailabilityGate(
            regionProvider = TikTokNetworkRegionProvider { "IN" },
            reachabilityProbe = TikTokDirectReachabilityProbe {
                probeCalled = true
                true
            }
        )

        val result = gate.evaluate()

        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_BLOCKED, result.reason)
        assertFalse(probeCalled)
    }

    @Test
    fun unknownRegionFailsClosed() = runBlocking {
        val gate = TikTokAvailabilityGate(
            regionProvider = TikTokNetworkRegionProvider { null },
            reachabilityProbe = TikTokDirectReachabilityProbe { true }
        )

        val result = gate.evaluate()

        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_UNKNOWN, result.reason)
    }

    @Test
    fun unsupportedRegionFailsClosed() = runBlocking {
        val gate = TikTokAvailabilityGate(
            regionProvider = TikTokNetworkRegionProvider { "US" },
            reachabilityProbe = TikTokDirectReachabilityProbe { true }
        )

        val result = gate.evaluate()

        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_NOT_SUPPORTED, result.reason)
    }

    @Test
    fun singaporeRequiresSuccessfulDirectReachability() = runBlocking {
        val gate = TikTokAvailabilityGate(
            regionProvider = TikTokNetworkRegionProvider { "sg" },
            reachabilityProbe = TikTokDirectReachabilityProbe { true }
        )

        val result = gate.evaluate()

        assertTrue(result.isAvailable)
        assertEquals("SG", result.countryCode)
        assertEquals(TikTokAvailability.Reason.AVAILABLE, result.reason)
    }

    @Test
    fun japanIsUnavailableWhenDirectReachabilityFails() = runBlocking {
        val gate = TikTokAvailabilityGate(
            regionProvider = TikTokNetworkRegionProvider { "JP" },
            reachabilityProbe = TikTokDirectReachabilityProbe { false }
        )

        val result = gate.evaluate()

        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.DIRECT_HOST_UNREACHABLE, result.reason)
    }
}
