package org.schabi.newpipe.extractor.services.dailymotion.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * Metadata from the public API; HLS from public embed metadata
 * (qualities.auto[].url). Geo/private/DRM videos have no public HLS and
 * fail with a clear message - never a browser fallback.
 */
public class DailymotionStreamExtractor extends PublicLinkStreamExtractor {
    private final List<VideoStream> hlsStreams = new ArrayList<>();
    private boolean live;

    public DailymotionStreamExtractor(final StreamingService service,
                                      final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String id = getId();
        final JsonObject video = HubJson.get(downloader, DailymotionApi.NAME,
                DailymotionApi.videoApiUrl(id));
        if (HubJson.bool(video, "private")) {
            throw new ContentNotAvailableException(
                    "This Dailymotion video is private.");
        }
        title = HubJson.str(video, "title");
        description = HubJson.str(video, "description");
        if (description == null) {
            description = "";
        }
        durationSeconds = Math.max(0, HubJson.lng(video, "duration", 0));
        live = "live".equals(HubJson.str(video, "mode"));
        final String thumb = HubJson.str(video, "thumbnail_720_url");
        thumbnailUrl = thumb != null ? thumb : HubJson.str(video, "thumbnail_url");
        if (thumbnailUrl == null) {
            thumbnailUrl = "";
        }
        uploaderName = HubJson.str(video, "owner.screenname");
        final String ownerId = HubJson.str(video, "owner.id");
        uploaderUrl = ownerId == null ? DailymotionApi.BASE
                : DailymotionApi.BASE + "/" + ownerId;

        final java.util.Map<String, List<String>> metadataHeaders =
                new java.util.LinkedHashMap<>();
        metadataHeaders.put("Referer",
                Collections.singletonList(DailymotionApi.BASE + "/"));
        metadataHeaders.put("User-Agent", Collections.singletonList(
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"));
        final JsonObject metadata = HubJson.get(downloader, DailymotionApi.NAME,
                DailymotionApi.metadataUrl(id), metadataHeaders);
        final JsonObject metaError = HubJson.obj(metadata, "error");
        if (metaError != null) {
            final String reason = HubJson.str(metaError, "message");
            throw new ContentNotAvailableException(reason != null
                    ? "Dailymotion: " + reason
                    : "Dailymotion did not provide a public stream for this video.");
        }
        collectHls(metadata);
        if (hlsStreams.isEmpty()) {
            throw new ContentNotAvailableException(
                    "Dailymotion did not provide a public stream for this video. "
                            + "It may be geo-blocked, private, or DRM protected.");
        }
        streamUrls.add(hlsStreams.get(0).getContent());
        requireStream(DailymotionApi.NAME, "");
    }

    private void collectHls(final JsonObject metadata) {
        if (metadata == null) {
            return;
        }
        final JsonObject qualities = HubJson.obj(metadata, "qualities");
        if (qualities == null) {
            return;
        }
        final java.util.Map<String, String> streamHeaders = new java.util.LinkedHashMap<>();
        streamHeaders.put("Referer", DailymotionApi.BASE + "/");
        streamHeaders.put("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
        final List<String> keys = new ArrayList<>();
        final Iterator<String> it = qualities.keySet().iterator();
        while (it.hasNext()) {
            keys.add(it.next());
        }
        // Highest numeric quality first; "auto" (adaptive HLS) preferred overall.
        keys.sort(Comparator.comparingInt(DailymotionStreamExtractor::qualityRank).reversed());
        int scannedKeys = 0;
        for (final String key : keys) {
            if (hlsStreams.size() >= 12 || scannedKeys++ >= 50) {
                break;
            }
            final JsonArray entries = HubJson.arr(qualities, key);
            if (entries == null) {
                continue;
            }
            for (int i = 0; i < entries.size() && i < 50
                    && hlsStreams.size() < 12; i++) {
                final JsonObject entry = HubJson.objAt(entries, i);
                final String url = HubJson.str(entry, "url");
                if (url == null || !url.contains(".m3u8")) {
                    continue;
                }
                final boolean duplicate = hlsStreams.stream()
                        .anyMatch(s -> url.equals(s.getContent()));
                if (!duplicate) {
                    hlsStreams.add(new VideoStream.Builder()
                            .setId("dailymotion-" + key)
                            .setContent(url, true)
                            .setIsVideoOnly(false)
                            .setResolution("auto".equals(key)
                                    ? VideoStream.RESOLUTION_UNKNOWN : key + "p")
                            .setMediaFormat(MediaFormat.MPEG_4)
                            .setDeliveryMethod(DeliveryMethod.HLS)
                            .setManifestUrl(url)
                            .setRequestHeaders(streamHeaders)
                            .build());
                }
            }
        }
    }

    private static int qualityRank(final String key) {
        if ("auto".equals(key)) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(key);
        } catch (final NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<VideoStream> getVideoStreams() {
        return Collections.unmodifiableList(hlsStreams);
    }

    @Override
    public String getHlsUrl() {
        return hlsStreams.isEmpty() ? "" : hlsStreams.get(0).getContent();
    }

    @Override
    public StreamType getStreamType() {
        return live ? StreamType.LIVE_STREAM : StreamType.VIDEO_STREAM;
    }
}
