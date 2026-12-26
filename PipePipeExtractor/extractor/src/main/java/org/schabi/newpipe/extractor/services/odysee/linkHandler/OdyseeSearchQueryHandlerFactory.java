package org.schabi.newpipe.extractor.services.odysee.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.hub.HubSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;

import java.util.List;

public class OdyseeSearchQueryHandlerFactory extends HubSearchQueryHandlerFactory {
    @Override
    public String getUrl(final String query, final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        return OdyseeApi.BASE + "/$/search?q=" + OdyseeApi.encode(query);
    }
}
