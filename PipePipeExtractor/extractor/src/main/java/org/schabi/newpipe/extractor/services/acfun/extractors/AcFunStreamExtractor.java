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
    /** AcFun playErrorCode for "not playable in your region". */
    static final long GEO_PLAY_ERROR_CODE = 10114;
    /** Start playback at or below this height when such a stream exists. */
    static final int MAX_START_HEIGHT = 720;
    private static final int MAX_STREAMS = 16;
    private static final Pattern HEIGHT_LABEL = Pattern.compile(
            "(\\d{3,4})\\s*[pP]");
    private static final Pattern DIMENSIONS = Pattern.compile(
            "(\\d{3,4})\\s*[xX×]\\s*(\\d{3,4})");
    private static final Pattern GEO_IN_BODY = Pattern.compile(
            "\"playErrorCode\"\\s*:\\s*\"?10114\"?\\b");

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
        if (HubJson.isCloudflareChallenge(response)) {
            throw new ContentNotAvailableException(
                    "AcFun requested a Cloudflare verification check that QPlay's"
                            + " browser-free app cannot solve.");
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
        if (isGeoBlocked(videoInfo, body)) {
            // Fail fast: scraping the page for a stray .m3u8 after a geo
            // refusal only finds trailers/previews or stalls playback.
            throw new ContentNotAvailableException(
                    "This AcFun video is not available in your country/region "
                            + "(AcFun playErrorCode " + GEO_PLAY_ERROR_CODE + ").");
        }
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
        sortForStart(hlsStreams);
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
        final String cover = AcFunApi.coverOf(videoInfo);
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
        // Primaries first, backupUrl alternates after: backups are the
        // fallback for the same quality, they must not crowd other
        // qualities out of the capped list.
        final List<String[]> primaries = new ArrayList<>();
        final List<String[]> backups = new ArrayList<>();
        for (int i = 0; i < adaptationSets.size() && i < 50; i++) {
            final JsonObject set = HubJson.objAt(adaptationSets, i);
            final JsonArray representations = HubJson.arr(set, "representation");
            if (representations == null) {
                continue;
            }
            for (int j = 0; j < representations.size() && j < 50; j++) {
                final JsonObject rep = HubJson.objAt(representations, j);
                if (rep == null) {
                    continue;
                }
                final String resolution = resolutionOf(rep);
                final String streamUrl = HubJson.str(rep, "url");
                if (isM3u8(streamUrl)) {
                    primaries.add(new String[]{streamUrl, resolution});
                }
                for (final String backup : backupUrls(rep)) {
                    if (isM3u8(backup)) {
                        backups.add(new String[]{backup, resolution});
                    }
                }
            }
        }
        for (final String[] entry : primaries) {
            addHls(entry[0], entry[1]);
        }
        for (final String[] entry : backups) {
            addHls(entry[0], entry[1]);
        }
    }

    private static boolean isM3u8(@Nullable final String url) {
        return url != null && url.contains(".m3u8");
    }

    /** backupUrl as array of strings/objects, or a bare string. */
    static List<String> backupUrls(@Nullable final JsonObject rep) {
        final List<String> urls = new ArrayList<>();
        if (rep == null) {
            return urls;
        }
        final String single = HubJson.str(rep, "backupUrl");
        if (single != null && !single.startsWith("[")) {
            urls.add(single);
            return urls;
        }
        final JsonArray array = HubJson.arr(rep, "backupUrl");
        if (array != null) {
            for (int i = 0; i < array.size() && i < 8; i++) {
                String url = HubJson.strAt(array, i);
                if (url == null) {
                    url = HubJson.str(HubJson.objAt(array, i), "url");
                }
                if (url != null) {
                    urls.add(url);
                }
            }
        }
        return urls;
    }

    /**
     * Resolution for a representation: numeric height when present, else
     * a height parsed out of its quality label ("720P", "1280x720", ...).
     */
    static String resolutionOf(final JsonObject rep) {
        final long height = HubJson.lng(rep, "height", 0);
        if (height > 0 && height <= 4320) {
            return height + "p";
        }
        String label = null;
        for (final String key : new String[]{"qualityLabel", "qualityType",
                "quality", "label", "name", "resolution", "definition"}) {
            label = HubJson.str(rep, key);
            if (label != null) {
                final int parsed = heightFromLabel(label);
                if (parsed > 0) {
                    return parsed + "p";
                }
                break;
            }
        }
        return label == null ? VideoStream.RESOLUTION_UNKNOWN : label;
    }

    /** Height from "720p" / "720P60" / "1280x720" / bare "720", else 0. */
    static int heightFromLabel(@Nullable final String label) {
        if (label == null) {
            return 0;
        }
        final String text = label.trim();
        Matcher matcher = DIMENSIONS.matcher(text);
        if (matcher.find()) {
            return parseHeight(matcher.group(2));
        }
        matcher = HEIGHT_LABEL.matcher(text);
        if (matcher.find()) {
            return parseHeight(matcher.group(1));
        }
        return text.matches("\\d{3,4}") ? parseHeight(text) : 0;
    }

    private static int parseHeight(@Nullable final String digits) {
        try {
            final int height = Integer.parseInt(digits);
            return height > 0 && height <= 4320 ? height : 0;
        } catch (final Exception e) {
            return 0;
        }
    }

    /**
     * playErrorCode 10114 (geo refusal) at videoInfo / currentVideoInfo
     * level, with a raw-body check when videoInfo did not parse.
     */
    static boolean isGeoBlocked(@Nullable final JsonObject videoInfo,
                                @Nullable final String body) {
        if (videoInfo != null) {
            if (HubJson.lng(videoInfo, "playErrorCode", -1)
                    == GEO_PLAY_ERROR_CODE
                    || HubJson.lng(HubJson.obj(videoInfo, "currentVideoInfo"),
                            "playErrorCode", -1) == GEO_PLAY_ERROR_CODE) {
                return true;
            }
            // Parsed videoInfo without the code is authoritative; a stray
            // mention elsewhere in the page must not block playback.
            return false;
        }
        return body != null && GEO_IN_BODY.matcher(body).find();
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
        if (url == null || url.isEmpty() || hlsStreams.size() >= MAX_STREAMS) {
            return;
        }
        String clean = PublicPage.unescape(url.trim());
        if (clean.startsWith("//")) {
            clean = "https:" + clean;
        }
        for (final VideoStream existing : hlsStreams) {
            if (clean.equals(existing.getContent())) {
                return;
            }
        }
        final String safeResolution = resolution == null
                ? VideoStream.RESOLUTION_UNKNOWN : resolution;
        final VideoStream.Builder builder = new VideoStream.Builder()
                .setId("acfun-" + safeResolution + "-" + hlsStreams.size())
                .setContent(clean, true)
                .setIsVideoOnly(false)
                .setResolution(safeResolution)
                .setMediaFormat(MediaFormat.MPEG_4)
                .setDeliveryMethod(DeliveryMethod.HLS)
                .setManifestUrl(clean)
                // AcFun/Kuaishou HLS hosts hotlink-block segment requests
                // without an acfun.cn Referer + browser UA.
                .setRequestHeaders(AcFunApi.requestHeaders());
        final int height = heightFromLabel(safeResolution);
        if (height > 0) {
            builder.setHeight(height);
        }
        hlsStreams.add(builder.build());
    }

    /**
     * Order for playback start: highest stream at or below 720p first
     * (fast, reliable start), then unknown-height, then above-720p, each
     * group tallest first. Stable, so a primary stays ahead of its
     * backupUrl alternate at the same height. get(0)/getHlsUrl() is the
     * starting stream; the rest remain available as quality/fallback.
     */
    static void sortForStart(final List<VideoStream> streams) {
        streams.sort(Comparator
                .comparingInt((VideoStream stream) -> startGroup(heightOf(stream)))
                .thenComparing(Comparator.comparingInt(
                        AcFunStreamExtractor::heightOf).reversed()));
    }

    private static int startGroup(final int height) {
        if (height > 0 && height <= MAX_START_HEIGHT) {
            return 0;
        }
        return height == 0 ? 1 : 2;
    }

    private static int heightOf(final VideoStream stream) {
        if (stream.getHeight() > 0) {
            return stream.getHeight();
        }
        return heightFromLabel(stream.getResolution());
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
