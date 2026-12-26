package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;

import org.apache.commons.lang3.StringUtils;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.stream.StreamInfoItemExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import javax.annotation.Nullable;

public class NiconicoPlaylistContentItemExtractor implements StreamInfoItemExtractor {
    protected final JsonObject item;

    public NiconicoPlaylistContentItemExtractor(JsonObject item) {
        this.item = item == null ? null : item.getObject("video");
    }

    public NiconicoPlaylistContentItemExtractor(JsonObject item, boolean isFromRelated){
        if (item == null) {
            this.item = null;
        } else if(isFromRelated){
            this.item = item.getObject("content");
        }else{
            this.item = item.getObject("video");
        }
    }

    @Override
    public String getName() throws ParsingException {
        if (item == null) {
            // ParsingException lets the collector skip this item; an NPE here
            // used to fail the whole page.
            throw new ParsingException("Missing video data");
        }
        return item.getString("title");
    }

    @Override
    public String getUrl() throws ParsingException {
        return NiconicoService.WATCH_URL + item.getString("id");
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        final JsonObject thumbnail = item == null ? null : item.getObject("thumbnail");
        return thumbnail == null ? "" : thumbnail.getString("nHdUrl", "");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        return StreamType.VIDEO_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        return item.getLong("duration");
    }

    @Override
    public long getViewCount() throws ParsingException {
        final JsonObject count = item == null ? null : item.getObject("count");
        return count == null ? -1 : count.getLong("view");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        final JsonObject owner = item.getObject("owner");
        return owner == null ? null : owner.getString("id");
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject owner = item == null ? null : item.getObject("owner");
        return owner == null ? "" : owner.getString("name", "");
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject owner = item == null ? null : item.getObject("owner");
        return owner == null ? "" : NiconicoService.USER_URL + owner.getString("id", "");
    }

    @Nullable
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        final JsonObject owner = item == null ? null : item.getObject("owner");
        return owner == null ? null : owner.getString("iconUrl");
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Nullable
    @Override
    public String getTextualUploadDate() throws ParsingException {
        String date = item == null ? null : StringUtils.defaultIfEmpty(
                item.getString("createdAt"), item.getString("registeredAt"));
        return date == null ? null : date.replace("T", " ").split("\\+")[0];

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
                    textual, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.ofHours(+9)));
        } catch (final RuntimeException e) {
            return null;
        }
    }

}
