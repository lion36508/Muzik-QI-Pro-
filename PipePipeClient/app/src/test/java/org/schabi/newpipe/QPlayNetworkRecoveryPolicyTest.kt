package org.schabi.newpipe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QPlayNetworkRecoveryPolicyTest {
    @Test
    fun offlineOutageTriggersOneResetAfter150Seconds() {
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 149_999L, false
            )
        )
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 150_000L, false
            )
        )
        assertFalse(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.OFFLINE, 300_000L, true
            )
        )
    }

    @Test
    fun limitedInternetAndServerFailuresAlsoTriggerRecovery() {
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.LIMITED, 150_000L, false
            )
        )
        assertTrue(
            QPlayNetworkRecoveryPolicy.shouldReset(
                QPlayNetworkAvailability.ONLINE, 150_000L, false, true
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
