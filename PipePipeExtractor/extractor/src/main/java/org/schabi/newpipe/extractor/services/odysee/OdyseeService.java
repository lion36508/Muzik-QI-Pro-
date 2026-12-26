package org.schabi.newpipe.extractor.services.odysee;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.services.odysee.extractors.OdyseeFeedExtractor;
import org.schabi.newpipe.extractor.services.odysee.extractors.OdyseeSearchExtractor;
import org.schabi.newpipe.extractor.services.odysee.extractors.OdyseeStreamExtractor;
import org.schabi.newpipe.extractor.services.odysee.linkHandler.OdyseeFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.odysee.linkHandler.OdyseeSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.odysee.linkHandler.OdyseeStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Odysee: public JSON-RPC feed/search/stream, no login/browser. */
public class OdyseeService extends HubService {
    public OdyseeService(final int id) {
        super(id, OdyseeApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return OdyseeApi.BASE;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new OdyseeStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new OdyseeSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new OdyseeSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final OdyseeFeedLinkHandlerFactory handler = new OdyseeFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new OdyseeFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, OdyseeFeedLinkHandlerFactory.TRENDING);
            kioskList.setDefaultKiosk(OdyseeFeedLinkHandlerFactory.TRENDING);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up Odysee feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new OdyseeStreamExtractor(this, linkHandler);
    }
}
