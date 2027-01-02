package org.schabi.newpipe.extractor.services.rumble.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Watch link: public oEmbed (metadata + embed id, the two ids differ) then
 * public embedJS player JSON. Embed link: embedJS directly. Streams come
 * from ua/u (hls first, then mp4 by height). If embedJS is refused, one
 * fetch of the official embed page and its inline media urls is the only
 * fallback. Paid/private/geo videos expose no public stream and fail with
 * a clear message - never a browser, never a bypass.
 */
public class RumbleStreamExtractor extends PublicLinkStreamExtractor {
    private final List<VideoStream> streams = new ArrayList<>();
    private boolean live;
    private boolean embedPageAttempted;

    public RumbleStreamExtractor(final StreamingService service,
                                 final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String id = getId();
        if (id == null || id.isEmpty()) {
            throw new ContentNotAvailableException(
                    "This Rumble link does not identify a video.");
        }
        final String embedId;
        if (id.startsWith("embed/")) {
            embedId = id.substring("embed/".length());
        } else {
            embedId = fetchOembed(downloader, RumbleApi.watchUrl(id));
        }
        JsonObject data = null;
        try {
            data = HubJson.get(downloader, RumbleApi.NAME,
                    RumbleApi.embedJsUrl(embedId),
                    RumbleApi.headers(RumbleApi.embedUrl(embedId)));
        } catch (final ExtractionException embedJsFailed) {
            collectFromEmbedPage(downloader, embedId);
        }
        if (data != null) {
            // Outside the catch above: a paid/premium verdict must surface,
            // not fall through to the embed-page fallback.
            collectFromEmbedJs(data);
        }
        if (streams.isEmpty()) {
            // embedJS answered but carried no public media (paid/private),
            // or the embed page had none either.
            try {
                collectFromEmbedPage(downloader, embedId);
            } catch (final ExtractionException embedPageFailed) {
                // keep the clear no-stream error below
            }
        }
        if (streams.isEmpty()) {
            throw new ContentNotAvailableException(
                    "Rumble did not provide a public stream for this video. "
                            + "It may be paid/premium, private, or geo-blocked.");
        }
        streams.sort(Comparator
                .comparingInt(RumbleStreamExtractor::rank).reversed());
        while (streams.size() > 6) {
            streams.remove(streams.size() - 1);
        }
        streamUrls.add(streams.get(0).getContent());
        requireStream(RumbleApi.NAME, "");
    }

    private String fetchOembed(final Downloader downloader, final String watchUrl)
            throws IOException, ExtractionException {
        final JsonObject oembed = HubJson.get(downloader, RumbleApi.NAME,
                RumbleApi.oembedUrl(watchUrl),
                RumbleApi.headers(RumbleApi.BASE + "/"));
        title = HubJson.str(oembed, "title");
        uploaderName = HubJson.str(oembed, "author_name");
        uploaderUrl = HubJson.str(oembed, "author_url");
        thumbnailUrl = HubJson.str(oembed, "thumbnail_url");
        if (thumbnailUrl == null) {
            thumbnailUrl = "";
        }
        durationSeconds = Math.max(0, HubJson.lng(oembed, "duration", 0));
        final String embedId = RumbleApi.embedIdFromHtml(
                HubJson.str(oembed, "html"));
        if (embedId == null) {
            throw new ContentNotAvailableException(
                    "Rumble did not provide a public embed for this video. "
                            + "It may be paid/premium, private, or deleted.");
        }
        return embedId;
    }

    private void collectFromEmbedJs(@Nullable final JsonObject data)
            throws ContentNotAvailableException {
        if (data == null) {
            return;
        }
        if (truthy(data, "premium") || truthy(data, "is_premium")
                || truthy(data, "paid")) {
            throw new ContentNotAvailableException(
                    "This Rumble video is paid/premium content and cannot be "
                            + "played free in QPlay.");
        }
        final String name = HubJson.str(data, "title");
        if (name != null) {
            title = RumbleApi.clean(name);
        }
        final long duration = HubJson.lng(data, "duration", 0);
        if (duration > 0) {
            durationSeconds = duration;
        }
        live = truthy(data, "live") || truthy(data, "is_live")
                || truthy(data, "livestream") || HubJson.obj(data, "live") != null;
        final String thumb = HubJson.str(data, "i");
        if (thumb != null) {
            thumbnailUrl = thumb;
        }
        final String desc = HubJson.str(data, "description");
        if (desc != null) {
            description = RumbleApi.clean(desc);
        }
        final JsonObject author = HubJson.obj(data, "author");
        if (author != null) {
            final String authorName = HubJson.str(author, "name");
            if (authorName != null) {
                uploaderName = authorName;
            }
            final String authorUrl = HubJson.str(author, "url");
            if (authorUrl != null) {
                uploaderUrl = authorUrl.startsWith("http")
                        ? authorUrl : RumbleApi.BASE + authorUrl;
            }
        }
        final Map<String, VideoStream> byUrl = new LinkedHashMap<>();
        final int[] budget = {5000};
        walk(HubJson.obj(data, "ua"), "", byUrl, 0, budget);
        walk(HubJson.obj(data, "u"), "", byUrl, 0, budget);
        streams.addAll(byUrl.values());
    }

