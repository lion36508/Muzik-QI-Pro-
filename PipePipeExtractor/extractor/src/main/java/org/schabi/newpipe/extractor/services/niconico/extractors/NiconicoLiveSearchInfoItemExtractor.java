package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.stream.StreamInfoItemExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.time.Instant;
import java.time.ZoneOffset;

import javax.annotation.Nullable;

public class NiconicoLiveSearchInfoItemExtractor implements StreamInfoItemExtractor {
    private final JsonObject data;

    public NiconicoLiveSearchInfoItemExtractor(final JsonObject data) {
        this.data = data;
    }

    @Override
    public String getName() throws ParsingException {
        return data.getString("title", "");
    }

    @Override
    public String getUrl() throws ParsingException {
        return data.getString("watchPageUrl", "");
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        return data.getString("listingThumbnail", "");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        return StreamType.LIVE_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        return -1;
    }

    @Override
    public long getViewCount() throws ParsingException {
        final JsonObject statistics = data == null ? null : data.getObject("statistics");
        return statistics == null ? -1 : statistics.getLong("watchCount");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        // programmes may have a supplier (user), a social group (channel), or a supplier without
        // a programme provider id together with a social group
        final JsonObject supplier = data == null ? null : data.getObject("supplier");
        if (supplier != null) {
            final String providerId = supplier.getString("programProviderId", "");
            if (!providerId.isEmpty()) {
                return providerId;
            }
        }
        final JsonObject socialGroup = data == null ? null : data.getObject("socialGroup");
        if (socialGroup != null) {
            final String socialGroupId = socialGroup.getString("id", "");
            if (!socialGroupId.isEmpty()) {
                return socialGroupId;
            }
        }
        return null;
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject supplier = data == null ? null : data.getObject("supplier");
        if (supplier != null) {
            return supplier.getString("name", "");
        }
        final JsonObject socialGroup = data == null ? null : data.getObject("socialGroup");
        return socialGroup == null ? "" : socialGroup.getString("name", "");
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject supplier = data == null ? null : data.getObject("supplier");
        if (supplier != null) {
            final String providerId = supplier.getString("programProviderId", "");
            if (!providerId.isEmpty()) {
                return NiconicoService.USER_URL + providerId;
            }
        }

        final JsonObject socialGroup = data == null ? null : data.getObject("socialGroup");
        if (socialGroup != null) {
            final String socialGroupId = socialGroup.getString("id", "");
            if (!socialGroupId.isEmpty()) {
                return NiconicoService.CHANNEL_URL + socialGroupId;
            }
        }
        return "";
    }

    @Nullable
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        final JsonObject supplier = data == null ? null : data.getObject("supplier");
        if (supplier != null) {
            final JsonObject icons = supplier.getObject("icons");
            return icons == null ? "" : icons.getString("uri150x150", "");
        }
        final JsonObject socialGroup = data == null ? null : data.getObject("socialGroup");
        return socialGroup == null ? "" : socialGroup.getString("thumbnailUrl", "");
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Nullable
    @Override
    public String getTextualUploadDate() throws ParsingException {
        final long beginTime = data.getLong("beginTime");
        return beginTime == 0 ? null
                : Instant.ofEpochSecond(beginTime).atOffset(ZoneOffset.ofHours(9)).toString();
    }

    @Nullable
    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        final long beginTime = data.getLong("beginTime");
        return beginTime == 0 ? null : new DateWrapper(
                Instant.ofEpochSecond(beginTime).atOffset(ZoneOffset.ofHours(9)));
    }

    @Nullable
    @Override
    public String getShortDescription() throws ParsingException {
        return data.getString("description", "");
    }
}
