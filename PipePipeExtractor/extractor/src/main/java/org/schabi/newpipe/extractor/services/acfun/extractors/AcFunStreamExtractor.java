package org.schabi.newpipe.extractor.services.acfun.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One fetch of the public video page; HLS from embedded
 * window.videoInfo.currentVideoInfo.ksPlayJson adaptationSet representations.
 * Fallback: any .m3u8 url already in the page. Login/geo/captcha walls have
 * no public stream and fail clearly - never a browser fallback.
 */
public class AcFunStreamExtractor extends PublicLinkStreamExtractor {
    private final List<VideoStream> hlsStreams = new ArrayList<>();

    public AcFunStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String url = AcFunApi.watchUrl(getId());
        final Response response = downloader.get(url, PublicPage.headers(url));
        if (response == null) {
            throw new ExtractionException("AcFun returned no response.");
        }
        final int code = response.responseCode();
        if (code == 404 || code == 410) {
            throw new ContentNotAvailableException(
                    "This AcFun video was not found. It may be deleted or private.");
        }
        if (code < 200 || code >= 300) {
            throw new ExtractionException("AcFun request failed (HTTP " + code
                    + "). It may be geo-blocked or need sign-in there.");
        }
        final String body = response.responseBody() == null
                ? "" : response.responseBody();

        title = PublicPage.meta(body, "og:title");
        thumbnailUrl = nullToEmpty(AcFunApi.normalizeCover(PublicPage.meta(body, "og:image")));
        description = nullToEmpty(PublicPage.meta(body, "og:description"));

        final JsonObject videoInfo = parseVideoInfo(body);
        if (videoInfo != null) {
            collectMetadata(videoInfo);
            collectKsPlay(videoInfo);
        }
        if (hlsStreams.isEmpty()) {
            collectM3u8Fallback(body);
        }
        if (hlsStreams.isEmpty()) {
            throw new ContentNotAvailableException(
                    "AcFun did not provide a public stream for this video. "
                            + "It may need sign-in, be geo-blocked, or be "
                            + "member-only there.");
        }
        hlsStreams.sort(Comparator.comparingInt(
                AcFunStreamExtractor::heightOf).reversed());
        streamUrls.add(hlsStreams.get(0).getContent());
        requireStream(AcFunApi.NAME, "");
    }

    @Nullable
    private JsonObject parseVideoInfo(final String body) {
        final int marker = body.indexOf("window.videoInfo");
        if (marker < 0) {
            return null;
        }
        final String json = AcFunApi.balancedJson(body, marker);
        if (json == null) {
            return null;
        }
        try {
            return JsonParser.object().from(json);
        } catch (final Exception e) {
            return null;
        }
    }

    private void collectMetadata(final JsonObject videoInfo) {
        final String name = AcFunApi.firstStr(videoInfo, "title", "contentTitle");
        if (name != null) {
            title = AcFunApi.stripTags(name);
        }
        final String cover = AcFunApi.normalizeCover(
                AcFunApi.firstStr(videoInfo, "coverUrl", "cover", "coverImage"));
        if (cover != null) {
            thumbnailUrl = cover;
        }
        final String desc = AcFunApi.firstStr(videoInfo, "description", "intro");
        if (desc != null) {
            description = AcFunApi.stripTags(desc);
        }
        final JsonObject user = HubJson.obj(videoInfo, "user");
        if (user != null) {
            uploaderName = AcFunApi.firstStr(user, "name", "userName", "nickname");
            final String userId = AcFunApi.firstStr(user, "id", "userId");
            if (userId != null) {
                uploaderUrl = AcFunApi.BASE + "/u/" + userId;
            }
        }
        final JsonObject current = HubJson.obj(videoInfo, "currentVideoInfo");
        if (current != null) {
            final long millis = AcFunApi.firstLong(current, "durationMillis");
            if (millis > 0) {
                durationSeconds = millis / 1000;
            }
        }
    }

    private void collectKsPlay(final JsonObject videoInfo) {
        final JsonObject current = HubJson.obj(videoInfo, "currentVideoInfo");
        if (current == null) {
            return;
        }
        // ksPlayJson arrives as an object on some pages and a JSON string on
        // others; a typed getObject() on the string form would throw before
        // the string fallback below could run.
        JsonObject ksPlay = HubJson.obj(current, "ksPlayJson");
        if (ksPlay == null) {
            final String ksText = HubJson.str(current, "ksPlayJson");
            if (ksText != null) {
                try {
                    ksPlay = JsonParser.object().from(ksText);
                } catch (final Exception ignored) {
                    ksPlay = null;
                }
            }
        }
        if (ksPlay == null) {
            return;
        }
        final JsonArray adaptationSets = HubJson.arr(ksPlay, "adaptationSet");
        if (adaptationSets == null) {
            return;
        }
        for (int i = 0; i < adaptationSets.size() && i < 50
                && hlsStreams.size() < 12; i++) {
            final JsonObject set = HubJson.objAt(adaptationSets, i);
            final JsonArray representations = HubJson.arr(set, "representation");
            if (representations == null) {
                continue;
            }
            for (int j = 0; j < representations.size() && j < 50
                    && hlsStreams.size() < 12; j++) {
                final JsonObject rep = HubJson.objAt(representations, j);
                if (rep == null) {
                    continue;
                }
                String streamUrl = HubJson.str(rep, "url");
                if (streamUrl == null) {
                    streamUrl = HubJson.strAt(HubJson.arr(rep, "backupUrl"), 0);
                }
                if (streamUrl == null || !streamUrl.contains(".m3u8")) {
                    continue;
                }
                final long height = HubJson.lng(rep, "height", 0);
                final String label = HubJson.str(rep, "qualityLabel");
                addHls(streamUrl, height > 0 ? height + "p"
                        : label == null ? VideoStream.RESOLUTION_UNKNOWN : label);
            }
        }
    }

    private void collectM3u8Fallback(final String body) {
        final Matcher matcher = Pattern.compile(
                "https?://[^\"'\\\\\\s<>]+?\\.m3u8[^\"'\\\\\\s<>]*")
                .matcher(PublicPage.unescape(body));
        int found = 0;
        int scanned = 0;
        while (matcher.find() && found < 4 && scanned++ < 500) {
            addHls(matcher.group(), VideoStream.RESOLUTION_UNKNOWN);
            found++;
        }
    }

    private void addHls(final String url, final String resolution) {
        if (url == null || url.isEmpty()) {
            return;
        }
        for (final VideoStream existing : hlsStreams) {
            if (url.equals(existing.getContent())) {
                return;
            }
        }
        final String safeResolution = resolution == null
                ? VideoStream.RESOLUTION_UNKNOWN : resolution;
        hlsStreams.add(new VideoStream.Builder()
                .setId("acfun-" + safeResolution + "-" + hlsStreams.size())
                .setContent(url, true)
                .setIsVideoOnly(false)
                .setResolution(safeResolution)
                .setMediaFormat(MediaFormat.MPEG_4)
                .setDeliveryMethod(DeliveryMethod.HLS)
                .setManifestUrl(url)
                .build());
    }

    private static int heightOf(final VideoStream stream) {
        try {
            return Integer.parseInt(
                    stream.getResolution().replaceAll("[^0-9]", ""));
        } catch (final Exception e) {
            return 0;
        }
    }

    private static String nullToEmpty(@Nullable final String value) {
        return value == null ? "" : value;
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
        return StreamType.VIDEO_STREAM;
    }
}