    /** Generic ua walk: {mp4:{720:{url,meta}}, hls:{url}, audio:{...}}. */
    private void walk(@Nullable final Object node, final String keyHint,
                      final Map<String, VideoStream> out, final int depth,
                      final int[] budget) {
        if (node == null || depth > 5 || out.size() >= 12 || budget[0]-- <= 0
                || "audio".equalsIgnoreCase(keyHint)) {
            return;
        }
        if (node instanceof JsonArray) {
            final JsonArray array = (JsonArray) node;
            for (int i = 0; i < array.size() && out.size() < 12
                    && budget[0] > 0; i++) {
                walk(array.get(i), keyHint, out, depth + 1, budget);
            }
            return;
        }
        if (node instanceof String) {
            addStream((String) node, keyHint, 0, 0, out);
            return;
        }
        if (!(node instanceof JsonObject)) {
            return;
        }
        final JsonObject obj = (JsonObject) node;
        final String url = HubJson.str(obj, "url");
        if (url != null) {
            final JsonObject meta = HubJson.obj(obj, "meta");
            int height = clampInt(HubJson.lng(obj, "height",
                    HubJson.lng(meta, "height", 0)), 0, 4320);
            if (height <= 0) {
                height = parseHeight(keyHint);
            }
            final int bitrate = clampInt(HubJson.lng(meta, "bitrate",
                    HubJson.lng(obj, "bitrate", 0)), 0, Integer.MAX_VALUE);
            addStream(url, keyHint, height, bitrate, out);
        }
        for (final String key : obj.keySet()) {
            if (out.size() >= 12 || budget[0] <= 0) {
                break;
            }
            if (!"url".equals(key)) {
                walk(obj.get(key), key, out, depth + 1, budget);
            }
        }
    }

    private void addStream(@Nullable final String rawUrl,
                           @Nullable final String keyHint,
                           final int height, final int bitrate,
                           final Map<String, VideoStream> out) {
        if (rawUrl == null || out == null) {
            return;
        }
        final String url = rawUrl.replace("\\/", "/");
        final boolean hls = url.contains(".m3u8");
        final boolean mp4 = url.contains(".mp4");
        if (!url.startsWith("http") || (!hls && !mp4) || out.containsKey(url)) {
            return;
        }
        final int effectiveHeight = height > 0 ? height : parseHeight(keyHint);
        out.put(url, new VideoStream.Builder()
                .setId("rumble-" + (hls ? "hls" : effectiveHeight + "p"))
                .setContent(url, true)
                .setIsVideoOnly(false)
                .setResolution(effectiveHeight > 0
                        ? effectiveHeight + "p" : VideoStream.RESOLUTION_UNKNOWN)
                .setMediaFormat(MediaFormat.MPEG_4)
                .setDeliveryMethod(hls
                        ? DeliveryMethod.HLS : DeliveryMethod.PROGRESSIVE_HTTP)
                .setManifestUrl(hls ? url : null)
                .setHeight(Math.max(0, effectiveHeight))
                .setBitrate(Math.max(0, bitrate))
                .setRequestHeaders(RumbleApi.streamHeaders())
                .build());
    }

    private void collectFromEmbedPage(final Downloader downloader,
                                      final String embedId)
            throws IOException, ExtractionException {
        // One fallback fetch only: onFetchPage can reach here twice (embedJS
        // failure, then still-empty), and refetching the same page is waste.
        if (!streams.isEmpty() || embedPageAttempted) {
            return;
        }
        embedPageAttempted = true;
        final String body = RumbleApi.fetchPage(downloader,
                RumbleApi.embedUrl(embedId));
        if (title == null) {
            title = PublicPage.meta(body, "og:title");
        }
        if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
            final String image = PublicPage.meta(body, "og:image");
            thumbnailUrl = image == null ? "" : image;
        }
        final String unescaped = body.replace("\\/", "/")
                .replace("\\u0026", "&");
        final Map<String, VideoStream> byUrl = new LinkedHashMap<>();
        final Matcher matcher = Pattern.compile(
                "https://[^\"'<>\\s]+(?:\\.m3u8|\\.mp4)[^\"'<>\\s]*")
                .matcher(unescaped);
        int scanned = 0;
        while (matcher.find() && byUrl.size() < 12 && scanned++ < 500) {
            final String url = matcher.group();
            final String height = RumbleApi.firstMatch(url, "(\\d{3,4})p");
            addStream(url, height == null ? "" : height, 0, 0, byUrl);
        }
        streams.addAll(byUrl.values());
    }

    private static boolean truthy(final JsonObject json, final String key) {
        // HubJson.bool handles boolean/number/string forms; calling both
        // getBoolean and getLong on the same field throws for one of them.
        return HubJson.bool(json, key);
    }

    private static int clampInt(final long value, final int min, final int max) {
        return (int) Math.max(min, Math.min(max, value));
    }

    private static int parseHeight(@Nullable final String keyHint) {
        if (keyHint == null) {
            return 0;
        }
        try {
            final int value = Integer.parseInt(keyHint.trim());
            return value >= 144 && value <= 4320 ? value : 0;
        } catch (final Exception e) {
            return 0;
        }
    }

    private static int rank(final VideoStream stream) {
        // Adaptive HLS first for fast start; then highest mp4.
        return (stream.getDeliveryMethod() == DeliveryMethod.HLS
                ? 1_000_000 : 0) + stream.getHeight();
    }

    @Override
    public List<VideoStream> getVideoStreams() {
        return Collections.unmodifiableList(streams);
    }

    @Override
    public String getHlsUrl() {
        for (final VideoStream stream : streams) {
            if (stream.getDeliveryMethod() == DeliveryMethod.HLS) {
                return stream.getContent();
            }
        }
        return "";
    }

    @Override
    public StreamType getStreamType() {
        return live ? StreamType.LIVE_STREAM : StreamType.VIDEO_STREAM;
    }
}
