package org.schabi.newpipe.extractor.services.hub;

import org.schabi.newpipe.extractor.search.filter.Filter;
import org.schabi.newpipe.extractor.search.filter.FilterGroup;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.search.filter.SearchFiltersBase;

/** Single "videos" content filter so hub sources appear in search UI. */
public class HubFilters extends SearchFiltersBase {
    public HubFilters() {
        init();
        build();
    }

    public FilterItem getDefaultContentFilterItem() {
        return builder.getFilterForId(defaultContentFilterId);
    }

    @Override
    protected void init() {
        final int videos = builder.addFilterItem(
                new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, "videos"));
        this.defaultContentFilterId = videos;
        addContentFilter(builder.createSortGroup(null, true,
                new FilterItem[]{builder.getFilterForId(videos)}));
        // No sort options, but the variant must exist: without it
        // getSortFilters()/getContentFilterSortFilterVariant() return null
        // (unlike Bilibili/Niconico filters) and search UI code may NPE.
        final Filter noSort = new Filter.Builder(new FilterGroup[0]).build();
        addContentFilterSortVariant(-1, noSort);
        addContentFilterSortVariant(videos, noSort);
    }
}
