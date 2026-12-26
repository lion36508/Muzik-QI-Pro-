package org.schabi.newpipe.extractor.services.rumble.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.hub.HubSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;

import java.util.List;

public class RumbleSearchQueryHandlerFactory extends HubSearchQueryHandlerFactory {
    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        return RumbleApi.searchUrl(query);
    }
}
