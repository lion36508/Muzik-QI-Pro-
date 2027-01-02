package org.schabi.newpipe;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import com.grack.nanojson.JsonParserException;
import okhttp3.*;
import okhttp3.dnsoverhttps.DnsOverHttps;
import org.schabi.newpipe.error.ChallengeCookies;
import org.schabi.newpipe.extractor.downloader.CancellableCall;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.downloader.StreamingResponse;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.exceptions.AntiBotException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliService;
import org.schabi.newpipe.util.CookieUtils;
import org.schabi.newpipe.util.InfoCache;
import org.schabi.newpipe.util.TLSSocketFactoryCompat;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.schabi.newpipe.MainActivity.DEBUG;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.WWW_REFERER;

public final class DownloaderImpl extends Downloader {
    public static final String USER_AGENT
            = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
    public static final String YOUTUBE_RESTRICTED_MODE_COOKIE_KEY
            = "youtube_restricted_mode_key";
    public static final String YOUTUBE_RESTRICTED_MODE_COOKIE = "PREF=f2=8000000";
    public static final String YOUTUBE_DOMAIN = "youtube.com";

    private static final long API_CALL_TIMEOUT_SECONDS = 45L;

    /** Retry delays never occupy OkHttp dispatcher threads. */
    private static final ScheduledThreadPoolExecutor RETRY_SCHEDULER = createRetryScheduler();

    private static ScheduledThreadPoolExecutor createRetryScheduler() {
        final ThreadFactory factory = runnable -> {
            final Thread thread = new Thread(runnable, "QPlay-NetworkRetry");
            thread.setDaemon(true);
            return thread;
        };
        final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, factory);
        executor.setRemoveOnCancelPolicy(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        return executor;
    }

    /**
     * Name of a synthetic header carrying the page where the user can solve the challenge that
     * blocked a request, see {@link #BOT_CHECK_INTERCEPTOR}.
     */
    private static final String CHALLENGE_URL_HEADER = "X-PipePipe-Challenge";

    /**
     * YouTube answers an address it considers to be too busy with a redirect to its bot check page
     * instead of the requested document. Following that redirect chain ends in a failure about
     * too many follow-up requests after more than twenty requests which make the rate limit worse,
     * so the redirect is turned into a rate limit answer here instead. The bot check page is kept
     * in {@link #CHALLENGE_URL_HEADER}, as it is where the captcha can be solved: the requested
     * URL is commonly an API endpoint; challenge responses are reported to the caller.
     */
    private static final Interceptor BOT_CHECK_INTERCEPTOR = chain -> {
        final okhttp3.Response response = chain.proceed(chain.request());
        final String location = response.header("Location");
        final HttpUrl redirect = location == null ? null
                : response.request().url().resolve(location);
        final HttpUrl challengeUrl;
        if (isBotCheckUrl(redirect)) {
            challengeUrl = redirect;
        } else if (isBotCheckUrl(response.request().url())) {
            challengeUrl = response.request().url();
        } else {
            return response;
        }
        response.close();
        return new okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("YouTube bot check")
                .header(CHALLENGE_URL_HEADER, challengeUrl.toString())
                .body(ResponseBody.create(null, new byte[0]))
                .build();
    };

    /**
     * Name of a synthetic header added to failed responses. It describes the connection a
     * request was sent over so that error reports show the address family, protocol and
     * proxy use without containing any address.
     */
    public static final String NETWORK_INFO_HEADER = "X-PipePipe-Net";

    private static final Interceptor NETWORK_INFO_INTERCEPTOR = chain -> {
        final okhttp3.Response response = chain.proceed(chain.request());
        if (response.code() < 400) {
            return response;
        }
        final Connection connection = chain.connection();
        final StringBuilder info = new StringBuilder();
        if (connection != null) {
            final Route route = connection.route();
            info.append(route.socketAddress().getAddress() instanceof java.net.Inet6Address
                    ? "ipv6" : "ipv4");
            info.append("; ").append(connection.protocol());
            info.append("; proxy=").append(route.proxy().type());
        }
        info.append("; cookie=").append(chain.request().header("Cookie") != null);
        return response.newBuilder().header(NETWORK_INFO_HEADER, info.toString()).build();
    };

    private static DownloaderImpl instance;
    private final Map<String, String> mCookies;
    /**
     * Per-host rate-limit cooldowns (host -> state). Only a plain 429, or a 403 carrying
     * {@code Retry-After}, puts a host here; normal requests pay one map lookup and are
     * never delayed. While a host cools down, requests to it fail fast locally instead
     * of hitting the server again and deepening the limit.
     */
    private final Map<String, HostCooldown> hostCooldowns = new ConcurrentHashMap<>();

    private static final class HostCooldown {
        final long untilNanos;
        final long lastRateLimitNanos;
        final int consecutiveRateLimits;

        HostCooldown(final long untilNanos, final long lastRateLimitNanos,
                     final int consecutiveRateLimits) {
            this.untilNanos = untilNanos;
            this.lastRateLimitNanos = lastRateLimitNanos;
            this.consecutiveRateLimits = consecutiveRateLimits;
        }
    }

    private final OkHttpClient client;
    /**
     * For unbounded streaming bodies (e.g. SABR media batches): no overall call timeout, so a
     * long stream is not killed mid-body, but connect/read stalls still fail in bounded time.
     * Shares the connection pool and dispatcher with {@link #client}.
     */
    private final OkHttpClient streamingClient;
    private final OkHttpClient dohClient;
    private volatile Integer customTimeout;
    @Nullable
    private volatile YoutubePlayerResponseCache youtubePlayerResponseCache;

