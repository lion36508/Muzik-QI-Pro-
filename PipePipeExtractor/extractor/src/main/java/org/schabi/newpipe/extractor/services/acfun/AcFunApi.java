package org.schabi.newpipe.extractor.services.acfun;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * AcFun (A站) public, no-login routes. Zero browser:
 * feed = public ranking endpoint (rest/pc-direct/rank/channel),
 * search = public pc-direct search endpoint, stream = public video page
 * embedded videoInfo/ksPlayJson HLS. All unofficial: geo/login/captcha
 * walls fail honestly, circuit breaker isolates failures in All Mix.
 * Parsing is deliberately generic (walk JSON for video-shaped objects)
 * so small field renames do not break the whole source.
 */
public final class AcFunApi {
    public static final String NAME = "AcFun";
    public static final String BASE = "https://www.acfun.cn";
    public static final int PAGE_SIZE = 30;
    public static final String REFERER = BASE + "/";
    public static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    // Part ids look like ac12345_2 (video 12345, part 2).
    private static final Pattern ID_IN_URL = Pattern.compile(
            "acfun\\.(?:cn|tv|com)/v/ac(\\d+(?:_\\d+)?)");
    private static final Pattern ID_IN_SHARE_URL = Pattern.compile(
            "\\bac(\\d+(?:_\\d+)?)");
    private static final Pattern PLAIN_ID = Pattern.compile("\\d+(?:_\\d+)?");
    /**
     * Subtrees that describe parts / playback state / the uploader of a
     * video, never sibling videos. Harvesting them fabricated items such
     * as {id, title:"P2", duration} part objects with no cover and a
     * made-up ac<part-id> url, so the walk never descends into them.
     */
    private static final Set<String> SKIP_SUBTREES = new HashSet<>(Arrays.asList(
            "videoList", "currentVideoInfo", "user"));

    private AcFunApi() {
    }

    public static String feedUrl() {
        return BASE + "/rest/pc-direct/rank/channel?channelId=&subChannelId="
                + "&rankLimit=" + PAGE_SIZE + "&rankPeriod=DAY";
    }

    public static String searchUrl(final String query, final int page) {
        return BASE + "/rest/pc-direct/search/video?keyword=" + encode(query)
                + "&pageNo=" + HubJson.clampPage(page) + "&pageSize=20";
    }

    public static String watchUrl(@Nullable final String id) {
        if (id == null) {
            return BASE;
        }
        String clean = id.trim();
        if (clean.startsWith("ac")) {
            clean = clean.substring(2);
        }
        return PLAIN_ID.matcher(clean).matches()
                ? BASE + "/v/ac" + clean : BASE;
    }

    /** Referer + browser UA AcFun's CDNs require for images and HLS. */
    public static Map<String, String> requestHeaders() {
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", REFERER);
        headers.put("User-Agent", USER_AGENT);
        return headers;
    }

    @Nullable
    public static String idFromUrl(@Nullable final String url) {
        if (url == null) {
            return null;
        }
        final Matcher matcher = ID_IN_URL.matcher(url);
        return matcher.find() ? matcher.group(1) : null;
    }

    public static boolean acceptsUrl(@Nullable final String url) {
        return idFromUrl(url) != null;
    }

    /** All video-shaped items anywhere in the response, de-duplicated by id. */
    public static List<StreamInfoItem> items(final int serviceId,
                                             @Nullable final JsonObject response) {
        final Map<String, StreamInfoItem> byId = new LinkedHashMap<>();
        // Node budget as well as depth/result caps: a huge tree with no
        // video-shaped objects must not be walked in full.
        walk(serviceId, response, byId, 0, new int[]{10000});
        return new ArrayList<>(byId.values());
    }

