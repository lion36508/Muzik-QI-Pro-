package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.*;
import org.json.JSONObject;

import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.AccessRestrictedException;
import org.schabi.newpipe.extractor.exceptions.AntiBotException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.LiveNotStartException;
import org.schabi.newpipe.extractor.exceptions.PaidContentException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.exceptions.PrivateContentException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.niconico.M3U8Parser;
import org.schabi.newpipe.extractor.services.niconico.NicoWebSocketClient;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.services.bilibili.utils;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.Description;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.schabi.newpipe.extractor.utils.RegexUtils;
import org.schabi.newpipe.extractor.utils.Utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPInputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public class NiconicoStreamExtractor extends StreamExtractor {
    private JsonObject watch;
    private NiconicoWatchDataCache.WatchDataType type;
    private final NiconicoWatchDataCache niconicoWatchDataCache;
    private Document page = null;
    private String liveMessageServer;
    private JsonObject liveData;
    private Document liveResponse;
    private JsonObject liveDataRoot;
    private Map<String, List<String>> streamSources;

    public NiconicoStreamExtractor(final StreamingService service,
                                   final LinkHandler linkHandler,
                                   final NiconicoWatchDataCache niconicoWatchDataCache) {
        super(service, linkHandler);
        this.niconicoWatchDataCache = niconicoWatchDataCache;
    }

    static String decompressGzip(byte[] compressed) throws IOException {
        if (compressed == null || compressed.length == 0) {
            return "";
        }
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed));
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = gis.read(buffer)) > 0) {
                bos.write(buffer, 0, len);
            }
            return bos.toString("UTF-8");
        }
    }

    @Override
    public long getViewCount() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final JsonObject statistics = liveData == null ? null : liveData.getObject("statistics");
            return statistics == null ? -1 : statistics.getLong("watchCount");
        }
        if (watch == null) {
            return -1;
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return watch.getLong("view_counter");
        }
        final JsonObject video = watch.getObject("video");
        final JsonObject count = video == null ? null : video.getObject("count");
        return count == null ? -1 : count.getLong("view");
    }

    @Override
    public long getLength() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        if (watch == null) {
            return -1;
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return watch.getLong("length_seconds");
        }
        final JsonObject video = watch.getObject("video");
        return video == null ? -1 : video.getLong("duration");
    }

    @Override
    public long getTimeStamp() throws ParsingException {
        final Matcher timestamp = Pattern.compile("(?:#|&|\\?)from=(\\d+)").matcher(getOriginalUrl());
        if (!timestamp.find()) {
            return 0;
        }
        try {
            return Long.parseLong(timestamp.group(1));
        } catch (final NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public long getLikeCount() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        if (watch == null) {
            return -1;
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return watch.getLong("mylist_counter");
        }
        final JsonObject video = watch.getObject("video");
        final JsonObject count = video == null ? null : video.getObject("count");
        return count == null ? -1 : count.getLong("like");
    }

    @Nonnull
    @Override
    public Description getDescription() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return new Description(liveData == null ? ""
                    : liveData.getString("description", ""), 1);
        }
        if (watch == null) {
            return new Description("", 1);
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return new Description(watch.getString("description", ""), 1);
        }
        final JsonObject video = watch.getObject("video");
        return new Description(video == null ? "" : video.getString("description", ""), 1);
    }

    @Nonnull
    @Override
    public String getThumbnailUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final JsonObject thumbnail = liveData == null ? null : liveData.getObject("thumbnail");
            final JsonObject huge = thumbnail == null ? null : thumbnail.getObject("huge");
            if (huge != null && huge.getString("s1280x720") != null) {
                return huge.getString("s1280x720");
            } else if (thumbnail != null && thumbnail.getString("large") != null) {
                return thumbnail.getString("large");
            } else if (liveResponse != null) {
                return URLDecoder.decode((liveResponse.select("meta[property=og:image]").attr("content")));
            }
            return "";
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return page == null ? "" : page.getElementsByClass("thumbnail").attr("src")
                    .replace("http:", "https:");
        }
        // The OGP image includes a play button overlay; use the player thumbnail instead.
        final JsonObject video = watch == null ? null : watch.getObject("video");
        final JsonObject thumbnail = video == null ? null : video.getObject("thumbnail");
        final String player = thumbnail == null ? null : thumbnail.getString("player");
        return player == null ? "" : player.replace("http:", "https:");
    }

    @Nonnull
    @Override
    public String getUploaderUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final JsonObject supplier = liveData == null ? null : liveData.getObject("supplier");
            return supplier == null ? "" : supplier.getString("pageUrl", "");
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return "";
        }
        if (isChannel()) {
            return NiconicoService.CHANNEL_URL + getUploaderId();
        }
        return NiconicoService.USER_URL + getUploaderId();
    }

    @Nonnull
    @Override
    public String getUploaderName() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final JsonObject supplier = liveData == null ? null : liveData.getObject("supplier");
            return supplier == null ? "Unknown" : supplier.getString("name", "Unknown");
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return getName();
        }
        String result = getJsonLdOwner().getString("name", "");
        if (StringUtils.isEmpty(result) && watch != null) {
            final JsonObject channelOrOwner = isChannel()
                    ? watch.getObject("channel") : watch.getObject("owner");
            if (channelOrOwner != null) {
                result = isChannel() ? channelOrOwner.getString("name")
                        : channelOrOwner.getString("nickname");
            }
        }
        if (StringUtils.isEmpty(result)) {
            return "Unknown";
        }
        return result;
    }

    @Nonnull
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return liveResponse.select("div.thumbnail-area > a > img").attr("src");
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return getThumbnailUrl();
        }
        if (isChannel()) {
            final JsonObject channel = watch == null ? null : watch.getObject("channel");
            final JsonObject channelThumbnail = channel == null ? null
                    : channel.getObject("thumbnail");
            String result = getJsonLdOwner().getString("iconUrl",
                    channelThumbnail == null ? "" : channelThumbnail.getString("url", ""));
            return StringUtils.isEmpty(result) ? "" : result;
        }
        final JsonObject owner = watch == null ? null : watch.getObject("owner");
        return getJsonLdOwner().getString("iconUrl",
                owner == null ? "" : owner.getString("iconUrl", ""));
    }

    @Override
    public List<AudioStream> getAudioStreams() throws IOException, ExtractionException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return Collections.emptyList();
        }
        final List<AudioStream> audioStreams = new ArrayList<>();
        final List<String> audios = streamSources == null ? null : streamSources.get("audio");
        if (Utils.isNullOrEmpty(audios)) {
            return audioStreams;
        }
        for (String audio : audios) {
            String id = RegexUtils.extract(audio, "audio-(.*?)-\\d+kbps");
            final String[] idParts = id.split("-");
            final String kbps = idParts.length > 2 ? idParts[2].split("kbps")[0] : "";
            int averageBitrate = -1;
            try {
                averageBitrate = Integer.parseInt(kbps);
            } catch (final NumberFormatException ignored) {
            }
            audioStreams.add(new AudioStream.Builder().setId("Niconico-" + getId() + "-audio")
                    .setContent(audio, true)
                    .setMediaFormat(MediaFormat.M4A).setQuality(kbps)
                    .setAverageBitrate(averageBitrate).build());
        }
        return audioStreams;
    }

    public void getLiveUrl() throws ExtractionException, IOException, JsonParserException {
        String url = getUrl();
        HashMap<String, List<String>> tokens = new HashMap<>();
        if (ServiceList.NicoNico.hasTokens()) {
            tokens.put("Cookie", Collections.singletonList(ServiceList.NicoNico.getTokens()));
        }
        final Response livePageResponse = getDownloader().get(url, tokens);
        NiconicoServiceParsingHelper.throwIfBlocked(livePageResponse);
        String responseBody = livePageResponse.responseBody();
        liveResponse = Jsoup.parse(responseBody);
        String result = null;
        try {
            final JsonObject site = JsonParser.object().from(liveResponse
                            .select("script#embedded-data").attr("data-props"))
                    .getObject("site");
            final JsonObject relive = site == null ? null : site.getObject("relive");
            result = relive == null ? null : relive.getString("webSocketUrl");
        } catch (final JsonParserException ignored) {
            // Fall through to the restriction / not-started checks below.
        }
        if (result != null && !result.isEmpty()) {
            NicoWebSocketClient nicoWebSocketClient = new NicoWebSocketClient(URI.create(result), NiconicoService.getWebSocketHeaders());
            NicoWebSocketClient.WrappedWebSocketClient webSocketClient = nicoWebSocketClient.getWebSocketClient();
            webSocketClient.connect();
            long startTime = System.nanoTime();
            try {
                do {
                    String liveUrl = nicoWebSocketClient.getUrl();
                    liveMessageServer = nicoWebSocketClient.getServerUrl();
                    if (liveUrl != null && liveMessageServer != null) {
                        return;
                    }
                    // Park briefly instead of busy-spinning a core for 10s.
                    Thread.sleep(20);
                } while (TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startTime) <= 10);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ExtractionException("Interrupted while getting live url", e);
            } finally {
                webSocketClient.close();
            }
        }
        if (responseBody.contains("フォロワー限定")) {
            throw new AccessRestrictedException("The live is for followers only");
        } else if (responseBody.contains("非公開")) {
            throw new PrivateContentException("タイムシフト非公開番組です");
        } else if (responseBody.contains("会員無料")) {
            throw new PaidContentException("Only available for premium users");
        }
        try {
            liveDataRoot = JsonParser.object().from(liveResponse
                    .select("script#embedded-data").attr("data-props"));
        } catch (final JsonParserException ignored) {
            liveDataRoot = null;
        }
        liveData = liveDataRoot == null ? null : liveDataRoot.getObject("program");
        if (liveData != null && getStartAt() - new Date().getTime() > 0) {
            throw new LiveNotStartException("The live is not started yet");
        }
        throw new ExtractionException("Failed to get live url");
    }

    @Override
    public List<VideoStream> getVideoStreams() throws IOException, ExtractionException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final List<VideoStream> videoStreams = new ArrayList<>();
            videoStreams.add(new VideoStream.Builder().setContent(getUrl(), true)
                    .setId("Niconico-" + getId() + "-live").setIsVideoOnly(false)
                    .setResolution("720p").setDeliveryMethod(DeliveryMethod.HLS).build()); // not really 720p, we just fetch the best
            return videoStreams;
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    public List<VideoStream> getVideoOnlyStreams() throws IOException, ExtractionException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return Collections.emptyList();
        }
        final List<VideoStream> videoStreams = new ArrayList<>();
        final List<String> videos = streamSources == null ? null : streamSources.get("video");
        if (Utils.isNullOrEmpty(videos)) {
            return Collections.emptyList();
        }
        for (String video : videos) {
            String id = RegexUtils.extract(video, "video-(.*?)-\\d+p");
            final String[] idParts = id.split("-");
            String resolution = idParts.length > 2 ? idParts[2] : "";
            videoStreams.add(new VideoStream.Builder()
                    .setContent(video, true).setId("Niconico-" + getId() + '-' + resolution)
                    .setIsVideoOnly(true)
                    .setMediaFormat(MediaFormat.MPEG_4)
                    .setDeliveryMethod(DeliveryMethod.HLS)
                    .setResolution(resolution)
                    .build());
        }
        return videoStreams;
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        if (getUrl().contains("live.nicovideo.jp")) {
            return StreamType.LIVE_STREAM;
        }
        return StreamType.VIDEO_STREAM;
    }

    @Nonnull
    @Override
    public List<String> getTags() throws ParsingException {
        final List<String> tags = new ArrayList<>();
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final JsonObject tag = liveData == null ? null : liveData.getObject("tag");
            final JsonArray data = tag == null ? null : tag.getArray("list");
            if (data != null) {
                for (int i = 0; i < data.size(); i++) {
                    final JsonObject entry = data.getObject(i);
                    if (entry != null && entry.getString("text") != null) {
                        tags.add(entry.getString("text"));
                    }
                }
            }
            return tags;
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN || watch == null) {
            return tags;
        }
        final JsonObject tagsObject = watch.has("tags")
                ? watch.getObject("tags") : watch.getObject("tag");
        final JsonArray items = tagsObject == null ? null : tagsObject.getArray("items");
        if (items == null) {
            return tags;
        }
        return items.stream()
                .filter(s -> s instanceof JsonObject)
                .map(s -> (JsonObject) s)
                .map(s -> s.getString("name"))
                .filter(name -> name != null && !name.isEmpty())
                .collect(Collectors.toList());
    }

    @Nullable
    @Override
    public InfoItemsCollector<? extends InfoItem, ? extends InfoItemExtractor> getRelatedItems()
            throws IOException, ExtractionException {
        final StreamInfoItemsCollector collector = new StreamInfoItemsCollector(
                getServiceId());
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final StringJoiner tags = new StringJoiner(",");
            final JsonObject liveTag = liveData == null ? null : liveData.getObject("tag");
            final JsonArray liveTagList = liveTag == null ? null : liveTag.getArray("list");
            for (final Object tagObject : liveTagList == null
                    ? Collections.emptyList() : liveTagList) {
                if (tagObject instanceof JsonObject) {
                    tags.add(((JsonObject) tagObject).getString("text", ""));
                }
            }

            final JsonObject supplier = liveData == null ? null : liveData.getObject("supplier");
            final boolean isChannel = supplier != null
                    && "channel".equals(supplier.getString("supplierType", ""));
            final String recipe = isChannel
                    ? "live_watch_related_contents_channel"
                    : "live_watch_related_contents_user";
            final String recipeVersion = isChannel ? "1" : "2";
            final JsonObject socialGroup = liveDataRoot == null ? null
                    : liveDataRoot.getObject("socialGroup");
            final String providerParameter = isChannel
                    ? "channel_id=" + (socialGroup == null ? "" : socialGroup.getString("id", ""))
                    : "broadcaster_id=" + (supplier == null ? ""
                            : supplier.getString("programProviderId", ""));
            final String url = "https://live.nicovideo.jp/front/api/v2/recommend-contents"
                    + "?recipe=" + recipe
                    + "&v=" + recipeVersion
                    + "&site=nicolive&content_meta=true&frontend_id=9&tags="
                    + URLEncoder.encode(tags.toString(), StandardCharsets.UTF_8.name())
                    + "&" + providerParameter;
            final String uploaderUrl = getUploaderUrl();
            final Response response = getDownloader().get(url);
            if (response.responseCode() / 100 != 2) {
                return collector;
            }

            try {
                final JsonObject recommendData = JsonParser.object()
                        .from(response.responseBody()).getObject("data");
                final JsonArray data = recommendData == null ? null
                        : recommendData.getArray("values");
                if (data == null) {
                    return collector;
                }
                for (int i = 0; i < data.size(); i++) {
                    if (data.getObject(i) != null) {
                        collector.commit(new NiconicoLiveRecommendVideoExtractor(
                                data.getObject(i), uploaderUrl, getUploaderName()));
                    }
                }
            } catch (final JsonParserException e) {
                return collector;
            }
            if (ServiceList.NicoNico.getFilterTypes().contains("related_item")) {
                collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
            }
            return collector;
        }
        final String url = NiconicoService.RELATED_ITEMS_URL + getId();
        try {
            final Response relatedResponse = getDownloader().get(url, NiconicoService.LOCALE);
            if (relatedResponse.responseCode() / 100 != 2) {
                return collector;
            }
            final JsonObject relatedData = JsonParser.object()
                    .from(relatedResponse.responseBody()).getObject("data");
            final JsonArray data = relatedData == null ? null : relatedData.getArray("items");
            if (data == null) {
                return collector;
            }
            for (int i = 0; i < data.size(); i++) {
                final JsonObject entry = data.getObject(i);
                if (entry == null || "mylist".equals(entry.getString("contentType"))) {
                    continue; //TODO: handle playlist here
                }
                collector.commit(new NiconicoPlaylistContentItemExtractor(entry, true));
            }
        } catch (JsonParserException e) {
            return collector; // related items are optional; don't fail the stream
        }
        if (ServiceList.NicoNico.getFilterTypes().contains("related_item")) {
            collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }
        return collector;
    }

    @Override
    public void onFetchPage(final @Nonnull Downloader downloader)
            throws IOException, ExtractionException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            try {
                getLiveUrl();
                liveDataRoot = JsonParser.object().from(liveResponse
                        .select("script#embedded-data").attr("data-props"));
                liveData = liveDataRoot.getObject("program");
                if (liveData == null) {
                    throw new ParsingException("Missing Niconico live program data");
                }
                niconicoWatchDataCache.setStartAt(liveData.getLong("beginTime") * 1000);
                niconicoWatchDataCache.setThreadServer(liveMessageServer);
            } catch (JsonParserException e) {
                throw new ParsingException("Could not parse live page data", e);
            }
            return;
        }
        watch = niconicoWatchDataCache.refreshAndGetWatchData(downloader, getId());
        niconicoWatchDataCache.setStartAt(-1);
        niconicoWatchDataCache.setThreadServer(null);

        final JsonObject media = watch == null ? null : watch.getObject("media");
        if (media == null) {
            throw new ParsingException("Missing Niconico media data");
        }
        // the stream sources are in media.contents since NicoNico's October 2026 change
        final JsonObject mediaContents = media.has("contents")
                ? media.getObject("contents") : media.getObject("domand");
        if (mediaContents == null) {
            throw new ParsingException("Missing Niconico media contents");
        }
        final JsonArray videos = mediaContents.getArray("videos");
        final JsonArray audios = mediaContents.getArray("audios");
        final JsonArray availableVideos = new JsonArray();
        if (videos != null) {
            for (final Object video : videos) {
                if (video instanceof JsonObject && ((JsonObject) video).getBoolean("isAvailable")) {
                    availableVideos.add(video);
                }
            }
        }
        String audioResolutionName = null;
        if (audios != null) {
            for (final Object audio : audios) {
                if (audio instanceof JsonObject && ((JsonObject) audio).getBoolean("isAvailable")) {
                    audioResolutionName = ((JsonObject) audio).getString("id");
                    break;
                }
            }
        }
        if (audioResolutionName == null) {
            throw new ParsingException("No available audio stream");
        }
        if (availableVideos.isEmpty()) {
            throw new ParsingException("No available video stream");
        }

        JsonStringWriter resolutionObject = JsonWriter.string().object()
                .array("outputs");
        for (final Object video : availableVideos) {
            resolutionObject.array()
                    .value(((JsonObject) video).getString("id"))
                    .value(audioResolutionName)
                    .end();
        }
