package org.schabi.newpipe;

import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NetworkRetryPolicyTest {
    @Test public void retriesTransientGetAndHeadFailures() {
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new UnknownHostException("dns"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("HEAD", new ConnectException("reset"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new SocketTimeoutException("timeout"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new SocketException("connection reset"), 1));
    }
    @Test public void retriesPostTransportFailuresButNotPut() {
        assertTrue(NetworkRetryPolicy.shouldRetry("POST", new SocketTimeoutException(), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("PUT", new ConnectException(), 0));
    }
    @Test public void neverRetriesTlsProtocolOrCancellationFailures() {
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new SSLException("tls"), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new ProtocolException("protocol"), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new InterruptedIOException("cancelled"), 0));
    }
    @Test public void capsRetriesAndIgnoresOtherFailures() {
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new UnknownHostException("dns"), 4));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new IOException("application failure"), 0));
    }
    @Test public void retryDelayIsBoundedAndPositive() {
        for (int attempt = 1; attempt <= NetworkRetryPolicy.MAX_RETRIES; attempt++) {
            long delay = NetworkRetryPolicy.retryDelayMs(attempt);
            assertTrue(delay >= 250L);
            assertTrue(delay <= 5_000L);
        }
    }
    @Test public void neverRetriesRateLimitOrForbiddenStatus() {
        assertFalse(NetworkRetryPolicy.shouldRetryStatus("GET", 429, 0));
        assertFalse(NetworkRetryPolicy.shouldRetryStatus("GET", 403, 0));
        assertTrue(NetworkRetryPolicy.shouldRetryStatus("GET", 503, 0));
        assertFalse(NetworkRetryPolicy.shouldRetryStatus("POST", 503, 0));
        assertFalse(NetworkRetryPolicy.shouldRetryStatus("GET", 503, 2));
    }
    @Test public void parsesRetryAfterDeltaSecondsAndCapsIt() {
        assertEquals(2_000L, NetworkRetryPolicy.parseRetryAfterMs("2", 0L));
        assertEquals(0L, NetworkRetryPolicy.parseRetryAfterMs("0", 0L));
        assertEquals(NetworkRetryPolicy.MAX_RETRY_AFTER_MS,
                NetworkRetryPolicy.parseRetryAfterMs("999999999", 0L));
        assertEquals(-1L, NetworkRetryPolicy.parseRetryAfterMs(null, 0L));
        assertEquals(-1L, NetworkRetryPolicy.parseRetryAfterMs("soon", 0L));
        assertEquals(-1L, NetworkRetryPolicy.parseRetryAfterMs("-5", 0L));
    }
    @Test public void parsesRetryAfterHttpDate() {
        // Wed, 21 Oct 2015 07:28:00 GMT == 1445412480000 epoch ms.
        assertEquals(60_000L, NetworkRetryPolicy.parseRetryAfterMs(
                "Wed, 21 Oct 2015 07:29:00 GMT", 1_445_412_480_000L));
        assertEquals(0L, NetworkRetryPolicy.parseRetryAfterMs(
                "Wed, 21 Oct 2015 07:27:00 GMT", 1_445_412_480_000L));
    }
    @Test public void statusRetryHonoursRetryAfterButStopsOnLongWait() {
        assertEquals(3_000L, NetworkRetryPolicy.statusRetryDelayMs(1, "3", 0L));
        assertEquals(-1L, NetworkRetryPolicy.statusRetryDelayMs(1, "60", 0L));
        long noHeader = NetworkRetryPolicy.statusRetryDelayMs(1, null, 0L);
        assertTrue(noHeader >= 500L && noHeader <= 625L);
    }
    @Test public void rateLimitCooldownEscalatesAndHonoursRetryAfter() {
        assertEquals(10_000L, NetworkRetryPolicy.rateLimitCooldownMs(null, 0L, 1));
        assertEquals(20_000L, NetworkRetryPolicy.rateLimitCooldownMs(null, 0L, 2));
        assertEquals(40_000L, NetworkRetryPolicy.rateLimitCooldownMs(null, 0L, 3));
        assertEquals(60_000L, NetworkRetryPolicy.rateLimitCooldownMs(null, 0L, 9));
        assertEquals(5_000L, NetworkRetryPolicy.rateLimitCooldownMs("5", 0L, 3));
        assertEquals(1_000L, NetworkRetryPolicy.rateLimitCooldownMs("0", 0L, 1));
    }
}
