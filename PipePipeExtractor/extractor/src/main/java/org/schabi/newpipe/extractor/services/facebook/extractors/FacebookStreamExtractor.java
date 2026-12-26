package org.schabi.newpipe.extractor.services.facebook.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicVideoPageExtractor;

/** Public-page-only Facebook extractor; see PublicVideoPageExtractor. */
public class FacebookStreamExtractor extends PublicVideoPageExtractor {
    public FacebookStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler, "Facebook", "https://www.facebook.com/",
                "fbcdn",
                "Facebook needs login for its feed/reels browsing and QPlay does not log in, use cookies, or open a browser. Only a pasted public video/reel link whose page exposes a video can play; private or login-walled videos will fail here.");
    }
}