    private DownloaderImpl(final OkHttpClient.Builder builder) {
        final OkHttpClient baseClient = builder
                .addNetworkInterceptor(BOT_CHECK_INTERCEPTOR)
                .addNetworkInterceptor(NETWORK_INFO_INTERCEPTOR)
                // One explicit pool shared by every derived client below (API, streaming,
                // DoH): a few more idle sockets than OkHttp's default of 5 so alternating
                // between service/media hosts reuses connections instead of re-handshaking.
                // Idle sockets only; this never queues or delays a request.
                .connectionPool(new ConnectionPool(8, 5, TimeUnit.MINUTES))
                // Happy Eyeballs: race IPv4/IPv6 connects, first wins. On dual-stack
                // mobile networks a dead IPv6 route otherwise stalls every connect
                // until timeout; this only speeds connects, never delays success.
                .fastFallback(true) // OkHttp 5.4.0 (pinned): Builder.fastFallback exists, default-on in 5.x
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                // Read timeout is inactivity, not total time: slow mobile (tens of
                // KB/s with multi-second gaps) must not be killed mid-body.
                .readTimeout(45, TimeUnit.SECONDS)
                .build();

        // DNS-over-HTTPS is restricted to Bilibili-owned service and media domains.
        // YouTube and every other extractor continue to use the original resolver.
        final Dns originalDns = baseClient.dns();
        // DoH must fail fast: each resolver attempt is capped at 5s so the Cloudflare ->
        // Google -> device-DNS fallback chain (see BilibiliScopedDns) stays short instead
        // of stalling a request for the full 15s/30s API timeouts.
        this.dohClient = baseClient.newBuilder()
                .dns(Dns.SYSTEM)
                .callTimeout(5, TimeUnit.SECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .build();
        final Dns cloudflareBilibiliDoh = new DnsOverHttps.Builder()
                .client(this.dohClient)
                .url(HttpUrl.get("https://cloudflare-dns.com/dns-query"))
                .bootstrapDnsHosts(
                        byteAddress(1, 1, 1, 1),
                        byteAddress(1, 0, 0, 1))
                .build();
        final Dns googleBilibiliDoh = new DnsOverHttps.Builder()
                .client(this.dohClient)
                .url(HttpUrl.get("https://dns.google/dns-query"))
                .bootstrapDnsHosts(
                        byteAddress(8, 8, 8, 8),
                        byteAddress(8, 8, 4, 4))
                .build();
        final java.util.concurrent.atomic.AtomicLong cloudflareDohCooldownUntil =
                new java.util.concurrent.atomic.AtomicLong(0L);
        final java.util.concurrent.atomic.AtomicLong googleDohCooldownUntil =
                new java.util.concurrent.atomic.AtomicLong(0L);
        final Dns bilibiliDohWithFailover = hostname -> {
            final long nowNanos = System.nanoTime();
            final long cfUntil = cloudflareDohCooldownUntil.get();
            if (cfUntil == 0L || nowNanos - cfUntil >= 0L) {
                try {
                    final List<InetAddress> cloudflare = cloudflareBilibiliDoh.lookup(hostname);
                    if (cloudflare != null && !cloudflare.isEmpty()) {
                        cloudflareDohCooldownUntil.set(0L);
                        return cloudflare;
                    }
                } catch (final UnknownHostException | RuntimeException ignored) {
                    cloudflareDohCooldownUntil.set(
                            nowNanos + TimeUnit.MINUTES.toNanos(2L));
                }
            }
            final long gUntil = googleDohCooldownUntil.get();
            if (gUntil == 0L || nowNanos - gUntil >= 0L) {
                try {
                    final List<InetAddress> google = googleBilibiliDoh.lookup(hostname);
                    if (google != null && !google.isEmpty()) {
                        googleDohCooldownUntil.set(0L);
                        return google;
                    }
                } catch (final UnknownHostException | RuntimeException dohFailure) {
                    googleDohCooldownUntil.set(
                            nowNanos + TimeUnit.MINUTES.toNanos(2L));
                    throw dohFailure;
                }
            }
            throw new UnknownHostException("Bilibili DoH resolvers temporarily cooled down");
        };

        this.client = baseClient.newBuilder()
                .dns(new BilibiliScopedDns(originalDns, bilibiliDohWithFailover))
                .build();
        this.streamingClient = this.client.newBuilder()
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build();
        this.mCookies = new ConcurrentHashMap<>();
    }

    private static InetAddress byteAddress(final int a, final int b,
                                           final int c, final int d) {
        try {
            return InetAddress.getByAddress(new byte[] {
                    (byte) a, (byte) b, (byte) c, (byte) d
            });
        } catch (final UnknownHostException e) {
            throw new IllegalStateException("Invalid literal DNS bootstrap address", e);
        }
    }

    /**
     * It's recommended to call exactly once in the entire lifetime of the application.
     *
     * @param builder if null, default builder will be used
     * @return a new instance of {@link DownloaderImpl}
     */
    public static DownloaderImpl init(@Nullable final OkHttpClient.Builder builder) {
        instance = new DownloaderImpl(
                builder != null ? builder : new OkHttpClient.Builder());
        return instance;
    }

    public static DownloaderImpl getInstance() {
        return instance;
    }

    private static boolean isBotCheckUrl(@Nullable final HttpUrl url) {
        if (url == null) {
            return false;
        }
        final String host = url.host();
        return ("google.com".equals(host) || host.endsWith(".google.com"))
                && url.encodedPath().startsWith("/sorry");
    }

    public OkHttpClient getClient() {
        return client;
    }

    /**
     * Evict idle connections owned by QPlay after a sustained outage. Active calls and
     * downloads are deliberately not cancelled; subsequent requests obtain fresh sockets.
     */
    public void recoverNetworkConnections(@NonNull final String reason) {
        try {
            client.connectionPool().evictAll();
            dohClient.connectionPool().evictAll();
            Log.w("DownloaderImpl", "Evicted QPlay HTTP connection pools: " + reason);
        } catch (final RuntimeException failure) {
            Log.w("DownloaderImpl", "Could not evict all QPlay HTTP connections", failure);
        }
    }

    private static String safeHost(@NonNull final String url) {
        try {
            return HttpUrl.get(url).host();
        } catch (final IllegalArgumentException ignored) {
            return "unknown-host";
        }
    }

    /**
     * Enable a persistent player-response cache for playback benchmarks. A missing response is
     * fetched and stored; existing entries are only overwritten when {@code replace} is true.
     */
    public void configureYoutubePlayerResponseCacheForBenchmark(
            @Nullable final File directory, final boolean replace) {
        youtubePlayerResponseCache = directory == null
                ? null : new YoutubePlayerResponseCache(directory, replace);
    }

    public DownloaderImpl setCustomTimeout(final Integer value) {
        // Non-positive values are meaningless as a read timeout (OkHttp would throw);
        // treat them as "no custom timeout" instead of storing a crash.
        this.customTimeout = value != null && value > 0 ? value : null;
        return this;
    }

    /**
     * Enable TLS 1.2 and 1.1 on Android Kitkat. This function is mostly taken
     * from the documentation of OkHttpClient.Builder.sslSocketFactory(_,_).
     * <p>
     * If there is an error, the function will safely fall back to doing nothing
     * and printing the error to the console.
     * </p>
     *
     * @param builder The HTTPClient Builder on which TLS is enabled on (will be modified in-place)
     */
    private static void enableModernTLS(final OkHttpClient.Builder builder) {
        try {
            // get the default TrustManager
            final TrustManagerFactory trustManagerFactory = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init((KeyStore) null);
            final TrustManager[] trustManagers = trustManagerFactory.getTrustManagers();
            if (trustManagers.length != 1 || !(trustManagers[0] instanceof X509TrustManager)) {
                throw new IllegalStateException("Unexpected default trust managers:"
                        + Arrays.toString(trustManagers));
            }
            final X509TrustManager trustManager = (X509TrustManager) trustManagers[0];

            // insert our own TLSSocketFactory
            final SSLSocketFactory sslSocketFactory = TLSSocketFactoryCompat.getInstance();

            builder.sslSocketFactory(sslSocketFactory, trustManager);

            // This will try to enable all modern CipherSuites(+2 more)
            // that are supported on the device.
            // Necessary because some servers (e.g. Framatube.org)
            // don't support the old cipher suites.
            // https://github.com/square/okhttp/issues/4053#issuecomment-402579554
            final List<CipherSuite> cipherSuites =
                    new ArrayList<>(ConnectionSpec.MODERN_TLS.cipherSuites());
            cipherSuites.add(CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA);
            cipherSuites.add(CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA);
            final ConnectionSpec legacyTLS = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                    .cipherSuites(cipherSuites.toArray(new CipherSuite[0]))
                    .build();

            builder.connectionSpecs(Arrays.asList(legacyTLS, ConnectionSpec.CLEARTEXT));
        } catch (final KeyManagementException | NoSuchAlgorithmException | KeyStoreException e) {
            if (DEBUG) {
                e.printStackTrace();
            }
        }
    }

    public String getCookies(final String url) {
        final List<String> resultCookies = new ArrayList<>();
        if (isYoutubeUrl(url)) {
            final String youtubeCookie = getCookie(YOUTUBE_RESTRICTED_MODE_COOKIE_KEY);
            if (youtubeCookie != null) {
                resultCookies.add(youtubeCookie);
            }
        }
        // cookies of a solved challenge, only sent back to the domain that issued them
        final String challengeCookies = ChallengeCookies.get(url);
        if (challengeCookies != null) {
            resultCookies.add(challengeCookies);
        }
        return CookieUtils.concatCookies(resultCookies);
    }

    private static boolean isYoutubeUrl(final String url) {
        final HttpUrl httpUrl = HttpUrl.parse(url);
        if (httpUrl == null) {
            return false;
        }
        final String host = httpUrl.host();
        return host.equals(YOUTUBE_DOMAIN) || host.endsWith("." + YOUTUBE_DOMAIN);
    }

    /**
     * @return the anti-bot block reported by {@code response}, or null if it was not blocked.
     * Only blocks with a page where the user can solve the challenge are reported as
     * {@link ReCaptchaException}: Google's bot check and Cloudflare challenges. Any other rate
     * limit can only be waited out or avoided by switching networks.
     */
    private static boolean isCloudflareChallenge(@NonNull final okhttp3.Response response) {
        final String mitigated = response.header("cf-mitigated");
        if (mitigated != null && mitigated.toLowerCase(Locale.ROOT).contains("challenge")) {
            return true;
        }
        final int code = response.code();
        if (code != 403 && code != 503 && code != 429) {
            return false;
        }
        final String server = response.header("Server");
        final boolean maybeCloudflare = (server != null
                && server.toLowerCase(Locale.ROOT).contains("cloudflare"))
                || response.header("cf-ray") != null;
        if (!maybeCloudflare) {
            return false;
        }
        try {
            final String preview = response.peekBody(8192L).string().toLowerCase(Locale.ROOT);
            return preview.contains("just a moment")
                    || preview.contains("/cdn-cgi/challenge-platform/")
                    || preview.contains("cf-browser-verification")
                    || preview.contains("attention required!")
                    || preview.contains("verify you are human");
        } catch (final IOException ignored) {
            return false;
        }
    }

    @Nullable
    private static AntiBotException getBlock(@NonNull final okhttp3.Response response,
                                             @NonNull final String url) {
        final String challengeUrl = response.header(CHALLENGE_URL_HEADER);
        if (challengeUrl != null) {
            return new ReCaptchaException(-1, "Bot check requested", url, challengeUrl);
        }
        if (isCloudflareChallenge(response)) {
            final HttpUrl requestUrl = response.request().url();
            return new ReCaptchaException(-1, "Cloudflare challenge requested", url,
                    "GET".equals(response.request().method())
                            ? requestUrl.toString() : requestUrl.resolve("/").toString());
        }
        if (response.code() == 429) {
            return new AntiBotException(-1, "Rate limited (HTTP 429)", url, null);
        }
        return null;
    }


    /**
     * Returns any anti-bot block and reports a server-side (5xx) outcome to network
     * recovery. A plain 403/429 (including bot-check and challenge responses) is neither
     * a success nor a recovery failure: it says nothing about connection health, and
     * counting it would evict healthy connections during a rate-limit block. Success is
     * deliberately not reported here, at header time; callers report it only after the
     * body has been fully read (see {@link #reportSuccessAfterBodyRead(int)}), because a
     * connection that dies mid-body is not a healthy one.
     */
    @Nullable
    private AntiBotException reportHttpOutcome(
            @NonNull final okhttp3.Response response, @NonNull final String url) {
        if (response.code() >= 500) {
            QPlayNetworkRecovery.reportRequestFailure();
        }
        recordRateLimitCooldown(response, url);
        return getBlock(response, url);
    }

    /**
     * Starts a per-host cooldown after a plain 429, or a 403 that explicitly carries
     * {@code Retry-After}. Challenge responses (bot check / Cloudflare) are excluded:
     * once the user solves the challenge, the retry must go through immediately. A plain
     * 403 without {@code Retry-After} is also excluded, as it is often endpoint-specific
     * (private/geo/expired) and must not block the whole host.
     */
    private void recordRateLimitCooldown(@NonNull final okhttp3.Response response,
                                         @NonNull final String url) {
        final int code = response.code();
        final String retryAfter = response.header("Retry-After");
        final boolean plainRateLimit = code == 429
                && response.header(CHALLENGE_URL_HEADER) == null
                && !isCloudflareChallenge(response);
        final boolean forbiddenWithRetryAfter = code == 403 && retryAfter != null
                && NetworkRetryPolicy.parseRetryAfterMs(retryAfter,
                        System.currentTimeMillis()) >= 0L;
        if (!plainRateLimit && !forbiddenWithRetryAfter) {
            return;
        }
        final HttpUrl httpUrl = HttpUrl.parse(url);
        if (httpUrl == null) {
            return;
        }
        final String host = httpUrl.host();
        final long nowNanos = System.nanoTime();
        // Escalation only builds on a recent rate limit; an old one starts fresh.
        final HostCooldown previous = hostCooldowns.get(host);
        final int consecutive = previous != null
                && nowNanos - previous.lastRateLimitNanos
                        < TimeUnit.MINUTES.toNanos(10L)
                ? previous.consecutiveRateLimits + 1 : 1;
        final long cooldownMs = NetworkRetryPolicy.rateLimitCooldownMs(
                retryAfter, System.currentTimeMillis(), consecutive);
        hostCooldowns.put(host, new HostCooldown(
                nowNanos + TimeUnit.MILLISECONDS.toNanos(cooldownMs), nowNanos, consecutive));
        if (hostCooldowns.size() > 64) {
            hostCooldowns.values().removeIf(cooldown -> cooldown.untilNanos <= nowNanos);
        }
        Log.w("DownloaderImpl", "HTTP " + code + " from " + host + "; backing off that host for "
                + (cooldownMs / 1_000L) + "s (rate limit #" + consecutive + ")");
    }

    /**
     * Fails fast, without any network traffic, while {@code url}'s host is in a 429/403
     * cooldown. One map lookup on the normal path; never sleeps or queues.
     */
    private void checkHostCooldown(@NonNull final String url) throws AntiBotException {
        final HttpUrl httpUrl = HttpUrl.parse(url);
        if (httpUrl == null) {
            return;
        }
        final HostCooldown cooldown = hostCooldowns.get(httpUrl.host());
        if (cooldown == null) {
            return;
        }
        final long remainingMs = TimeUnit.NANOSECONDS.toMillis(
                cooldown.untilNanos - System.nanoTime());
        if (remainingMs <= 0L) {
            hostCooldowns.remove(httpUrl.host(), cooldown);
            return;
        }
        throw new AntiBotException(-1, "Rate limited; backing off from " + httpUrl.host()
                + " for another " + ((remainingMs + 999L) / 1_000L) + "s", url, null);
    }

    /** Reports recovery success once a response body has been read to the end. */
    private static void reportSuccessAfterBodyRead(final int responseCode) {
        if (responseCode < 400) {
            QPlayNetworkRecovery.reportRequestSuccess();
        }
    }

    /** Milliseconds left until {@code deadlineNanos} (monotonic), never negative. */
    private static long remainingMs(final long deadlineNanos) {
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
    }

    private static void sleepBeforeRetry(final long delayMs, final String what)
            throws IOException {
        try {
            Thread.sleep(delayMs);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            final java.io.InterruptedIOException cancelled =
                    new java.io.InterruptedIOException(
                            "Interrupted while waiting to retry " + what);
            cancelled.initCause(interrupted);
            throw cancelled;
        }
    }

    /**
     * Client for a streaming call with a caller-supplied overall deadline: the call timeout
     * is the full deadline, while connect/read stalls are capped at 15s/30s (or the
     * deadline itself when that is shorter), instead of inheriting the full deadline.
     */
    private OkHttpClient boundedStreamingClient(final long timeoutMs) {
        final long boundedTimeoutMs = Math.max(1L, timeoutMs);
        return streamingClient.newBuilder()
                .callTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                .connectTimeout(Math.min(boundedTimeoutMs, 15_000L), TimeUnit.MILLISECONDS)
                .readTimeout(Math.min(boundedTimeoutMs, 30_000L), TimeUnit.MILLISECONDS)
                .build();
    }

    /**
     * Sets the default User-Agent and cookies and then the request specific {@code headers},
     * which override the defaults. Cookies of a solved challenge are added to a Cookie header
     * given by the extractor as well, as the challenge stays unsolved for requests without them.
     */
    private void applyHeaders(@NonNull final okhttp3.Request.Builder requestBuilder,
                              @NonNull final String url,
                              @NonNull final Map<String, List<String>> headers) {
        boolean hasUserAgent = false;
        String requestCookies = null;
        for (final Map.Entry<String, List<String>> pair : headers.entrySet()) {
            final String headerName = pair.getKey();
            final List<String> headerValueList = pair.getValue();
            if ("Cookie".equalsIgnoreCase(headerName)) {
                if (!headerValueList.isEmpty()) {
                    requestCookies = TextUtils.join("; ", headerValueList);
                }
                continue;
            }
            if ("User-Agent".equalsIgnoreCase(headerName)) {
                hasUserAgent = true;
            }
            if (headerValueList.size() > 1) {
                requestBuilder.removeHeader(headerName);
                for (final String headerValue : headerValueList) {
                    requestBuilder.addHeader(headerName, headerValue);
                }
            } else if (headerValueList.size() == 1) {
                requestBuilder.header(headerName, headerValueList.get(0));
            }
        }
        if (!hasUserAgent) {
            requestBuilder.header("User-Agent", USER_AGENT);
        }

        final String cookies = requestCookies == null
                ? getCookies(url) : addChallengeCookies(url, requestCookies);
        if (!cookies.isEmpty()) {
            requestBuilder.header("Cookie", cookies);
        }
    }

    /**
     * @return {@code requestCookies} followed by the cookies of a solved challenge for
     * {@code url} which they do not set themselves
     */
    @NonNull
    private static String addChallengeCookies(@NonNull final String url,
                                              @NonNull final String requestCookies) {
        final String challengeCookies = ChallengeCookies.get(url);
        if (challengeCookies == null) {
            return requestCookies;
        }
        final Set<String> names = CookieUtils.parseCookieHeader(requestCookies).keySet();
        final StringBuilder builder = new StringBuilder(requestCookies.trim());
        for (final String pair : challengeCookies.split(";")) {
            final String trimmed = pair.trim();
            final int separator = trimmed.indexOf('=');
            if (separator <= 0 || names.contains(trimmed.substring(0, separator).trim())) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append("; ");
            }
            builder.append(trimmed);
        }
        return builder.toString();
    }

