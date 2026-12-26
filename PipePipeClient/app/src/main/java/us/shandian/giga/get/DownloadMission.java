package us.shandian.giga.get;

import android.content.Context;
import android.os.Handler;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import org.schabi.newpipe.DownloaderImpl;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliService;
import org.schabi.newpipe.streams.io.StoredFileHelper;
import us.shandian.giga.hls.state.HlsDownloadCheckpoint;
import us.shandian.giga.postprocessing.Postprocessing;
import us.shandian.giga.service.DownloadManagerService;
import us.shandian.giga.util.Utility;

import javax.net.ssl.SSLException;
import java.io.*;
import java.net.*;
import java.nio.channels.ClosedByInterruptException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import static org.schabi.newpipe.BuildConfig.DEBUG;
import static us.shandian.giga.postprocessing.Postprocessing.NICONICO_MUXER;
import static us.shandian.giga.util.Utility.setRequestPropertyIfDownloadingBilibili;

public class DownloadMission extends Mission {
    private static final long serialVersionUID = 6L;// last bump: 07 october 2019

    static final int BUFFER_SIZE = 64 * 1024;
    static final int BLOCK_SIZE = 512 * 1024;
    static final int CONNECT_TIMEOUT_MS = 30_000;
    static final int READ_TIMEOUT_MS = 90_000;
    static final int PROBE_TIMEOUT_MS = 30_000;
    public static final int MAX_RETRY_LIMIT = 15;
    static final int MAX_THREAD_COUNT = 8;
    private static final long STALL_TIMEOUT_MS = 180_000;
    private static final long STALL_CHECK_MS = 15_000;
    private static final int MAX_STALL_RESTARTS = 6;

    private static final String TAG = "DownloadMission";

    public static final int ERROR_NOTHING = -1;
    public static final int ERROR_PATH_CREATION = 1000;
    public static final int ERROR_FILE_CREATION = 1001;
    public static final int ERROR_UNKNOWN_EXCEPTION = 1002;
    public static final int ERROR_PERMISSION_DENIED = 1003;
    public static final int ERROR_SSL_EXCEPTION = 1004;
    public static final int ERROR_UNKNOWN_HOST = 1005;
    public static final int ERROR_CONNECT_HOST = 1006;
    public static final int ERROR_POSTPROCESSING = 1007;
    public static final int ERROR_POSTPROCESSING_STOPPED = 1008;
    public static final int ERROR_POSTPROCESSING_HOLD = 1009;
    public static final int ERROR_INSUFFICIENT_STORAGE = 1010;
    public static final int ERROR_PROGRESS_LOST = 1011;
    public static final int ERROR_TIMEOUT = 1012;
    public static final int ERROR_RESOURCE_GONE = 1013;
    public static final int ERROR_SABR_DOWNLOAD = 1014;
    public static final int ERROR_HTTP_NO_CONTENT = 204;
    static final int ERROR_HTTP_FORBIDDEN = 403;
    static final int ERROR_HTTP_AUTH = 401;

    /**
     * The urls of the file to download
     */
    public String[] urls;

    /**
     * Number of bytes downloaded and written
     */
    public volatile long done;

    /**
     * Indicates a file generated dynamically on the web server
     */
    public boolean unknownLength;

    /**
     * offset in the file where the data should be written
     */
    public long[] offsets;

    /**
     * Indicates if the post-processing state:
     * 0: ready
     * 1: running
     * 2: completed
     * 3: hold
     */
    public volatile int psState;

    /**
     * the post-processing algorithm instance
     */
    public Postprocessing psAlgorithm;

    /**
     * The current resource to download, {@code urls[current]} and {@code offsets[current]}
     */
    public int current;

    /**
     * Metadata where the mission state is saved
     */
    public transient File metadata;

    /**
     * maximum attempts
     */
    public transient int maxRetry;

    /**
     * Approximated final length, this represent the sum of all resources sizes
     */
    public long nearLength;

    /**
     * Download blocks, the size is multiple of {@link DownloadMission#BLOCK_SIZE}.
     * Every entry (block) in this array holds an offset, used to resume the download.
     * An block offset can be -1 if the block was downloaded successfully.
     */
    int[] blocks;

    /**
     * Download/File resume offset in fallback mode (if applicable) {@link DownloadRunnableFallback}
     */
    volatile long fallbackResumeOffset;

    /**
     * Maximum of download threads running, chosen by the user
     */
    public int threadCount = 3;

    /**
     * information required to recover a download
     */
    public MissionRecoveryInfo[] recoveryInfo;

    /**
     * Optional typed metadata for resources. Used to route session/manifest resources to their
     * dedicated downloaders instead of the direct HTTP range downloader.
     */
    public String[] resourceDeliveryMethods;
    public String[] resourceManifestUrls;
    public boolean[] resourceIsUrls;

