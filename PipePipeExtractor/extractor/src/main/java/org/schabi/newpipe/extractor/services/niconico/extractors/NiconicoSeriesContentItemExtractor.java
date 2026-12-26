package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;
import org.json.JSONObject;
import org.jsoup.nodes.Element;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.stream.StreamInfoItemExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;

import javax.annotation.Nullable;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.SignStyle;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.time.temporal.ChronoField.*;
import static org.schabi.newpipe.extractor.services.bilibili.utils.getDurationFromString;
import static org.schabi.newpipe.extractor.services.niconico.NiconicoService.*;

public class NiconicoSeriesContentItemExtractor implements StreamInfoItemExtractor {

    private final JsonObject data;

    public NiconicoSeriesContentItemExtractor(JsonObject data) {
        this.data = data;
    }

    @Override
    public String getName() throws ParsingException {
        return data.getString("title");
    }

    @Override
    public String getUrl() throws ParsingException {
        return WATCH_URL + data.getString("id");
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        final JsonObject thumbnail = data == null ? null : data.getObject("thumbnail");
        return thumbnail == null ? "" : thumbnail.getString("largeUrl", "");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        return StreamType.VIDEO_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        return data.getLong("duration");
    }

    @Override
    public long getViewCount() throws ParsingException {
        final JsonObject count = data == null ? null : data.getObject("count");
        return count == null ? -1 : count.getLong("view");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        return owner == null ? null : owner.getString("id");
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        return owner == null ? "" : owner.getString("name", "");
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        if (owner == null) {
            return "";
        }
        if("user".equals(owner.getString("ownerType"))){
            return USER_URL + owner.getString("id", "");
        } else {
            return CHANNEL_URL + owner.getString("id", "");
        }
    }

    @Nullable
    @Override
    public String getTextualUploadDate() throws ParsingException {
        return data.getString("registeredAt");
    }

    @Nullable
    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        try {
            return new DateWrapper(OffsetDateTime.parse(getTextualUploadDate()));
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean requiresMembership() throws ParsingException {
        return data.getBoolean("isPaymentRequired");
    }
}
