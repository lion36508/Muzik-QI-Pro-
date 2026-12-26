package org.schabi.newpipe.extractor.services.instagram;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.instagram.extractors.InstagramStreamExtractor;
import org.schabi.newpipe.extractor.services.instagram.linkHandler.InstagramStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/**
 * Link-only Instagram: paste a public Instagram reel/video link to play it if
 * its public page exposes a stream. NO feed/search/shorts browsing:
 * Instagram's feed requires a logged-in account or an approved API token,
 * and QPlay does zero-browser, no-login, no cookies, no scraping bypass.
 * The Shorts source slot is ready (service id registered) for the day a
 * lawful public feed route exists; until then nothing is faked.
 */
public class InstagramService extends LinkOnlyService {
    public InstagramService(final int id) {
        super(id, "Instagram");
    }

    @Override
    public String getBaseUrl() {
        return "https://www.instagram.com";
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new InstagramStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new InstagramStreamExtractor(this, linkHandler);
    }
}