    /**
     * Headers declared by the stream of each resource ({@code Stream#getRequestHeaders()}), sent
     * with every request of that resource. Entries are {@code null} when a stream declares none,
     * the whole array is {@code null} for missions created before this was stored.
     */
    public HashMap<String, String>[] resourceRequestHeaders;
    public HlsDownloadCheckpoint hlsCheckpoint;
    public SabrDownloadCheckpoint sabrCheckpoint;
    public boolean sabrStarted;

    /** Original stream information, saved only with pending media downloads. */
    public DownloadMetadata mediaMetadata;
    public boolean mediaMetadataHandled;
    public String mediaMetadataOutputPath;
    public transient volatile boolean writingMediaMetadata;

    /**
     * Temporary file with the chapters added, kept while it overwrites the download
     */
    public String chapterOutputPath;

    /**
     * Indicates if {@link SponsorBlockChapterWriter} is running
     */
    public transient volatile boolean writingChapters;

    /**
     * Indicates if {@link SponsorBlockChapterWriter} has finished its work
     */
    transient boolean chaptersHandled;

    private transient int finishCount;
    public transient volatile boolean running;
    /** True while start() is joining old threads; prevents a concurrent double-start. */
    private transient volatile boolean starting;
    public boolean enqueued;

    public int errCode = ERROR_NOTHING;
    public Exception errObject = null;
    private transient boolean errorNotified;
    private transient volatile long lastProgressAt;
    private transient int stallRestarts;
    private transient Set<HttpURLConnection> activeConnections;

    public transient Handler mHandler;
    private transient boolean[] blockAcquired;

    private transient long writingToFileNext;
    private transient volatile boolean writingToFile;

    final Object LOCK = new Lock();

    @NonNull
    public transient Thread[] threads = new Thread[0];
    public transient Thread init = null;

    public transient Context context;

    public DownloadMission(String[] urls, StoredFileHelper storage, char kind, Postprocessing psInstance, Context context) {
        if (Objects.requireNonNull(urls).length < 1)
            throw new IllegalArgumentException("urls array is empty");
        this.urls = urls;
        this.kind = kind;
        this.offsets = new long[urls.length];
        this.enqueued = true;
        this.maxRetry = 3;
        this.storage = storage;
        this.psAlgorithm = psInstance;
        this.context = context;

    }

    /**
     * Acquire a block
     *
     * @return the block or {@code null} if no more blocks left
     */
    @Nullable
    Block acquireBlock() {
        synchronized (LOCK) {
            for (int i = 0; i < blockAcquired.length; i++) {
                if (!blockAcquired[i] && blocks[i] >= 0) {
                    Block block = new Block();
                    block.position = i;
                    block.done = blocks[i];

                    blockAcquired[i] = true;
                    return block;
                }
            }
        }

        return null;
    }

    /**
     * Release an block
     *
     * @param position the index of the block
     * @param done     amount of bytes downloaded
     */
    void releaseBlock(int position, int done) {
        synchronized (LOCK) {
            blockAcquired[position] = false;
            blocks[position] = done;
        }
    }

    /**
     * Opens a connection
     *
     * @param headRequest {@code true} for use {@code HEAD} request method, otherwise, {@code GET} is used
     * @param rangeStart  range start
     * @param rangeEnd    range end
     * @return a {@link java.net.URLConnection URLConnection} linking to the URL.
     * @throws IOException if an I/O exception occurs.
     */
    HttpURLConnection openConnection(boolean headRequest, long rangeStart, long rangeEnd) throws IOException {
        return openConnection(current, headRequest, rangeStart, rangeEnd);
    }

    HttpURLConnection openConnection(int index, boolean headRequest, long rangeStart, long rangeEnd) throws IOException {
        return openConnection(urls[index], requestHeadersOf(index), headRequest, rangeStart, rangeEnd);
    }

    @Nullable
    Map<String, String> requestHeadersOf(int index) {
        return resourceRequestHeaders != null && index >= 0 && index < resourceRequestHeaders.length
                ? resourceRequestHeaders[index] : null;
    }

