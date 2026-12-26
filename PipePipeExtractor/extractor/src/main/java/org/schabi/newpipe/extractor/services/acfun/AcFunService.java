package org.schabi.newpipe.extractor.services.acfun;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunFeedExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunSearchExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunStreamExtractor;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** AcFun: public ranking feed + search + page HLS, no login/browser. */
public class AcFunService extends HubService {
    public AcFunService(final int id) {
        super(id, AcFunApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return AcFunApi.BASE;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new AcFunStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new AcFunSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new AcFunSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final AcFunFeedLinkHandlerFactory handler = new AcFunFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new AcFunFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, AcFunFeedLinkHandlerFactory.RANKING);
            kioskList.setDefaultKiosk(AcFunFeedLinkHandlerFactory.RANKING);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up AcFun feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new AcFunStreamExtractor(this, linkHandler);
    }
}
