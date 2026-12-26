package us.shandian.giga.get;

import android.util.Log;

import androidx.annotation.NonNull;

import org.schabi.newpipe.streams.io.SharpStream;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.channels.ClosedByInterruptException;

import us.shandian.giga.get.DownloadMission.HttpError;
import us.shandian.giga.util.Utility;

import static org.schabi.newpipe.BuildConfig.DEBUG;
import static us.shandian.giga.get.DownloadMission.ERROR_HTTP_AUTH;
import static us.shandian.giga.get.DownloadMission.ERROR_HTTP_FORBIDDEN;

/**
 * Single-threaded fallback mode
 */
public class DownloadRunnableFallback extends Thread {
    private static final String TAG = "DownloadRunnableFallback";

    private final DownloadMission mMission;

    private int mRetryCount = 0;
    private InputStream mIs;
    private SharpStream mF;
    private volatile HttpURLConnection mConn;

    DownloadRunnableFallback(@NonNull DownloadMission mission) {
        mMission = mission;
    }

    /**
     * Release the active response, connection and output stream. Safe to call after a partially
     * initialized request and safe to call more than once from success, failure and recovery paths.
     */
    private void dispose() {
        final InputStream input = mIs;
        mIs = null;
        if (input != null) {
            try {
                input.close();
            } catch (final IOException closeError) {
                if (DEBUG) Log.w(TAG, "Unable to close download response stream", closeError);
            }
        }

        final HttpURLConnection connection = mConn;
        mConn = null;
        if (connection != null) {
            mMission.unregisterConnection(connection);
            connection.disconnect();
        }

        final SharpStream output = mF;
        mF = null;
        if (output != null) {
            try {
                output.close();
            } catch (final RuntimeException closeError) {
                if (DEBUG) Log.w(TAG, "Unable to close download output stream", closeError);
            }
        }
    }

    @Override
    public void run() {
        long start = mMission.fallbackResumeOffset;

        if (DEBUG && !mMission.unknownLength && start > 0) {
            Log.i(TAG, "Resuming a single-thread download at " + start);
        }

        // Loop instead of recursing on retry, so a flaky server cannot grow the stack.
        while (true) {
            boolean done;
            final long attemptStart = start;
            try {
                long rangeStart = (mMission.unknownLength || start < 1) ? -1 : start;

                int mId = 1;
                mConn = mMission.openConnection(false, rangeStart, -1);
                mMission.registerConnection(mConn);

                if (mRetryCount == 0 && rangeStart == -1) {
                    // workaround: bypass android connection pool
                    mConn.setRequestProperty("Range", "bytes=0-");
                }

                mMission.establishConnection(mId, mConn);

                // check if the download can be resumed
                if (mConn.getResponseCode() == 416 && start > 0) {
                    mMission.notifyProgress(-start);
                    start = 0;
                    throw new DownloadMission.HttpError(416,
                            DownloadMission.parseRetryAfterMs(mConn));
                }

                // secondary check for the file length
                if (!mMission.unknownLength)
                    mMission.unknownLength = Utility.getContentLength(mConn) == -1;

                final int responseCode = mConn.getResponseCode();
                if (rangeStart > 0 && responseCode == 206
                        && DownloadMission.parseContentRangeStart(mConn) != start) {
                    throw new DownloadMission.HttpError(416,
                            DownloadMission.parseRetryAfterMs(mConn));
                }
                if (rangeStart > 0 && responseCode != 206 && responseCode != 200) {
                    throw new DownloadMission.HttpError(responseCode,
                            DownloadMission.parseRetryAfterMs(mConn));
                }

                if (responseCode == 200 && start > 0) {
                    // Server ignored the resume range: the body starts at byte 0, so
                    // the write offset must restart too or the file is corrupted.
                    start = 0;
                }
                if (start == 0 && (mMission.unknownLength || responseCode == 200)) {
                    // restart amount of bytes downloaded
                    mMission.done = mMission.offsets[mMission.current] - mMission.offsets[0];
                }

                mF = mMission.storage.getStream();
                mF.seek(mMission.offsets[mMission.current] + start);

                mIs = mConn.getInputStream();

                byte[] buf = new byte[DownloadMission.BUFFER_SIZE];
                int len = 0;

                while (mMission.running && (len = mIs.read(buf, 0, buf.length)) != -1) {
                    mF.write(buf, 0, len);
                    start += len;
                    mMission.notifyProgress(len);
                }

                if (len == -1 && mMission.running && !mMission.unknownLength
                        && mMission.length > 0 && start < mMission.length) {
                    throw new IOException("Early EOF at " + start + "/" + mMission.length);
                }

                dispose();

                // if thread goes interrupted check if the last part is written. This avoid re-download the whole file
                done = len == -1;
            } catch (Exception e) {
                dispose();

                mMission.fallbackResumeOffset = start;

                if (!mMission.running || e instanceof ClosedByInterruptException) return;

                if (e instanceof HttpError && (((HttpError) e).statusCode == ERROR_HTTP_FORBIDDEN
                        || ((HttpError) e).statusCode == ERROR_HTTP_AUTH)) {
                    // for youtube streams. The url has expired, recover
                    dispose();
                    mMission.doRecover(ERROR_HTTP_FORBIDDEN);
                    return;
                }

                // A 416 that reset us to byte 0 is progress, not a failed attempt.
                final boolean rangeReset = e instanceof HttpError
                        && ((HttpError) e).statusCode == 416 && start == 0 && attemptStart > 0;
                if (!rangeReset) {
                    if (start - attemptStart >= 64 * 1024) mRetryCount = 0;
                    if (mRetryCount >= mMission.clampedMaxRetry()) {
                        mMission.notifyError(e);
                        return;
                    }
                    mRetryCount++;
                    if (!mMission.sleepBeforeRetry(mRetryCount, e)) {
                        mMission.fallbackResumeOffset = start;
                        return;
                    }
                }

                if (DEBUG) {
                    Log.e(TAG, "got exception, retrying...", e);
                }
                continue;
            }

            if (done) {
                mMission.notifyFinished();
            } else {
                mMission.fallbackResumeOffset = start;
            }
            return;
        }
    }

    @Override
    public void interrupt() {
        super.interrupt();

        if (mConn != null) {
            try {
                mConn.disconnect();
            } catch (Exception e) {
                // nothing to do
            }

        }
    }
}