    HttpURLConnection openConnection(String url, @Nullable Map<String, String> headers,
                                     boolean headRequest, long rangeStart, long rangeEnd) throws IOException {
        String cookie = null;
        if(url.contains("#cookie=")) {
            cookie = URLDecoder.decode(url.split("#cookie=")[1].split("&")[0]);
            url = url.split("#cookie=")[0];
        }
        // Bilibili's edge nodes (M-CDN) may answer HEAD with 404,
        // emulate HEAD with a single byte range GET instead
        final boolean headEmulation = headRequest && BilibiliService.isBiliBiliDownloadUrl(url);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", DownloaderImpl.USER_AGENT);
        setRequestPropertyIfDownloadingBilibili(url, conn);
        if (cookie != null) conn.setRequestProperty("Cookie", cookie);

        conn.setRequestProperty("Accept", "*/*");
        Utility.setStreamRequestHeaders(conn, headers);
        // Range offsets are byte offsets in the identity representation; a compressed
        // body would corrupt block placement, so this must win over stream headers.
        conn.setRequestProperty("Accept-Encoding", "identity");

        if (headRequest && !headEmulation) conn.setRequestMethod("HEAD");

        // Bound both connection establishment and stalled reads. A read timeout is reset
        // whenever data arrives, so long downloads can continue while the network is active.
        // Probes (HEAD / length checks) get the shorter budget on both phases.
        conn.setConnectTimeout(headRequest ? PROBE_TIMEOUT_MS : CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(headRequest ? PROBE_TIMEOUT_MS : READ_TIMEOUT_MS);

        if (headEmulation) {
            final long probe = Math.max(rangeStart, 0);
            conn.setRequestProperty("Range", "bytes=" + probe + "-" + probe);
        } else if (rangeStart >= 0) {
            String req = "bytes=" + rangeStart + "-";
            if (rangeEnd > 0) req += rangeEnd;

            conn.setRequestProperty("Range", req);
        }

        return conn;
    }

    /**
     * @param threadId id of the calling thread
     * @param conn     Opens and establish the communication
     * @throws IOException if an error occurred connecting to the server.
     * @throws HttpError   if the HTTP Status-Code is not satisfiable
     */
    void establishConnection(int threadId, HttpURLConnection conn) throws IOException, HttpError {
        int statusCode = conn.getResponseCode();

        if (DEBUG) {
            Log.d(TAG, threadId + ":[request]  Range=" + conn.getRequestProperty("Range"));
            Log.d(TAG, threadId + ":[response] Code=" + statusCode);
            Log.d(TAG, threadId + ":[response] Content-Length=" + conn.getContentLength());
            Log.d(TAG, threadId + ":[response] Content-Range=" + conn.getHeaderField("Content-Range"));
        }


        switch (statusCode) {
            case 204:
            case 205:
            case 207:
                throw new HttpError(statusCode, parseRetryAfterMs(conn));
            case 416:
                return;// let the download thread handle this error
            default:
                if (statusCode < 200 || statusCode > 299) {
                    throw new HttpError(statusCode, parseRetryAfterMs(conn));
                }
        }

    }

    /**
     * Retry-After in delta-seconds or HTTP-date form, capped at five minutes;
     * 0 if absent/invalid or already in the past.
     */
    static long parseRetryAfterMs(HttpURLConnection conn) {
        if (conn == null) return 0;
        try {
            String value = conn.getHeaderField("Retry-After");
            if (value == null) return 0;
            value = value.trim();
            try {
                long seconds = Long.parseLong(value);
                return seconds <= 0 ? 0 : Math.min(seconds, 300) * 1000L;
            } catch (NumberFormatException notSeconds) {
                // HTTP-date form, e.g. "Wed, 21 Oct 2015 07:28:00 GMT" (IMF-fixdate,
                // the form servers are required to generate; the two obsolete forms
                // are accepted as fallbacks).
                for (String pattern : new String[]{
                        "EEE, dd MMM yyyy HH:mm:ss zzz",
                        "EEEE, dd-MMM-yy HH:mm:ss zzz",
                        "EEE MMM d HH:mm:ss yyyy"}) {
                    try {
                        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(
                                pattern, java.util.Locale.US);
                        format.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                        format.setLenient(false);
                        long delayMs = format.parse(value).getTime()
                                - System.currentTimeMillis();
                        return delayMs <= 0 ? 0 : Math.min(delayMs, 300_000L);
                    } catch (Exception ignored) {
                        // Try the next HTTP-date form.
                    }
                }
                return 0;
            }
        } catch (Exception e) {
            return 0; // Caller falls back to exponential backoff.
        }
    }

    /** Start offset from a {@code Content-Range: bytes <start>-<end>/<total>} header, or -1. */
    static long parseContentRangeStart(HttpURLConnection conn) {
        if (conn == null) return -1;
        try {
            String value = conn.getHeaderField("Content-Range");
            if (value == null) return -1;
            value = value.trim();
            if (!value.startsWith("bytes ")) return -1;
            int dash = value.indexOf('-', 6);
            if (dash <= 6) return -1;
            return Long.parseLong(value.substring(6, dash).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    int clampedMaxRetry() {
        return Math.max(0, Math.min(MAX_RETRY_LIMIT, maxRetry));
    }

    /** 1s/2s/4s/8s... capped at 30s, +/-25% jitter, honouring Retry-After (cap 5min). */
    static long retryBackoffMs(int retryCount, Exception err) {
        int shift = Math.max(0, Math.min(5, retryCount - 1));
        long base = Math.min(30_000L, 1000L << shift);
        long jitter = (long) (base * 0.25 * (ThreadLocalRandom.current().nextDouble() * 2 - 1));
        long delay = Math.max(0, base + jitter);
        if (err instanceof HttpError) {
            delay = Math.max(delay, ((HttpError) err).retryAfterMs);
        }
        return delay;
    }

    /**
     * Interruptible backoff sleep. Returns false if paused/interrupted while waiting,
     * in which case the caller must not retry.
     */
    boolean sleepBeforeRetry(int retryCount, Exception err) {
        long remaining = retryBackoffMs(retryCount, err);
        while (remaining > 0) {
            // Intentional backoff (incl. long Retry-After) is not a stall.
            lastProgressAt = System.currentTimeMillis();
            if (!running || Thread.currentThread().isInterrupted()) return false;
            long chunk = Math.min(remaining, 250L);
            try {
                Thread.sleep(chunk);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            remaining -= chunk;
        }
        return running;
    }

    void registerConnection(HttpURLConnection conn) {
        if (conn == null) return;
        synchronized (LOCK) {
            if (activeConnections == null) {
                activeConnections = Collections.newSetFromMap(new ConcurrentHashMap<>());
            }
            activeConnections.add(conn);
        }
    }

    void unregisterConnection(HttpURLConnection conn) {
        if (conn == null) return;
        synchronized (LOCK) {
            if (activeConnections != null) activeConnections.remove(conn);
        }
    }

    /**
     * Stall watchdog for the direct (block/fallback) downloaders, which have no other
     * stall detection: if no bytes arrive for 90s, disconnect the active connections so
     * the workers' normal retry path restarts their ranges. At most 3 such restarts,
     * then the mission fails with ERROR_TIMEOUT. HLS/SABR keep their own stall logic.
     * Runs on its own daemon thread; exits when paused, finished, or superseded by a
     * newer start() (threads array identity change). Disconnecting (not interrupting)
     * avoids leaving the interrupt flag set on a worker that is about to retry.
     */
    private void startStallWatchdog(final Thread[] watched) {
        lastProgressAt = System.currentTimeMillis();
        stallRestarts = 0;
        Thread watchdog = new Thread(() -> {
            while (running && threads == watched && errCode == ERROR_NOTHING && !isPsRunning()) {
                try {
                    Thread.sleep(STALL_CHECK_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (!running || threads != watched || errCode != ERROR_NOTHING) return;
                if (System.currentTimeMillis() - lastProgressAt < STALL_TIMEOUT_MS) continue;
                if (stallRestarts >= MAX_STALL_RESTARTS) {
                    notifyError(ERROR_TIMEOUT, null);
                    return;
                }
                stallRestarts++;
                lastProgressAt = System.currentTimeMillis();
                Log.w(TAG, "download stalled, restarting connections (" + stallRestarts + ")");
                Set<HttpURLConnection> snapshot;
                synchronized (LOCK) {
                    snapshot = activeConnections == null
                            ? Collections.emptySet()
                            : Collections.newSetFromMap(new ConcurrentHashMap<>());
                    if (activeConnections != null) snapshot.addAll(activeConnections);
                }
                for (HttpURLConnection conn : snapshot) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                        // worker retry path handles the resulting error/EOF
                    }
                }
            }
        }, TAG + "-stall-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }


    private void notify(int what) {
        Handler handler = mHandler;
        if (handler != null) handler.obtainMessage(what, this).sendToTarget();
    }

    synchronized void notifyProgress(long deltaLen) {
        if (deltaLen > 0) lastProgressAt = System.currentTimeMillis();
        if (unknownLength) {
            length += deltaLen;// Update length before proceeding
        }

        done += deltaLen;

        if (metadata == null) return;

        if (!writingToFile && (done > writingToFileNext || deltaLen < 0)) {
            writingToFile = true;
            writingToFileNext = done + BLOCK_SIZE;
            writeThisToFileAsync();
        }
    }

    synchronized void notifyError(Exception err) {
        Log.e(TAG, "notifyError()", err);
        if (err == null) {
            notifyError(ERROR_UNKNOWN_EXCEPTION, null);
            return;
        }

        if (err instanceof FileNotFoundException) {
            notifyError(ERROR_FILE_CREATION, null);
        } else if (err instanceof SSLException) {
            notifyError(ERROR_SSL_EXCEPTION, null);
        } else if (err instanceof HttpError) {
            notifyError(((HttpError) err).statusCode, null);
        } else if (err instanceof ConnectException) {
            notifyError(ERROR_CONNECT_HOST, null);
        } else if (err instanceof UnknownHostException) {
            notifyError(ERROR_UNKNOWN_HOST, null);
        } else if (err instanceof SocketTimeoutException) {
            notifyError(ERROR_TIMEOUT, null);
        } else if (err instanceof SabrDownloadException) {
            notifyError(ERROR_SABR_DOWNLOAD, err);
        } else {
            notifyError(ERROR_UNKNOWN_EXCEPTION, err);
        }
    }

    public synchronized void notifyError(int code, Exception err) {
        Log.e(TAG, "notifyError() code = " + code, err);
        // First error wins: concurrent workers must not overwrite each other (or
        // re-notify / re-pause). Reset by start()/resetState()/post-processing.
        if (errorNotified) return;
        errorNotified = true;
        if (err != null && err.getCause() instanceof ErrnoException) {
            int errno = ((ErrnoException) err.getCause()).errno;
            if (errno == OsConstants.ENOSPC) {
                code = ERROR_INSUFFICIENT_STORAGE;
                err = null;
            } else if (errno == OsConstants.EACCES) {
                code = ERROR_PERMISSION_DENIED;
                err = null;
            }
        }

        if (err instanceof IOException) {
            String message = err.getMessage();
            if (message != null && message.contains("Permission denied")) {
                code = ERROR_PERMISSION_DENIED;
                err = null;
            } else if (message != null && message.contains("ENOSPC")) {
                code = ERROR_INSUFFICIENT_STORAGE;
                err = null;
            } else if (storage == null || !storage.canWrite()) {
                code = ERROR_FILE_CREATION;
                err = null;
            }
        }

        errCode = code;
        errObject = err;

        switch (code) {
            case ERROR_SSL_EXCEPTION:
            case ERROR_UNKNOWN_HOST:
            case ERROR_CONNECT_HOST:
            case ERROR_TIMEOUT:
                // do not change the queue flag for network errors, can be
                // recovered silently without the user interaction
                break;
            default:
                // also checks for server errors
                if (code < 500 || code > 599) enqueued = false;
        }

        notify(DownloadManagerService.MESSAGE_ERROR);

        if (running) pauseThreads();
    }

    synchronized void notifyFinished() {
        if (urls == null) return;
        if (current < 0) current = 0;
        if (current < urls.length) {
            if (threads != null && threads.length > 1 && ++finishCount < threads.length) return;

            if (DEBUG) {
                Log.d(TAG, "onFinish: downloaded " + (current + 1) + "/" + urls.length);
            }

            current++;
            if (current < urls.length) {
                // prepare next sub-mission
                if (offsets == null || offsets.length != urls.length) offsets = new long[urls.length];
                offsets[current] = offsets[current - 1] + length;
                initializer();
                return;
            }
        }

        if (psAlgorithm != null && psState == 0) {
            threads = new Thread[]{
                    runAsync(1, this::doPostprocessing)
            };
            return;
        }

        if (!chaptersHandled && mediaMetadataOutputPath == null
                && SponsorBlockChapterWriter.isNeeded(this)) {
            writingChapters = true;
            threads = new Thread[]{
                    runAsync(1, new SponsorBlockChapterWriter(this))
            };
            return;
        }

        if (DownloadMetadataWriter.isNeeded(this)) {
            writingMediaMetadata = true;
            threads = new Thread[]{runAsync(1, new DownloadMetadataWriter(this))};
            return;
        }

        // this mission is fully finished

        unknownLength = false;
        enqueued = false;
        running = false;

        deleteThisFromFile();
        notify(DownloadManagerService.MESSAGE_FINISHED);
    }

    private void notifyPostProcessing(int state) {
        String action;
        switch (state) {
            case 1:
                action = "Running";
                break;
            case 2:
                action = "Completed";
                break;
            default:
                action = "Failed";
        }

        Log.d(TAG, action + " postprocessing on " + (storage == null ? "?" : storage.getName()));

        if (state == 2) {
            psState = state;
            return;
        }

        synchronized (LOCK) {
            // don't return without fully write the current state
            psState = state;
            writeThisToFile();
        }
    }


    /**
     * Start downloading with multiple threads.
     */
    public void start() {
        // Claim the start atomically: running is only set after joinForThreads(), so
        // without this two concurrent start() calls (e.g. resume + connectivity) could
        // both pass the running check and spawn duplicate workers for one mission.
        synchronized (LOCK) {
            if (starting || running || isFinished() || urls == null || urls.length < 1) return;
            starting = true;
        }
        try {
            startInternal();
        } finally {
            starting = false;
        }
    }

    private void startInternal() {
        if (running || isFinished() || urls == null || urls.length < 1) return;

        // ensure that the previous state is completely paused.
        joinForThreads(10000);

        running = true;
        errCode = ERROR_NOTHING;
        errObject = null;
        errorNotified = false;
        threadCount = Math.max(1, Math.min(MAX_THREAD_COUNT, threadCount));
        maxRetry = clampedMaxRetry();

        if (hasInvalidStorage()) {
            notifyError(ERROR_FILE_CREATION, null);
            return;
        }

        if (current >= urls.length) {
            notifyFinished();
            return;
        }

        notify(DownloadManagerService.MESSAGE_RUNNING);

        if (urls[current] == null) {
            doRecover(ERROR_RESOURCE_GONE);
            return;
        }

        if (hasSabrResource()) {
            init = runAsync(DownloadInitializer.mId, new SabrDownloader(this));
            return;
        }

        if (hasHlsResource()) {
            init = runAsync(DownloadInitializer.mId, new HlsDownloader(this));
            return;
        }

        if (blocks == null) {
            initializer();
            return;
        }

        init = null;
        finishCount = 0;
        blockAcquired = new boolean[blocks.length];

        if (blocks.length < 1) {
            threads = new Thread[]{runAsync(1, new DownloadRunnableFallback(this))};
        } else {
            int remainingBlocks = 0;
            for (int block : blocks) if (block >= 0) remainingBlocks++;

            if (remainingBlocks < 1) {
                notifyFinished();
                return;
            }

            threads = new Thread[Math.min(threadCount, remainingBlocks)];

            for (int i = 0; i < threads.length; i++) {
                threads[i] = runAsync(i + 1, new DownloadRunnable(this, i));
            }
        }
        startStallWatchdog(threads);
    }

    /**
     * Pause the mission
     */
    public void pause() {
        if (!running) return;

        if (isPsRunning()) {
            if (DEBUG) {
                Log.w(TAG, "pause during post-processing is not applicable.");
            }
            return;
        }

        running = false;
        notify(DownloadManagerService.MESSAGE_PAUSED);

        if (init != null && init.isAlive()) {
            // NOTE: if start() method is running ¡will no have effect!
            init.interrupt();
            synchronized (LOCK) {
                resetState(false, true, ERROR_NOTHING);
            }
            return;
        }

        if (DEBUG && unknownLength) {
            Log.w(TAG, "pausing a download that can not be resumed (range requests not allowed by the server).");
        }

        init = null;
        pauseThreads();
    }

    private void pauseThreads() {
        running = false;
        // Bounded join (same budget as start()): joinForThreads(-1) only
        // interrupted the workers and returned immediately, so
        // writeThisToFile() raced workers still writing blocks/state.
        joinForThreads(10000);
        writeThisToFile();
    }

    /**
     * Removes the downloaded file and the meta file
     */
    @Override
    public boolean delete() {
        if (psAlgorithm != null) psAlgorithm.cleanupTemporalDir();
        HlsDownloader.cleanup(this);
        SabrDownloader.cleanup(this);
        SponsorBlockChapterWriter.cleanup(this);
        DownloadMetadataWriter.cleanup(this);

        // Do not discard resumable metadata until the actual downloaded file is gone.
        if (storage != null && storage.existsAsFile() && !super.delete()) {
            return false;
        }
        if (!deleteThisFromFile()) {
            return false;
        }

        notify(DownloadManagerService.MESSAGE_DELETED);
        return true;
    }


    /**
     * Resets the mission state
     *
     * @param rollback       {@code true} true to forget all progress, otherwise, {@code false}
     * @param persistChanges {@code true} to commit changes to the metadata file, otherwise, {@code false}
     */
    public void resetState(boolean rollback, boolean persistChanges, int errorCode) {
        length = 0;
        errCode = errorCode;
        errObject = null;
        errorNotified = errorCode != ERROR_NOTHING;
        unknownLength = false;
        threads = new Thread[0];
        fallbackResumeOffset = 0;
        blocks = null;
        blockAcquired = null;
        if (rollback) {
            hlsCheckpoint = null;
            sabrCheckpoint = null;
            sabrStarted = false;
            mediaMetadataHandled = false;
            mediaMetadataOutputPath = null;
            DownloadMetadataWriter.cleanup(this);
        }

        if (rollback) current = 0;
        if (persistChanges) writeThisToFile();
    }

    private void initializer() {
        init = runAsync(DownloadInitializer.mId, new DownloadInitializer(this));
    }

    private void writeThisToFileAsync() {
        runAsync(-2, this::writeThisToFile);
    }

    /**
     * Write this {@link DownloadMission} to the meta file asynchronously
     * if no thread is already running.
     */
    void writeThisToFile() {
        synchronized (LOCK) {
            if (metadata == null) return;
            Utility.writeToFile(metadata, this);
            writingToFile = false;
        }
    }

    /**
     * Indicates if the download if fully finished
     *
     * @return true, otherwise, false
     */
    public boolean isFinished() {
        return urls == null || current >= urls.length && (psAlgorithm == null || psState == 2)
                && !writingChapters && chapterOutputPath == null
                && !writingMediaMetadata && !DownloadMetadataWriter.isNeeded(this);
    }

    /**
     * Indicates if the download file is corrupt due a failed post-processing
     *
     * @return {@code true} if this mission is unrecoverable
     */
    public boolean isPsFailed() {
        switch (errCode) {
            case ERROR_POSTPROCESSING:
            case ERROR_POSTPROCESSING_STOPPED:
                return psAlgorithm.worksOnSameFile;
        }

        return false;
    }

    /**
     * Indicates if a post-processing algorithm is running
     *
     * @return true, otherwise, false
     */
    public boolean isPsRunning() {
        return writingChapters || writingMediaMetadata
                || psAlgorithm != null && (psState == 1 || psState == 3);
    }

    /**
     * Indicated if the mission is ready
     *
     * @return true, otherwise, false
     */
    public boolean isInitialized() {
        return blocks != null || hlsCheckpoint != null || sabrStarted;
    }

    boolean hasHlsResource() {
        return HlsDownloadStreamHelper.containsHlsResource(resourceDeliveryMethods,
                resourceManifestUrls, urls);
    }

    boolean hasSabrResource() {
        return SabrDownloadStreamHelper.containsSabrResource(resourceDeliveryMethods, recoveryInfo);
    }

    /**
     * Gets the approximated final length of the file
     *
     * @return the length in bytes
     */
    public long getLength() {
        long calculated;
        if (psState == 1 || psState == 3) {
            if(psAlgorithm != null && psAlgorithm.name == NICONICO_MUXER) {
                long result = (long) Math.ceil(Long.parseLong(URLDecoder.decode(urls[0].split("&length=")[1]))/6.0);
                return result * (kind == 'v'? 2 :1);
            }
            return length;
        }

        calculated = offsets[current < offsets.length ? current : (offsets.length - 1)] + length;
        calculated -= offsets[0];// don't count reserved space

        return Math.max(calculated, nearLength);
    }

    /**
     * set this mission state on the queue
     *
     * @param queue true to add to the queue, otherwise, false
     */
    public void setEnqueued(boolean queue) {
        enqueued = queue;
        writeThisToFileAsync();
    }

    /**
     * Attempts to continue a blocked post-processing
     *
     * @param recover {@code true} to retry, otherwise, {@code false} to cancel
     */
    public void psContinue(boolean recover) {
        psState = 1;
        errCode = recover ? ERROR_NOTHING : ERROR_POSTPROCESSING;
        if (recover) errorNotified = false;
        if (threads != null && threads.length > 0 && threads[0] != null) threads[0].interrupt();
    }

    /**
     * Indicates whatever the backed storage is invalid
     *
     * @return {@code true}, if storage is invalid and cannot be used
     */
    public boolean hasInvalidStorage() {
        // Don't consider ERROR_PROGRESS_LOST as invalid storage - it can be recovered
        return storage == null || !storage.existsAsFile();
    }

    /**
     * Indicates whatever is possible to start the mission
     *
     * @return {@code true} is this mission its "healthy", otherwise, {@code false}
     */
    public boolean isCorrupt() {
        if (urls == null || urls.length < 1) return false;
        return (isPsFailed() || errCode == ERROR_POSTPROCESSING_HOLD) || isFinished();
    }

    /**
     * Indicates if mission urls has expired and there an attempt to renovate them
     *
     * @return {@code true} if the mission is running a recovery procedure, otherwise, {@code false}
     */
    public boolean isRecovering() {
        return threads != null && threads.length > 0 && threads[0] instanceof DownloadMissionRecover && threads[0].isAlive();
    }

    private void doPostprocessing() {
        errCode = ERROR_NOTHING;
        errObject = null;
        errorNotified = false;
        Thread thread = Thread.currentThread();

        notifyPostProcessing(1);

        if (DEBUG) {
            thread.setName("[" + TAG + "]  ps = " + psAlgorithm + "  filename = " + (storage == null ? "?" : storage.getName()));
        }

        Exception exception = null;

        try {
            psAlgorithm.run(this);
        } catch (Exception err) {
            Log.e(TAG, "Post-processing failed. " + psAlgorithm.toString(), err);

            if (err instanceof InterruptedIOException || err instanceof ClosedByInterruptException || thread.isInterrupted()) {
                notifyError(DownloadMission.ERROR_POSTPROCESSING_STOPPED, null);
                return;
            }

            if (errCode == ERROR_NOTHING) errCode = ERROR_POSTPROCESSING;

            exception = err;
        } finally {
            notifyPostProcessing(errCode == ERROR_NOTHING ? 2 : 0);
        }

        if (errCode != ERROR_NOTHING) {
            if (exception == null) exception = errObject;
            notifyError(ERROR_POSTPROCESSING, exception);
            return;
        }

        notifyFinished();
    }

    /**
     * Attempts to recover the download
     *
     * @param errorCode error code which trigger the recovery procedure
     */
    void doRecover(int errorCode) {
        Log.i(TAG, "Attempting to recover the mission: " + (storage == null ? "?" : storage.getName()));

        if (recoveryInfo == null) {
            notifyError(errorCode, null);
            urls = new String[0];// mark this mission as dead
            return;
        }

        joinForThreads(0);

        threads = new Thread[]{
                runAsync(DownloadMissionRecover.mID, new DownloadMissionRecover(this, errorCode))
        };
    }

    private boolean deleteThisFromFile() {
        synchronized (LOCK) {
            if (metadata == null || !metadata.exists()) {
                metadata = null;
                return true;
            }
            if (!metadata.delete()) {
                return false;
            }
            metadata = null;
            return true;
        }
    }

    /**
     * run a new thread
     *
     * @param id  id of new thread (used for debugging only)
     * @param who the Runnable whose {@code run} method is invoked.
     */
    private Thread runAsync(int id, Runnable who) {
        return runAsync(id, new Thread(who));
    }

    /**
     * run a new thread
     *
     * @param id  id of new thread (used for debugging only)
     * @param who the Thread whose {@code run} method is invoked when this thread is started
     * @return the passed thread
     */
    private Thread runAsync(int id, Thread who) {
        // known thread ids:
        //   -2:     state saving by  notifyProgress()  method
        //   -1:     wait for saving the state by  pause()  method
        //    0:     initializer
        //  >=1:     any download thread

        if (DEBUG) {
            who.setName(String.format("%s[%s] %s", TAG, id, storage == null ? "?" : storage.getName()));
        }

        who.start();

        return who;
    }

    /**
     * Waits at most {@code millis} milliseconds for the thread to die
     *
     * @param millis the time to wait in milliseconds
     */
    private void joinForThreads(int millis) {
        final Thread currentThread = Thread.currentThread();
        // millis is a total budget across init + all workers, not per-thread.
        final long deadline = millis > 0 ? System.currentTimeMillis() + millis : 0;

        if (init != null && init != currentThread && init.isAlive()) {
            init.interrupt();

            if (millis > 0) {
                try {
                    init.join(Math.max(1, deadline - System.currentTimeMillis()));
                } catch (InterruptedException e) {
                    Log.w(TAG, "Initializer thread is still running", e);
                    return;
                }
            }
        }

        // if a thread is still alive, possible reasons:
        //      slow device
        //      the user is spamming start/pause buttons
        //      start() method called quickly after pause()

        for (Thread thread : threads) {
            if (!thread.isAlive() || thread == Thread.currentThread()) continue;
            thread.interrupt();
        }

        try {
            for (Thread thread : threads) {
                // Never join ourselves: notifyError() -> pauseThreads() runs
                // on a worker thread, and a self-join would stall it for the
                // whole budget.
                if (!thread.isAlive() || thread == currentThread) continue;
                if (DEBUG) {
                    Log.w(TAG, "thread alive: " + thread.getName());
                }
                if (millis > 0) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) break;
                    thread.join(remaining);
                }
            }
        } catch (InterruptedException e) {
            // Caller was interrupted while waiting: restore the flag and
            // stop waiting instead of crashing the pause/start path.
            Thread.currentThread().interrupt();
            Log.w(TAG, "Interrupted while waiting for download threads", e);
        }
    }


    static class HttpError extends Exception {
        final int statusCode;
        /** Server-provided Retry-After, capped at 5 minutes; 0 when absent. */
        final long retryAfterMs;

        HttpError(int statusCode) {
            this(statusCode, 0);
        }

        HttpError(int statusCode, long retryAfterMs) {
            this.statusCode = statusCode;
            this.retryAfterMs = Math.max(0, Math.min(5 * 60_000L, retryAfterMs));
        }

        @Override
        public String getMessage() {
            return "HTTP " + statusCode;
        }
    }

    public static class Block {
        public int position;
        public int done;
    }

    private static class Lock implements Serializable {
        // java.lang.Object cannot be used because is not serializable
    }
}
