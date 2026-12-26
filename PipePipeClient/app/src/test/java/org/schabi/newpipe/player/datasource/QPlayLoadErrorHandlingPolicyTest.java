package org.schabi.newpipe.player.datasource;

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

public class QPlayLoadErrorHandlingPolicyTest {
    @Test public void retriesOnlyTransientHttpCodes() {
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(408));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(425));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(500));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(503));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(400));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(401));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(403));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(404));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(410));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableHttpStatusCode(429));
    }

    @Test public void retriesTransientTransportErrors() {
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new SocketTimeoutException("timeout")));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new UnknownHostException("dns")));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new ConnectException("reset")));
        assertTrue(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new IOException("wrapped", new SocketException("reset"))));
    }

    @Test public void rejectsTlsProtocolAndCancellationErrors() {
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new SSLException("tls")));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new ProtocolException("protocol")));
        assertFalse(QPlayLoadErrorHandlingPolicy.isRetryableTransportFailure(
                new InterruptedIOException("cancelled")));
    }
}
