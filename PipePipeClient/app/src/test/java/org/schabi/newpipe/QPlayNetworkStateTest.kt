package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QPlayNetworkStateTest {
    @Test
    fun offlineNetworksAreBlockedAndLimitedNetworksStayConservative() {
        val offline = QPlayNetworkState(
            availability = QPlayNetworkAvailability.OFFLINE
        )
        val limited = QPlayNetworkState(
            availability = QPlayNetworkAvailability.LIMITED,
            transport = QPlayNetworkTransport.WIFI,
            metered = false,
            downstreamKbps = 30_000
        )

        assertEquals(0, offline.maxConcurrentRequests)
        assertEquals(1, limited.maxConcurrentRequests)
        assertFalse(offline.hasValidatedInternet)
        assertFalse(limited.hasValidatedInternet)
        assertTrue(limited.hasInternetCapability)
    }

    @Test
    fun slowLinksAreLimitedToOneMetadataRequest() {
        val slowWifi = QPlayNetworkState(
            availability = QPlayNetworkAvailability.ONLINE,
            transport = QPlayNetworkTransport.WIFI,
            metered = false,
            downstreamKbps = 800
        )

        assertEquals(1, slowWifi.maxConcurrentRequests)
        assertEquals("Slow connection", slowWifi.shortLabel)
    }

    @Test
    fun cellularRequestsStayConservative() {
        val mobile = QPlayNetworkState(
            availability = QPlayNetworkAvailability.ONLINE,
            transport = QPlayNetworkTransport.CELLULAR,
            metered = true,
            downstreamKbps = 12_000
        )

        assertEquals(2, mobile.maxConcurrentRequests)
        assertEquals("Mobile data", mobile.shortLabel)
        assertTrue(mobile.hasValidatedInternet)
    }

    @Test
    fun validatedWifiCanUseThreeConcurrentMetadataRequests() {
        val wifi = QPlayNetworkState(
            availability = QPlayNetworkAvailability.ONLINE,
            transport = QPlayNetworkTransport.WIFI,
            metered = false,
            downstreamKbps = 50_000
        )

        assertEquals(3, wifi.maxConcurrentRequests)
        assertEquals("Online", wifi.shortLabel)
    }
}
