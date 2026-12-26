package org.schabi.newpipe.extractor.services.dailymotion.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionApi;
import org.schabi.newpipe.extractor.services.hub.HubSearchQueryHandlerFactory;

import java.util.List;

public class DailymotionSearchQueryHandlerFactory extends HubSearchQueryHandlerFactory {
    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        // Search extractor reads the query from the handler; url is the API page 1.
        return DailymotionApi.searchUrl(query, 1);
    }
}
