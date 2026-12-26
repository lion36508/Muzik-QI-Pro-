package org.schabi.newpipe.extractor.services.bilibili.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import org.apache.commons.lang3.StringEscapeUtils;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.channel.StaffInfoItem;
import org.schabi.newpipe.extractor.downloader.CancellableCall;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.*;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliService;
import org.schabi.newpipe.extractor.services.bilibili.WatchDataCache;
import org.schabi.newpipe.extractor.services.bilibili.linkHandler.BilibiliChannelLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.bilibili.utils;
import org.schabi.newpipe.extractor.stream.*;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.*;
import static org.schabi.newpipe.extractor.services.bilibili.utils.bv2av;
import static org.schabi.newpipe.extractor.services.bilibili.utils.createQueryString;
import static org.schabi.newpipe.extractor.services.bilibili.utils.formatParamWithPercentSpace;
import static org.schabi.newpipe.extractor.services.bilibili.utils.getDmImgParams;
import static org.schabi.newpipe.extractor.services.bilibili.utils.getWbiResult;

public class BillibiliStreamExtractor extends StreamExtractor {

    private JsonObject watch;
    long cid = 0;
    int duration = 0;
    JsonObject page = null;
    String bvid;
    WatchDataCache watchDataCache;
    private boolean isRoundPlay;
    private JsonObject playData;
    private String liveUrl = "";
    private String liveHlsMasterUrl = "";
    private JsonObject dataObject;
    private final List<VideoStream> videoOnlyStreams = new ArrayList<>();
    private long playTime;
    private String currentRoundTitle;
    private long nextTimestamp;
    private int isPremiumContent;
    private JsonArray relatedPaidItems;
    private int isPaid;
    private JsonObject premiumData;
    private JsonArray dataArray = new JsonArray();
    private int partitions = 0;
    private JsonArray tagData = new JsonArray();
    private JsonArray partitionData = new JsonArray();
    private JsonArray relatedData = new JsonArray();
    private JsonArray subtitleData = new JsonArray();
    private CancellableCall tagCall = null;
    private CancellableCall partitionCall = null;
    private CancellableCall relatedCall = null;
    private CancellableCall subtitleCall = null;

    public BillibiliStreamExtractor(StreamingService service, LinkHandler linkHandler, WatchDataCache watchDataCache) {
        super(service, linkHandler);
        this.watchDataCache = watchDataCache;
    }

    public static <T> T[] repeat(T[] arr, int newLength) {
        T[] dup = Arrays.copyOf(arr, newLength);
        for (int last = arr.length; last != 0 && last < newLength; last <<= 1) {
            System.arraycopy(dup, 0, dup, last, Math.min(last << 1, newLength) - last);
        }
        return dup;
    }

