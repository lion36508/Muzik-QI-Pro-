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
        assertEquals(2, limited.maxConcurrentRequests)
        assertFalse(offline.hasValidatedInternet)
        assertFalse(limited.hasValidatedInternet)
        assertTrue(limited.hasInternetCapability)
    }

    @Test
    fun slowLinksAreLimitedToTwoMetadataRequests() {
        val slowWifi = QPlayNetworkState(
            availability = QPlayNetworkAvailability.ONLINE,
            transport = QPlayNetworkTransport.WIFI,
            metered = false,
            downstreamKbps = 800
        )

        assertEquals(2, slowWifi.maxConcurrentRequests)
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

        assertEquals(3, mobile.maxConcurrentRequests)
        assertEquals("Mobile data", mobile.shortLabel)
        assertTrue(mobile.hasValidatedInternet)
    }

    @Test
    fun validatedWifiCanUseFourConcurrentMetadataRequests() {
        val wifi = QPlayNetworkState(
            availability = QPlayNetworkAvailability.ONLINE,
            transport = QPlayNetworkTransport.WIFI,
            metered = false,
            downstreamKbps = 50_000
        )

        assertEquals(4, wifi.maxConcurrentRequests)
        assertEquals("Online", wifi.shortLabel)
    }
}
