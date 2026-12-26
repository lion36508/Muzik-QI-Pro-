package org.schabi.newpipe.extractor.services.rumble.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;

import java.util.List;

public class RumbleFeedLinkHandlerFactory extends ListLinkHandlerFactory {
    public static final String TRENDING = "Trending";

    @Override
    public String getUrl(final String id, final List<FilterItem> contentFilter,
                         final List<FilterItem> sortFilter) throws ParsingException {
        return RumbleApi.feedUrl();
    }

    @Override
    public String getId(final String url) throws ParsingException {
        return TRENDING;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return url != null && (url.equals(RumbleApi.BASE)
                || url.equals(RumbleApi.BASE + "/")
                || url.startsWith(RumbleApi.feedUrl()));
    }
}
