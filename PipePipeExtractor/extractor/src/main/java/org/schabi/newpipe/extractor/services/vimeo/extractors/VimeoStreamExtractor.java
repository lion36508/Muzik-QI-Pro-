package org.schabi.newpipe.extractor.services.vimeo.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;
import org.schabi.newpipe.extractor.services.vimeo.VimeoApi;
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

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Public player config JSON first (one small request: metadata + HLS +
 * progressive). Some newer uploads refuse /config, so the official player
 * page's inline window.playerConfig is the single fallback fetch.
 * Private/password/paid/DRM/domain-locked videos expose no public HLS or
 * progressive file and fail with a clear message - no token, no browser,
 * no DRM or domain-lock bypass.
 */
public class VimeoStreamExtractor extends PublicLinkStreamExtractor {
    private final List<VideoStream> streams = new ArrayList<>();
    private boolean live;
    private boolean drmHint;

    public VimeoStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String id = getId();
        JsonObject config = null;
        try {
            config = HubJson.get(downloader, VimeoApi.NAME,
                    VimeoApi.configUrl(id),
                    VimeoApi.headers(VimeoApi.BASE + "/"));
        } catch (final ExtractionException configFailed) {
            config = fetchPlayerPageConfig(downloader, id);
        }
        if (config != null) {
            collectFromConfig(config);
        }
        if (streams.isEmpty() && config != null) {
            try {
                final JsonObject fallback =
                        fetchPlayerPageConfig(downloader, id);
                if (fallback != null) {
                    collectFromConfig(fallback);
                }
            } catch (final ContentNotAvailableException unavailable) {
                throw unavailable;
            } catch (final ExtractionException fallbackFailed) {
                // keep the clear no-stream / DRM error below
            }
        }
        if (streams.isEmpty()) {
            throw new ContentNotAvailableException(drmHint
                    ? "This Vimeo video is DRM protected and cannot be played "
                            + "in QPlay."
                    : "Vimeo did not provide a public stream for this video. "
                            + "It may be private, password protected, paid, "
                            + "or domain-locked.");
        }
        streams.sort(Comparator
                .comparingInt(VimeoStreamExtractor::rank).reversed());
        while (streams.size() > 6) {
            streams.remove(streams.size() - 1);
        }
        streamUrls.add(streams.get(0).getContent());
        requireStream(VimeoApi.NAME, "");
    }

    @Nullable
    private JsonObject fetchPlayerPageConfig(final Downloader downloader,
                                             final String id)
            throws IOException, ExtractionException {
        final String body = VimeoApi.fetchPage(downloader,
                VimeoApi.playerUrl(id));
        if (title == null) {
            title = PublicPage.meta(body, "og:title");
        }
        if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
            final String image = PublicPage.meta(body, "og:image");
            thumbnailUrl = image == null ? "" : image;
        }
        final int marker = body.indexOf("playerConfig");
        if (marker < 0) {
            return null;
        }
        final String json = VimeoApi.balancedJson(body, marker);
        if (json == null) {
            return null;
        }
        try {
            return JsonParser.object().from(json);
        } catch (final Exception e) {
            return null;
        }
    }

    private void collectFromConfig(@Nullable final JsonObject config)
            throws ContentNotAvailableException {
        if (config == null) {
            return;
        }
        final JsonObject video = HubJson.obj(config, "video");
        if (video != null) {
            final String privacy = HubJson.str(video, "privacy");
            if ("nobody".equals(privacy) || "password".equals(privacy)) {
                throw new ContentNotAvailableException(
                        "This Vimeo video is private or password protected.");
            }
            final String name = HubJson.str(video, "title");
            if (name != null) {
                title = VimeoApi.clean(name);
            }
            durationSeconds = Math.max(durationSeconds,
                    HubJson.lng(video, "duration", 0));
            live = HubJson.obj(video, "live_event") != null
                    || HubJson.bool(video, "is_live");
            final String desc = HubJson.str(video, "description");
            if (desc != null) {
                description = VimeoApi.clean(desc);
            }
            final JsonObject thumbs = HubJson.obj(video, "thumbs");
            String thumb = HubJson.str(thumbs, "1280");
            if (thumb == null) {
                thumb = HubJson.str(thumbs, "960");
            }
            if (thumb == null) {
                thumb = HubJson.str(thumbs, "640");
            }
            if (thumb == null) {
                thumb = HubJson.str(thumbs, "base");
            }
            if (thumb != null) {
                thumbnailUrl = thumb;
            }
            final JsonObject owner = HubJson.obj(video, "owner");
            if (owner != null) {
                final String ownerName = HubJson.str(owner, "name");
                if (ownerName != null) {
                    uploaderName = ownerName;
                }
                final String ownerUrl = HubJson.str(owner, "url");
                if (ownerUrl != null) {
                    uploaderUrl = ownerUrl.startsWith("http")
                            ? ownerUrl : VimeoApi.BASE + ownerUrl;
                }
            }
        }
        final JsonObject request = HubJson.obj(config, "request");
        final JsonObject files = HubJson.obj(request, "files");
        if (files == null) {
            return;
        }
        if (HubJson.obj(files, "dash") != null
                && HubJson.obj(files, "hls") == null
                && HubJson.arr(files, "progressive") == null) {
            // DASH-only delivery on Vimeo is the DRM path; do not attempt it.
            drmHint = true;
        }
        final Map<String, VideoStream> byUrl = new LinkedHashMap<>();
        collectHls(HubJson.obj(files, "hls"), byUrl);
        collectProgressive(HubJson.arr(files, "progressive"), byUrl);
        for (final VideoStream stream : byUrl.values()) {
            boolean duplicate = false;
            for (final VideoStream existing : streams) {
                if (existing.getContent().equals(stream.getContent())) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                streams.add(stream);
            }
        }
    }

    private void collectHls(@Nullable final JsonObject hls,
                            final Map<String, VideoStream> out) {
        if (hls == null) {
            return;
        }
        String url = HubJson.str(hls, "url");
        final JsonObject cdns = HubJson.obj(hls, "cdns");
        if (cdns != null) {
            final String defaultCdn = HubJson.str(hls, "default_cdn");
            final JsonObject preferred = HubJson.obj(cdns, defaultCdn);
            final String preferredUrl = HubJson.str(preferred, "url");
            if (preferredUrl != null) {
                url = preferredUrl;
            } else if (url == null) {
                int scanned = 0;
                for (final String key : cdns.keySet()) {
                    if (scanned++ >= 20) {
                        break;
                    }
                    url = HubJson.str(HubJson.obj(cdns, key), "url");
                    if (url != null) {
                        break;
                    }
                }
            }
        }
        if (url != null && url.startsWith("http") && !out.containsKey(url)) {
            out.put(url, new VideoStream.Builder()
                    .setId("vimeo-hls")
                    .setContent(url, true)
                    .setIsVideoOnly(false)
                    .setResolution(VideoStream.RESOLUTION_UNKNOWN)
                    .setMediaFormat(MediaFormat.MPEG_4)
                    .setDeliveryMethod(DeliveryMethod.HLS)
                    .setManifestUrl(url)
                    .setRequestHeaders(VimeoApi.streamHeaders())
                    .build());
        }
    }

    private void collectProgressive(@Nullable final JsonArray progressive,
                                    final Map<String, VideoStream> out) {
        if (progressive == null) {
            return;
        }
        final Map<String, String> streamHeaders = VimeoApi.streamHeaders();
        for (int i = 0; i < progressive.size() && out.size() < 12; i++) {
            final JsonObject file = HubJson.objAt(progressive, i);
            if (file == null) {
                continue;
            }
            String url = HubJson.str(file, "url");
            if (url == null) {
                url = HubJson.str(file, "link");
            }
            if (url == null || !url.startsWith("http") || out.containsKey(url)) {
                continue;
            }
            final int width = clampInt(HubJson.lng(file, "width", 0), 0, 7680);
            final int height = clampInt(HubJson.lng(file, "height", 0), 0, 4320);
            final String quality = HubJson.str(file, "quality");
            final String mime = HubJson.str(file, "mime");
            out.put(url, new VideoStream.Builder()
                    .setId("vimeo-" + (quality == null ? height + "p" : quality))
                    .setContent(url, true)
                    .setIsVideoOnly(false)
                    .setResolution(height > 0 ? height + "p"
                            : quality == null
                                    ? VideoStream.RESOLUTION_UNKNOWN : quality)
                    .setMediaFormat(mime != null && mime.contains("webm")
                            ? MediaFormat.WEBM : MediaFormat.MPEG_4)
                    .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                    .setWidth(width)
                    .setHeight(height)
                    .setFps(clampInt(HubJson.lng(file, "fps", 0), 0, 240))
                    .setRequestHeaders(streamHeaders)
                    .build());
        }
    }

    private static int clampInt(final long value, final int min, final int max) {
        return (int) Math.max(min, Math.min(max, value));
    }

    private static int rank(final VideoStream stream) {
        // Adaptive HLS first for fast start; then highest progressive.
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
