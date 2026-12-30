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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private static final Pattern ID_IN_URL = Pattern.compile(
            "acfun\\.(?:cn|tv|com)/v/ac(\\d+)");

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
        return id == null || id.isEmpty() ? BASE : BASE + "/v/ac" + id;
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
        }
        for (final String key : obj.keySet()) {
            if (out.size() >= 60 || budget[0] <= 0) {
                break;
            }
            walk(serviceId, obj.get(key), out, depth + 1, budget);
        }
    }

    @Nullable
    private static StreamInfoItem item(final int serviceId, final JsonObject obj) {
        String id = firstStr(obj, "contentId", "dougaId", "videoId", "id");
        final String shareUrl = firstStr(obj, "shareUrl", "url", "link");
        if ((id == null || !id.matches("\\d+")) && shareUrl != null) {
            id = idFromUrl(shareUrl);
        }
        final String title = firstStr(obj, "contentTitle", "title", "name");
        if (id == null || !id.matches("\\d+") || title == null) {
            return null;
        }
        // Article/text posts share the ranking shape; require a video hint.
        String cover = firstStr(obj, "coverUrl", "cover", "thumbnail",
                "picUrl", "image", "coverImage", "imgUrl", "imageUrl",
                "poster", "pic", "firstFrame", "videoCover");
        if (cover == null) {
            // Cover sometimes nested: {"cover": {"url": ...}} / coverInfo.
            for (final String nest : new String[]{"cover", "coverInfo", "imageInfo"}) {
                final JsonObject nested = HubJson.obj(obj, nest);
                cover = firstStr(nested, "url", "coverUrl", "src", "imageUrl");
                if (cover != null) {
                    break;
                }
            }
        }
        cover = normalizeCover(cover);
        final long durationMs = firstLong(obj, "durationMillis", "durationMs");
        final long durationSec = firstLong(obj, "duration", "durationSeconds");
        if (cover == null && durationMs <= 0 && durationSec <= 0) {
            return null;
        }
        final StreamInfoItem item = new StreamInfoItem(serviceId, watchUrl(id),
                stripTags(title), StreamType.VIDEO_STREAM);
        item.setThumbnailUrl(cover);
        final String uploader = firstStr(obj, "userName", "upName", "authorName",
                "nickname");
        item.setUploaderName(uploader == null ? NAME : stripTags(uploader));
        item.setDuration(durationMs > 0 ? durationMs / 1000
                : Math.max(-1, durationSec));
        item.setViewCount(firstLong(obj, "viewCount", "views", "playCount"));
        return item;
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

    /** Protocol-relative / http covers load blank in Coil: force https. */
    @Nullable
    public static String normalizeCover(@Nullable final String cover) {
        if (cover == null) {
            return null;
        }
        String url = cover.trim().replace("\\/", "/");
        if (url.startsWith("//")) {
            url = "https:" + url;
        } else if (url.startsWith("http://")) {
            url = "https://" + url.substring("http://".length());
        }
        return url.startsWith("https://") ? url : null;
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