    private static void walk(final int serviceId, @Nullable final Object node,
                             final Map<String, StreamInfoItem> out, final int depth,
                             final int[] budget) {
        if (node == null || depth > 6 || out.size() >= 60 || budget[0]-- <= 0) {
            return;
        }
        if (node instanceof JsonArray) {
            final JsonArray array = (JsonArray) node;
            for (int i = 0; i < array.size() && out.size() < 60
                    && budget[0] > 0; i++) {
                walk(serviceId, array.get(i), out, depth + 1, budget);
            }
            return;
        }
        if (!(node instanceof JsonObject)) {
            return;
        }
        final JsonObject obj = (JsonObject) node;
        final StreamInfoItem item = item(serviceId, obj);
        if (item != null) {
            out.putIfAbsent(item.getUrl(), item);
            // Never recurse into an item-yielding object's children: its
            // nested videoList parts / user / playback objects are parts
            // of this video, not more videos.
            return;
        }
        for (final String key : obj.keySet()) {
            if (out.size() >= 60 || budget[0] <= 0) {
                break;
            }
            if (SKIP_SUBTREES.contains(key)) {
                continue;
            }
            walk(serviceId, obj.get(key), out, depth + 1, budget);
        }
    }

    @Nullable
    private static StreamInfoItem item(final int serviceId, final JsonObject obj) {
        // Only a real content id identifies a video. A bare "id" also
        // appears on part objects ({id, title:"P2", duration}), users and
        // channels; trusting it fabricated ac<part-id> urls. The one
        // other accepted source is a shareUrl carrying ac<digits>.
        String id = firstStr(obj, "contentId", "dougaId");
        if (id != null && id.startsWith("ac")) {
            id = id.substring(2);
        }
        if (id == null || !PLAIN_ID.matcher(id).matches()) {
            id = null;
        }
        final String shareUrl = firstStr(obj, "shareUrl");
        if (shareUrl != null) {
            final Matcher matcher = ID_IN_SHARE_URL.matcher(
                    shareUrl.replace("\\u002F", "/").replace("\\u002f", "/")
                            .replace("\\/", "/"));
            if (matcher.find()) {
                final String shareId = matcher.group(1);
                // Prefer the share id when it adds a part suffix for the
                // same video (ac12345_2), or when there is no content id.
                if (id == null || shareId.startsWith(id + "_")) {
                    id = shareId;
                }
            }
        }
        final String title = firstStr(obj, "contentTitle", "title", "name");
        if (id == null || title == null || stripTags(title).isEmpty()) {
            return null;
        }
        // A cover is required: cover-less objects in these payloads are
        // parts/text posts, and a blank-thumbnail card is useless anyway.
        final String cover = coverOf(obj);
        if (cover == null) {
            return null;
        }
        final long durationMs = firstLong(obj, "durationMillis", "durationMs");
        final long durationSec = firstLong(obj, "duration", "durationSeconds");
        final StreamInfoItem item = new StreamInfoItem(serviceId, watchUrl(id),
                stripTags(title), StreamType.VIDEO_STREAM);
        item.setThumbnailUrl(cover);
        String uploader = firstStr(obj, "userName", "upName", "authorName",
                "nickname");
        if (uploader == null) {
            // Read (never walk) the nested user object for the name only.
            uploader = firstStr(HubJson.obj(obj, "user"),
                    "name", "userName", "nickname");
        }
        item.setUploaderName(uploader == null ? NAME : stripTags(uploader));
        item.setDuration(durationMs > 0 ? durationMs / 1000
                : Math.max(-1, durationSec));
        item.setViewCount(firstLong(obj, "viewCount", "views", "playCount"));
        return item;
    }

    private static final String[] COVER_KEYS = {
            "coverUrl", "cover", "coverImage", "coverImg", "thumbnailUrl",
            "thumbnail", "thumbUrl", "picUrl", "imageUrl", "imgUrl",
            "posterUrl", "poster", "firstFrameUrl", "firstFrame",
            "videoCoverUrl", "videoCover", "coverInfo", "imageInfo"};

    /**
     * First usable cover among the candidate fields: an empty/invalid
     * early candidate (blank string, non-http junk) falls through to the
     * next field, and nested {cover:{url:...}} / [url, ...] shapes work.
     */
    @Nullable
    public static String coverOf(@Nullable final JsonObject obj) {
        if (obj == null) {
            return null;
        }
        for (final String key : COVER_KEYS) {
            final String cover = coverValue(obj.get(key), 0);
            if (cover != null) {
                return cover;
            }
        }
        return null;
    }