    public String getCookie(final String key) {
        return mCookies.get(key);
    }

    public void setCookie(final String key, final String cookie) {
        mCookies.put(key, cookie);
    }

    public void removeCookie(final String key) {
        mCookies.remove(key);
    }

    public void updateYoutubeRestrictedModeCookies(final Context context) {
        final boolean restrictedModeEnabled = false;
        updateYoutubeRestrictedModeCookies(restrictedModeEnabled);
    }

    public void updateYoutubeRestrictedModeCookies(final boolean youtubeRestrictedModeEnabled) {
        if (youtubeRestrictedModeEnabled) {
            setCookie(YOUTUBE_RESTRICTED_MODE_COOKIE_KEY,
                    YOUTUBE_RESTRICTED_MODE_COOKIE);
        } else {
            removeCookie(YOUTUBE_RESTRICTED_MODE_COOKIE_KEY);
        }
        InfoCache.getInstance().clearCache();
    }

    /**
     * Get the size of the content that the url is pointing by firing a HEAD request.
     *
     * @param url an url pointing to the content
     * @return the size of the content, in bytes
     */
    public long getContentLength(final String url) throws IOException {
        try {
            final boolean isBilibili = BilibiliService.isBiliBiliDownloadUrl(url);
            final Map<String, List<String>> bilibiliHeaders = isBilibili ? BilibiliService.getUserAgentHeaders(WWW_REFERER) : null;
            final Response response = head(url, bilibiliHeaders);
            if (isBilibili && response.responseCode() >= 400) {
                // some Bilibili edge nodes do not implement HEAD,
                // fall back to a single byte range GET probe
                return getContentLengthViaRangeProbe(url, bilibiliHeaders);
            }
            return Long.parseLong(response.getHeader("Content-Length"));
        } catch (final NumberFormatException e) {
            throw new IOException("Invalid content length", e);
        } catch (final AntiBotException e) {
            throw new IOException(e);
        }
    }

