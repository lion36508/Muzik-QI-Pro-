package org.schabi.newpipe.extractor.services.rumble;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Rumble public, no-login routes. Zero browser:
 * feed/search = one fetch of the public server-rendered listing page
 * (Rumble has no official public search/feed API; the creator Live Stream
 * API and RAC API need an account key and only cover owned content),
 * stream = public oEmbed (watch link -> embed id + metadata) then the
 * public embedJS player JSON (ua mp4/hls urls). No per-item requests,
 * parsing is capped and de-duplicated. Private/paid/geo/Cloudflare walls
 * fail honestly instead of opening a web page.
 */
public final class RumbleApi {
    public static final String NAME = "Rumble";
    public static final String BASE = "https://rumble.com";
    public static final int PAGE_SIZE = 30;

    private static final Pattern EMBED_IN_URL = Pattern.compile(
            "rumble\\.com/embed/(v[A-Za-z0-9]+)");
    private static final Pattern WATCH_IN_URL = Pattern.compile(
            "rumble\\.com/(v(?!(?:ideos|ideo)\\b)[A-Za-z0-9]+"
                    + "(?:-[^/?#\\s\"'<>]*)?(?:\\.html)?)(?:[?#]|$|/)");
    private static final Pattern CARD_LINK = Pattern.compile(
            "(?:href=[\"']|\"url\"\\s*:\\s*\")(?:https?://(?:www\\.)?rumble\\.com)?/"
                    + "(v(?!(?:ideos|ideo)\\b)[A-Za-z0-9]+(?:-[^\"'<>\\s?#]*)?\\.html)");
    private static final Pattern EMBED_ID_IN_HTML = Pattern.compile(
            "rumble\\.com/embed/(v[A-Za-z0-9]+)");

    private RumbleApi() {
    }

    public static String feedUrl() {
        return BASE + "/videos";
    }

    /** Public listing fallbacks if /videos is walled or shape-changed. */
    public static String[] feedFallbackUrls() {
        return new String[]{BASE + "/videos", BASE + "/",
                BASE + "/search/video?q=trending"};
    }

    /**
     * Feed items with fallback: try each public listing until one returns
     * cards. A 403/429 on one route does not kill the whole source; if all
     * fail, the last clear error is thrown (no browser, no login).
     */
    public static List<StreamInfoItem> feedItems(final Downloader downloader,
                                                 final int serviceId)
            throws IOException, ExtractionException {
        ExtractionException lastError = null;
        for (final String url : feedFallbackUrls()) {
            try {
                final List<StreamInfoItem> items =
                        itemsFromHtml(serviceId, fetchPage(downloader, url));
                if (!items.isEmpty()) {
                    return items;
                }
            } catch (final ExtractionException e) {
                lastError = e;
            }
        }
        if (lastError != null) {
            throw lastError;
        }
        throw new ExtractionException(
                NAME + " returned no public videos for the feed right now.");
    }

    public static String searchUrl(final String query) {
        return BASE + "/search/video?q=" + encode(query);
    }

    public static String oembedUrl(final String watchUrl) {
        return BASE + "/api/Media/oembed.json?url=" + encode(watchUrl);
    }

    public static String embedJsUrl(final String embedId) {
        return BASE + "/embedJS/u3/?request=video&ver=2&v=" + encode(embedId);
    }

    public static String embedUrl(@Nullable final String embedId) {
        return embedId == null || embedId.isEmpty()
                ? BASE : BASE + "/embed/" + embedId + "/";
    }

    /** Stored id is "embed/v..." or the watch segment "v...-slug.html". */
    public static String watchUrl(@Nullable final String id) {
        if (id == null || id.isEmpty()) {
            return BASE;
        }
        if (id.startsWith("embed/")) {
            return BASE + "/" + id + "/";
        }
        return BASE + "/" + id;
    }

    @Nullable
    public static String idFromUrl(@Nullable final String url) {
        if (url == null) {
            return null;
        }
        final Matcher embed = EMBED_IN_URL.matcher(url);
        if (embed.find()) {
            return "embed/" + embed.group(1);
        }
        final Matcher watch = WATCH_IN_URL.matcher(url);
        return watch.find() ? watch.group(1) : null;
    }

    public static boolean acceptsUrl(@Nullable final String url) {
        return idFromUrl(url) != null;
    }

    @Nullable
    public static String embedIdFromHtml(@Nullable final String html) {
        if (html == null) {
            return null;
        }
        final Matcher matcher = EMBED_ID_IN_HTML.matcher(html.replace("\\/", "/"));
        return matcher.find() ? matcher.group(1) : null;
    }

    public static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    public static Map<String, List<String>> headers(final String referer) {
        final Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("User-Agent", Collections.singletonList(USER_AGENT));
        headers.put("Accept-Language", Collections.singletonList("en-US,en;q=0.9"));
        if (referer != null && !referer.isEmpty()) {
            headers.put("Referer", Collections.singletonList(referer));
        }
        return headers;
    }

    public static Map<String, String> streamHeaders() {
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", BASE + "/");
        headers.put("User-Agent", USER_AGENT);
        return headers;
    }

