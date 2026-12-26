package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.stream.StreamInfoItemExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

public class NiconicoLiveRecommendVideoExtractor implements StreamInfoItemExtractor {
    private final JsonObject data;
    String uploaderUrl;
    String uploaderName;

    public NiconicoLiveRecommendVideoExtractor(JsonObject data, String uploaderUrl, String uploaderName) {
        this.data = data;
        this.uploaderUrl = uploaderUrl;
        this.uploaderName = uploaderName;
    }

    @Override
    private JsonObject getContentMeta() {
        return data == null ? null : data.getObject("content_meta");
    }

    @Override
    public String getName() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            throw new ParsingException("Missing content_meta");
        }
        return contentMeta.getString("title", "");
    }

    @Override
    public String getUrl() throws ParsingException {
        if(getStreamType() == StreamType.LIVE_STREAM){
            return NiconicoService.LIVE_URL + data.getString("id");
        }
        return NiconicoService.WATCH_URL + data.getString("id");
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return "";
        }
        if(getStreamType() == StreamType.LIVE_STREAM){
            String result = contentMeta.getString("live_screenshot_thumbnail_middle");
            return result != null && !result.isEmpty() ? result
                    : contentMeta.getString("thumbnail_url", "");
        }
        final JsonObject thumbnail = contentMeta.getObject("thumbnail_url");
        return thumbnail == null ? contentMeta.getString("thumbnail_url", "")
                : thumbnail.getString("normal", "");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        final String id = data == null ? null : data.getString("id");
        if(id != null && id.startsWith("lv")){
            return StreamType.LIVE_STREAM;
        }
        return StreamType.VIDEO_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        final JsonObject contentMeta = getContentMeta();
        return contentMeta == null ? -1 : contentMeta.getLong("length_seconds");
    }

    @Override
    public long getViewCount() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return -1;
        }
        if(getStreamType() == StreamType.LIVE_STREAM){
            return contentMeta.getLong("view_counter");
        }
        return contentMeta.getLong("view_count");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return null;
        }
        final long channelId = contentMeta.getLong("channel_id");
        if (channelId > 0) {
            return "ch" + channelId;
        }
        final long userId = contentMeta.getLong("user_id");
        return userId > 0 ? String.valueOf(userId) : null;
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return "";
        }
        if(getStreamType() == StreamType.LIVE_STREAM){
            final String nickname = contentMeta.getString("user_nickname");
            if(nickname != null && !nickname.isEmpty()){
                return nickname;
            }
            return contentMeta.getString("community_text", "");
        }
        String result = "user/" + contentMeta.getLong("author_id");
        if(contentMeta.getLong("author_id") == 0){
            final JsonObject threads = contentMeta.getObject("threads");
            final JsonObject channel = threads == null ? null : threads.getObject("channel");
            result = channel == null ? "" : channel.getString("channel_id", "");
        }
        if(uploaderUrl != null && !result.isEmpty() && uploaderUrl.contains(result)){
            return uploaderName == null ? result : uploaderName;
        }
        return result;
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return "";
        }
        final long channelId = contentMeta.getLong("channel_id");
        if (channelId > 0) {
            return NiconicoService.CHANNEL_URL + "ch" + channelId;
        }
        final long userId = contentMeta.getLong("user_id");
        if (userId > 0) {
            return NiconicoService.USER_URL + userId;
        }
        return "";
    }

    @Nullable
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        return null;
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Nullable
    @Override
    public String getTextualUploadDate() throws ParsingException {
        final JsonObject contentMeta = getContentMeta();
        if (contentMeta == null) {
            return null;
        }
        if(getStreamType() == StreamType.LIVE_STREAM){
            return contentMeta.getString("start_time");
        }
        return contentMeta.getString("upload_time");
    }

    @Nullable
    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        final String textual = getTextualUploadDate();
        if (textual == null || textual.isEmpty()) {
            return null;
        }
        try {
            return new DateWrapper(LocalDateTime.parse(
                    textual.split(Pattern.quote("+"))[0].replace("T"," "), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.ofHours(9)));
        } catch (final RuntimeException e) {
            return null;
        }
    }
}