    /** @return the range, or null if absent/malformed (caller skips that stream) */
    private static int[] parseRange(final String range) {
        if (range == null) {
            return null;
        }
        final String[] parts = range.split("-");
        if (parts.length < 2) {
            return null;
        }
        try {
            return new int[]{Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseFps(final String frameRate) {
        if (frameRate == null || frameRate.isEmpty()) {
            return 0;
        }
        try {
            if (frameRate.contains("/")) {
                final String[] parts = frameRate.split("/");
                if (parts.length < 2) {
                    return 0;
                }
                final double denominator = Double.parseDouble(parts[1]);
                return denominator == 0 ? 0
                        : (int) (Double.parseDouble(parts[0]) / denominator);
            }
            return (int) Double.parseDouble(frameRate);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String httpsUrl(final String url) {
        return url == null ? "" : url.replace("http:", "https:");
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        if (watch == null) {
            return "";
        }
        if (getStreamType() == StreamType.LIVE_STREAM) {
            String cover = watch.getString("cover_from_user");
            if (cover == null) {
                cover = watch.getString("cover");
            }
            return httpsUrl(cover);
        }
        if (isPremiumContent == 1) {
            return httpsUrl(watch.getString("cover"));
        }
        return httpsUrl(watch.getString("pic"));
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        if (isPremiumContent == 1) {
            final JsonObject upInfo = premiumData == null ? null : premiumData.getObject("up_info");
            if (upInfo == null) {
                return null;
            }
            return BilibiliChannelLinkHandlerFactory.baseUrl + upInfo.getLong("mid");
        }
        if (watch == null) {
            return null;
        }
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return BilibiliChannelLinkHandlerFactory.baseUrl + watch.getLong("uid");
        }
        final JsonObject owner = watch.getObject("owner");
        return owner == null ? null
                : BilibiliChannelLinkHandlerFactory.baseUrl + owner.getLong("mid");
    }

    @Override
    public String getUploaderName() throws ParsingException {
        if (isPremiumContent == 1) {
            final JsonObject upInfo = premiumData == null ? null : premiumData.getObject("up_info");
            final String uname = upInfo == null ? null : upInfo.getString("uname");
            return uname == null ? "BiliBili" : uname;
        }
        if (watch == null) {
            return "BiliBili";
        }
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return watch.getString("uname");
        }
        final JsonObject owner = watch.getObject("owner");
        return owner == null ? "BiliBili" : owner.getString("name");
    }

    @Nonnull
    @Override
    public List<StaffInfoItem> getStaffs() {
        JsonArray staffs = watch == null ? null : watch.getArray("staff");
        if (staffs != null && !staffs.isEmpty()) {
            return staffs.stream()
                    .map(item -> {
                        JsonObject staff = (JsonObject) item;
                        String staffName = staff.getString("name");
                        String staffTitle = staff.getString("title");
                        String staffThumbnail = staff.getString("face");
                        long staffMid = staff.getLong("mid");
                        String url = BilibiliChannelLinkHandlerFactory.baseUrl + staffMid;
                        return new StaffInfoItem(getServiceId(), url, staffName, staffTitle, staffThumbnail);
                    })
                    .collect(Collectors.toList());
        } else {
            return Collections.emptyList();
        }
    }

    @Nonnull
    @Override
    public Map<String, String> getStats() {
        JsonObject stat = watch == null ? null : watch.getObject("stat");
        if (stat == null) {
            return Collections.emptyMap();
        }
        return stat.entrySet().stream()
                .collect(
                        Collectors.toMap(
                                Map.Entry::getKey,
                                entry -> String.valueOf(entry.getValue())
                        )
                );
    }

    private static JsonArray backupUrls(final JsonObject streamObject) {
        final JsonArray backupUrl = streamObject.getArray("backup_url");
        if (backupUrl != null && !backupUrl.isEmpty()) {
            return backupUrl;
        }
        return streamObject.getArray("backupUrl");
    }

    public List<AudioStream> getAudioStreams() throws IOException, ExtractionException {
        ArrayList<AudioStream> audioStreamsForDownloader = new ArrayList<>();
        if ((getStreamType() == StreamType.LIVE_STREAM && !isRoundPlay) || dataObject == null) {
            return audioStreamsForDownloader;
        }
        final JsonArray audio = dataObject.getArray("audio");
        JsonArray audioObjects = audio == null ? new JsonArray() : new JsonArray(audio);
        final JsonObject dolby = dataObject.getObject("dolby");
        final JsonArray dolbyAudio = dolby == null ? null : dolby.getArray("audio");
        if (dolbyAudio != null && !dolbyAudio.isEmpty()) {
            audioObjects.addAll(0, dolbyAudio);
        }
        final JsonObject flac = dataObject.getObject("flac");
        final JsonObject flacAudio = flac == null ? null : flac.getObject("audio");
        if (flacAudio != null && !flacAudio.isEmpty()) {
            audioObjects.add(0, flacAudio);
        }
        for (int i = 0; i < audioObjects.size(); i++) {
            JsonObject audioObject = audioObjects.getObject(i);
            if (audioObject == null) {
                continue;
            }
            JsonObject segmentBase = audioObject.getObject("SegmentBase");
            if (segmentBase == null) {
                continue;
            }
            int[] initialization = parseRange(segmentBase.getString("Initialization"));
            int[] indexRange = parseRange(segmentBase.getString("indexRange"));
            if (initialization == null || indexRange == null) {
                continue;
            }
            final String codecs = audioObject.getString("codecs");
            audioStreamsForDownloader.add(new AudioStream.Builder().setId("bilibili-" + bvid + "-audio")
                    .setContent(pickStableStreamUrl(audioObject.getString("base_url"),
                            backupUrls(audioObject)), true)
                    .setCodec(codecs == null ? "" : codecs.split("\\.")[0])
                    .setBitrate(audioObject.getInt("bandwidth"))
                    .setAverageBitrate(audioObject.getInt("bandwidth") / 1000)
                    .setInitStart(initialization[0]).setInitEnd(initialization[1])
                    .setIndexStart(indexRange[0]).setIndexEnd(indexRange[1])
                    .setMediaFormat(MediaFormat.M4A).setQuality(getBitrate(audioObject.getInt("id"))).build());
        }
        return audioStreamsForDownloader;
    }

    @Override
    public List<VideoStream> getVideoOnlyStreams() throws IOException, ExtractionException {
        return videoOnlyStreams;
    }

    @Override
    public List<VideoStream> getVideoStreams() throws IOException, ExtractionException {
        if (isRoundPlay || getStreamType() != StreamType.LIVE_STREAM) {
            final List<VideoStream> videoStreams = new ArrayList<>();
            if (dataArray != null) {
                for (int j = 0; j < dataArray.size(); j++) {
                    final JsonObject entry = dataArray.getObject(j);
                    if (entry == null) {
                        continue;
                    }
                    String resolution = BilibiliService.getResolution(entry.getInt("id"));
                    videoStreams.add(new VideoStream.Builder().setContent(pickStableStreamUrl(entry.getString("base_url"),
                                    backupUrls(entry)), true)
                            .setId("bilibili-" + (watch == null ? cid : watch.getLong("cid")))
                            .setIsVideoOnly(false).setResolution(resolution)
                            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP).build());
                }
            }
            return videoStreams;
        }
        final List<VideoStream> videoStreams = new ArrayList<>();
        final String streamUrl = !liveUrl.isEmpty() ? liveUrl : liveHlsMasterUrl;
        if (!streamUrl.isEmpty()) {
            videoStreams.add(new VideoStream.Builder().setContent(streamUrl, true)
                    .setId("bilibili-" + watch.getLong("uid") + "-live")
                    .setIsVideoOnly(false).setResolution("720p") // not really 720p, we just fetch the best
                    .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP).build());
        }
        return videoStreams;
    }

    /**
     * Fetch the playable URLs of a live room with a single getRoomPlayInfo request.
     *
     * <p>The {@code http_hls}/{@code fmp4} entry carries a {@code master_url}: an ordinary HLS
     * master playlist listing every quality ladder the account may watch (超清/蓝光/原画/…),
     * which is exposed through {@link #getHlsUrl()} so the player can adapt and the user can
     * pick a resolution.</p>
     *
     * <p>A few rooms publish no fmp4 ladder at all (sampled: roughly 1 in 50). For those, the
     * {@code http_stream}/{@code flv} entry of the same response is assembled from its
     * host/base_url/extra parts and kept as the single-quality fallback previously provided by
     * the legacy {@code room/v1/Room/playUrl} endpoint, whose {@code durl} array only ever held
     * CDN mirrors of one quality.</p>
     */
    private void fetchLivePlaybackUrls() throws IOException, AntiBotException {
        try {
            final String response = utils.getRiskCheckedBody(getDownloader().get(
                    "https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo"
                            + "?room_id=" + getId()
                            + "&protocol=0,1&format=0,1,2&codec=0,1&qn=10000&platform=web&dm_disabled=1",
                    getHeaders(getOriginalUrl())));
            final JsonArray streamArray = JsonParser.object().from(response)
                    .getObject("data")
                    .getObject("playurl_info")
                    .getObject("playurl")
                    .getArray("stream");
            for (int i = 0; i < streamArray.size(); i++) {
                final JsonObject protocol = streamArray.getObject(i);
                final boolean isHls = "http_hls".equals(protocol.getString("protocol_name"));
                final boolean isStream = "http_stream".equals(protocol.getString("protocol_name"));
                if (!isHls && !isStream) {
                    continue;
                }
                final JsonArray formatArray = protocol.getArray("format");
                for (int j = 0; j < formatArray.size(); j++) {
                    final JsonObject format = formatArray.getObject(j);
                    final String formatName = format.getString("format_name");
                    if (isHls && "fmp4".equals(formatName) && liveHlsMasterUrl.isEmpty()) {
                        final String masterUrl = format.getString("master_url");
                        if (masterUrl != null && !masterUrl.isEmpty()) {
                            liveHlsMasterUrl = masterUrl;
                        }
                    } else if (isStream && "flv".equals(formatName) && liveUrl.isEmpty()) {
                        liveUrl = pickLiveFlvUrl(format);
                    }
                }
            }
        } catch (final IOException e) {
            // Network/risk-control failure: surface it so the caller can retry
            // instead of opening a player with no playable URL.
            throw e;
        } catch (final Exception e) {
            // a room may publish neither ladder at the moment: extraction then surfaces
            // empty URLs, exactly as the legacy playUrl path did when it failed
        }
    }

    /**
     * Rebuilds a full FLV stream URL from one codec entry and prefers the avc ladder so that
     * external players and the single-stream fallback keep seeing the same codec as before.
     */
    private static String pickLiveFlvUrl(final JsonObject flvFormat) {
        String hevcUrl = "";
        try {
            final JsonArray codecArray = flvFormat.getArray("codec");
            for (int i = 0; i < codecArray.size(); i++) {
                final JsonObject codec = codecArray.getObject(i);
                final String url = assembleFlvUrl(codec);
                if (url.isEmpty()) {
                    continue;
                }
                if ("avc".equals(codec.getString("codec_name"))) {
                    return url;
                }
                if (hevcUrl.isEmpty()) {
                    hevcUrl = url;
                }
            }
        } catch (final Exception ignored) {
            // no usable flv codec entry
        }
        return hevcUrl;
    }

    private static String assembleFlvUrl(final JsonObject codec) {
        try {
            final String baseUrl = codec.getString("base_url");
            final JsonArray urlInfo = codec.getArray("url_info");
            if (baseUrl == null || baseUrl.isEmpty() || urlInfo == null || urlInfo.isEmpty()) {
                return "";
            }
            final JsonObject mirror = urlInfo.getObject(0);
            if (mirror == null || mirror.getString("host") == null) {
                return "";
            }
            final String extra = mirror.getString("extra");
            return mirror.getString("host") + baseUrl + (extra == null ? "" : extra);
        } catch (final Exception e) {
            return "";
        }
    }

    @Nonnull
    @Override
    public String getHlsUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM && !isRoundPlay) {
            return liveHlsMasterUrl;
        }
        return "";
    }

    public void buildStreams() throws ExtractionException {
        if (dataObject == null) {
            throw new ParsingException("Missing Bilibili stream data");
        }
        final JsonArray audio = dataObject.getArray("audio");
        if (audio == null || audio.isEmpty()) {
            final JsonArray video = dataObject.getArray("video");
            dataArray = video == null ? new JsonArray() : video;
            return;
        }
        buildVideoOnlyStreamsArray();
    }

    public void buildVideoOnlyStreamsArray() throws ExtractionException {
        if ((getStreamType() == StreamType.LIVE_STREAM && !isRoundPlay) || dataObject == null) {
            return;
        }
        // Re-fetch/retry must replace, not duplicate, the stream list.
        videoOnlyStreams.clear();
        JsonArray videoArray = dataObject.getArray("video");
        if (videoArray == null) {
            return;
        }
        for (int i = 0; i < videoArray.size(); i++) {
            JsonObject object = videoArray.getObject(i);
            if (object == null) {
                continue;
            }
            int code = object.getInt("id");
            String resolution = BilibiliService.getResolution(code);
            JsonObject segmentBase = object.getObject("SegmentBase");
            if (segmentBase == null) {
                continue;
            }
            int[] initialization = parseRange(segmentBase.getString("Initialization"));
            int[] indexRange = parseRange(segmentBase.getString("indexRange"));
            if (initialization == null || indexRange == null) {
                continue;
            }
            JsonArray backupUrls = object.getArray("backupUrl");
            if (backupUrls == null || backupUrls.isEmpty()) {
                backupUrls = object.getArray("backup_url");
            }
            videoOnlyStreams.add(new VideoStream.Builder().setContent(pickStableStreamUrl(object.getString("baseUrl"), backupUrls), true)
                    .setMediaFormat(MediaFormat.MPEG_4).setId("bilibili-" + bvid + "-video").setCodec(object.getString("codecs"))
                    .setBitrate(object.getInt("bandwidth"))
                    .setInitStart(initialization[0]).setInitEnd(initialization[1])
                    .setIndexStart(indexRange[0]).setIndexEnd(indexRange[1])
                    .setWidth(object.getInt("width")).setHeight(object.getInt("height"))
                    .setFps(parseFps(object.getString("frameRate")))
                    .setIsVideoOnly(true).setResolution(resolution).build());
        }
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        if (getLinkHandler().getOriginalUrl().contains("live.bilibili.com")) {
            return StreamType.LIVE_STREAM;
        }
        return StreamType.VIDEO_STREAM;
    }

    private static void checkVideoResponse(final JsonObject response) throws ExtractionException {
        if (!response.isNumber("code")) {
            throw new ParsingException("Missing Bilibili video response code");
        }
        final int code = response.getInt("code");
        if (code == 0) {
            return;
        }
        final String message = response.getString("message", "");
        if (code == -404) {
            throw new ContentNotAvailableException("Bilibili video not found: " + message);
        }
        if (message.contains("地区")) {
            throw new GeographicRestrictionException(message);
        }
        throw new ExtractionException("Bilibili video request failed (" + code + "): " + message);
    }

    private JsonObject parseVideoMetadata(final String response) throws ExtractionException {
        try {
            final JsonObject responseJson = JsonParser.object().from(response);
            checkVideoResponse(responseJson);
            final JsonObject data = responseJson.getObject("data");
            if (data == null || data.isEmpty()) {
                throw new ParsingException("Missing Bilibili video metadata");
            }
            return data;
        } catch (final JsonParserException e) {
            throw new ParsingException("Could not parse Bilibili video metadata", e);
        }
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {
        watchDataCache.init(getUrl());
        // case: Live
        if (getStreamType() == StreamType.LIVE_STREAM) {
            final String roomInfoUrl = "https://api.live.bilibili.com/xlive/web-room/v1/index/getRoomBaseInfo"
                    + "?room_ids=" + getId() + "&req_biz=web_room_componet";
            String response = utils.getRiskCheckedBody(downloader.get(roomInfoUrl));
            try {
                JsonObject responseJson = JsonParser.object().from(response);
                final JsonObject responseData = responseJson.getObject("data");
                final JsonObject rooms = responseData == null
                        ? null
                        : responseData.getObject("by_room_ids");
                JsonObject roomData = rooms == null ? null : rooms.getObject(getId());
                // A short room id (live.bilibili.com/6) comes back keyed by the real room id.
                if ((roomData == null || roomData.isEmpty()) && rooms != null && rooms.size() == 1) {
                    roomData = rooms.getObject(rooms.keySet().iterator().next());
                }
                if (responseJson.getInt("code") != 0 || roomData == null || roomData.size() == 0) {
                    throw new ExtractionException("Can not get live room info. Error message: "
                            + responseJson.getString("message"));
                }
                watch = roomData;
                watchDataCache.setRoomId(watch.getLong("room_id"));
                final String liveTime = watch.getString("live_time");
                if (liveTime != null) {
                    watchDataCache.setStartTime(LocalDateTime.parse(liveTime,
                            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                            .toEpochSecond(ZoneOffset.ofHours(8)));
                }
                if (!watch.isNumber("live_status")) {
                    throw new ParsingException("Missing Bilibili live status");
                }
                switch (watch.getInt("live_status")) {
                    case 0:
                        throw new LiveNotStartException("Live is not started.");
                    case 2:
                        long timestamp = getOriginalUrl().contains("timestamp=") ?
                                Long.parseLong(getOriginalUrl().split("timestamp=")[1].split("&")[0]) : new Date().getTime();
                        isRoundPlay = true;
                        response = downloader.get(
                                String.format("https://api.live.bilibili.com/live/getRoundPlayVideo?room_id=%s&a=%s&type=flv",
                                        watch.getLong("room_id"), timestamp)).responseBody();
                        responseJson = JsonParser.object().from(response).getObject("data");
                        if (responseJson.getLong("cid") < 0) {
                            throw new ContentNotAvailableException("Round playing is not available at this moment.");
                        }
                        playTime = responseJson.getLong("play_time");
                        currentRoundTitle = responseJson.getString("title");
                        currentRoundTitle = currentRoundTitle.split("-")[1] + currentRoundTitle.split("-")[2];
                        bvid = responseJson.getString("bvid");
                        response = utils.getRiskCheckedBody(getDownloader().get("https://api.bilibili.com/x/player/playurl" + "?cid="
                                + responseJson.getLong("cid") + "&bvid=" + bvid
                                + "&fnval=4048&qn=120&fourk=1&try_look=1", getHeaders(getOriginalUrl())));
                        playData = JsonParser.object().from(response);
                        dataObject = playData.getObject("data").getObject("dash");
                        buildStreams();
                        nextTimestamp = timestamp + dataObject.getLong("duration") * 1000;
                    case 1:
                        if (!isRoundPlay) {
                            fetchLivePlaybackUrls();
                        }
                }
            } catch (JsonParserException e) {
                throw new ParsingException("Could not parse Bilibili live room info", e);
            }
            return;
        }

        // case: non-live
        // step 1: fetch metadata
        if (getUrl().contains("bangumi/play/")) {
            isPremiumContent = 1;
            int type = getId().startsWith("ss") ? 0 : 1;
            String response;
            try {
                response = utils.getRiskCheckedBody(downloader.get("https://api.bilibili.com/pgc/view/web/season?"
                        + (type == 0 ? "season_id=" : "ep_id=") + getId().substring(2), getHeaders(getOriginalUrl())));
            } catch (IOException | AntiBotException e) {
                throw e;
            } catch (Exception e) {
                throw new ExtractionException("Could not fetch season information", e);
            }

            try {
                premiumData = JsonParser.object().from(response).getObject("result");
                relatedPaidItems = premiumData == null ? null
                        : premiumData.getArray("episodes");
                if (relatedPaidItems == null || relatedPaidItems.isEmpty()) {
                    throw new ExtractionException("Bilibili season has no episodes");
                }
                if (type == 0) {
                    watch = relatedPaidItems.getObject(0);
                } else {
                    for (int i = 0; i < relatedPaidItems.size(); i++) {
                        JsonObject temp = relatedPaidItems.getObject(i);
                        final String shareUrl = temp == null ? null : temp.getString("share_url");
                        if (shareUrl != null && shareUrl.endsWith(getId())) {
                            watch = temp;
                            break;
                        }
                    }
                    if (watch == null) {
                        throw new ExtractionException("Not found id in series data");
                    }
                }
                if (watch == null) {
                    throw new ExtractionException("Bilibili season episode missing");
                }
                bvid = watch.getString("bvid");
                cid = watch.getLong("cid");
                watchDataCache.setCid(getId(), cid);
                watchDataCache.setBvid(getId(), bvid);
                duration = watch.getInt("duration") / 1000;
                final JsonObject rights = watch.getObject("rights");
                isPaid = rights == null ? 0 : rights.getInt("pay");
            } catch (JsonParserException e) {
                throw new ParsingException("Could not parse Bilibili season information", e);
            }
        } else {
            bvid = utils.getPureBV(getId());
            final String metadataUrl =
                    "https://api.bilibili.com/x/web-interface/wbi/view?bvid=" + bvid;
            // Visitor cookies (buvid3/buvid4/...) are mandatory here: Bilibili's WAF answers
            // HTTP 412 with an HTML risk-control page when a browser User-Agent requests this
            // endpoint without a buvid3 cookie from a non-mainland IP. Sending the anonymous
            // generated cookies is safe even when the user is logged in (unlike the account
            // tokens, which used to trigger risk control here).
            final Map<String, List<String>> metadataHeaders = getHeaders(getOriginalUrl());
            final String response = utils.getRiskCheckedBody(
                    downloader.get(metadataUrl, metadataHeaders));
            watch = parseVideoMetadata(response);

            page = BilibiliStreamPageParser.pageForUrl(watch, getLinkHandler().getUrl());
            if (page == null) {
                throw new ParsingException("BiliBili video page missing");
            }
            cid = page.getLong("cid");
            watchDataCache.setCid(getId(), cid);
            watchDataCache.setBvid(getId(), bvid);
            duration = page.getInt("duration");
            final JsonObject rights = watch.getObject("rights");
            isPaid = rights == null ? 0 : rights.getInt("pay");
        }

        // step 1.5: other requests, should start early to improve speed
        // A failed side request keeps the empty default instead of assigning
        // null (which crashed getTags/getPartitions/getRelatedItems later).
        tagCall = downloader.getAsync(FETCH_TAGS_URL + utils.getPureBV(getId()), getHeaders(getOriginalUrl()), response1 -> {
            try {
                final JsonArray data = JsonParser.object().from(response1.responseBody()).getArray("data");
                if (data != null) {
                    tagData = data;
                }
            } catch (Exception ignored) {
            }
        });
        if (isPremiumContent != 1) {
            partitionCall = downloader.getAsync(GET_PARTITION_URL + bvid, getHeaders(getOriginalUrl()), response1 -> {
                try {
                    final JsonArray data = JsonParser.object().from(response1.responseBody()).getArray("data");
                    if (data != null) {
                        partitionData = data;
                    }
                } catch (Exception ignored) {
                }
            });
            relatedCall = downloader.getAsync(GET_RELATED_URL + bvid, getHeaders(getOriginalUrl()), response1 -> {
                try {
                    final JsonArray data = JsonParser.object().from(response1.responseBody()).getArray("data");
                    if (data != null) {
                        relatedData = data;
                    }
                } catch (Exception ignored) {
                }
            });
            final Map<String, List<String>> subtitleHeaders =
                    getLoggedHeadersOrNull(getOriginalUrl(), "ai_subtitle");
            if (subtitleHeaders != null) {
                LinkedHashMap<String, String> params = new LinkedHashMap<>();
                params.put("aid", String.valueOf(utils.bv2av(bvid)));
                params.put("cid", String.valueOf(cid));
                params.put("isGaiaAvoided", "false");
                params.put("web_location", "1315873");
                params.putAll(getDmImgParams());
                subtitleCall = downloader.getAsync(
                        getWbiResult(GET_SUBTITLE_META_URL, params),
                        subtitleHeaders, response1 -> {
                            try {
                                final JsonObject data = JsonParser.object().from(response1.responseBody()).getObject("data");
                                final JsonObject subtitle = data == null ? null : data.getObject("subtitle");
                                final JsonArray subtitles = subtitle == null ? null : subtitle.getArray("subtitles");
                                if (subtitles != null) {
                                    subtitleData = subtitles;
                                }
                            } catch (Exception ignored) {
                            }
                        }
                );
            }
        }


        // step 2: fetch stream data
        String baseUrl = isPremiumContent != 1 ? FREE_VIDEO_BASE_URL : PAID_VIDEO_BASE_URL;
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("avid", String.valueOf(bv2av(bvid)));
        params.put("bvid", bvid);
        params.put("cid", String.valueOf(cid));

        params.put("qn", "120");
        params.put("fnver", "0");
        params.put("fnval", "4048");
        params.put("fourk", "1");

        Map<String, List<String>> headers = getHeaders(getOriginalUrl());
        if (ServiceList.BiliBili.hasTokens() && ServiceList.BiliBili.getCookieFunctions() != null
                && ServiceList.BiliBili.getCookieFunctions().contains("high_res")) {
            headers.put("Cookie", Collections.singletonList(ServiceList.BiliBili.getTokens()));
        } else {
            if (isPremiumContent != 1) {
                // https://codeberg.org/NullPointerException/PipePipe/issues/42
                params.put("try_look", "1");
            }
        }

        String finalUrl;
        if (isPremiumContent != 1) {
            params.put("web_location", "1315873");

            params.putAll(getDmImgParams());

            finalUrl = getWbiResult(baseUrl, params);
        } else {
            finalUrl = baseUrl + "?" + createQueryString(params);
        }

        String response = utils.getRiskCheckedBody(getDownloader().get(finalUrl, headers));
        try {
            playData = JsonParser.object().from(response);
            checkVideoResponse(playData);
            final JsonObject resultObject = isPremiumContent == 1 ? playData.getObject("result") : null;
            JsonObject dataParentObject = isPremiumContent == 1
                    ? (resultObject == null ? null : resultObject.getObject("video_info"))
                    : playData.getObject("data");
            if (dataParentObject == null) {
                throw new ParsingException("Missing Bilibili stream data");
            }
            dataObject = dataParentObject.getObject("dash");
            if (dataObject == null || dataObject.size() == 0) {
                // Risk control answers code 0 with only a captcha voucher and no stream.
                if (!dataParentObject.getString("v_voucher", "").isEmpty()) {
                    throw new AntiBotException(ServiceList.BiliBili.getServiceId(),
                            "BiliBili blocked us and asked for a captcha", finalUrl, null);
                }
                throw new PaidContentException("Paid content");
                //dataArray = dataParentObject.getArray("durl");
            } else {
                buildStreams();
            }
            final JsonArray audio = dataObject.getArray("audio");
            if (isPaid == 1 && videoOnlyStreams.isEmpty() && (audio == null || audio.isEmpty())) {
                throw new PaidContentException("Paid content");
            }
        } catch (JsonParserException e) {
            // Swallowing this reported success with no streams and no retry.
            throw new ParsingException("Could not parse Bilibili stream data", e);
        }
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        if (isRoundPlay) {
            return getUploaderName() + "的投稿视频轮播";
        }
        if (watch == null) {
            return "";
        }
        String title = isPremiumContent == 1 ? watch.getString("share_copy") : watch.getString("title");

        final JsonArray pages = watch.getArray("pages");
        if (getStreamType() != StreamType.LIVE_STREAM && isPremiumContent != 1
                && pages != null && pages.size() > 1 && page != null) {
            title = "P" + page.getInt("page") + " " + page.getString("part") + " | " + title;
        }
        final String unescaped = StringEscapeUtils.unescapeHtml4(title);
        return unescaped == null ? "" : unescaped;
    }

    @Override
    public long getLength() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        return duration;
    }

    @Nonnull
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            if (watch == null) {
                return "";
            }
            final String face = watch.getString("face");
            return httpsUrl(face == null ? watch.getString("cover") : face);
        }
        if (isPremiumContent == 1) {
            final JsonObject upInfo = premiumData == null ? null : premiumData.getObject("up_info");
            final String avatar = upInfo == null ? null : upInfo.getString("avatar");
            return avatar == null
                    ? "https://i2.hdslb.com/bfs/face/0c84b9f4ad546d3f20324809d45fc439a2a8ddab.jpg@240w_240h_1c_1s.webp"
                    : httpsUrl(avatar);
        }
        final JsonObject owner = watch == null ? null : watch.getObject("owner");
        return owner == null ? "" : httpsUrl(owner.getString("face"));
    }

    @Nonnull
    @Override
    public Description getDescription() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return new Description("", Description.PLAIN_TEXT);
        }
        if (isPremiumContent == 1) {
            final String evaluate = premiumData == null ? null : premiumData.getString("evaluate");
            return new Description(evaluate == null ? "" : evaluate, Description.PLAIN_TEXT);
        }
        final String desc = watch == null ? null : watch.getString("desc");
        return new Description(desc == null ? "" : desc, Description.PLAIN_TEXT);
    }


    @Override
    public long getViewCount() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return watch == null ? -1 : watch.getLong("online");
        }
        if (isPremiumContent == 1) {
            final JsonObject stat = premiumData == null ? null : premiumData.getObject("stat");
            return stat == null ? -1 : stat.getLong("views");
        }
        final JsonObject stat = watch == null ? null : watch.getObject("stat");
        return stat == null ? -1 : stat.getLong("view");
    }

    @Override
    public long getLikeCount() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        if (isPremiumContent == 1) {
            final JsonObject stat = premiumData == null ? null : premiumData.getObject("stat");
            return stat == null ? -1 : stat.getLong("likes");
        }
        final JsonObject stat = watch == null ? null : watch.getObject("stat");
        return stat == null ? -1 : stat.getLong("like");
    }

    @Nonnull
    @Override
    public List<String> getTags() throws ParsingException {
        waitForCall(tagCall);
        List<String> tags = new ArrayList<>();
        if (getStreamType() == StreamType.LIVE_STREAM) {
            if (watch != null) {
                final String tagName = watch.getString("tag_name");
                final String tagList = watch.getString("tags");
                if (tagName != null && !tagName.isEmpty()) {
                    tags.add(tagName);
                }
                if (tagList != null && !tagList.isEmpty()) {
                    tags.addAll(Arrays.asList(tagList.split(",")));
                }
            }
        } else if (tagData != null) {
            for (int i = 0; i < tagData.size(); i++) {
                final JsonObject tag = tagData.getObject(i);
                final String tagName = tag == null ? null : tag.getString("tag_name");
                if (tagName != null) {
                    tags.add(tagName);
                }
            }
        }
        return tags;
    }

    @Override
    public InfoItemsCollector<? extends InfoItem, ? extends InfoItemExtractor> getRelatedItems() throws ParsingException {
        InfoItemsCollector<InfoItem, InfoItemExtractor> collector = new MultiInfoItemsCollector(getServiceId());
        if (isPremiumContent == 1) {
            final JsonObject upInfo = premiumData == null ? null : premiumData.getObject("up_info");
            final String uploaderId = upInfo == null ? null : String.valueOf(upInfo.getLong("mid"));
            if (relatedPaidItems != null) {
                for (int i = 0; i < relatedPaidItems.size(); i++) {
                    final JsonObject item = relatedPaidItems.getObject(i);
                    if (item != null) {
                        collector.commit(new BilibiliPremiumContentInfoItemExtractor(item, uploaderId));
                    }
                }
            }
            return collector;
        }
        if (getStreamType() == StreamType.LIVE_STREAM) {
            if (isRoundPlay && watch != null) {
                collector.commit(new BilibiliSameContentInfoItemExtractor(getUploaderName() + "的投稿视频轮播",
                        getUrl() + "?timestamp=" + nextTimestamp, getThumbnailUrl()
                        , getUploaderName(), String.valueOf(watch.getLong("uid")), getViewCount()));
            }
            return collector;
        }
        waitForCall(relatedCall);
        try {
            addCollectionPlaylistItems(collector);
            if (relatedData == null || watch == null) {
                return collector;
            }
            for (int i = 0; i < relatedData.size(); i++) {
                final JsonObject relatedItem = relatedData.getObject(i);
                if (relatedItem == null) {
                    continue;
                }
                collector.commit(new BilibiliRelatedInfoItemExtractor(relatedItem));
                if (i == 0 && partitions > 1) {
                    collector.commit(new BilibiliPlaylistInfoItemExtractor(watch.getString("title"),
                            GET_PARTITION_URL
                                    + bvid
                                    + "&name="
                                    + watch.getString("title")
                                    + "&thumbnail="
                                    + formatParamWithPercentSpace(getThumbnailUrl())
                                    + "&uploaderName="
                                    + getUploaderName()
                                    + "&uploaderAvatar="
                                    + formatParamWithPercentSpace(getUploaderAvatarUrl())
                                    + "&uploaderUrl="
                                    + formatParamWithPercentSpace(getUploaderUrl()),
                            getThumbnailUrl(), getUploaderName(),
                            String.valueOf(watch.getObject("owner") == null ? -1
                                    : watch.getObject("owner").getLong("mid")), partitions));
                }
            }
            if (ServiceList.BiliBili.getFilterTypes().contains("related_item")) {
                collector.applyBlocking(ServiceList.BiliBili.getFilterConfig());
            }
            return collector;
        } catch (ParsingException e) {
            e.printStackTrace();
        }
        return collector;
    }

    private void addCollectionPlaylistItems(
            final InfoItemsCollector<InfoItem, InfoItemExtractor> collector)
            throws ParsingException {
        if (watch == null) {
            return;
        }
        final JsonObject season = watch.getObject("ugc_season");
        if (season == null) {
            return;
        }

        final long seasonId = season.getLong("id", -1);
        final JsonObject owner = watch.getObject("owner");
        long uploaderId = season.getLong("mid", -1);
        if (uploaderId <= 0 && owner != null) {
            uploaderId = owner.getLong("mid", -1);
        }
        final String title = season.getString("title");
        if (seasonId <= 0 || uploaderId <= 0 || title == null || title.isEmpty()) {
            return;
        }

        final String collectionUrl = String.format(GET_SEASON_ARCHIVES_LIST_RAW_URL,
                uploaderId, seasonId, formatParamWithPercentSpace(title));
        String thumbnailUrl = season.getString("cover");
        if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
            thumbnailUrl = watch.getString("pic", "");
        }
        thumbnailUrl = thumbnailUrl.replace("http:", "https:");
        final String uploaderName = owner == null ? "" : owner.getString("name", "");
        collector.commit(new BilibiliPlaylistInfoItemExtractor(title, collectionUrl,
                thumbnailUrl, uploaderName, String.valueOf(uploaderId),
                season.getLong("ep_count", season.getLong("total", 0))));
    }

    @SuppressWarnings("SimpleDateFormat")
    @Override
    public String getTextualUploadDate() throws ParsingException {
        if (getStreamType().equals(StreamType.LIVE_STREAM) || watch == null) {
            return null;
        }
        if (isPremiumContent == 1) {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(watch.getLong("pub_time") * 1000));
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(watch.getLong("pubdate") * 1000));
    }

    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        final String textualDate = getTextualUploadDate();
        if (textualDate == null) {
            return null;
        }
        return new DateWrapper(LocalDateTime.parse(
                textualDate, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.ofHours(+8)));
    }

    @Nonnull
    @Override
    public List<SubtitlesStream> getSubtitlesDefault() throws IOException, ExtractionException {
        if (getLoggedHeadersOrNull(getOriginalUrl(), "ai_subtitle") == null || getStreamType().equals(StreamType.LIVE_STREAM)
                || isPremiumContent == 1) {
            return new ArrayList<>();
        }
        waitForCall(subtitleCall);
        List<SubtitlesStream> subtitlesToReturn = new ArrayList<>();
        if (subtitleData == null) {
            return subtitlesToReturn;
        }
        for (int i = 0; i < subtitleData.size(); i++) {
            JsonObject subtitlesStream = subtitleData.getObject(i);
            if (subtitlesStream == null) {
                continue;
            }
            final String subtitleUrl = subtitlesStream.getString("subtitle_url");
            if (subtitleUrl == null || subtitleUrl.isEmpty()) {
                continue;
            }
            // API returns protocol-relative (//host/...) or absolute URLs;
            // prefixing "https:" unconditionally broke the absolute form.
            final String normalizedUrl = subtitleUrl.startsWith("//")
                    ? "https:" + subtitleUrl
                    : subtitleUrl.replace("http:", "https:");
            String bccResult = getDownloader()
                    .get(normalizedUrl, getHeaders(getOriginalUrl())).responseBody();
            try {
                final String language = subtitlesStream.getString("lan");
                subtitlesToReturn.add(new SubtitlesStream.Builder()
                        .setContent(utils.bcc2srt(JsonParser.object().from(bccResult)), false)
                        .setMediaFormat(MediaFormat.SRT)
                        .setLanguageCode(language == null ? "" : language.replace("ai-", ""))
                        .setAutoGenerated(subtitlesStream.getInt("ai_status") != 0)
                        .build());
            } catch (JsonParserException e) {
                // Skip the broken track, keep the others.
                continue;
            }
        }
        return subtitlesToReturn;
    }

    @Override
    public long getTimeStamp() throws ParsingException {
        try {
            return Long.parseLong(getUrl().split("#timestamp=")[1]);
        } catch (Exception e) {
            return isRoundPlay ? playTime : 0;
        }

    }

    @Override
    public boolean isSupportComments() throws ParsingException {
        return getStreamType() != StreamType.LIVE_STREAM;
    }

    @Override
    public boolean isSupportRelatedItems() throws ParsingException {
        return getStreamType() != StreamType.LIVE_STREAM;
    }

    @Override
    public boolean isRoundPlayStream() {
        return isRoundPlay;
    }

    @Override
    public long getStartAt() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM && !isRoundPlay && watch != null) {
            return watch.getLong("live_time") * 1000;
        }
        return -1;
    }

    @Override
    public InfoItemsCollector<? extends InfoItem, ? extends InfoItemExtractor> getPartitions() throws ParsingException {
        InfoItemsCollector<StreamInfoItem, StreamInfoItemExtractor> collector = new StreamInfoItemsCollector(getServiceId());
        try {
            waitForCall(partitionCall);
            if (partitionData == null) {
                partitions = 0;
                return collector;
            }
            partitions = partitionData.size();
            for (int i = 0; i < partitionData.size(); i++) {
                final JsonObject partition = partitionData.getObject(i);
                if (partition == null) {
                    continue;
                }
                collector.commit(
                        new BilibiliRelatedInfoItemExtractor(
                                partition, bvid, getThumbnailUrl(), String.valueOf(i + 1), getUploaderName(),
                                watch == null ? null : watch.getLong("pubdate")));
            }
        } catch (ParsingException e) {
            e.printStackTrace();
        }
        return collector;
    }

    private void waitForCall(CancellableCall call) {
        if (call == null) {
            return;
        }
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!call.isFinished() && System.nanoTime() < deadline) {
            // Yield instead of a pure spin (which pins a core and starves the
            // very request being waited on); no sleep, so no added latency.
            Thread.yield();
        }
    }

    @Nonnull
    @Override
    public List<Frameset> getFrames() throws IOException, ExtractionException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return Collections.emptyList();
        }

        try {
            String videoshotUrl = VIDEOSHOT_API_URL + bvid;
            
            String response = getDownloader().get(videoshotUrl, getHeaders(getOriginalUrl())).responseBody();
            JsonObject responseJson = JsonParser.object().from(response);
            
            if (responseJson.getInt("code") != 0) {
                return Collections.emptyList();
            }

            JsonObject data = responseJson.getObject("data");
            if (data == null || data.getArray("image") == null || data.getArray("index") == null) {
                return Collections.emptyList();
            }

            JsonArray imageUrls = data.getArray("image");
            JsonArray timeIndex = data.getArray("index");
            
            if (imageUrls.isEmpty() || timeIndex.isEmpty()) {
                return Collections.emptyList();
            }

            // Get frame properties
            int frameWidth = data.getInt("img_x_size");
            int frameHeight = data.getInt("img_y_size");
            int framesPerPageX = data.getInt("img_x_len", 10);
            int framesPerPageY = data.getInt("img_y_len", 10);
            int totalFrames = timeIndex.size() - 1; // Last index is the end time

            if (frameWidth <= 0 || frameHeight <= 0 || framesPerPageX <= 0
                    || framesPerPageY <= 0 || totalFrames <= 0) {
                return Collections.emptyList();
            }

            // Calculate average duration per frame
            int durationPerFrame = 0;
            if (totalFrames > 1) {
                // Convert seconds to milliseconds and calculate average interval
                int totalDuration = timeIndex.getInt(totalFrames) - timeIndex.getInt(0);
                durationPerFrame = (totalDuration * 1000) / totalFrames;
            }

            if (durationPerFrame <= 0) {
                return Collections.emptyList();
            }

            // Prepare URLs with https protocol
            List<String> urls = new ArrayList<>();
            for (int i = 0; i < imageUrls.size(); i++) {
                String url = imageUrls.getString(i);
                if (url == null || url.isEmpty()) {
                    continue;
                }
                if (url.startsWith("//")) {
                    url = "https:" + url;
                }
                urls.add(url);
            }
            if (urls.isEmpty()) {
                return Collections.emptyList();
            }

            List<Frameset> result = new ArrayList<>();
            result.add(new Frameset(
                    urls,
                    frameWidth,
                    frameHeight,
                    totalFrames,
                    durationPerFrame,
                    framesPerPageX,
                    framesPerPageY
            ));

            return result;

        } catch (JsonParserException e) {
            throw new ParsingException("Failed to parse video frames", e);
        }
    }
}
