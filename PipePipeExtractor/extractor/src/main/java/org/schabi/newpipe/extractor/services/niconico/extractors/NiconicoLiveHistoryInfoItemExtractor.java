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

public class NiconicoLiveHistoryInfoItemExtractor implements StreamInfoItemExtractor {
    private final JsonObject data;

    public NiconicoLiveHistoryInfoItemExtractor(final JsonObject data) {
        this.data = data;
    }

    @Override
    public String getName() throws ParsingException {
        final JsonObject program = data == null ? null : data.getObject("program");
        return program == null ? "" : program.getString("title", "");
    }

    @Override
    public String getUrl() throws ParsingException {
        final JsonObject id = data == null ? null : data.getObject("id");
        return NiconicoService.LIVE_URL + (id == null ? "" : id.getString("value", ""));
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        final JsonObject thumbnail = data == null ? null : data.getObject("thumbnail");
        if (thumbnail == null) {
            return "";
        }
        final JsonObject listingObj = thumbnail.getObject("listing");
        final String listing = listingObj == null ? null : listingObj.getString("middle");
        if (listing != null && !listing.isEmpty()) {
            return listing;
        }
        final JsonObject screenshot = thumbnail.getObject("screenshot");
        return screenshot == null ? "" : screenshot.getString("middle", "");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        final JsonObject schedule = getSchedule();
        return schedule != null && "ON_AIR".equals(schedule.getString("status"))
                ? StreamType.LIVE_STREAM : StreamType.VIDEO_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        if (getStreamType() == StreamType.LIVE_STREAM) {
            return -1;
        }
        final JsonObject schedule = getSchedule();
        if (schedule == null) {
            return -1;
        }
        final JsonObject endTime = schedule.getObject("endTime");
        final JsonObject beginTime = schedule.getObject("beginTime");
        if (endTime == null || beginTime == null) {
            return -1;
        }
        return endTime.getLong("seconds") - beginTime.getLong("seconds");
    }

    @Override
    public long getViewCount() throws ParsingException {
        final JsonObject statistics = data == null ? null : data.getObject("statistics");
        final JsonObject viewers = statistics == null ? null : statistics.getObject("viewers");
        return viewers == null ? -1 : viewers.getLong("value");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        final JsonObject programProvider = data == null ? null : data.getObject("programProvider");
        if (programProvider == null) {
            return null;
        }
        final JsonObject providerIdObj = programProvider.getObject("programProviderId");
        final String providerId = providerIdObj == null ? ""
                : providerIdObj.getString("value", "");
        if (!providerId.isEmpty()) {
            return providerId;
        }
        final String profileUrl = programProvider.getString("profileUrl", "");
        if (profileUrl.isEmpty()) {
            return null;
        }
        return profileUrl.substring(profileUrl.lastIndexOf('/') + 1);
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject programProvider = data == null ? null : data.getObject("programProvider");
        return programProvider == null ? "" : programProvider.getString("name", "");
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject programProvider = data == null ? null : data.getObject("programProvider");
        return programProvider == null ? "" : programProvider.getString("profileUrl", "");
    }

    @Nullable
    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        final JsonObject programProvider = data == null ? null : data.getObject("programProvider");
        final JsonObject icons = programProvider == null ? null : programProvider.getObject("icons");
        return icons == null ? null : icons.getString("uri150x150");
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Nullable
    @Override
    public String getTextualUploadDate() throws ParsingException {
        final long beginTimeSeconds = getBeginTimeSeconds();
        if (beginTimeSeconds <= 0) {
            return null;
        }
        return Instant.ofEpochSecond(beginTimeSeconds).atOffset(ZoneOffset.ofHours(9)).toString();
    }

    @Nullable
    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        final long beginTimeSeconds = getBeginTimeSeconds();
        if (beginTimeSeconds <= 0) {
            return null;
        }
        return new DateWrapper(
                Instant.ofEpochSecond(beginTimeSeconds).atOffset(ZoneOffset.ofHours(9)));
    }

    private JsonObject getSchedule() {
        final JsonObject program = data == null ? null : data.getObject("program");
        return program == null ? null : program.getObject("schedule");
    }

    private long getBeginTimeSeconds() {
        final JsonObject schedule = getSchedule();
        final JsonObject beginTime = schedule == null ? null : schedule.getObject("beginTime");
        return beginTime == null ? 0 : beginTime.getLong("seconds");
    }
}