    /** One public page fetch; HTTP walls become clear errors, never a browser. */
    public static String fetchPage(final Downloader downloader, final String url)
            throws IOException, ExtractionException {
        if (downloader == null || url == null || url.isEmpty()) {
            throw new ExtractionException(NAME + " request could not be made.");
        }
        final Response response = downloader.get(url, headers(BASE + "/"));
        if (response == null) {
            throw new ExtractionException(NAME + " returned no response.");
        }
        if (org.schabi.newpipe.extractor.services.hub.HubJson.isCloudflareChallenge(response)) {
            throw new ExtractionException(NAME
                    + " requested a Cloudflare verification check that QPlay's browser-free"
                    + " app cannot solve. Try again later or switch networks.");
        }
        final int code = response.responseCode();
        if (code == 429) {
            throw new ExtractionException(NAME
                    + " is rate-limiting requests right now. Please wait and try again.");
        }
        if (code == 401 || code == 403) {
            throw new ExtractionException(NAME
                    + " refused this public request (HTTP " + code
                    + "). It may be geo-blocked, private, paid, or need sign-in there.");
        }
        if (code == 404 || code == 410) {
            throw new ExtractionException(NAME
                    + " could not find this content (HTTP " + code
                    + "). It may be deleted or private.");
        }
        if (code < 200 || code >= 300) {
            throw new ExtractionException(NAME + " request failed (HTTP " + code + ").");
        }
        return response.responseBody() == null ? "" : response.responseBody();
    }

    /** Video cards from a listing/search page, de-duplicated, capped. */
    public static List<StreamInfoItem> itemsFromHtml(final int serviceId,
                                                     @Nullable final String html) {
        final List<StreamInfoItem> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        final String unescaped = html.replace("\\/", "/")
                .replace("&quot;", "\"");
        final Set<String> seen = new LinkedHashSet<>();
        final Matcher matcher = CARD_LINK.matcher(unescaped);
        int scanned = 0;
        while (matcher.find() && out.size() < PAGE_SIZE && scanned++ < 1000) {
            final String segment = matcher.group(1);
            if (!seen.add(segment)) {
                continue;
            }
            final int from = Math.max(0, matcher.start() - 200);
            final int to = Math.min(unescaped.length(), matcher.end() + 2000);
            final String window = unescaped.substring(from, to);
            final boolean live = window.contains("video-item--live")
                    || window.contains(">LIVE<");
            final StreamInfoItem item = new StreamInfoItem(serviceId,
                    watchUrl(segment), titleFrom(window, segment),
                    live ? StreamType.LIVE_STREAM : StreamType.VIDEO_STREAM);
            item.setThumbnailUrl(firstMatch(window,
                    "(?:src|data-src)=[\"'](https://[^\"']+\\.(?:jpg|jpeg|png|webp)"
                            + "[^\"']*)[\"']"));
            final String author = firstMatch(window,
                    "href=[\"']/(?:c|user)/[^\"']+[\"'][^>]*>([^<]+)<");
            item.setUploaderName(author == null ? NAME : clean(author));
            final String authorPath = firstMatch(window,
                    "href=[\"'](/(?:c|user)/[^\"']+)[\"']");
            if (authorPath != null) {
                item.setUploaderUrl(BASE + authorPath);
            }
            item.setDuration(live ? -1 : durationFrom(window));
            item.setViewCount(viewsFrom(window));
            out.add(item);
        }
        return out;
    }

    private static String titleFrom(final String window, final String segment) {
        String title = firstMatch(window,
                "video-item--title[^>]*title=[\"']([^\"']+)[\"']");
        if (title == null) {
            title = firstMatch(window, "video-item--title[^>]*>([^<]+)<");
        }
        if (title == null) {
            title = firstMatch(window, "<img[^>]+alt=[\"']([^\"']+)[\"']");
        }
        if (title != null && !clean(title).isEmpty()) {
            return clean(title);
        }
        // Slug fallback: v7abc-my-video-title.html -> My video title
        String slug = segment.replaceFirst("^v[A-Za-z0-9]+-?", "")
                .replace(".html", "").replace('-', ' ').trim();
        if (slug.isEmpty()) {
            slug = NAME + " video";
        }
        return Character.toUpperCase(slug.charAt(0)) + slug.substring(1);
    }

    private static long durationFrom(final String window) {
        final String seconds = firstMatch(window,
                "video-item--duration[^>]*data-value=[\"'](\\d+)[\"']");
        if (seconds != null) {
            try {
                return Long.parseLong(seconds);
            } catch (final NumberFormatException ignored) {
                // fall through to text duration
            }
        }
        final String text = firstMatch(window, ">(\\d+:\\d{2}(?::\\d{2})?)<");
        return text == null ? -1 : parseClock(text);
    }

    public static long parseClock(@Nullable final String text) {
        if (text == null || text.trim().isEmpty()) {
            return -1;
        }
        long total = 0;
        for (final String part : text.split(":")) {
            try {
                final long value = Long.parseLong(part.trim());
                if (value < 0 || total > (Long.MAX_VALUE - value) / 60) {
                    return -1;
                }
                total = total * 60 + value;
            } catch (final NumberFormatException e) {
                return -1;
            }
        }
        return total;
    }

    private static long viewsFrom(final String window) {
        final String views = firstMatch(window,
                "([\\d.,]+\\s*[KMB]?)\\s*views");
        if (views == null) {
            return -1;
        }
        try {
            final String compact = views.replace(",", "").replace(" ", "");
            final char last = compact.charAt(compact.length() - 1);
            final double multiplier = last == 'K' ? 1_000d
                    : last == 'M' ? 1_000_000d : last == 'B' ? 1_000_000_000d : 1d;
            final String number = multiplier == 1d ? compact
                    : compact.substring(0, compact.length() - 1);
            return (long) (Double.parseDouble(number) * multiplier);
        } catch (final Exception e) {
            return -1;
        }
    }

    @Nullable
    public static String firstMatch(@Nullable final String text,
                                    @Nullable final String regex) {
        if (text == null || regex == null) {
            return null;
        }
        final Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE)
                .matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    public static String clean(@Nullable final String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ").trim();
    }

    public static String encode(final String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value,
                    StandardCharsets.UTF_8.name());
        } catch (final UnsupportedEncodingException e) {
            return "";
        }
    }
}
