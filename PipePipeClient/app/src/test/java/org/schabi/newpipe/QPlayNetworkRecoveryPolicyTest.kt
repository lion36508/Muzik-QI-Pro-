package org.schabi.newpipe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QPlayNetworkRecoveryPolicyTest {
    @Test
    fun offlineOutageTriggersOneResetAfter15Seconds() {
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 14_999L, false
            )
        )
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 15_000L, false
            )
        )
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 300_000L, true
            )
        )
    }

    @Test
    fun limitedInternetAloneDoesNotEvictPoolsWithoutServerFailures() {
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.LIMITED, 15_000L, false, false
            )
        )
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.LIMITED, 15_000L, false, true
            )
        )
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.ONLINE, 15_000L, false, true
            )
        )
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.ONLINE, 300_000L, false
            )
        )
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.UNKNOWN, 300_000L, false
            )
        )
    }
}
