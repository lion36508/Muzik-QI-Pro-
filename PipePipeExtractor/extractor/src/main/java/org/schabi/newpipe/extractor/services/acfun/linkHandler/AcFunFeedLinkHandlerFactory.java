package org.schabi.newpipe.extractor.services.acfun.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;

import java.util.List;

public class AcFunFeedLinkHandlerFactory extends ListLinkHandlerFactory {
    public static final String RANKING = "Ranking";

    @Override
    public String getUrl(final String id, final List<FilterItem> contentFilter,
                         final List<FilterItem> sortFilter) throws ParsingException {
        return AcFunApi.BASE;
    }

    @Override
    public String getId(final String url) throws ParsingException {
        return RANKING;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return url != null && url.startsWith(AcFunApi.BASE);
    }
}
