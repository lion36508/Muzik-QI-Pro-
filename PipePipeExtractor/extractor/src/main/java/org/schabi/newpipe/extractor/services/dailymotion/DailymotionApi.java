package org.schabi.newpipe.extractor.services.dailymotion;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Dailymotion public Platform API (no key/login for public reads).
 * Feed/search are official API JSON. Playback HLS comes from the public
 * embed metadata endpoint; geo/private/DRM videos fail honestly.
 */
public final class DailymotionApi {
    public static final String NAME = "Dailymotion";
    public static final String BASE = "https://www.dailymotion.com";
    private static final String API = "https://api.dailymotion.com";
    private static final String FIELDS = "id,title,description,duration,views_total,"
            + "thumbnail_720_url,thumbnail_url,owner.screenname,owner.id,url,created_time,"
            + "mode,private,allow_embed";
    public static final int PAGE_SIZE = 20;

    private static final Pattern ID_IN_URL = Pattern.compile(
            "(?:dailymotion\\.com/(?:video|embed/video)/|dai\\.ly/)([A-Za-z0-9]+)");

    private DailymotionApi() {
    }

    public static String feedUrl(final int page) {
        return API + "/videos?fields=" + FIELDS
                + "&sort=trending&limit=" + PAGE_SIZE + "&page=" + HubJson.clampPage(page);
    }

    public static String searchUrl(final String query, final int page) {
        return API + "/videos?fields=" + FIELDS
                + "&search=" + encode(query)
                + "&sort=relevance&limit=" + PAGE_SIZE + "&page=" + HubJson.clampPage(page);
    }

    public static String videoApiUrl(final String id) {
        return API + "/video/" + encode(id) + "?fields=" + FIELDS;
    }

    public static String metadataUrl(final String id) {
        return "https://www.dailymotion.com/player/metadata/video/" + encode(id);
    }

    public static String watchUrl(@Nullable final String id) {
        return id == null || id.isEmpty() ? BASE : BASE + "/video/" + id;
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

    public static List<StreamInfoItem> items(final int serviceId,
                                             @Nullable final JsonObject response) {
        final List<StreamInfoItem> out = new ArrayList<>();
        if (response == null) {
            return out;
        }
        final JsonArray list = HubJson.arr(response, "list");
        if (list == null) {
            return out;
        }
        for (int i = 0; i < list.size() && out.size() < PAGE_SIZE; i++) {
            final StreamInfoItem item = item(serviceId, HubJson.objAt(list, i));
            if (item != null) {
                out.add(item);
            }
        }
        return out;
    }

    @Nullable
    public static StreamInfoItem item(final int serviceId, @Nullable final JsonObject video) {
        if (video == null || HubJson.bool(video, "private")) {
            return null;
        }
        final String id = HubJson.str(video, "id");
        final String title = HubJson.str(video, "title");
        if (id == null || title == null) {
            return null;
        }
        final boolean live = "live".equals(HubJson.str(video, "mode"));
        final StreamInfoItem item = new StreamInfoItem(serviceId, watchUrl(id), title,
                live ? StreamType.LIVE_STREAM : StreamType.VIDEO_STREAM);
        final String thumb = HubJson.str(video, "thumbnail_720_url");
        item.setThumbnailUrl(thumb != null ? thumb : HubJson.str(video, "thumbnail_url"));
        final String owner = HubJson.str(video, "owner.screenname");
        item.setUploaderName(owner == null ? NAME : owner);
        final String ownerId = HubJson.str(video, "owner.id");
        if (ownerId != null) {
            item.setUploaderUrl(BASE + "/" + ownerId);
        }
        item.setDuration(Math.max(-1, HubJson.lng(video, "duration", -1)));
        item.setViewCount(Math.max(-1, HubJson.lng(video, "views_total", -1)));
        item.setShortDescription(HubJson.str(video, "description"));
        return item;
    }

    public static boolean hasMore(@Nullable final JsonObject response) {
        return HubJson.bool(response, "has_more");
    }

    public static String encode(final String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8.name());
        } catch (final UnsupportedEncodingException e) {
            return "";
        }
    }
}
