package org.schabi.newpipe;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.ThreadLocalRandom;
import javax.net.ssl.SSLException;

/** Conservative retry policy. Server denials and non-idempotent operations are never retried. */
public final class NetworkRetryPolicy {
    public static final int MAX_RETRIES = 3;

    private NetworkRetryPolicy() {
    }

    public static boolean shouldRetry(final String method, final IOException failure,
                                      final int retriesAlreadyUsed) {
        if (failure == null || retriesAlreadyUsed >= MAX_RETRIES
                || Thread.currentThread().isInterrupted()) return false;
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) return false;

        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 12; depth++) {
            if (cause instanceof SSLException || cause instanceof ProtocolException
                    || cause instanceof InterruptedException) return false;
            if (cause instanceof SocketTimeoutException || cause instanceof UnknownHostException
                    || cause instanceof ConnectException || cause instanceof NoRouteToHostException
                    || cause instanceof SocketException) return true;
            if (cause instanceof InterruptedIOException) return false;
            cause = cause.getCause();
        }
        return false;
    }

    public static long retryDelayMs(final int retryNumber) {
        final int bounded = Math.max(1, Math.min(MAX_RETRIES, retryNumber));
        final long base = Math.min(2_000L, 250L << (bounded - 1));
        final long jitterBound = Math.max(1L, base / 4L);
        return base + ThreadLocalRandom.current().nextLong(jitterBound + 1L);
    }
}
