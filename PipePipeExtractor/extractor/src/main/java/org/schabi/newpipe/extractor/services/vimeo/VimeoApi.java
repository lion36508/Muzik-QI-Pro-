package org.schabi.newpipe.extractor.services.vimeo;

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
 * Vimeo public, no-login routes. Zero browser:
 * feed = public Staff Picks MediaRSS (small XML, one fetch),
 * search = one fetch of the public search page (the official API needs an
 * OAuth/personal token, which QPlay does not collect),
 * stream = public player config JSON (player.vimeo.com/video/{id}/config:
 * request.files hls/progressive + video metadata), with the official
 * player page's inline window.playerConfig as the only fallback.
 * Private/password/paid/DRM/domain-locked videos expose no public stream
 * and fail honestly. Unlisted links keep their hash (id:hash).
 */
public final class VimeoApi {
    public static final String NAME = "Vimeo";
    public static final String BASE = "https://vimeo.com";
    public static final String PLAYER = "https://player.vimeo.com";
    public static final int PAGE_SIZE = 30;

    private static final Pattern PLAYER_IN_URL = Pattern.compile(
            "player\\.vimeo\\.com/video/(\\d+)");
    private static final Pattern COLLECTION_IN_URL = Pattern.compile(
            "vimeo\\.com/(?:channels|groups|album|showcase)/[^/?#]+"
                    + "/(?:videos/)?(\\d+)");
    private static final Pattern PLAIN_IN_URL = Pattern.compile(
            "vimeo\\.com/(\\d+)(?:/([A-Za-z0-9]{6,}))?(?:[?#]|$)");
    private static final Pattern HASH_PARAM = Pattern.compile(
            "[?&]h=([A-Za-z0-9]+)");
    private static final Pattern RSS_ITEM = Pattern.compile(
            "<item>(.*?)</item>", Pattern.DOTALL);
    private static final Pattern SEARCH_LINK = Pattern.compile(
            "href=[\"'](?:https?://(?:www\\.)?vimeo\\.com)?/(\\d{6,})"
                    + "(?:/([A-Za-z0-9]{6,}))?[\"']");

    private VimeoApi() {
    }

    public static String feedUrl() {
        return BASE + "/channels/staffpicks/videos/rss";
    }

    public static String feedPageUrl() {
        return BASE + "/channels/staffpicks";
    }

    public static String searchUrl(final String query) {
        return BASE + "/search?q=" + encode(query);
    }

    /** Stored id is "123" or "123:hash" for unlisted links. */
    public static String watchUrl(@Nullable final String id) {
        if (id == null || id.isEmpty()) {
            return BASE;
        }
        final String[] parts = id.split(":", 2);
        return BASE + "/" + parts[0]
                + (parts.length > 1 && !parts[1].isEmpty() ? "/" + parts[1] : "");
    }

    public static String configUrl(@Nullable final String id) {
        if (id == null || id.isEmpty()) {
            return PLAYER;
        }
        final String[] parts = id.split(":", 2);
        return PLAYER + "/video/" + parts[0] + "/config"
                + (parts.length > 1 && !parts[1].isEmpty()
                        ? "?h=" + encode(parts[1]) : "");
    }

    public static String playerUrl(@Nullable final String id) {
        if (id == null || id.isEmpty()) {
            return PLAYER;
        }
        final String[] parts = id.split(":", 2);
        return PLAYER + "/video/" + parts[0]
                + (parts.length > 1 && !parts[1].isEmpty()
                        ? "?h=" + encode(parts[1]) : "");
    }

    @Nullable
    public static String idFromUrl(@Nullable final String url) {
        if (url == null || !url.contains("vimeo.com/")) {
            return null;
        }
        String numeric = null;
        String hash = null;
        Matcher matcher = PLAYER_IN_URL.matcher(url);
        if (matcher.find()) {
            numeric = matcher.group(1);
        } else if ((matcher = COLLECTION_IN_URL.matcher(url)).find()) {
            numeric = matcher.group(1);
        } else if ((matcher = PLAIN_IN_URL.matcher(url)).find()) {
            numeric = matcher.group(1);
            hash = matcher.group(2);
            if ("settings".equals(hash) || "likes".equals(hash)) {
                hash = null;
            }
        }
        if (numeric == null) {
            return null;
        }
        if (hash == null) {
            final Matcher hashParam = HASH_PARAM.matcher(url);
            if (hashParam.find()) {
                hash = hashParam.group(1);
            }
        }
        return hash == null ? numeric : numeric + ":" + hash;
    }

    public static boolean acceptsUrl(@Nullable final String url) {
        return idFromUrl(url) != null;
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
                    + "). The video may be private, paid, DRM protected, "
                    + "domain-locked, or need sign-in there.");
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