    private long getContentLengthViaRangeProbe(final String url,
                                               @Nullable final Map<String, List<String>> headers)
            throws IOException, AntiBotException {
        final Map<String, List<String>> probeHeaders = new LinkedHashMap<>(headers);
        probeHeaders.put("Range", Collections.singletonList("bytes=0-0"));
        final Response response = get(url, probeHeaders);
        final String contentRange = response.getHeader("Content-Range");
        if (response.responseCode() == 206 && contentRange != null && contentRange.contains("/")) {
            return Long.parseLong(contentRange.substring(contentRange.lastIndexOf('/') + 1).trim());
        }
        return Long.parseLong(response.getHeader("Content-Length"));
    }

    @Override
    public Response execute(@NonNull final Request request)
            throws IOException, AntiBotException {
        checkHostCooldown(request.url());
        final String httpMethod = request.httpMethod();
        final String url = request.url();
        final Map<String, List<String>> headers = request.headers();
        final byte[] dataToSend = request.dataToSend();

        RequestBody requestBody = null;
        if (dataToSend != null) {
            requestBody = RequestBody.create(null, dataToSend);
        } else if (httpMethod.equals("POST")) {
            requestBody = RequestBody.create(null, "");
        }

        final okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .method(httpMethod, requestBody).url(url);
        applyHeaders(requestBuilder, url, headers);

        // Read once: a concurrent setCustomTimeout must not change this request halfway,
        // and a non-positive value is ignored instead of reaching OkHttp.
        final Integer customTimeoutSnapshot = customTimeout;
        // One overall extraction deadline for the whole request. Retries share it: each
        // attempt only gets the time still remaining, so retrying can never stretch a
        // 90s request into several consecutive 90s attempts.
        final long deadlineNanos = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(API_CALL_TIMEOUT_SECONDS);

        okhttp3.Response response = null;
        int retryCount = 0;
        int statusRetryCount = 0;
        while (response == null) {
            final long remainingMs = remainingMs(deadlineNanos);
            if (remainingMs <= 0L) {
                QPlayNetworkRecovery.reportRequestFailure();
                throw new java.io.InterruptedIOException(
                        "Extraction deadline of " + API_CALL_TIMEOUT_SECONDS
                                + "s exceeded for " + safeHost(url));
            }
            // Adaptive: first attempt snappy, retries get longer connect/read
            // budgets so a slow link succeeds instead of timing out repeatedly.
            final int attempt = retryCount + statusRetryCount;
            final OkHttpClient.Builder requestClientBuilder = client.newBuilder()
                    .connectTimeout(attempt == 0 ? 8 : attempt == 1 ? 12 : 15, TimeUnit.SECONDS)
                    .readTimeout(attempt == 0 ? 15 : attempt == 1 ? 25 : 30, TimeUnit.SECONDS)
                    .writeTimeout(attempt == 0 ? 10 : 15, TimeUnit.SECONDS)
                    .callTimeout(remainingMs, TimeUnit.MILLISECONDS)
                    .followRedirects(request.followRedirects())
                    .followSslRedirects(request.followRedirects());
            if (customTimeoutSnapshot != null && customTimeoutSnapshot > 0) {
                requestClientBuilder.readTimeout(customTimeoutSnapshot, TimeUnit.SECONDS);
            }
            try {
                response = requestClientBuilder.build()
                        .newCall(requestBuilder.build()).execute();
            } catch (final IOException failure) {
                if (!NetworkRetryPolicy.shouldRetry(httpMethod, failure, retryCount)) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                final long delayMs = NetworkRetryPolicy.retryDelayMs(retryCount + 1);
                if (remainingMs(deadlineNanos) <= delayMs) {
                    // No room for another attempt inside the overall deadline.
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                retryCount++;
                Log.w("DownloaderImpl", "Transient " + httpMethod + " network failure; retry "
                        + retryCount + "/" + NetworkRetryPolicy.MAX_RETRIES
                        + " in " + delayMs + "ms for " + safeHost(url), failure);
                // Do NOT evict the shared pool on a single-host failure: one blocked
                // provider must not tear down healthy HTTP/2 or DoH sockets for others.
                sleepBeforeRetry(delayMs, "network request");
                continue;
            }
            if (NetworkRetryPolicy.shouldRetryStatus(
                    httpMethod, response.code(), statusRetryCount)) {
                // -1: Retry-After asks for a long wait; stop and deliver this response.
                final long delayMs = NetworkRetryPolicy.statusRetryDelayMs(
                        statusRetryCount + 1, response.header("Retry-After"),
                        System.currentTimeMillis());
                if (delayMs >= 0L && remainingMs(deadlineNanos) > delayMs) {
                    // Intermediate 502/503/504 attempts are not reported to recovery;
                    // only the final outcome counts, so one request cannot by itself
                    // build a whole failure streak.
                    Log.w("DownloaderImpl", "Transient HTTP " + response.code() + " for "
                            + httpMethod + "; retry " + (statusRetryCount + 1) + "/"
                            + NetworkRetryPolicy.MAX_STATUS_RETRIES + " in " + delayMs
                            + "ms for " + safeHost(url));
                    statusRetryCount++;
                    response.close();
                    response = null;
                    sleepBeforeRetry(delayMs, "network request");
                }
            }
        }


        final AntiBotException block = reportHttpOutcome(response, url);
        if (block != null) {
            response.close();
            throw block;
        }

        final ResponseBody body = response.body();
        String responseBodyToReturn = null;
        byte[] rawBodyBytes = null;

        try {
            if (body != null) {
                rawBodyBytes = body.bytes(); // Read the raw bytes from the response body
                responseBodyToReturn = new String(rawBodyBytes, StandardCharsets.UTF_8); // Convert bytes to string
                // The body is closed after body.bytes() is called.
            }
        } catch (final IOException bodyFailure) {
            // A 5xx already reported its failure at header time; do not count it twice.
            if (response.code() < 500) {
                QPlayNetworkRecovery.reportRequestFailure();
            }
            throw bodyFailure;
        } finally {
            if (body != null) {
                body.close(); // Ensure the body is closed even if bytes() throws an IOException
            }
        }
        // Only now, with the body fully read, is this a recovery success.
        reportSuccessAfterBodyRead(response.code());

        final String latestUrl = response.request().url().toString();
        return new Response(response.code(), response.message(), response.headers().toMultimap(),
                responseBodyToReturn, rawBodyBytes, latestUrl);
    }

    /**
     * Streaming POST: returns the body as a stream (okhttp {@code byteStream()}) instead of reading
     * it whole, so a large SABR media batch (50-150MB at 4K) is not buffered into one byte[] (that
     * was OOM-ing the 512MB heap). Mirrors execute()'s request building; caller closes the result.
     */
    @Override
    public StreamingResponse getStreaming(final String url,
                                          @Nullable final Map<String, List<String>> headers,
                                          @Nullable final Localization localization)
            throws IOException, AntiBotException {
        return executeStreaming(Request.newBuilder().get(url).headers(headers)
                .localization(localization).build());
    }

    @Override
    public StreamingResponse getStreaming(final String url,
                                          @Nullable final Map<String, List<String>> headers,
                                          @Nullable final Localization localization,
                                          final long timeoutMs)
            throws IOException, AntiBotException {
        final long boundedTimeoutMs = Math.max(1L, timeoutMs);
        return executeStreaming(Request.newBuilder().get(url).headers(headers)
                        .localization(localization).build(),
                boundedStreamingClient(boundedTimeoutMs),
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(boundedTimeoutMs));
    }

    @Override
    public StreamingResponse postStreaming(final String url,
                                           @Nullable final Map<String, List<String>> headers,
                                           @Nullable final byte[] dataToSend,
                                           @Nullable final Localization localization)
            throws IOException, AntiBotException {
        return executeStreaming(Request.newBuilder().post(url, dataToSend).headers(headers)
                .localization(localization).build());
    }

    @Override
    public StreamingResponse postStreaming(final String url,
                                           @Nullable final Map<String, List<String>> headers,
                                           @Nullable final byte[] dataToSend,
                                           @Nullable final Localization localization,
                                           final long timeoutMs)
            throws IOException, AntiBotException {
        final long boundedTimeoutMs = Math.max(1L, timeoutMs);
        return executeStreaming(Request.newBuilder().post(url, dataToSend).headers(headers)
                        .localization(localization).build(),
                boundedStreamingClient(boundedTimeoutMs),
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(boundedTimeoutMs));
    }

    private StreamingResponse executeStreaming(@NonNull final Request request)
            throws IOException, AntiBotException {
        // Unbounded variant: separate streaming client (call timeout off, connect 15s,
        // read 30s) and no overall deadline; retries are still count-bounded.
        return executeStreaming(request, streamingClient, 0L);
    }

    /**
     * @param deadlineNanos overall deadline shared by all attempts, or 0 for none. When set,
     *                      each attempt's call timeout is only the time remaining, so a
     *                      retry never resets the caller's deadline. Note the call timeout
     *                      also covers the caller reading the returned stream.
     */
    private StreamingResponse executeStreaming(@NonNull final Request request,
                                                @NonNull final OkHttpClient requestClient,
                                                final long deadlineNanos)
            throws IOException, AntiBotException {
        checkHostCooldown(request.url());
        final String url = request.url();
        final Map<String, List<String>> headers = request.headers();
        final byte[] data = request.dataToSend();
        final RequestBody requestBody = data == null
                ? ("POST".equals(request.httpMethod()) ? RequestBody.create(null, new byte[0]) : null)
                : RequestBody.create(null, data);
        final okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .method(request.httpMethod(), requestBody).url(url);
        applyHeaders(requestBuilder, url, headers);
        okhttp3.Response response = null;
        int retryCount = 0;
        int statusRetryCount = 0;
        while (response == null) {
            OkHttpClient attemptClient = requestClient;
            if (deadlineNanos != 0L) {
                final long remainingMs = remainingMs(deadlineNanos);
                if (remainingMs <= 0L) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw new java.io.InterruptedIOException(
                            "Streaming deadline exceeded for " + safeHost(url));
                }
                attemptClient = requestClient.newBuilder()
                        .callTimeout(remainingMs, TimeUnit.MILLISECONDS)
                        .build();
            }
            try {
                response = attemptClient.newCall(requestBuilder.build()).execute();
            } catch (final IOException failure) {
                if (!NetworkRetryPolicy.shouldRetry(request.httpMethod(), failure, retryCount)) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                final long delayMs = NetworkRetryPolicy.retryDelayMs(retryCount + 1);
                if (deadlineNanos != 0L && remainingMs(deadlineNanos) <= delayMs) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                retryCount++;
                sleepBeforeRetry(delayMs, "streaming request");
                continue;
            }
            if (NetworkRetryPolicy.shouldRetryStatus(
                    request.httpMethod(), response.code(), statusRetryCount)) {
                // -1: Retry-After asks for a long wait; stop and deliver this response.
                final long delayMs = NetworkRetryPolicy.statusRetryDelayMs(
                        statusRetryCount + 1, response.header("Retry-After"),
                        System.currentTimeMillis());
                if (delayMs >= 0L
                        && (deadlineNanos == 0L || remainingMs(deadlineNanos) > delayMs)) {
                    Log.w("DownloaderImpl", "Transient HTTP " + response.code() + " for "
                            + request.httpMethod() + " streaming; retry "
                            + (statusRetryCount + 1) + "/"
                            + NetworkRetryPolicy.MAX_STATUS_RETRIES + " in " + delayMs
                            + "ms for " + safeHost(url));
                    statusRetryCount++;
                    response.close();
                    response = null;
                    sleepBeforeRetry(delayMs, "streaming request");
                }
            }
        }
        final AntiBotException block = reportHttpOutcome(response, url);
        if (block != null) {
            response.close();
            throw block;
        }
        final ResponseBody body = response.body();
        final InputStream rawStream = body == null
                ? new ByteArrayInputStream(new byte[0]) : body.byteStream();
        // Success is reported only when the caller reads the stream to EOF; a stream
        // abandoned or dying mid-body reports nothing or a failure respectively.
        // StreamingResponse.close() closes this stream -> closes the okhttp body + connection.
        final InputStream stream = new RecoveryReportingInputStream(rawStream, response.code());
        return new StreamingResponse(response.code(), response.headers().toMultimap(), stream);
    }