//        Response preFetch = downloader.options("https://nvapi.nicovideo.jp/v1/watch/"+ getId() +"/access-rights/hls?actionTrackId=" + watchTrackId, NiconicoService.getPreFetchStreamHeaders());
        String resolutionObjectString = resolutionObject.end().end().done();
        Response response = null;
        try {
            final JsonObject domand = media.getObject("domand");
            final String accessRightKey = media.has("accessRightKey")
                    ? media.getString("accessRightKey")
                    : domand == null ? null : domand.getString("accessRightKey");
            final JsonObject client = watch.getObject("client");
            final String watchTrackId = client == null ? null : client.getString("watchTrackId");
            if (accessRightKey == null || watchTrackId == null) {
                throw new ParsingException("Missing Niconico access right key");
            }
            Map<String, List<String>> headers = NiconicoService.getStreamSourceHeaders(accessRightKey);
            headers.put("Cookie", Collections.singletonList(niconicoWatchDataCache.getStreamCookie()));
            response = downloader.post("https://nvapi.nicovideo.jp/v1/watch/" + getId() + "/access-rights/hls?actionTrackId=" + watchTrackId, headers, resolutionObjectString.getBytes(StandardCharsets.UTF_8));
            if (response.responseCode() / 100 != 2) {
                niconicoWatchDataCache.invalidate();
                NiconicoServiceParsingHelper.throwIfBlocked(response);
                throw new ExtractionException("Token expired. Please retry.");
            }
            final String setCookie = response.getHeader("Set-Cookie");
            if (setCookie != null) {
                final Matcher matcher = Pattern.compile("(domand_bid=[^;]+)").matcher(setCookie);
                if (matcher.find()) {
                    niconicoWatchDataCache.setStreamCookie(matcher.group(0));
                }
            }
            String responseBody2 = response.responseBody();
            if (response.getHeader("Content-Encoding") != null && response.getHeader("Content-Encoding").contains("gzip")) {
                try {
                    responseBody2 = decompressGzip(response.rawResponseBody());
                } catch (IOException e) {
                    throw new IOException("Failed to decompress gzip response", e);
                }
            }
            final String contentUrl = new JSONObject(responseBody2).getJSONObject("data").getString("contentUrl");
            response = downloader.get(contentUrl, NiconicoService.getStreamHeaders(niconicoWatchDataCache.getStreamCookie()));
            if (response.responseCode() / 100 == 2) {
                streamSources = M3U8Parser.parseMasterM3U8(utils.decompressBrotli(response.rawResponseBody()), niconicoWatchDataCache.getStreamCookie(), getLength(), contentUrl);
            }
            headers.put("Cookie", Collections.singletonList(niconicoWatchDataCache.getStreamCookie()));
            if (response.responseCode() / 100 != 2) {
                response = downloader.post("https://nvapi.nicovideo.jp/v1/watch/" + getId() + "/access-rights/hls?actionTrackId=" + watchTrackId, headers, resolutionObjectString.getBytes(StandardCharsets.UTF_8));
                if (response.responseCode() / 100 != 2) {
                    niconicoWatchDataCache.invalidate();
                    NiconicoServiceParsingHelper.throwIfBlocked(response);
                    throw new ExtractionException("Token expired. Please retry.");
                }
                final String retrySetCookie = response.getHeader("Set-Cookie");
                if (retrySetCookie != null) {
                    final Matcher retryMatcher = Pattern.compile("(domand_bid=[^;]+)")
                            .matcher(retrySetCookie);
                    if (retryMatcher.find()) {
                        niconicoWatchDataCache.setStreamCookie(retryMatcher.group(0));
                    }
                }
                String responseBody = response.responseBody();
                if (response.getHeader("Content-Encoding") != null && response.getHeader("Content-Encoding").contains("gzip")) {
                    try {
                        responseBody = decompressGzip(response.rawResponseBody());
                    } catch (IOException e) {
                        throw new IOException("Failed to decompress gzip response", e);
                    }
                }
                final String retryContentUrl = new JSONObject(responseBody).getJSONObject("data").getString("contentUrl");
                response = downloader.get(retryContentUrl, NiconicoService.getStreamHeaders(niconicoWatchDataCache.getStreamCookie()));
                if (response.responseCode() / 100 != 2) {
                    throw new ParsingException("Failed to get stream source");
                }
                streamSources = M3U8Parser.parseMasterM3U8(utils.decompressBrotli(response.rawResponseBody()), niconicoWatchDataCache.getStreamCookie(), getLength(), retryContentUrl);
            }

        } catch (final ExtractionException | IOException e) {
            // Keep the type: wrapping these in RuntimeException hid the
            // retryable "token expired" / network error from the app.
            throw e;
        } catch (final Exception e) {
            throw new ParsingException("Failed to get stream source", e);
        }
        page = niconicoWatchDataCache.getLastPage();
        type = niconicoWatchDataCache.getLastWatchDataType();
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return liveData == null ? "" : liveData.getString("title", "");
        }
        if (watch == null) {
            return "";
        }
        if (type == NiconicoWatchDataCache.WatchDataType.LOGIN) {
            return watch.getString("title", "");
        }
        final JsonObject video = watch.getObject("video");
        return video == null ? "" : video.getString("title", "");
    }

    private Boolean isChannel() {
        if (watch == null) {
            return false;
        }
        if (watch.has("metadata")) {
            return "channel".equals(getJsonLdOwner().getString("type"));
        }
        return watch.isNull("owner");
    }

    /**
     * Returns the uploader information embedded in the page's structured data.
     * It replaced the owner/channel objects of the watch data in October 2026.
     */
    @Nonnull
    private JsonObject getJsonLdOwner() {
        final JsonObject metadata = watch == null ? null : watch.getObject("metadata");
        final JsonObject jsonLd = metadata == null ? null : metadata.getObject("jsonLd");
        final JsonObject owner = jsonLd == null ? null : jsonLd.getObject("owner");
        return owner == null ? new JsonObject() : owner;
    }

    @Nonnull
    private String getUploaderId() {
        final String jsonLdId = getJsonLdOwner().getString("id", "");
        if (!jsonLdId.isEmpty()) {
            return jsonLdId;
        }
        final JsonObject channelOrOwner = watch == null ? null
                : isChannel() ? watch.getObject("channel") : watch.getObject("owner");
        return channelOrOwner == null ? "" : channelOrOwner.getString("id", "");
    }

    @Override
    public long getStartAt() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return liveData == null ? -1 : liveData.getLong("beginTime") * 1000;
        }
        return -1;
    }

    @Nonnull
    @Override
    public String getHlsUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return getUrl();
        }
        return null;
    }
}
