package org.schabi.newpipe.extractor.services.linkonly;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * Generic link-only extractor for public video pages (iQIYI, Sohu, Douyu):
 * one fetch of the pasted public page, parse only what it already contains
 * (og:video, embedded .m3u8/.mp4 urls, title/thumbnail meta).
 *
 * Honest limits: no login, no cookies, no DRM/VIP bypass, no geo bypass,
 * no browser. Premium/DRM/member/region-locked content and pages that
 * need a signed stream request fail with a clear
 * {@link ContentNotAvailableException} instead of fake success. Only
 * genuinely public free clips / live pages that expose a stream url in
 * the page can play.
 */
public abstract class PublicVideoPageExtractor extends PublicLinkStreamExtractor {
    private final String serviceName;
    private final String referer;
    private final String preferredHostPart;
    private final String unavailableHint;

    protected PublicVideoPageExtractor(final StreamingService service,
                                       final LinkHandler linkHandler,
                                       final String serviceName,
                                       final String referer,
                                       final String preferredHostPart,
                                       final String unavailableHint) {
        super(service, linkHandler);
        this.serviceName = serviceName;
        this.referer = referer;
        this.preferredHostPart = preferredHostPart;
        this.unavailableHint = unavailableHint;
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String originalUrl = getLinkHandler().getOriginalUrl();
        if (downloader == null || originalUrl == null || originalUrl.isEmpty()) {
            throw new ContentNotAvailableException(serviceName
                    + ": no public link to open. " + unavailableHint);
        }
        final Response response = downloader.get(
                originalUrl, PublicPage.headers(referer));
        if (response == null) {
            throw new ContentNotAvailableException(serviceName
                    + ": page returned no response. " + unavailableHint);
        }
        if (org.schabi.newpipe.extractor.services.hub.HubJson.isCloudflareChallenge(response)) {
            throw new ContentNotAvailableException(serviceName
                    + " requested a Cloudflare verification check that QPlay's browser-free"
                    + " app cannot solve. Try again later or switch networks.");
        }
        final String body = response.responseBody();
        if (response.responseCode() >= 400 || body == null || body.isEmpty()) {
            throw new ContentNotAvailableException(serviceName
                    + ": page returned HTTP " + response.responseCode()
                    + ". " + unavailableHint);
        }

        title = firstNonEmpty(PublicPage.meta(body, "og:title"),
                PublicPage.jsonString(body, "title", "name", "room_name", "nickname"));
        // firstNonEmpty skips "", so coalesce explicitly instead of passing it.
        final String desc = firstNonEmpty(PublicPage.meta(body, "og:description"),
                PublicPage.jsonString(body, "description", "desc"));
        description = desc == null ? "" : desc;
        final String thumb = firstNonEmpty(PublicPage.meta(body, "og:image"),
                PublicPage.jsonString(body, "thumbnail", "cover", "pic", "room_src"));
        thumbnailUrl = thumb == null ? "" : thumb;
        uploaderName = PublicPage.jsonString(body,
                "nickname", "nickName", "owner_name", "anchor_name", "author");

        // Explicit stream fields first, then any embedded playlist/file urls.
        for (final String key : new String[]{"playUrl", "play_url", "videoUrl",
                "video_url", "streamUrl", "stream_url", "hlsUrl", "hls_url",
                "m3u8", "flvUrl"}) {
            final String url = PublicPage.jsonString(body, key);
            if (url != null && (url.contains(".m3u8") || url.contains(".mp4"))
                    && !streamUrls.contains(url)) {
                streamUrls.add(url);
            }
        }
        final String ogVideo = firstNonEmpty(PublicPage.meta(body, "og:video"),
                PublicPage.meta(body, "og:video:url"),
                PublicPage.meta(body, "og:video:secure_url"));
        if (ogVideo != null && (ogVideo.contains(".m3u8") || ogVideo.contains(".mp4"))
                && !streamUrls.contains(ogVideo)) {
            streamUrls.add(ogVideo);
        }
        if (streamUrls.isEmpty()) {
            final List<String> hls = PublicPage.m3u8Urls(body, preferredHostPart);
            streamUrls.addAll(hls.subList(0, Math.min(3, hls.size())));
        }
        if (streamUrls.isEmpty()) {
            final List<String> mp4 = PublicPage.mp4Urls(body, preferredHostPart);
            streamUrls.addAll(mp4.subList(0, Math.min(3, mp4.size())));
        }

        requireStream(serviceName, unavailableHint);
    }
}
