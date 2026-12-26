package org.schabi.newpipe.extractor.services.hub;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.Filter;
import org.schabi.newpipe.extractor.search.filter.FilterItem;

import java.util.Collections;
import java.util.List;

/** Search factory with one videos filter; subclasses only build the URL. */
public abstract class HubSearchQueryHandlerFactory extends SearchQueryHandlerFactory {
    private final HubFilters filters = new HubFilters();

    @Override
    public SearchQueryHandler fromQuery(final String query) throws ParsingException {
        return fromQuery(query == null ? "" : query,
                Collections.singletonList(filters.getDefaultContentFilterItem()), null);
    }

    @Override
    public abstract String getUrl(String query, List<FilterItem> selectedContentFilter,
                                  List<FilterItem> selectedSortFilter) throws ParsingException;

    @Override
    public Filter getAvailableContentFilter() {
        return filters.getContentFilters();
    }

    @Override
    public Filter getAvailableSortFilter() {
        return filters.getSortFilters();
    }

    @Override
    public FilterItem getFilterItem(final int filterId) {
        return filters.getFilterItem(filterId);
    }

    @Override
    public Filter getContentFilterSortFilterVariant(final int contentFilterId) {
        return filters.getContentFilterSortFilterVariant(contentFilterId);
    }
}
