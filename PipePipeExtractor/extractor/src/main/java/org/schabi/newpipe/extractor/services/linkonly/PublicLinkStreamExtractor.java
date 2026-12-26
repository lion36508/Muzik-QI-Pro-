package org.schabi.newpipe.extractor.services.linkonly;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.Description;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Base for link-only services: one public page fetch fills these fields.
 * If no playable stream was found, fetch must fail with
 * {@link ContentNotAvailableException} - never fake success.
 */
public abstract class PublicLinkStreamExtractor extends StreamExtractor {
    protected String title;
    protected String uploaderName;
    protected String uploaderUrl;
    protected String thumbnailUrl = "";
    protected String description = "";
    protected long durationSeconds;
    protected final List<String> streamUrls = new ArrayList<>();

    public PublicLinkStreamExtractor(final StreamingService service,
                                     final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    protected void requireStream(final String serviceName, final String hint)
            throws ContentNotAvailableException {
        if (streamUrls.isEmpty()) {
            throw new ContentNotAvailableException(serviceName
                    + ": no public video stream found for this link. " + hint);
        }
        if (title == null || title.isEmpty()) {
            title = serviceName + " video";
        }
        if (uploaderName == null || uploaderName.isEmpty()) {
            uploaderName = serviceName;
        }
        if (uploaderUrl == null || uploaderUrl.isEmpty()) {
            uploaderUrl = getService().getBaseUrl();
        }
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return title == null ? "" : title;
    }

    @Nonnull
    @Override
    public String getThumbnailUrl() throws ParsingException {
        return thumbnailUrl == null ? "" : thumbnailUrl;
    }

    @Override
    public Description getDescription() throws ParsingException {
        return new Description(description == null ? "" : description, Description.PLAIN_TEXT);
    }

    @Override
    public long getLength() throws ParsingException {
        return durationSeconds;
    }

    @Nonnull
    @Override
    public String getUploaderUrl() throws ParsingException {
        return uploaderUrl == null ? getService().getBaseUrl() : uploaderUrl;
    }

    @Nonnull
    @Override
    public String getUploaderName() throws ParsingException {
        return uploaderName == null ? getService().getServiceInfo().getName() : uploaderName;
    }

    @Override
    public List<AudioStream> getAudioStreams() {
        return Collections.emptyList();
    }

    @Override
    public List<VideoStream> getVideoStreams() {
        final List<VideoStream> streams = new ArrayList<>();
        int index = 0;
        for (final String url : streamUrls) {
            streams.add(new VideoStream.Builder()
                    .setId(getService().getServiceInfo().getName().toLowerCase() + "-" + index++)
                    .setContent(url, true)
                    .setIsVideoOnly(false)
                    .setResolution(VideoStream.RESOLUTION_UNKNOWN)
                    .setMediaFormat(MediaFormat.MPEG_4)
                    .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                    .build());
        }
        return streams;
    }

    @Override
    public List<VideoStream> getVideoOnlyStreams() {
        return Collections.emptyList();
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        return StreamType.VIDEO_STREAM;
    }

    @Nullable
    protected static String firstNonEmpty(@Nullable final String... values) {
        for (final String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return null;
    }
}
