package org.schabi.newpipe.extractor.services.douyu;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.douyu.extractors.DouyuStreamExtractor;
import org.schabi.newpipe.extractor.services.douyu.linkHandler.DouyuStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/**
 * Link-only: paste a public Douyu link to play it if its page
 * exposes a stream. No feed/search, no login, no DRM/VIP/geo bypass.
 */
public class DouyuService extends LinkOnlyService {
    public DouyuService(final int id) {
        super(id, "Douyu");
    }

    @Override
    public String getBaseUrl() {
        return "https://www.douyu.com";
    }

    @Override
    public java.util.Map<String, String> getImageRequestHeaders(final String imageUrl) {
        if (imageUrl != null && (imageUrl.contains("douyu.com") || imageUrl.contains("douyucdn.cn"))) {
            return java.util.Collections.singletonMap("Referer", "https://www.douyu.com/");
        }
        return null;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new DouyuStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new DouyuStreamExtractor(this, linkHandler);
    }
}
