package org.schabi.newpipe.extractor.services.odysee;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Odysee public JSON-RPC proxy (claim_search/resolve/get, no auth for
 * public reads) + Lighthouse search. Streams resolve through the public
 * player CDN; paid/disabled-download claims are respected honestly.
 */
public final class OdyseeApi {
    public static final String NAME = "Odysee";
    public static final String BASE = "https://odysee.com";
    private static final String PROXY = "https://api.na-backend.odysee.com/api/v1/proxy";
    private static final String LIGHTHOUSE = "https://lighthouse.odysee.tv/search";
    public static final int PAGE_SIZE = 20;

    // odysee.com/@Channel:abc/Video-Name:def  or  odysee.com/$/stream/name/claimid
    private static final Pattern CLAIM_IN_URL = Pattern.compile(
            "odysee\\.com/(?:\\$/stream/[^/]+/([0-9a-fA-F]{40})|(.+))");

    private OdyseeApi() {
    }

    public static boolean acceptsUrl(@Nullable final String url) {
        return url != null && url.contains("odysee.com/")
                && !url.endsWith("odysee.com/") && !url.endsWith("odysee.com");
    }

    /** Canonical watch url from a claim object. */
    @Nullable
    public static String watchUrl(@Nullable final JsonObject claim) {
        if (claim == null) {
            return null;
        }
        final String canonical = HubJson.str(claim, "canonical_url");
        if (canonical != null) {
            // lbry://@Channel#id/Video#id -> odysee.com/@Channel:id/Video:id
            return BASE + "/" + canonical.replace("lbry://", "").replace('#', ':');
        }
        final String name = HubJson.str(claim, "name");
        final String claimId = HubJson.str(claim, "claim_id");
        if (name != null && claimId != null) {
            return BASE + "/$/stream/" + name + "/" + claimId;
        }
        return null;
    }

    /** lbry:// URI for resolve/get from a watch url or claim id. */
    @Nullable
    public static String lbryUri(@Nullable final String urlOrId) {
        if (urlOrId == null || urlOrId.isEmpty()) {
            return null;
        }
        if (urlOrId.startsWith("lbry://")) {
            return urlOrId;
        }
        if (urlOrId.matches("[0-9a-fA-F]{40}")) {
            return "lbry://" + urlOrId;
        }
        final Matcher matcher = CLAIM_IN_URL.matcher(urlOrId);
        if (!matcher.find()) {
            return null;
        }
        if (matcher.group(1) != null) {
            return "lbry://" + matcher.group(1);
        }
        String path = matcher.group(2);
        if (path == null) {
            return null;
        }
        final int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        final int fragment = path.indexOf('#');
        if (fragment >= 0) {
            path = path.substring(0, fragment);
        }
        return path.isEmpty() ? null : "lbry://" + path.replace(':', '#');
    }

    public static JsonObject rpc(final Downloader downloader, final String method,
                                 final JsonObject params)
            throws IOException, ExtractionException {
        if (method == null || method.isEmpty()) {
            throw new ExtractionException(NAME + " request could not be made.");
        }
        final JsonObject body = new JsonObject();
        body.put("jsonrpc", "2.0");
        body.put("id", 1);
        body.put("method", method);
        body.put("params", params == null ? new JsonObject() : params);
        final JsonObject response = HubJson.post(downloader, NAME, PROXY,
                JsonWriter.string(body));
        final JsonObject error = HubJson.obj(response, "error");
        if (error != null) {
            final String message = HubJson.str(error, "message");
            throw new ExtractionException(NAME + " request failed"
                    + (message == null ? "." : ": " + message));
        }
        return response;
    }

    public static JsonObject claimSearch(final Downloader downloader,
                                         @Nullable final String text, final int page)
            throws IOException, ExtractionException {
        final JsonObject params = new JsonObject();
        params.put("claim_type", "stream");
        final JsonArray streamTypes = new JsonArray();
        streamTypes.add("video");
        streamTypes.add("audio");
        params.put("stream_types", streamTypes);
        final JsonArray orderBy = new JsonArray();
        orderBy.add("trending_group");
        orderBy.add("trending_mixed");
        params.put("order_by", orderBy);
        params.put("page", HubJson.clampPage(page));
        params.put("page_size", PAGE_SIZE);
        params.put("no_totals", true);
        if (text != null && !text.trim().isEmpty()) {
            params.put("text", text.trim());
        }
        return rpc(downloader, "claim_search", params);
    }

