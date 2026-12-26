package org.schabi.newpipe.extractor.services.sohu.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicVideoPageExtractor;

/** Public-page-only Sohu TV extractor; see PublicVideoPageExtractor. */
public class SohuStreamExtractor extends PublicVideoPageExtractor {
    public SohuStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler, "Sohu TV", "https://tv.sohu.com/",
                "sohu",
                "This video may be region-locked (mainland-only), VIP, or need a login - QPlay does not bypass geo, VIP or DRM restrictions. Only public pages that expose a stream can play.");
    }
}
