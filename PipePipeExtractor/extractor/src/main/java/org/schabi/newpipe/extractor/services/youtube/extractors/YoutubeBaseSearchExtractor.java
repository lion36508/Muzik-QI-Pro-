package org.schabi.newpipe.extractor.services.youtube.extractors;

import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.youtube.search.filter.YoutubeFilters;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;

public abstract class YoutubeBaseSearchExtractor extends SearchExtractor {
    public YoutubeBaseSearchExtractor(final StreamingService service,
                                      final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @SuppressWarnings("unchecked")
    protected <T extends FilterItem> T getSelectedContentFilterItem() {
        final java.util.List<FilterItem> selectedFilters =
                getLinkHandler().getContentFilters();
        final FilterItem filterItem = selectedFilters == null || selectedFilters.isEmpty()
                ? new YoutubeFilters().getDefaultContentFilterItem()
                : selectedFilters.get(0);

        if (filterItem != null) {
            return (T) filterItem;
        }
        throw new RuntimeException("YouTube search has no available default content filter");
    }
}
