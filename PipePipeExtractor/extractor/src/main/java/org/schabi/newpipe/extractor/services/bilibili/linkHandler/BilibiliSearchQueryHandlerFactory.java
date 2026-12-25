// Created by Fynn Godau 2019, licensed GNU GPL version 3 or later

package org.schabi.newpipe.extractor.services.bilibili.linkHandler;

import static org.schabi.newpipe.extractor.services.bilibili.utils.formatParamWithPercentSpace;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.Filter;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.bilibili.search.filter.BilibiliFilters;

import java.util.Collections;
import java.util.List;

public class BilibiliSearchQueryHandlerFactory extends SearchQueryHandlerFactory {


    private static final String SEARCH_URL = "https://api.bilibili.com/x/web-interface/search/type";

    private final BilibiliFilters searchFilters = new BilibiliFilters();

    /**
     * Bilibili's default search category is videos. Never create a handler without it.
     */
    @Override
    public SearchQueryHandler fromQuery(final String query) throws ParsingException {
        return fromQuery(query,
                Collections.singletonList(searchFilters.getDefaultContentFilterItem()), null);
    }

    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter)
            throws ParsingException {

        searchFilters.setSelectedSortFilter(selectedSortFilter);
        searchFilters.setSelectedContentFilter(selectedContentFilter);

        final String filterQuery = searchFilters.evaluateSelectedContentFilters();

        final String effectiveFilter = filterQuery == null || filterQuery.isEmpty()
                ? "search_type=video"
                : filterQuery.startsWith("&") ? filterQuery.substring(1) : filterQuery;
        return SEARCH_URL + "?" + effectiveFilter + "&keyword="
                + formatParamWithPercentSpace(query) + "&page=1";
    }

    @Override
    public Filter getAvailableContentFilter() {
        return searchFilters.getContentFilters();
    }

    @Override
    public Filter getAvailableSortFilter() {
        return searchFilters.getSortFilters();
    }

    @Override
    public FilterItem getFilterItem(final int filterId) {
        return searchFilters.getFilterItem(filterId);
    }

    @Override
    public Filter getContentFilterSortFilterVariant(final int contentFilterId) {
        return searchFilters.getContentFilterSortFilterVariant(contentFilterId);
    }
}
