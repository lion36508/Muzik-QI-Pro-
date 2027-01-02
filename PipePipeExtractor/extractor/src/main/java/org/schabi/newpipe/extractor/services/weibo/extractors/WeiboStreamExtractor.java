package org.schabi.newpipe.extractor.services.weibo.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * One fetch of the public mobile post page; its embedded $render_data JSON
 * carries page_info.media_info stream urls. Only if that yields nothing do we
 * try the public ajax status endpoint once. No login, no visitor cookies:
 * posts behind Weibo's login wall fail honestly.
 */
public class WeiboStreamExtractor extends PublicLinkStreamExtractor {
    public WeiboStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String id = getLinkHandler().getId();
        final String pageUrl = id.matches("\\d+")
                ? "https://m.weibo.cn/status/" + id
                : getLinkHandler().getOriginalUrl();
        final Response first = downloader.get(pageUrl, PublicPage.headers("https://m.weibo.cn/"));
        if (org.schabi.newpipe.extractor.services.hub.HubJson.isCloudflareChallenge(first)) {
            throw new org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException(
                    "Weibo requested a Cloudflare verification check that QPlay's browser-free"
                            + " app cannot solve.");
        }
        if (first != null && first.responseCode() >= 200 && first.responseCode() < 300) {
            parse(first.responseBody());
        }

        if (streamUrls.isEmpty()) {
            // Single fallback, only on failure (success path stays one fetch).
            final Response fallback = downloader.get(
                    "https://weibo.com/ajax/statuses/show?id=" + id,
                    PublicPage.headers("https://weibo.com/"));
            if (org.schabi.newpipe.extractor.services.hub.HubJson.isCloudflareChallenge(fallback)) {
                throw new org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException(
                        "Weibo requested a Cloudflare verification check that QPlay's browser-free"
                                + " app cannot solve.");
            }
            if (fallback != null && fallback.responseCode() >= 200
                    && fallback.responseCode() < 300) {
                parse(fallback.responseBody());
            }
        }

        requireStream("Weibo",
                "This post may have no video, or Weibo is showing a login wall "
                        + "for it - QPlay does not log in.");
    }

    private void parse(final String body) {
        if (body == null || body.isEmpty()) {
            return;
        }
        if (title == null) {
            title = firstNonEmpty(PublicPage.meta(body, "og:title"),
                    PublicPage.jsonString(body, "text_raw", "text"));
            if (title != null && title.length() > 120) {
                title = title.substring(0, 120);
            }
        }
        if (description.isEmpty()) {
            description = firstNonEmpty(PublicPage.meta(body, "og:description"), "");
        }
        if (thumbnailUrl.isEmpty()) {
            thumbnailUrl = firstNonEmpty(PublicPage.meta(body, "og:image"),
                    PublicPage.jsonString(body, "page_pic", "original_pic"), "");
        }
        if (uploaderName == null) {
            uploaderName = PublicPage.jsonString(body, "screen_name");
        }

        for (final String key : new String[]{"mp4_720p_mp4", "mp4_hd_url",
                "stream_url_hd", "stream_url", "mp4_sd_url"}) {
            final String url = PublicPage.jsonString(body, key);
            if (url != null && url.contains(".mp4") && !streamUrls.contains(url)) {
                streamUrls.add(url);
            }
        }
        final String ogVideo = firstNonEmpty(PublicPage.meta(body, "og:video"),
                PublicPage.meta(body, "og:video:url"));
        if (ogVideo != null && ogVideo.contains(".mp4") && !streamUrls.contains(ogVideo)) {
            streamUrls.add(ogVideo);
        }
        if (streamUrls.isEmpty()) {
            final List<String> mp4 = PublicPage.mp4Urls(body, "weibocdn");
            streamUrls.addAll(mp4.subList(0, Math.min(3, mp4.size())));
        }
    }
}
