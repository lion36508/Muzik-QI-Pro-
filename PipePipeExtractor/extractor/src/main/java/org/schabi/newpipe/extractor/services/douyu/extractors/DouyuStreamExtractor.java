package org.schabi.newpipe.extractor.services.douyu.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicVideoPageExtractor;

/** Public-page-only Douyu extractor; see PublicVideoPageExtractor. */
public class DouyuStreamExtractor extends PublicVideoPageExtractor {
    public DouyuStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler, "Douyu", "https://www.douyu.com/",
                "douyu",
                "This room may be offline, need a login, or its live stream may need a signed request - QPlay does not log in or forge stream signatures. Only public live pages that expose a stream can play.");
    }
}