    /** Lighthouse full-text search -> claim ids, then one resolve for details. */
    public static List<StreamInfoItem> search(final Downloader downloader,
                                              final int serviceId, final String query,
                                              final int page)
            throws IOException, ExtractionException {
        final String url = LIGHTHOUSE + "?s=" + encode(query)
                + "&size=" + PAGE_SIZE
                + "&from=" + ((HubJson.clampPage(page) - 1) * PAGE_SIZE)
                + "&claimType=file&mediaType=video,audio";
        final JsonObject response;
        try {
            response = HubJson.get(downloader, NAME, url);
        } catch (final ExtractionException lighthouseFailed) {
            // Fall back to claim_search text search; still public, no login.
            return items(serviceId, claimSearch(downloader, query, page));
        }
        final JsonArray hits = HubJson.arr(response, "hits");
        if (hits == null || hits.isEmpty()) {
            return items(serviceId, claimSearch(downloader, query, page));
        }
        final JsonArray urls = new JsonArray();
        for (int i = 0; i < hits.size() && i < 500 && urls.size() < PAGE_SIZE; i++) {
            final JsonObject hit = HubJson.objAt(hits, i);
            final String claimId = HubJson.str(hit, "claimId");
            final String name = HubJson.str(hit, "name");
            if (claimId != null && name != null) {
                urls.add("lbry://" + name + "#" + claimId);
            }
        }
        if (urls.isEmpty()) {
            return items(serviceId, claimSearch(downloader, query, page));
        }
        final JsonObject params = new JsonObject();
        params.put("urls", urls);
        final JsonObject resolved = rpc(downloader, "resolve", params);
        final JsonObject result = HubJson.obj(resolved, "result");
        final List<StreamInfoItem> out = new ArrayList<>();
        if (result != null) {
            int scanned = 0;
            for (final String key : result.keySet()) {
                if (out.size() >= PAGE_SIZE || scanned++ >= 500) {
                    break;
                }
                final StreamInfoItem item = item(serviceId, HubJson.obj(result, key));
                if (item != null) {
                    out.add(item);
                }
            }
        }
        return out;
    }

    public static List<StreamInfoItem> items(final int serviceId,
                                             @Nullable final JsonObject response) {
        final List<StreamInfoItem> out = new ArrayList<>();
        if (response == null) {
            return out;
        }
        final JsonObject result = HubJson.obj(response, "result");
        final JsonArray list = HubJson.arr(result, "items");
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
    public static StreamInfoItem item(final int serviceId, @Nullable final JsonObject claim) {
        if (claim == null || !"stream".equals(HubJson.str(claim, "value_type"))) {
            return null;
        }
        final JsonObject value = HubJson.obj(claim, "value");
        if (value == null) {
            return null;
        }
        // Paid / download-disabled claims can never play here; filtering
        // them out of feed/search/Shorts lists stops the player from
        // erroring (and toasting) on items that were doomed at listing
        // time. Same fields OdyseeStreamExtractor checks at play time.
        if (HubJson.obj(value, "fee") != null) {
            return null;
        }
        final JsonArray tags = HubJson.arr(value, "tags");
        if (tags != null) {
            for (int i = 0; i < tags.size() && i < 200; i++) {
                if ("c:disable-download".equals(HubJson.strAt(tags, i))) {
                    return null;
                }
            }
        }
        final String url = watchUrl(claim);
        final String title = HubJson.str(value, "title");
        if (url == null || title == null) {
            return null;
        }
        final StreamInfoItem item = new StreamInfoItem(serviceId, url, title,
                StreamType.VIDEO_STREAM);
        final JsonObject thumbnail = HubJson.obj(value, "thumbnail");
        item.setThumbnailUrl(HubJson.str(thumbnail, "url"));
        final JsonObject channel = HubJson.obj(claim, "signing_channel");
        final JsonObject channelValue = HubJson.obj(channel, "value");
        String channelName = HubJson.str(channelValue, "title");
        if (channelName == null) {
            channelName = HubJson.str(channel, "name");
        }
        item.setUploaderName(channelName == null ? NAME : channelName.replace("@", ""));
        final String channelUrl = watchUrl(channel);
        if (channelUrl != null) {
            item.setUploaderUrl(channelUrl);
        }
        final JsonObject video = HubJson.obj(value, "video");
        final JsonObject audio = HubJson.obj(value, "audio");
        long duration = HubJson.lng(video, "duration", -1);
        if (duration < 0) {
            duration = HubJson.lng(audio, "duration", -1);
        }
        item.setDuration(Math.max(-1, duration));
        item.setShortDescription(HubJson.str(value, "description"));
        return item;
    }

    public static String encode(final String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value,
                    java.nio.charset.StandardCharsets.UTF_8.name());
        } catch (final java.io.UnsupportedEncodingException e) {
            return "";
        }
    }
}
