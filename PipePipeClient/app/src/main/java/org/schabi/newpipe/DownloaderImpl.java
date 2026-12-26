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

    private static final long API_CALL_TIMEOUT_SECONDS = 90L;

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
    private final OkHttpClient client;
    private final OkHttpClient dohClient;
    private volatile Integer customTimeout;
    @Nullable
    private volatile YoutubePlayerResponseCache youtubePlayerResponseCache;

    private DownloaderImpl(final OkHttpClient.Builder builder) {
        final OkHttpClient baseClient = builder
                .addNetworkInterceptor(BOT_CHECK_INTERCEPTOR)
                .addNetworkInterceptor(NETWORK_INFO_INTERCEPTOR)
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();

        // DNS-over-HTTPS is restricted to Bilibili-owned service and media domains.
        // YouTube and every other extractor continue to use the original resolver.
        final Dns originalDns = baseClient.dns();
        this.dohClient = baseClient.newBuilder()
                .dns(Dns.SYSTEM)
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
        final Dns bilibiliDohWithFailover = hostname -> {
            try {
                final List<InetAddress> cloudflare = cloudflareBilibiliDoh.lookup(hostname);
                if (cloudflare != null && !cloudflare.isEmpty()) {
                    return cloudflare;
                }
            } catch (final UnknownHostException ignored) {
                // Try Google's resolver before falling back to the device DNS.
            }
            return googleBilibiliDoh.lookup(hostname);
        };

        this.client = baseClient.newBuilder()
                .dns(new BilibiliScopedDns(originalDns, bilibiliDohWithFailover))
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
        this.customTimeout = value;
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
    @Nullable
    private static AntiBotException getBlock(@NonNull final okhttp3.Response response,
                                             @NonNull final String url) {
        final String challengeUrl = response.header(CHALLENGE_URL_HEADER);
        if (challengeUrl != null) {
            return new ReCaptchaException(-1, "Bot check requested", url, challengeUrl);
        }
        if ("challenge".equalsIgnoreCase(response.header("cf-mitigated"))) {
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
     * Reports the real outcome to network recovery and returns any anti-bot
     * block. A 403/429/5xx or bot-check response must count as a failure,
     * otherwise recovery never triggers for server-side intermittent errors.
     */
    @Nullable
    private static AntiBotException reportHttpOutcome(
            @NonNull final okhttp3.Response response, @NonNull final String url) {
        final AntiBotException block = getBlock(response, url);
        if (block != null || response.code() == 429 || response.code() >= 500) {
            QPlayNetworkRecovery.reportRequestFailure();
        } else if (response.code() < 400) {
            QPlayNetworkRecovery.reportRequestSuccess();
        }
        return block;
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

        okhttp3.Response response = null;
        final OkHttpClient.Builder requestClientBuilder = client.newBuilder()
                .callTimeout(API_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(request.followRedirects())
                .followSslRedirects(request.followRedirects());
        if (customTimeout != null) {
            requestClientBuilder.readTimeout(customTimeout, TimeUnit.SECONDS);
        }
        final OkHttpClient tmpClient = requestClientBuilder.build();

        int retryCount = 0;
        while (response == null) {
            try {
                response = tmpClient.newCall(requestBuilder.build()).execute();
            } catch (final IOException failure) {
                if (!NetworkRetryPolicy.shouldRetry(httpMethod, failure, retryCount)) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                retryCount++;
                final long delayMs = NetworkRetryPolicy.retryDelayMs(retryCount);
                Log.w("DownloaderImpl", "Transient " + httpMethod + " network failure; retry "
                        + retryCount + "/" + NetworkRetryPolicy.MAX_RETRIES
                        + " in " + delayMs + "ms for " + safeHost(url), failure);
                try {
                    Thread.sleep(delayMs);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    final java.io.InterruptedIOException cancelled =
                            new java.io.InterruptedIOException("Interrupted while waiting to retry network request");
                    cancelled.initCause(interrupted);
                    throw cancelled;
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
            QPlayNetworkRecovery.reportRequestFailure();
            throw bodyFailure;
        } finally {
            if (body != null) {
                body.close(); // Ensure the body is closed even if bytes() throws an IOException
            }
        }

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
        final long boundedTimeoutMs = Math.max(1, timeoutMs);
        final OkHttpClient boundedClient = client.newBuilder()
                .callTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                .connectTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                .build();
        return executeStreaming(Request.newBuilder().get(url).headers(headers)
                .localization(localization).build(), boundedClient);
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

    private StreamingResponse executeStreaming(@NonNull final Request request)
            throws IOException, AntiBotException {
        return executeStreaming(request, client);
    }

    private StreamingResponse executeStreaming(@NonNull final Request request,
                                                @NonNull final OkHttpClient requestClient)
            throws IOException, AntiBotException {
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
        while (response == null) {
            try {
                response = requestClient.newCall(requestBuilder.build()).execute();
            } catch (final IOException failure) {
                if (!NetworkRetryPolicy.shouldRetry(request.httpMethod(), failure, retryCount)) {
                    QPlayNetworkRecovery.reportRequestFailure();
                    throw failure;
                }
                retryCount++;
                try {
                    Thread.sleep(NetworkRetryPolicy.retryDelayMs(retryCount));
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    final java.io.InterruptedIOException cancelled =
                            new java.io.InterruptedIOException("Interrupted while waiting to retry streaming request");
                    cancelled.initCause(interrupted);
                    throw cancelled;
                }
            }
        }
        final AntiBotException block = reportHttpOutcome(response, url);
        if (block != null) {
            response.close();
            throw block;
        }
        final ResponseBody body = response.body();
        final InputStream stream = body == null
                ? new ByteArrayInputStream(new byte[0]) : body.byteStream();
        // StreamingResponse.close() closes this stream -> closes the okhttp body + connection.
        return new StreamingResponse(response.code(), response.headers().toMultimap(), stream);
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

        final OkHttpClient.Builder requestClientBuilder = client.newBuilder()
                .callTimeout(API_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(request.followRedirects())
                .followSslRedirects(request.followRedirects());
        if (customTimeout != null) {
            requestClientBuilder.readTimeout(customTimeout, TimeUnit.SECONDS);
        }
        final OkHttpClient tmpClient = requestClientBuilder.build();

        final Call call = tmpClient.newCall(requestBuilder.build());
        // A DNS retry replaces the okhttp call, so cancel() must reach the current one.
        final AtomicReference<Call> currentCall = new AtomicReference<>(call);
        final AtomicReference<ScheduledFuture<?>> pendingRetry = new AtomicReference<>();
        final CancellableCall cancellableCall = new CancellableCall(call) {
            private volatile boolean cancelled = false;

            @Override
            public void cancel() {
                cancelled = true;
                final ScheduledFuture<?> scheduled = pendingRetry.getAndSet(null);
                if (scheduled != null) scheduled.cancel(false);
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
                    callback.onSuccess(new Response(200, "OK", Collections.emptyMap(),
                            new String(cachedBody, StandardCharsets.UTF_8), cachedBody, url));
                } catch (final Exception e) {
                    callback.onError(e);
                } finally {
                    cancellableCall.setFinished();
                }
                return cancellableCall;
            }
        }
        call.enqueue(new Callback() {
            private int retryCount = 0;

            @Override
            public void onFailure(final Call failedCall, final IOException failure) {
                if (cancellableCall.isCancelled()) {
                    cancellableCall.setFinished();
                    return;
                }
                if (NetworkRetryPolicy.shouldRetry(httpMethod, failure, retryCount)) {
                    retryCount++;
                    final long delayMs = NetworkRetryPolicy.retryDelayMs(retryCount);
                    try {
                        final ScheduledFuture<?> scheduled = RETRY_SCHEDULER.schedule(() -> {
                            pendingRetry.set(null);
                            if (cancellableCall.isCancelled()) {
                                cancellableCall.setFinished();
                                return;
                            }
                            final Call retry = failedCall.clone();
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
                    QPlayNetworkRecovery.reportRequestFailure();
                    callback.onError(failure);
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
                try {
                    final AntiBotException block = reportHttpOutcome(response, url);
                    if (block != null) {
                        callbackInvoked = true;
                        callback.onError(block);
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

                    if (responseCache != null && responseCache.handles(url)
                            && response.isSuccessful() && rawBodyBytes != null) {
                        responseCache.write(url, headers, dataToSend, rawBodyBytes);
                    }

                    final String latestUrl = response.request().url().toString();
                    final Response newPipeResponse = new Response(response.code(), response.message(),
                            response.headers().toMultimap(), responseBodyToReturn, rawBodyBytes, latestUrl);

                    callbackInvoked = true;
                    callback.onSuccess(newPipeResponse);
                } catch (final Exception e) {
                    if (e instanceof IOException) {
                        QPlayNetworkRecovery.reportRequestFailure();
                    }
                    Log.e("DownloaderImpl", "Failed while processing HTTP response for " + url, e);
                    if (!callbackInvoked) {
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
                    cancellableCall.setFinished();
                }
            }
        });
        return cancellableCall;
    }
}
