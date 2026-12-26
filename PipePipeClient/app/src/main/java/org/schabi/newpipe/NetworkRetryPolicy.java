package org.schabi.newpipe;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ThreadLocalRandom;
import java.security.cert.CertificateException;
import javax.net.ssl.SSLException;

/** Conservative retry policy. Server denials and non-idempotent operations are never retried. */
public final class NetworkRetryPolicy {
    public static final int MAX_RETRIES = 4;

    /** Status-code retries are capped lower than transport retries: the server did answer. */
    public static final int MAX_STATUS_RETRIES = 2;

    private NetworkRetryPolicy() {
    }

    public static boolean shouldRetry(final String method, final IOException failure,
                                      final int retriesAlreadyUsed) {
        if (failure == null || retriesAlreadyUsed >= MAX_RETRIES
                || Thread.currentThread().isInterrupted()) return false;
        // Extractor POSTs are read-only API queries (Innertube etc.), so a
        // transport failure is safe to retry; other methods are not.
        if (!isIdempotentMethod(method) && !"POST".equalsIgnoreCase(method)) return false;

        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 12; depth++) {
            // Never retry TLS/certificate failures (retrying cannot fix a bad cert
            // and must not train users to ignore it) or protocol errors.
            if (cause instanceof SSLException || cause instanceof CertificateException
                    || cause instanceof ProtocolException
                    || cause instanceof InterruptedException) return false;
            if (cause instanceof SocketTimeoutException || cause instanceof UnknownHostException
                    || cause instanceof ConnectException || cause instanceof NoRouteToHostException
                    || cause instanceof SocketException) return true;
            if (cause instanceof InterruptedIOException) return false;
            cause = cause.getCause();
        }
        return false;
    }

    /**
     * Whether an HTTP status is worth one more attempt. Only transient gateway/server
     * statuses (502/503/504) on idempotent GET/HEAD requests qualify, at most
     * {@link #MAX_STATUS_RETRIES} times. 400/401/403/404/410 and 429 are never
     * retried here (gone/forbidden will not heal by asking again): they are
     * denials/rate limits, and hammering them makes the block worse.
     */
    public static boolean shouldRetryStatus(final String method, final int statusCode,
                                            final int retriesAlreadyUsed) {
        if (retriesAlreadyUsed >= MAX_STATUS_RETRIES
                || Thread.currentThread().isInterrupted()) return false;
        if (!isIdempotentMethod(method)) return false;
        return statusCode == 502 || statusCode == 503 || statusCode == 504;
    }

    private static boolean isIdempotentMethod(final String method) {
        return "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
    }

    /** Backoff before retries: 300ms, 800ms, 2s, 4s, plus up to 25% jitter. */
    public static long retryDelayMs(final int retryNumber) {
        final int bounded = Math.max(1, Math.min(MAX_RETRIES, retryNumber));
        final long base = bounded == 1 ? 300L : bounded == 2 ? 800L : bounded == 3 ? 2000L : 4000L;
        // Jitter keeps requests that failed together (e.g. one DNS outage) from
        // retrying in lockstep and re-creating the spike.
        return base + ThreadLocalRandom.current().nextLong(base / 4L + 1L);
    }

    /**
     * Longest server-requested wait honoured from a {@code Retry-After} header. A server
     * asking for longer than this is still not retried inside the request deadline (the
     * caller stops instead); the cap only bounds how long a host stays in cooldown.
     */
    public static final long MAX_RETRY_AFTER_MS = 15L * 60L * 1_000L;

    /**
     * Parses a {@code Retry-After} header (delta-seconds or HTTP-date) into a wait in
     * milliseconds, capped at {@link #MAX_RETRY_AFTER_MS}.
     *
     * @return the wait, 0 for a date already past, or -1 when absent/unparseable
     */
    public static long parseRetryAfterMs(final String headerValue, final long nowEpochMs) {
        if (headerValue == null) return -1L;
        final String value = headerValue.trim();
        if (value.isEmpty()) return -1L;
        try {
            final long seconds = Long.parseLong(value);
            if (seconds < 0L) return -1L;
            if (seconds >= MAX_RETRY_AFTER_MS / 1_000L) return MAX_RETRY_AFTER_MS;
            return seconds * 1_000L;
        } catch (final NumberFormatException notDeltaSeconds) {
            // Fall through to the HTTP-date form.
        }
        try {
            final SimpleDateFormat format =
                    new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("GMT"));
            format.setLenient(false);
            final Date date = format.parse(value);
            if (date == null) return -1L;
            return Math.max(0L, Math.min(MAX_RETRY_AFTER_MS, date.getTime() - nowEpochMs));
        } catch (final ParseException notHttpDate) {
            return -1L;
        }
    }

    /** Longest wait a status retry may sleep for; a longer server wait means stop. */
    public static final long MAX_STATUS_RETRY_WAIT_MS = 5_000L;

    /**
     * Delay before a 502/503/504 status retry: the normal backoff, but never sooner than
     * the server's {@code Retry-After} when it sent one. Only the already-failed path
     * pays this.
     *
     * @return the delay, or -1 when {@code Retry-After} asks for a wait longer than
     *         {@link #MAX_STATUS_RETRY_WAIT_MS}: then the caller must stop and deliver
     *         the response instead of sleeping or retrying early
     */
    public static long statusRetryDelayMs(final int retryNumber, final String retryAfterHeader,
                                          final long nowEpochMs) {
        final long retryAfterMs = parseRetryAfterMs(retryAfterHeader, nowEpochMs);
        if (retryAfterMs > MAX_STATUS_RETRY_WAIT_MS) return -1L;
        return Math.max(retryDelayMs(retryNumber), retryAfterMs);
    }

    /**
     * Cooldown for a plain HTTP 429 (no solvable challenge): the server's
     * {@code Retry-After} when sent (always honoured), otherwise an escalating
     * 10s/20s/40s/60s, capped at 60s, so the user is not blocked for minutes.
     */
    public static long rateLimitCooldownMs(final String retryAfterHeader,
                                           final long nowEpochMs,
                                           final int consecutiveRateLimits) {
        final long retryAfterMs = parseRetryAfterMs(retryAfterHeader, nowEpochMs);
        if (retryAfterMs >= 0L) return Math.max(1_000L, retryAfterMs);
        final int bounded = Math.max(1, Math.min(5, consecutiveRateLimits));
        return Math.min(60_000L, 10_000L << (bounded - 1));
    }
}
