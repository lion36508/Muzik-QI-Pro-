package org.schabi.newpipe.extractor.services.sohu;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.sohu.extractors.SohuStreamExtractor;
import org.schabi.newpipe.extractor.services.sohu.linkHandler.SohuStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/**
 * Link-only: paste a public Sohu TV link to play it if its page
 * exposes a stream. No feed/search, no login, no DRM/VIP/geo bypass.
 */
public class SohuService extends LinkOnlyService {
    public SohuService(final int id) {
        super(id, "Sohu TV");
    }

    @Override
    public String getBaseUrl() {
        return "https://tv.sohu.com";
    }

    @Override
    public java.util.Map<String, String> getImageRequestHeaders(final String imageUrl) {
        if (imageUrl != null && (imageUrl.contains("sohu.com") || imageUrl.contains("sohucs.com"))) {
            return java.util.Collections.singletonMap("Referer", "https://tv.sohu.com/");
        }
        return null;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new SohuStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new SohuStreamExtractor(this, linkHandler);
    }
}