    /**
     * Reports the streaming outcome to network recovery exactly once: success on EOF for
     * a &lt;400 response, failure on a read error (unless the 5xx status already reported
     * one at header time). Closing early reports neither.
     */
    private static final class RecoveryReportingInputStream extends FilterInputStream {
        private final int responseCode;
        private final AtomicBoolean reported = new AtomicBoolean(false);

        RecoveryReportingInputStream(@NonNull final InputStream in, final int responseCode) {
            super(in);
            this.responseCode = responseCode;
        }

        private int track(final int readResult) {
            if (readResult == -1 && reported.compareAndSet(false, true)) {
                reportSuccessAfterBodyRead(responseCode);
            }
            return readResult;
        }

        private IOException trackFailure(final IOException failure) {
            if (responseCode < 500 && reported.compareAndSet(false, true)) {
                QPlayNetworkRecovery.reportRequestFailure();
            }
            return failure;
        }

        @Override
        public int read() throws IOException {
            try {
                return track(super.read());
            } catch (final IOException failure) {
                throw trackFailure(failure);
            }
        }

        @Override
        public int read(@NonNull final byte[] buffer) throws IOException {
            try {
                return track(super.read(buffer));
            } catch (final IOException failure) {
                throw trackFailure(failure);
            }
        }

        @Override
        public int read(@NonNull final byte[] buffer, final int offset, final int length)
                throws IOException {
            try {
                return track(super.read(buffer, offset, length));
            } catch (final IOException failure) {
                throw trackFailure(failure);
            }
        }
    }

