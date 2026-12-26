package org.schabi.newpipe.extractor.services.rumble;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.services.rumble.extractors.RumbleFeedExtractor;
import org.schabi.newpipe.extractor.services.rumble.extractors.RumbleSearchExtractor;
import org.schabi.newpipe.extractor.services.rumble.extractors.RumbleStreamExtractor;
import org.schabi.newpipe.extractor.services.rumble.linkHandler.RumbleFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.rumble.linkHandler.RumbleSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.rumble.linkHandler.RumbleStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Rumble: public listing/search pages + oEmbed/embedJS stream, no login/browser. */
public class RumbleService extends HubService {
    public RumbleService(final int id) {
        super(id, RumbleApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return RumbleApi.BASE;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new RumbleStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new RumbleSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new RumbleSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final RumbleFeedLinkHandlerFactory handler =
                new RumbleFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new RumbleFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, RumbleFeedLinkHandlerFactory.TRENDING);
            kioskList.setDefaultKiosk(RumbleFeedLinkHandlerFactory.TRENDING);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up Rumble feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new RumbleStreamExtractor(this, linkHandler);
    }
}
