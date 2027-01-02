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
        streamUrls.removeIf(url -> url == null || url.isEmpty());
        final String label = serviceName == null || serviceName.isEmpty()
                ? getService().getServiceInfo().getName() : serviceName;
        if (streamUrls.isEmpty()) {
            throw new ContentNotAvailableException(label
                    + ": no public video stream found for this link. "
                    + (hint == null ? "" : hint));
        }
        if (title == null || title.isEmpty()) {
            title = label + " video";
        }
        if (uploaderName == null || uploaderName.isEmpty()) {
            uploaderName = label;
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
        return Math.max(0, durationSeconds);
    }

    @Nonnull
    @Override
    public String getUploaderUrl() throws ParsingException {
        if (uploaderUrl != null && !uploaderUrl.isEmpty()) {
            return uploaderUrl;
        }
        final String base = getService().getBaseUrl();
        return base == null ? "" : base;
    }

    @Nonnull
    @Override
    public String getUploaderName() throws ParsingException {
        if (uploaderName != null && !uploaderName.isEmpty()) {
            return uploaderName;
        }
        final String name = getService().getServiceInfo().getName();
        return name == null ? "" : name;
    }

    @Override
    public List<AudioStream> getAudioStreams() {
        return Collections.emptyList();
    }

    @Override
    public List<VideoStream> getVideoStreams() {
        final List<VideoStream> streams = new ArrayList<>();
        final String name = getService().getServiceInfo().getName();
        final String prefix = name == null || name.isEmpty()
                ? "stream" : name.toLowerCase(java.util.Locale.ROOT);
        final String base = getService().getBaseUrl();
        final java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        if (base != null && !base.isEmpty()) {
            headers.put("Referer", base.endsWith("/") ? base : base + "/");
        }
        headers.put("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
        int index = 0;
        for (final String url : streamUrls) {
            if (url == null || url.isEmpty()) {
                continue;
            }
            final boolean isHls = url.contains(".m3u8");
            streams.add(new VideoStream.Builder()
                    .setId(prefix + "-" + index++)
                    .setContent(url, true)
                    .setIsVideoOnly(false)
                    .setResolution(VideoStream.RESOLUTION_UNKNOWN)
                    .setMediaFormat(MediaFormat.MPEG_4)
                    // .m3u8 references are HLS playlists, not progressive files.
                    .setDeliveryMethod(isHls
                            ? DeliveryMethod.HLS
                            : DeliveryMethod.PROGRESSIVE_HTTP)
                    .setManifestUrl(isHls ? url : null)
                    .setRequestHeaders(headers)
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
        if (values == null) {
            return null;
        }
        for (final String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return null;
    }
}
