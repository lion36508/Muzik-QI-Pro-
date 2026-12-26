package org.schabi.newpipe.extractor.services.dailymotion;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.dailymotion.extractors.DailymotionFeedExtractor;
import org.schabi.newpipe.extractor.services.dailymotion.extractors.DailymotionSearchExtractor;
import org.schabi.newpipe.extractor.services.dailymotion.extractors.DailymotionStreamExtractor;
import org.schabi.newpipe.extractor.services.dailymotion.linkHandler.DailymotionFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.dailymotion.linkHandler.DailymotionSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.dailymotion.linkHandler.DailymotionStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Dailymotion: public API feed/search + public HLS, no login/browser. */
public class DailymotionService extends HubService {
    public DailymotionService(final int id) {
        super(id, DailymotionApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return DailymotionApi.BASE;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new DailymotionStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new DailymotionSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new DailymotionSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final DailymotionFeedLinkHandlerFactory handler =
                new DailymotionFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new DailymotionFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, DailymotionFeedLinkHandlerFactory.TRENDING);
            kioskList.setDefaultKiosk(DailymotionFeedLinkHandlerFactory.TRENDING);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up Dailymotion feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new DailymotionStreamExtractor(this, linkHandler);
    }
}
