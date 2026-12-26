package org.schabi.newpipe.extractor.services.vimeo.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.hub.HubSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.vimeo.VimeoApi;

import java.util.List;

public class VimeoSearchQueryHandlerFactory extends HubSearchQueryHandlerFactory {
    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        return VimeoApi.searchUrl(query);
    }
}
