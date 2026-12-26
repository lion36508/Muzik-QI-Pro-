package org.schabi.newpipe.extractor.services.facebook;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.facebook.extractors.FacebookStreamExtractor;
import org.schabi.newpipe.extractor.services.facebook.linkHandler.FacebookStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/**
 * Link-only Facebook: paste a public Facebook reel/video link to play it if
 * its public page exposes a stream. NO feed/search/shorts browsing:
 * Facebook's feed requires a logged-in account or an approved API token,
 * and QPlay does zero-browser, no-login, no cookies, no scraping bypass.
 * The Shorts source slot is ready (service id registered) for the day a
 * lawful public feed route exists; until then nothing is faked.
 */
public class FacebookService extends LinkOnlyService {
    public FacebookService(final int id) {
        super(id, "Facebook");
    }

    @Override
    public String getBaseUrl() {
        return "https://www.facebook.com";
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new FacebookStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new FacebookStreamExtractor(this, linkHandler);
    }
}
