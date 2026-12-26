package org.schabi.newpipe.extractor.services.acfun.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;
import org.schabi.newpipe.extractor.services.hub.HubSearchQueryHandlerFactory;

import java.util.List;

public class AcFunSearchQueryHandlerFactory extends HubSearchQueryHandlerFactory {
    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        return AcFunApi.searchUrl(query, 1);
    }
}
