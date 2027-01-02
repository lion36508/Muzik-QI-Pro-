package org.schabi.newpipe

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QPlaySourceCircuitBreakerTest {
    @Before
    fun clear() {
        QPlaySourceCircuitBreaker.resetAll()
    }

    @Test
    fun ignoresLocalGateBusyAndCancellation() {
        assertFalse(QPlaySourceCircuitBreaker.shouldRecordFailure(QPlayGateBusyException("busy")))
        assertFalse(QPlaySourceCircuitBreaker.shouldRecordFailure(CancellationException("cancel")))
        assertFalse(
            QPlaySourceCircuitBreaker.shouldRecordFailure(
                IOException("No Internet-capable network is available.")
            )
        )
        assertTrue(QPlaySourceCircuitBreaker.shouldRecordFailure(IOException("HTTP 502")))

        repeat(5) {
            QPlaySourceCircuitBreaker.recordFailure(
                serviceId = 99,
                nowMs = 1_000L,
                failure = QPlayGateBusyException("busy")
            )
        }
        assertFalse(QPlaySourceCircuitBreaker.isOpen(99, nowMs = 1_000L))
    }

    @Test
    fun usesShortEscalatingCooldownAndResetAllClosesImmediately() {
        repeat(3) {
            QPlaySourceCircuitBreaker.recordFailure(
                serviceId = 77,
                nowMs = 1_000L,
                failure = IOException("timeout")
            )
        }
        assertTrue(QPlaySourceCircuitBreaker.isOpen(77, nowMs = 1_000L + 44_999L))
        assertFalse(QPlaySourceCircuitBreaker.isOpen(77, nowMs = 1_000L + 45_001L))

        // Second trip escalates to 90s.
        repeat(3) {
            QPlaySourceCircuitBreaker.recordFailure(
                serviceId = 77,
                nowMs = 100_000L,
                failure = IOException("timeout")
            )
        }
        assertTrue(QPlaySourceCircuitBreaker.isOpen(77, nowMs = 100_000L + 89_999L))
        assertFalse(QPlaySourceCircuitBreaker.isOpen(77, nowMs = 100_000L + 90_001L))

        QPlaySourceCircuitBreaker.resetAll()
        assertFalse(QPlaySourceCircuitBreaker.isOpen(77, nowMs = 100_000L))
    }
}
