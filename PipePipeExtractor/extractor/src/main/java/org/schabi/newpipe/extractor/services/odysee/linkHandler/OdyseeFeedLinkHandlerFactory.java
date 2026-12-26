package org.schabi.newpipe.extractor.services.odysee.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;

import java.util.List;

public class OdyseeFeedLinkHandlerFactory extends ListLinkHandlerFactory {
    public static final String TRENDING = "Trending";

    @Override
    public String getUrl(final String id, final List<FilterItem> contentFilter,
                         final List<FilterItem> sortFilter) throws ParsingException {
        return OdyseeApi.BASE;
    }

    @Override
    public String getId(final String url) throws ParsingException {
        return TRENDING;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return url != null && url.startsWith(OdyseeApi.BASE);
    }
}
