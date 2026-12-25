package org.schabi.newpipe.extractor.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.bilibili.linkHandler.BilibiliSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.niconico.linkHandler.NiconicoSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory;

class DefaultSearchQueryHandlerTest {

    @Test
    void youtubePlainQueryCarriesAllFilter() throws Exception {
        final SearchQueryHandler handler =
                YoutubeSearchQueryHandlerFactory.getInstance().fromQuery("test");
        assertEquals("all", handler.getContentFilters().get(0).getName());
    }

    @Test
    void youtubeExtractorRepairsLegacyEmptyFilterHandler() throws Exception {
        final SearchQueryHandler emptyHandler =
                YoutubeSearchQueryHandlerFactory.getInstance()
                        .fromQuery("test", Collections.emptyList(), null);

        final SearchExtractor extractor = ServiceList.YouTube.getSearchExtractor(emptyHandler);

        assertFalse(extractor.getLinkHandler().getContentFilters().isEmpty());
        assertEquals("all", extractor.getLinkHandler().getContentFilters().get(0).getName());
    }

    @Test
    void bilibiliPlainQueryCarriesVideosFilter() throws Exception {
        final SearchQueryHandler handler = new BilibiliSearchQueryHandlerFactory().fromQuery("test");
        assertEquals("videos", handler.getContentFilters().get(0).getName());
    }

    @Test
    void niconicoPlainQueryCarriesAllFilter() throws Exception {
        final SearchQueryHandler handler = new NiconicoSearchQueryHandlerFactory().fromQuery("test");
        assertEquals("all", handler.getContentFilters().get(0).getName());
    }
}
