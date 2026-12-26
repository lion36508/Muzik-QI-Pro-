package org.schabi.newpipe.extractor.services.instagram.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicVideoPageExtractor;

/** Public-page-only Instagram extractor; see PublicVideoPageExtractor. */
public class InstagramStreamExtractor extends PublicVideoPageExtractor {
    public InstagramStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler, "Instagram", "https://www.instagram.com/",
                "cdninstagram",
                "Instagram needs login for its feed/reels browsing and QPlay does not log in, use cookies, or open a browser. Only a pasted public reel/post link whose page exposes a video can play; private or login-walled posts will fail here.");
    }
}
