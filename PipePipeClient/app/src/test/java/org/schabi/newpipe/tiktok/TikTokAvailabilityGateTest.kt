package org.schabi.newpipe.tiktok

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokAvailabilityGateTest {
    private fun gate(
        signals: TikTokRegionSignals,
        probe: TikTokProbeOutcome = TikTokProbeOutcome(true, "HTTP 200", 200)
    ) = TikTokAvailabilityGate(
        signalsProvider = TikTokRegionSignalsProvider { signals },
        reachabilityProbe = TikTokDirectReachabilityProbe { probe }
    )

    @Test
    fun japanIpPassesOnWifiWithNoSimRegistration() = runBlocking {
        // Tokyo WiFi, roaming off: no network country at all.
        val result = gate(TikTokRegionSignals(ipCountry = "JP")).evaluate()
        assertTrue(result.isAvailable)
        assertEquals("JP", result.countryCode)
        assertEquals(TikTokAvailability.Reason.AVAILABLE, result.reason)
    }

    @Test
    fun singaporeIpPasses() = runBlocking {
        val result = gate(TikTokRegionSignals(ipCountry = "sg")).evaluate()
        assertTrue(result.isAvailable)
        assertEquals("SG", result.countryCode)
    }

    @Test
    fun indiaIpBlocksEvenWithJapaneseNetwork() = runBlocking {
        var probeCalled = false
        val gate = TikTokAvailabilityGate(
            signalsProvider = TikTokRegionSignalsProvider {
                TikTokRegionSignals(ipCountry = "IN", networkCountries = listOf("JP"))
            },
            reachabilityProbe = TikTokDirectReachabilityProbe {
                probeCalled = true
                TikTokProbeOutcome(true)
            }
        )
        val result = gate.evaluate()
        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_BLOCKED, result.reason)
        assertFalse(probeCalled)
    }

    @Test
    fun indiaNetworkBlocksEvenWithJapaneseIp() = runBlocking {
        val result = gate(
            TikTokRegionSignals(ipCountry = "JP", networkCountries = listOf("IN"))
        ).evaluate()
        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_BLOCKED, result.reason)
    }

    @Test
    fun unknownRegionFailsClosed() = runBlocking {
        val result = gate(TikTokRegionSignals()).evaluate()
        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_UNKNOWN, result.reason)
    }

    @Test
    fun networkFallbackPassesWhenIpUnknown() = runBlocking {
        // Dual SIM: one registered in JP, one elsewhere.
        val result = gate(
            TikTokRegionSignals(networkCountries = listOf("US", "JP"))
        ).evaluate()
        assertTrue(result.isAvailable)
        assertEquals("JP", result.countryCode)
    }

    @Test
    fun unsupportedIpFailsClosedDespiteJapaneseNetwork() = runBlocking {
        // IP is primary when known.
        val result = gate(
            TikTokRegionSignals(ipCountry = "US", networkCountries = listOf("JP"))
        ).evaluate()
        assertFalse(result.isAvailable)
        assertEquals(TikTokAvailability.Reason.REGION_NOT_SUPPORTED, result.reason)
    }

    @Test
    fun vpnRefusesWithSurfacedReason() = runBlocking {
        val result = gate(
            TikTokRegionSignals(networkCountries = listOf("JP"), vpnActive = true)
        ).evaluate()
        assertFalse(result.isAvailable)
        assertEquals(
            TikTokAvailability.Reason.DIRECT_NETWORK_UNAVAILABLE, result.reason
        )
        assertTrue(result.statusText().contains("VPN"))
    }

    @Test
    fun botWall403StillCountsAsReachable() = runBlocking {
        val result = gate(
            TikTokRegionSignals(ipCountry = "JP"),
            probe = TikTokProbeOutcome(true, "HTTP 403", 403)
        ).evaluate()
        assertTrue(result.isAvailable)
    }

    @Test
    fun unreachableProbeFailsWithDetail() = runBlocking {
        val result = gate(
            TikTokRegionSignals(ipCountry = "JP"),
            probe = TikTokProbeOutcome(false, "HTTP 503", 503)
        ).evaluate()
        assertFalse(result.isAvailable)
        assertEquals(
            TikTokAvailability.Reason.DIRECT_HOST_UNREACHABLE, result.reason
        )
        assertTrue(result.statusText().contains("503"))
    }

    @Test
    fun pureDecisionCases() {
        assertNull(
            TikTokRegionDecision.decide(TikTokRegionSignals(ipCountry = "JP"))
                .blockingReason
        )
        assertEquals(
            TikTokAvailability.Reason.REGION_BLOCKED,
            TikTokRegionDecision.decide(TikTokRegionSignals(ipCountry = "IN"))
                .blockingReason
        )
        assertEquals(
            TikTokAvailability.Reason.REGION_UNKNOWN,
            TikTokRegionDecision.decide(TikTokRegionSignals()).blockingReason
        )
        assertEquals(
            "JP",
            AndroidTikTokRegionSignalsProvider.parseTraceCountry(
                "fl=1\nloc=JP\ntls=TLSv1.3\n"
            )
        )
        assertNull(AndroidTikTokRegionSignalsProvider.parseTraceCountry("fl=1\n"))
    }
}