    /** Staff Picks MediaRSS items, de-duplicated, capped. */
    public static List<StreamInfoItem> itemsFromRss(final int serviceId,
                                                    @Nullable final String xml) {
        final List<StreamInfoItem> out = new ArrayList<>();
        if (xml == null || xml.isEmpty()) {
            return out;
        }
        final Set<String> seen = new LinkedHashSet<>();
        final Matcher items = RSS_ITEM.matcher(xml);
        int scanned = 0;
        while (items.find() && out.size() < PAGE_SIZE && scanned++ < 500) {
            final String itemXml = items.group(1);
            final String link = tagText(itemXml, "link");
            final String id = link == null ? null : idFromUrl(link.trim());
            final String title = tagText(itemXml, "title");
            if (id == null || title == null || !seen.add(id)) {
                continue;
            }
            final StreamInfoItem item = new StreamInfoItem(serviceId,
                    watchUrl(id), clean(title), StreamType.VIDEO_STREAM);
            String thumb = firstMatch(itemXml,
                    "media:thumbnail[^>]+url=[\"']([^\"']+)[\"']");
            if (thumb == null) {
                thumb = firstMatch(itemXml,
                        "(https://i\\.vimeocdn\\.com/[^\"'<>\\s]+)");
            }
            item.setThumbnailUrl(thumb);
            String author = tagText(itemXml, "media:credit");
            if (author == null) {
                author = tagText(itemXml, "dc:creator");
            }
            item.setUploaderName(author == null ? "Vimeo Staff Picks"
                    : clean(author));
            final String duration = firstMatch(itemXml,
                    "media:content[^>]+duration=[\"'](\\d+)[\"']");
            item.setDuration(duration == null ? -1 : parseLong(duration));
            final String description = tagText(itemXml, "description");
            if (description != null) {
                final String text = clean(description);
                item.setShortDescription(text.length() > 300
                        ? text.substring(0, 300) : text);
            }
            out.add(item);
        }
        return out;
    }

    /**
     * Search-page cards. Requires a title or thumbnail near the link so
     * navigation/related ids in page state do not become fake results.
     */
    public static List<StreamInfoItem> itemsFromSearchHtml(
            final int serviceId, @Nullable final String html) {
        final List<StreamInfoItem> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        final Set<String> seen = new LinkedHashSet<>();
        final Matcher matcher = SEARCH_LINK.matcher(html);
        int scanned = 0;
        while (matcher.find() && out.size() < PAGE_SIZE && scanned++ < 1000) {
            final String numeric = matcher.group(1);
            if (!seen.add(numeric)) {
                continue;
            }
            final int from = Math.max(0, matcher.start() - 800);
            final int to = Math.min(html.length(), matcher.end() + 1600);
            final String window = html.substring(from, to);
            // Title/thumbnail of this card live at/after its link; searching
            // backwards first would steal the previous card's metadata.
            final String forward = html.substring(matcher.start(), to);
            String title = firstMatch(forward,
                    "(?:aria-label|title)=[\"']([^\"']{2,})[\"']");
            if (title == null) {
                title = firstMatch(forward, "\"name\"\\s*:\\s*\"([^\"]{2,})\"");
            }
            if (title == null) {
                title = firstMatch(forward, ">([^<]{2,})</a>");
            }
            String thumb = firstMatch(forward,
                    "(https://i\\.vimeocdn\\.com/[^\"'<>\\s]+)");
            if (thumb == null) {
                thumb = firstMatch(window,
                        "(https://i\\.vimeocdn\\.com/[^\"'<>\\s]+)");
            }
            if (title == null && thumb == null) {
                continue;
            }
            final String hash = matcher.group(2);
            final String id = hash == null ? numeric : numeric + ":" + hash;
            final StreamInfoItem item = new StreamInfoItem(serviceId,
                    watchUrl(id),
                    title == null ? NAME + " video" : clean(title),
                    StreamType.VIDEO_STREAM);
            item.setThumbnailUrl(thumb == null ? null
                    : thumb.replace("\\/", "/"));
            item.setUploaderName(NAME);
            final String duration = firstMatch(forward,
                    "\"duration\"\\s*:\\s*(\\d+)");
            final String clock = firstMatch(forward,
                    ">(\\d+:\\d{2}(?::\\d{2})?)<");
            item.setDuration(duration != null ? parseLong(duration)
                    : clock == null ? -1 : parseClock(clock));
            out.add(item);
        }
        return out;
    }

    /**
     * Balanced-brace JSON object starting at or after {@code from}, or null.
     * Used for window.playerConfig = {...}; in the official player page.
     */
    @Nullable
    public static String balancedJson(@Nullable final String body, final int from) {
        if (body == null || from >= body.length()) {
            return null;
        }
        final int start = body.indexOf('{', Math.max(0, from));
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < body.length(); i++) {
            final char c = body.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return body.substring(start, i + 1);
            }
        }
        return null;
    }

    @Nullable
    private static String tagText(final String xml, final String tag) {
        final String value = firstMatch(xml,
                "<" + Pattern.quote(tag) + "[^>]*>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</"
                        + Pattern.quote(tag) + ">");
        return value == null || value.trim().isEmpty() ? null : value;
    }

    @Nullable
    public static String firstMatch(@Nullable final String text,
                                    @Nullable final String regex) {
        if (text == null || regex == null) {
            return null;
        }
        final Matcher matcher = Pattern.compile(regex,
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        return matcher.find() ? matcher.group(1) : null;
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

    private static long parseLong(@Nullable final String text) {
        if (text == null) {
            return -1;
        }
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException e) {
            return -1;
        }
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