    @Nullable
    private static String coverValue(@Nullable final Object value,
                                     final int depth) {
        if (value == null || depth > 2) {
            return null;
        }
        if (value instanceof String) {
            return normalizeCover((String) value);
        }
        if (value instanceof JsonObject) {
            final JsonObject nested = (JsonObject) value;
            for (final String key : new String[]{"url", "coverUrl", "src",
                    "imageUrl", "thumbnailUrl", "path"}) {
                final String cover = coverValue(nested.get(key), depth + 1);
                if (cover != null) {
                    return cover;
                }
            }
            return null;
        }
        if (value instanceof JsonArray) {
            final JsonArray array = (JsonArray) value;
            for (int i = 0; i < array.size() && i < 8; i++) {
                final String cover = coverValue(array.get(i), depth + 1);
                if (cover != null) {
                    return cover;
                }
            }
        }
        return null;
    }

    @Nullable
    public static String firstStr(@Nullable final JsonObject obj,
                                  @Nullable final String... keys) {
        if (obj == null || keys == null) {
            return null;
        }
        for (final String key : keys) {
            final String value = HubJson.str(obj, key);
            if (value != null) {
                return value;
            }
            final long number = HubJson.lng(obj, key, -1);
            if (number > 0 && ("contentId".equals(key) || "dougaId".equals(key)
                    || "videoId".equals(key) || "id".equals(key))) {
                return String.valueOf(number);
            }
        }
        return null;
    }

    public static long firstLong(@Nullable final JsonObject obj,
                                 @Nullable final String... keys) {
        if (obj == null || keys == null) {
            return -1;
        }
        for (final String key : keys) {
            final long value = HubJson.lng(obj, key, -1);
            if (value > 0) {
                return value;
            }
            final String text = HubJson.str(obj, key);
            if (text != null && !text.trim().startsWith("-")) {
                try {
                    final long parsed =
                            Long.parseLong(text.replaceAll("[^0-9]", ""));
                    if (parsed > 0) {
                        return parsed;
                    }
                } catch (final NumberFormatException ignored) {
                    // try next key
                }
            }
        }
        return -1;
    }

    /**
     * Normalize a cover candidate, or null if it is not a usable image
     * url. Handles JSON-escaped slashes (\\u002F, \\/), protocol-relative
     * and http urls (Coil loads those blank: force https), scheme-less
     * CDN hosts, and site-relative paths (resolved against acfun.cn).
     */
    @Nullable
    public static String normalizeCover(@Nullable final String cover) {
        if (cover == null) {
            return null;
        }
        String url = cover.trim()
                .replace("\\u002F", "/").replace("\\u002f", "/")
                .replace("\\/", "/").replace("\\u0026", "&")
                .replace("&amp;", "&");
        if (url.isEmpty() || url.contains(" ") || url.contains("<")
                || url.contains(">") || url.contains("\"")
                || url.contains("'") || url.startsWith("#")) {
            return null;
        }
        if (url.startsWith("//")) {
            url = "https:" + url;
        } else if (url.startsWith("http://")) {
            url = "https://" + url.substring("http://".length());
        } else if (url.startsWith("/")) {
            url = BASE + url;
        } else if (!url.startsWith("https://")) {
            if (url.contains(":")) {
                return null;
            }
            final int slash = url.indexOf('/');
            final String firstSegment = slash < 0 ? url
                    : url.substring(0, slash);
            if (slash > 0 && firstSegment.contains(".")) {
                // Scheme-less CDN host, e.g. imgs.aixifan.com/...
                url = "https://" + url;
            } else if (slash > 0 || url.matches(
                    "(?i).+\\.(?:jpg|jpeg|png|webp|gif)(?:\\?.*)?")) {
                url = BASE + "/" + url;
            } else {
                return null;
            }
        }
        // Require a dotted host so junk like https:///x or https://x/y
        // (a relative path that was misread) never reaches the image loader.
        return url.matches("https://[^/\\s]+\\.[^/\\s]+(?:/.*)?")
                ? url : null;
    }

    public static String stripTags(@Nullable final String text) {
        return text == null ? "" : text.replaceAll("<[^>]+>", "").trim();
    }

    /**
     * Balanced-brace JSON object starting at or after {@code from}, or null.
     * Used for window.videoInfo = {...}; in the public video page.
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

    public static String encode(final String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value,
                    StandardCharsets.UTF_8.name());
        } catch (final UnsupportedEncodingException e) {
            return "";
        }
    }
}
