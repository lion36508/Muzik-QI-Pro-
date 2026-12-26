package org.schabi.newpipe.extractor.services.iqiyi.extractors;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.linkonly.PublicVideoPageExtractor;

/** Public-page-only iQIYI extractor; see PublicVideoPageExtractor. */
public class IqiyiStreamExtractor extends PublicVideoPageExtractor {
    public IqiyiStreamExtractor(final StreamingService service,
                                final LinkHandler linkHandler) {
        super(service, linkHandler, "iQIYI", "https://www.iqiyi.com/",
                "iqiyi",
                "This title may be VIP/DRM, region-locked, or need a login - QPlay does not bypass DRM, VIP or geo restrictions. Only public free clips whose page exposes a stream can play.");
    }
}
