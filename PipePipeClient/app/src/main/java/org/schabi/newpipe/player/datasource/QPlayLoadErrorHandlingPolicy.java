package org.schabi.newpipe.player.datasource;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ParserException;
import com.google.android.exoplayer2.upstream.DefaultLoadErrorHandlingPolicy;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.google.android.exoplayer2.upstream.LoadErrorHandlingPolicy;
import org.schabi.newpipe.QPlayNetworkRecovery;

import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

/**
 * Bounded media-load recovery for the existing ExoPlayer pipeline.
 * Transient transport and 408/425/5xx errors use ExoPlayer's exponential backoff.
 * Provider throttling/anti-bot, authentication, missing-media and parse errors are not retried.
 */
public final class QPlayLoadErrorHandlingPolicy extends DefaultLoadErrorHandlingPolicy {
    private static final int MAX_MEDIA_LOAD_RETRIES = 3;

    public QPlayLoadErrorHandlingPolicy() {
        super(MAX_MEDIA_LOAD_RETRIES);
    }

    @Override
    public long getRetryDelayMsFor(final LoadErrorHandlingPolicy.LoadErrorInfo loadErrorInfo) {
        final HttpDataSource.InvalidResponseCodeException response =
                findCause(loadErrorInfo.exception, HttpDataSource.InvalidResponseCodeException.class);
        if (response != null) {
            final boolean retryable = isRetryableHttpStatusCode(response.responseCode);
            if (retryable) {
                QPlayNetworkRecovery.reportRequestFailure();
            }
            return retryable ? super.getRetryDelayMsFor(loadErrorInfo) : C.TIME_UNSET;
        }

        if (findCause(loadErrorInfo.exception, ParserException.class) != null
                || !isRetryableTransportFailure(loadErrorInfo.exception)) {
            return C.TIME_UNSET;
        }
        QPlayNetworkRecovery.reportRequestFailure();
        return super.getRetryDelayMsFor(loadErrorInfo);
    }

    static boolean isRetryableHttpStatusCode(final int statusCode) {
        return statusCode == 408 || statusCode == 425 || (statusCode >= 500 && statusCode <= 599);
    }

    static boolean isRetryableTransportFailure(final Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof SSLException || current instanceof ProtocolException
                    || current instanceof InterruptedException) {
                return false;
            }
            if (current instanceof SocketTimeoutException || current instanceof UnknownHostException
                    || current instanceof ConnectException || current instanceof NoRouteToHostException
                    || current instanceof SocketException) {
                return true;
            }
            if (current instanceof InterruptedIOException) return false;
            current = current.getCause();
        }
        return false;
    }

    private static <T extends Throwable> T findCause(final Throwable failure, final Class<T> type) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (type.isInstance(current)) return type.cast(current);
            current = current.getCause();
        }
        return null;
    }
}
