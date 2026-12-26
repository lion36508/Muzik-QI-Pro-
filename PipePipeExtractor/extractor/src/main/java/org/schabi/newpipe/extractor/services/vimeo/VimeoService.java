package org.schabi.newpipe.extractor.services.vimeo;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.services.vimeo.extractors.VimeoFeedExtractor;
import org.schabi.newpipe.extractor.services.vimeo.extractors.VimeoSearchExtractor;
import org.schabi.newpipe.extractor.services.vimeo.extractors.VimeoStreamExtractor;
import org.schabi.newpipe.extractor.services.vimeo.linkHandler.VimeoFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.vimeo.linkHandler.VimeoSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.vimeo.linkHandler.VimeoStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Vimeo: Staff Picks RSS feed + public search page + player config, no login/browser. */
public class VimeoService extends HubService {
    public VimeoService(final int id) {
        super(id, VimeoApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return VimeoApi.BASE;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new VimeoStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new VimeoSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new VimeoSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final VimeoFeedLinkHandlerFactory handler =
                new VimeoFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new VimeoFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, VimeoFeedLinkHandlerFactory.STAFF_PICKS);
            kioskList.setDefaultKiosk(VimeoFeedLinkHandlerFactory.STAFF_PICKS);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up Vimeo feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new VimeoStreamExtractor(this, linkHandler);
    }
}
