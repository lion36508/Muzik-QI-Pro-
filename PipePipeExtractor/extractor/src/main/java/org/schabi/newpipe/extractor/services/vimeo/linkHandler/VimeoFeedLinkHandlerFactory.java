package org.schabi.newpipe.extractor.services.vimeo.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.vimeo.VimeoApi;

import java.util.List;

public class VimeoFeedLinkHandlerFactory extends ListLinkHandlerFactory {
    public static final String STAFF_PICKS = "Staff Picks";

    @Override
    public String getUrl(final String id, final List<FilterItem> contentFilter,
                         final List<FilterItem> sortFilter) throws ParsingException {
        return VimeoApi.feedPageUrl();
    }

    @Override
    public String getId(final String url) throws ParsingException {
        return STAFF_PICKS;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return url != null && url.startsWith(VimeoApi.feedPageUrl());
    }
}
