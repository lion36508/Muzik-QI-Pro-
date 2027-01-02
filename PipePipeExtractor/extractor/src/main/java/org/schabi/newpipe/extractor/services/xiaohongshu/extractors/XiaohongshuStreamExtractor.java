package org.schabi.newpipe.extractor.services.xiaohongshu.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * One fetch of the public note page; the embedded __INITIAL_STATE__ JSON
 * carries the video CDN urls (masterUrl/backupUrls) for video notes.
 * No login, no cookies. Image-only notes and token-less links that hit the
 * login wall fail honestly instead of pretending to play.
 */
public class XiaohongshuStreamExtractor extends PublicLinkStreamExtractor {
    public XiaohongshuStreamExtractor(final StreamingService service,
                                      final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final Response response = downloader.get(getLinkHandler().getOriginalUrl(),
                PublicPage.headers("https://www.xiaohongshu.com/"));
        if (response == null) {
            throw new ContentNotAvailableException("Xiaohongshu: page returned no response.");
        }
        if (org.schabi.newpipe.extractor.services.hub.HubJson.isCloudflareChallenge(response)) {
            throw new ContentNotAvailableException(
                    "Xiaohongshu requested a Cloudflare verification check that QPlay's"
                            + " browser-free app cannot solve.");
        }
        final String body = response.responseBody();
        if (response.responseCode() >= 400 || body == null || body.isEmpty()) {
            throw new ContentNotAvailableException("Xiaohongshu: page returned HTTP "
                    + response.responseCode() + ". Paste the full share link "
                    + "(with xsec_token) - QPlay does not log in.");
        }

        title = firstNonEmpty(PublicPage.meta(body, "og:title"),
                PublicPage.jsonString(body, "title"));
        description = firstNonEmpty(PublicPage.meta(body, "og:description"),
                PublicPage.jsonString(body, "desc"), "");
        thumbnailUrl = firstNonEmpty(PublicPage.meta(body, "og:image"),
                PublicPage.jsonString(body, "urlDefault", "urlPre"), "");
        uploaderName = PublicPage.jsonString(body, "nickname", "nickName");
        final String userId = PublicPage.jsonString(body, "userId");
        if (userId != null) {
            uploaderUrl = "https://www.xiaohongshu.com/user/profile/" + userId;
        }

        final String master = PublicPage.jsonString(body, "masterUrl");
        if (master != null && master.contains(".mp4")) {
            streamUrls.add(master);
        }
        final String ogVideo = firstNonEmpty(PublicPage.meta(body, "og:video"),
                PublicPage.meta(body, "og:video:url"));
        if (ogVideo != null && !streamUrls.contains(ogVideo)) {
            streamUrls.add(ogVideo);
        }
        if (streamUrls.isEmpty()) {
            final List<String> mp4 = PublicPage.mp4Urls(body, "xhscdn");
            // Cap fallbacks: first is the note video, rest are backups.
            streamUrls.addAll(mp4.subList(0, Math.min(3, mp4.size())));
        }

        requireStream("Xiaohongshu",
                "This note may be images only, or the link needs its xsec_token "
                        + "share token / a login, which QPlay does not use.");
    }
}
