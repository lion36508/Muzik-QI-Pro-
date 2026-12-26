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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NetworkRetryPolicyTest {
    @Test public void retriesTransientGetAndHeadFailures() {
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new UnknownHostException("dns"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("HEAD", new ConnectException("reset"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new SocketTimeoutException("timeout"), 0));
        assertTrue(NetworkRetryPolicy.shouldRetry("GET", new SocketException("connection reset"), 1));
    }
    @Test public void neverRetriesMutatingRequests() {
        assertFalse(NetworkRetryPolicy.shouldRetry("POST", new SocketTimeoutException(), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("PUT", new ConnectException(), 0));
    }
    @Test public void neverRetriesTlsProtocolOrCancellationFailures() {
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new SSLException("tls"), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new ProtocolException("protocol"), 0));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new InterruptedIOException("cancelled"), 0));
    }
    @Test public void capsRetriesAndIgnoresOtherFailures() {
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new UnknownHostException("dns"), 3));
        assertFalse(NetworkRetryPolicy.shouldRetry("GET", new IOException("application failure"), 0));
    }
    @Test public void retryDelayIsBoundedAndPositive() {
        for (int attempt = 1; attempt <= NetworkRetryPolicy.MAX_RETRIES; attempt++) {
            long delay = NetworkRetryPolicy.retryDelayMs(attempt);
            assertTrue(delay >= 250L);
            assertTrue(delay <= 3_000L);
        }
    }
}