    public CancellableCall executeAsync(@NonNull final Request request, @NonNull final Downloader.AsyncCallback callback) {
        final String httpMethod = request.httpMethod();
        final String url = request.url();
        final Map<String, List<String>> headers = request.headers();
        final byte[] dataToSend = request.dataToSend();

        RequestBody requestBody = null;
        if (dataToSend != null) {
            requestBody = RequestBody.create(null, dataToSend);
        } else if ("POST".equals(httpMethod)) {
            requestBody = RequestBody.create(null, new byte[0]);
        }

        final okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .method(httpMethod, requestBody).url(url);
        applyHeaders(requestBuilder, url, headers);

        // Read once and ignore non-positive values, as in execute().
        final Integer customTimeoutSnapshot = customTimeout;
        // One overall deadline shared by the first attempt and every scheduled retry;
        // a retry only gets the time still remaining (see onFailure below).
        final long deadlineNanos = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(API_CALL_TIMEOUT_SECONDS);
        final OkHttpClient.Builder requestClientBuilder = client.newBuilder()
                .callTimeout(API_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(request.followRedirects())
                .followSslRedirects(request.followRedirects());
        if (customTimeoutSnapshot != null && customTimeoutSnapshot > 0) {
            requestClientBuilder.readTimeout(customTimeoutSnapshot, TimeUnit.SECONDS);
        }
        final OkHttpClient tmpClient = requestClientBuilder.build();

        final Call call = tmpClient.newCall(requestBuilder.build());
        // A DNS retry replaces the okhttp call, so cancel() must reach the current one.
        final AtomicReference<Call> currentCall = new AtomicReference<>(call);
        final AtomicReference<ScheduledFuture<?>> pendingRetry = new AtomicReference<>();
        // Callback-once guard: the deadline task, a late onFailure/onResponse and a
        // cancellation can all race to terminate this request; exactly one may deliver.
        final AtomicBoolean callbackDelivered = new AtomicBoolean(false);
        final AtomicReference<ScheduledFuture<?>> deadlineTask = new AtomicReference<>();
        final CancellableCall cancellableCall = new CancellableCall(call) {
            private volatile boolean cancelled = false;

            @Override
            public void cancel() {
                cancelled = true;
                final ScheduledFuture<?> scheduled = pendingRetry.getAndSet(null);
                if (scheduled != null) scheduled.cancel(false);
                final ScheduledFuture<?> deadline = deadlineTask.getAndSet(null);
                if (deadline != null) deadline.cancel(false);
                currentCall.get().cancel();
            }

            @Override
            public boolean isCancelled() {
                return cancelled || currentCall.get().isCanceled();
            }
        };
        final YoutubePlayerResponseCache responseCache = youtubePlayerResponseCache;
        if (responseCache != null && responseCache.handles(url)) {
            final byte[] cachedBody = responseCache.read(url, headers, dataToSend);
            if (cachedBody != null) {
                try {
                    if (callbackDelivered.compareAndSet(false, true)) {
                        callback.onSuccess(new Response(200, "OK", Collections.emptyMap(),
                                new String(cachedBody, StandardCharsets.UTF_8), cachedBody, url));
                    }
                } catch (final Exception e) {
                    // Callback-once: a throwing success callback must not also get onError.
                    Log.e("DownloaderImpl", "Async success callback failed for " + safeHost(url), e);
                } finally {
                    cancellableCall.setFinished();
                }
                return cancellableCall;
            }
        }
        // Fail fast during a 429/403 host cooldown (after the cache check above, so a
        // cached response is still served instantly). No network traffic is sent.
        try {
            checkHostCooldown(url);
        } catch (final AntiBotException rateLimited) {
            try {
                if (callbackDelivered.compareAndSet(false, true)) {
                    callback.onError(rateLimited);
                }
            } catch (final Exception e) {
                Log.e("DownloaderImpl", "Async rate-limit callback failed for "
                        + safeHost(url), e);
            } finally {
                cancellableCall.setFinished();
            }
            return cancellableCall;
        }
        // Overall deadline task: per-attempt call timeouts already bound each try, but a
        // request sitting in retry backoff (or a call whose timeout was extended by a
        // retry) must still terminate at the one logical deadline. On expiry it cancels
        // any pending retry and the in-flight call, then delivers the error exactly once
        // (callbackDelivered); a late onFailure/onResponse then delivers nothing.
        try {
            deadlineTask.set(RETRY_SCHEDULER.schedule(() -> {
                if (cancellableCall.isCancelled()
                        || !callbackDelivered.compareAndSet(false, true)) {
                    return;
                }
                final ScheduledFuture<?> scheduled = pendingRetry.getAndSet(null);
                if (scheduled != null) scheduled.cancel(false);
                currentCall.get().cancel();
                QPlayNetworkRecovery.reportRequestFailure();
                try {
                    callback.onError(new java.io.InterruptedIOException(
                            "Extraction deadline of " + API_CALL_TIMEOUT_SECONDS
                                    + "s exceeded for " + safeHost(url)));
                } catch (final Exception callbackError) {
                    Log.e("DownloaderImpl",
                            "Async deadline error callback failed for " + safeHost(url),
                            callbackError);
                } finally {
                    cancellableCall.setFinished();
                }
            }, API_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } catch (final java.util.concurrent.RejectedExecutionException rejected) {
            // Per-attempt call timeouts still bound the request; only the hard
            // backoff-spanning deadline is lost.
            Log.w("DownloaderImpl", "Could not schedule async deadline task", rejected);
        }
        call.enqueue(new Callback() {
            private int retryCount = 0;
            private int statusRetryCount = 0;

            private void cancelDeadlineTask() {
                final ScheduledFuture<?> deadline = deadlineTask.getAndSet(null);
                if (deadline != null) deadline.cancel(false);
            }

            @Override
            public void onFailure(final Call failedCall, final IOException failure) {
                if (cancellableCall.isCancelled() || callbackDelivered.get()) {
                    // Cancelled, or the deadline task already delivered the error.
                    cancellableCall.setFinished();
                    return;
                }
                final long delayMs = NetworkRetryPolicy.retryDelayMs(retryCount + 1);
                if (NetworkRetryPolicy.shouldRetry(httpMethod, failure, retryCount)
                        && remainingMs(deadlineNanos) > delayMs) {
                    retryCount++;
                    try {
                        final ScheduledFuture<?> scheduled = RETRY_SCHEDULER.schedule(() -> {
                            pendingRetry.set(null);
                            if (cancellableCall.isCancelled() || callbackDelivered.get()) {
                                cancellableCall.setFinished();
                                return;
                            }
                            final long retryRemainingMs = remainingMs(deadlineNanos);
                            if (retryRemainingMs <= 0L) {
                                if (callbackDelivered.compareAndSet(false, true)) {
                                    cancelDeadlineTask();
                                    QPlayNetworkRecovery.reportRequestFailure();
                                    try {
                                        callback.onError(new java.io.InterruptedIOException(
                                                "Extraction deadline of "
                                                        + API_CALL_TIMEOUT_SECONDS
                                                        + "s exceeded for " + safeHost(url)));
                                    } catch (final Exception callbackError) {
                                        Log.e("DownloaderImpl",
                                                "Async network error callback failed for "
                                                        + safeHost(url), callbackError);
                                    }
                                }
                                cancellableCall.setFinished();
                                return;
                            }
                            // Not failedCall.clone(): that would reuse the full 90s call
                            // timeout and reset the overall deadline on every retry.
                            final Call retry = tmpClient.newBuilder()
                                    .callTimeout(retryRemainingMs, TimeUnit.MILLISECONDS)
                                    .build()
                                    .newCall(failedCall.request());
                            currentCall.set(retry);
                            if (cancellableCall.isCancelled()) {
                                retry.cancel();
                                cancellableCall.setFinished();
                                return;
                            }
                            retry.enqueue(this);
                        }, delayMs, TimeUnit.MILLISECONDS);
                        pendingRetry.set(scheduled);
                        if (cancellableCall.isCancelled()) {
                            final ScheduledFuture<?> pending = pendingRetry.getAndSet(null);
                            if (pending != null) pending.cancel(false);
                            cancellableCall.setFinished();
                            return;
                        }
                        Log.w("DownloaderImpl", "Scheduling transient " + httpMethod + " retry "
                                + retryCount + "/" + NetworkRetryPolicy.MAX_RETRIES + " in "
                                + delayMs + "ms for " + safeHost(url), failure);
                        return;
                    } catch (final java.util.concurrent.RejectedExecutionException rejected) {
                        Log.w("DownloaderImpl", "Could not schedule a network retry", rejected);
                    }
                }
                try {
                    if (callbackDelivered.compareAndSet(false, true)) {
                        cancelDeadlineTask();
                        QPlayNetworkRecovery.reportRequestFailure();
                        callback.onError(failure);
                    }
                } catch (final Exception callbackError) {
                    Log.e("DownloaderImpl", "Async network error callback failed for " + safeHost(url),
                            callbackError);
                } finally {
                    cancellableCall.setFinished();
                }
            }

            @Override
            public void onResponse(Call call, okhttp3.Response response) throws IOException {
                boolean callbackInvoked = false;
                // False only while a status retry is pending: the request is not finished.
                boolean terminal = true;
                try {
                    // Status retry (502/503/504 on GET/HEAD, max two) via the retry
                    // scheduler, never blocking this dispatcher thread. Checked before
                    // reportHttpOutcome so intermediate attempts are not reported to
                    // recovery; only the final outcome counts.
                    // -1: Retry-After asks for a long wait; stop, deliver this response.
                    final long statusDelayMs = NetworkRetryPolicy.statusRetryDelayMs(
                            statusRetryCount + 1, response.header("Retry-After"),
                            System.currentTimeMillis());
                    if (!cancellableCall.isCancelled() && !callbackDelivered.get()
                            && statusDelayMs >= 0L
                            && NetworkRetryPolicy.shouldRetryStatus(
                                    httpMethod, response.code(), statusRetryCount)
                            && remainingMs(deadlineNanos) > statusDelayMs) {
                        try {
                            final ScheduledFuture<?> scheduled = RETRY_SCHEDULER.schedule(() -> {
                                pendingRetry.set(null);
                                if (cancellableCall.isCancelled() || callbackDelivered.get()) {
                                    cancellableCall.setFinished();
                                    return;
                                }
                                final long retryRemainingMs = remainingMs(deadlineNanos);
                                if (retryRemainingMs <= 0L) {
                                    if (callbackDelivered.compareAndSet(false, true)) {
                                        cancelDeadlineTask();
                                        QPlayNetworkRecovery.reportRequestFailure();
                                        try {
                                            callback.onError(
                                                    new java.io.InterruptedIOException(
                                                            "Extraction deadline of "
                                                                    + API_CALL_TIMEOUT_SECONDS
                                                                    + "s exceeded for "
                                                                    + safeHost(url)));
                                        } catch (final Exception callbackError) {
                                            Log.e("DownloaderImpl",
                                                    "Async network error callback failed for "
                                                            + safeHost(url), callbackError);
                                        }
                                    }
                                    cancellableCall.setFinished();
                                    return;
                                }
                                final Call retry = tmpClient.newBuilder()
                                        .callTimeout(retryRemainingMs, TimeUnit.MILLISECONDS)
                                        .build()
                                        .newCall(call.request());
                                currentCall.set(retry);
                                if (cancellableCall.isCancelled()) {
                                    retry.cancel();
                                    cancellableCall.setFinished();
                                    return;
                                }
                                retry.enqueue(this);
                            }, statusDelayMs, TimeUnit.MILLISECONDS);
                            pendingRetry.set(scheduled);
                            statusRetryCount++;
                            terminal = false;
                            Log.w("DownloaderImpl", "Transient HTTP " + response.code()
                                    + " for " + httpMethod + "; retry " + statusRetryCount
                                    + "/" + NetworkRetryPolicy.MAX_STATUS_RETRIES + " in "
                                    + statusDelayMs + "ms for " + safeHost(url));
                            return;
                        } catch (final java.util.concurrent.RejectedExecutionException rejected) {
                            Log.w("DownloaderImpl", "Could not schedule a status retry",
                                    rejected);
                            // Fall through and deliver this response as final.
                        }
                    }

                    final AntiBotException block = reportHttpOutcome(response, url);
                    if (block != null) {
                        if (callbackDelivered.compareAndSet(false, true)) {
                            cancelDeadlineTask();
                            callbackInvoked = true;
                            callback.onError(block);
                        }
                        return;
                    }

                    final ResponseBody body = response.body();
                    String responseBodyToReturn = null;
                    byte[] rawBodyBytes = null;

                    if (body != null) {
                        // Once response headers arrive, OkHttp reports body-read failures here,
                        // not through onFailure. Route them through the same task error callback.
                        rawBodyBytes = body.bytes();
                        responseBodyToReturn = new String(rawBodyBytes, StandardCharsets.UTF_8);
                    }
                    // Only now, with the body fully read, is this a recovery success.
                    reportSuccessAfterBodyRead(response.code());

                    if (responseCache != null && responseCache.handles(url)
                            && response.isSuccessful() && rawBodyBytes != null) {
                        responseCache.write(url, headers, dataToSend, rawBodyBytes);
                    }

                    final String latestUrl = response.request().url().toString();
                    final Response newPipeResponse = new Response(response.code(), response.message(),
                            response.headers().toMultimap(), responseBodyToReturn, rawBodyBytes, latestUrl);

                    if (callbackDelivered.compareAndSet(false, true)) {
                        cancelDeadlineTask();
                        callbackInvoked = true;
                        callback.onSuccess(newPipeResponse);
                    }
                } catch (final Exception e) {
                    // A body-read failure counts (unless a 5xx already reported at header
                    // time, or the deadline task already delivered); an exception thrown
                    // by the success callback itself must not also report a failure.
                    if (e instanceof IOException && !callbackInvoked
                            && response.code() < 500 && !callbackDelivered.get()) {
                        QPlayNetworkRecovery.reportRequestFailure();
                    }
                    Log.e("DownloaderImpl", "Failed while processing HTTP response for " + url, e);
                    if (!callbackInvoked
                            && callbackDelivered.compareAndSet(false, true)) {
                        cancelDeadlineTask();
                        callbackInvoked = true;
                        try {
                            callback.onError(e);
                        } catch (final Exception callbackError) {
                            Log.e("DownloaderImpl", "Async error callback failed for " + url,
                                    callbackError);
                        }
                    }
                } finally {
                    response.close();
                    if (terminal) {
                        cancellableCall.setFinished();
                    }
                }
            }
        });
        return cancellableCall;
    }
}
